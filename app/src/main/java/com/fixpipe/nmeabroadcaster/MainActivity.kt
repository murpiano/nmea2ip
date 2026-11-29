package com.fixpipe.nmeabroadcaster

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.GnssStatus
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var fixRow: LinearLayout
    private lateinit var fixDot: View
    private lateinit var fixLabel: TextView
    private lateinit var satelliteTable: TableLayout
    private lateinit var systemSpinner: Spinner
    private lateinit var formatSpinner: Spinner
    private lateinit var latText: TextView
    private lateinit var lonText: TextView
    private lateinit var lastNmeaText: TextView

    private lateinit var satCountViews: Map<String, Pair<TextView, Int>>

    private lateinit var locationManager: LocationManager
    private val uiHandler = Handler(Looper.getMainLooper())

    private var hasFixEver = false
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var lastFixTime = 0L
    private var gnssFixType = 0  // 0=none, 1=2D, 2=3D

    private val staleMs = 5000L

    private val batchBuilder = StringBuilder()
    private val batchGapMs = 300L
    private val batchFlushRunnable = Runnable {
        if (batchBuilder.isNotEmpty()) {
            lastNmeaText.text = batchBuilder.toString().trimEnd('\n')
            batchBuilder.clear()
        }
    }

    private lateinit var pulsAnim: ObjectAnimator

    private val nmeaListener = OnNmeaMessageListener { message, _ ->
        val trimmed = message.trim()
        NmeaHub.onNmea(trimmed)
        // Extract fix quality from GGA
        if (trimmed.startsWith("\$GPGGA") || trimmed.startsWith("\$GNGGA")) {
            val parts = trimmed.split(",")
            if (parts.size > 6) {
                val q = parts[6].toIntOrNull() ?: 0
                gnssFixType = when {
                    q >= 1 -> 2  // has fix; GGA doesn't distinguish 2D/3D — use GPGSV
                    else -> 0
                }
            }
        }
        uiHandler.post {
            batchBuilder.append(trimmed).append('\n')
            uiHandler.removeCallbacks(batchFlushRunnable)
            uiHandler.postDelayed(batchFlushRunnable, batchGapMs)
        }
    }

    private val locationListener = LocationListener { loc ->
        hasFixEver = true
        lastLat = loc.latitude
        lastLon = loc.longitude
        lastFixTime = System.currentTimeMillis()
        if (loc.altitude != 0.0) gnssFixType = 2 else if (gnssFixType == 0) gnssFixType = 1
        updateUi()
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val counts = mutableMapOf("GPS" to 0, "GLO" to 0, "BDS" to 0, "GAL" to 0, "QZSS" to 0, "OTH" to 0)
            for (i in 0 until status.satelliteCount) {
                when (status.getConstellationType(i)) {
                    GnssStatus.CONSTELLATION_GPS -> counts["GPS"] = counts["GPS"]!! + 1
                    GnssStatus.CONSTELLATION_GLONASS -> counts["GLO"] = counts["GLO"]!! + 1
                    GnssStatus.CONSTELLATION_BEIDOU -> counts["BDS"] = counts["BDS"]!! + 1
                    GnssStatus.CONSTELLATION_GALILEO -> counts["GAL"] = counts["GAL"]!! + 1
                    GnssStatus.CONSTELLATION_QZSS -> counts["QZSS"] = counts["QZSS"]!! + 1
                    else -> counts["OTH"] = counts["OTH"]!! + 1
                }
            }
            uiHandler.post {
                for ((key, pair) in satCountViews) {
                    pair.first.text = (counts[key] ?: 0).toString()
                }
            }
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            updateUi()
            uiHandler.postDelayed(this, 1000)
        }
    }

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) startGps() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        fixRow = findViewById(R.id.fixRow)
        fixDot = findViewById(R.id.fixDot)
        fixLabel = findViewById(R.id.fixLabel)
        satelliteTable = findViewById(R.id.satelliteTable)
        systemSpinner = findViewById(R.id.systemSpinner)
        formatSpinner = findViewById(R.id.formatSpinner)
        latText = findViewById(R.id.latText)
        lonText = findViewById(R.id.lonText)
        lastNmeaText = findViewById(R.id.lastNmeaText)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        satCountViews = buildSatelliteTable(
            listOf(
                Triple("GPS",  Color.parseColor("#22D3EE"), "GPS"),
                Triple("GLO",  Color.parseColor("#A78BFA"), "GLO"),
                Triple("BDS",  Color.parseColor("#FB923C"), "BDS"),
                Triple("GAL",  Color.parseColor("#34D399"), "GAL"),
                Triple("QZSS", Color.parseColor("#F472B6"), "QZSS"),
                Triple("OTH",  Color.parseColor("#64748B"), "OTH"),
            )
        )

        systemSpinner.adapter = spinnerAdapter(listOf("WGS-84", "SK-42"))
        formatSpinner.adapter = spinnerAdapter(listOf("D°", "DM′", "DMS″"))

        val onChanged = { _: Int -> updateUi() }
        systemSpinner.onItemSelectedListener = simpleListener(onChanged)
        formatSpinner.onItemSelectedListener = simpleListener(onChanged)

        findViewById<Button>(R.id.broadcastButton).setOnClickListener {
            startActivity(Intent(this, ConsumersActivity::class.java))
        }

        fixRow.setOnClickListener { showFixPopup() }

        pulsAnim = ObjectAnimator.ofPropertyValuesHolder(
            fixDot,
            PropertyValuesHolder.ofFloat(View.ALPHA, 1f, 0.2f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.4f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.4f, 1f)
        ).apply {
            duration = 1200
            repeatCount = ObjectAnimator.INFINITE
        }
        pulsAnim.start()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) startGps() else requestPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)

        uiHandler.post(tickRunnable)
    }

    override fun onResume() { super.onResume(); NmeaHub.refresh(this) }

    override fun onDestroy() {
        super.onDestroy()
        pulsAnim.cancel()
        uiHandler.removeCallbacks(tickRunnable)
        locationManager.removeNmeaListener(nmeaListener)
        locationManager.removeUpdates(locationListener)
        locationManager.unregisterGnssStatusCallback(gnssCallback)
    }

    private fun startGps() {
        locationManager.requestLocationUpdates(
            LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper()
        )
        locationManager.addNmeaListener(nmeaListener, null)
        locationManager.registerGnssStatusCallback(gnssCallback, Handler(Looper.getMainLooper()))
        NmeaHub.refresh(this)
    }

    private fun updateUi() {
        val age = if (hasFixEver) System.currentTimeMillis() - lastFixTime else Long.MAX_VALUE

        // State: ok=3D fix fresh, warn=2D or stale, bad=no fix
        val state = when {
            !hasFixEver -> "bad"
            age > staleMs -> "stale"
            gnssFixType >= 2 -> "ok"
            else -> "warn"
        }

        val coordColor = when (state) {
            "ok" -> Color.parseColor("#34D399")
            "warn", "stale" -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#F87171")
        }
        val dotColor = coordColor
        val fixText = when (state) {
            "ok" -> "3D FIX"
            "warn" -> "2D FIX"
            "stale" -> "STALE"
            else -> "NO FIX"
        }

        fixLabel.text = fixText
        fixLabel.setTextColor(coordColor)
        fixDot.setBackgroundTintList(android.content.res.ColorStateList.valueOf(dotColor))

        if (!hasFixEver) {
            latText.text = "—"
            lonText.text = "—"
            latText.setTextColor(Color.parseColor("#94A3B8"))
            lonText.setTextColor(Color.parseColor("#94A3B8"))
            return
        }

        val system = if (systemSpinner.selectedItemPosition == 1) CoordSystem.SK42 else CoordSystem.WGS84
        val format = when (formatSpinner.selectedItemPosition) {
            1 -> CoordFormat.DM
            2 -> CoordFormat.DMS
            else -> CoordFormat.D
        }
        val (lat, lon) = if (system == CoordSystem.SK42) Datum.wgs84ToSk42(lastLat, lastLon)
                         else Pair(lastLat, lastLon)

        latText.text = Datum.format(lat, format)
        lonText.text = Datum.format(lon, format)
        val c = if (state == "bad") Color.parseColor("#F87171") else coordColor
        latText.setTextColor(c)
        lonText.setTextColor(c)
    }

    private fun showFixPopup() {
        val age = if (hasFixEver) System.currentTimeMillis() - lastFixTime else Long.MAX_VALUE
        val state = when {
            !hasFixEver -> "bad"
            age > staleMs -> "stale"
            gnssFixType >= 2 -> "ok"
            else -> "warn"
        }
        val (title, msg) = when (state) {
            "ok" -> Pair("3D FIX — Good", "Full 3D position fix.\nFresh signal from GPS constellation.\nCoordinates are accurate.")
            "warn" -> Pair("2D FIX — Limited", "Only horizontal position available.\nAltitude may be missing or inaccurate.\nAccuracy is reduced.")
            "stale" -> Pair("STALE — Signal Lost", "Last fix was ${age / 1000}s ago.\nGPS signal may be blocked.\nShowing last known position.")
            else -> Pair("NO FIX", "No GPS signal.\nMove to open sky.\nWaiting for satellite lock.")
        }
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun buildSatelliteTable(systems: List<Triple<String, Int, String>>): Map<String, Pair<TextView, Int>> {
        val result = mutableMapOf<String, Pair<TextView, Int>>()
        val rows = systems.chunked(3)
        for (rowData in rows) {
            val row = TableRow(this)
            row.layoutParams = TableLayout.LayoutParams(
                TableLayout.LayoutParams.MATCH_PARENT, TableLayout.LayoutParams.WRAP_CONTENT
            )
            for ((key, color, label) in rowData) {
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(8, 8, 16, 8)
                }
                val nameView = TextView(this).apply {
                    text = label
                    textSize = 12f
                    setTextColor(color)
                    setPadding(0, 0, 8, 0)
                }
                val countView = TextView(this).apply {
                    text = "0"
                    textSize = 14f
                    setTextColor(Color.parseColor("#F1F5F9"))
                }
                cell.addView(nameView)
                cell.addView(countView)
                row.addView(cell)
                result[key] = Pair(countView, color)
            }
            satelliteTable.addView(row)
        }
        return result
    }

    private fun spinnerAdapter(items: List<String>): ArrayAdapter<String> =
        object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, items) {
            override fun getView(pos: Int, v: android.view.View?, parent: android.view.ViewGroup): android.view.View =
                (super.getView(pos, v, parent) as TextView).also {
                    it.textSize = 13f
                    it.setTextColor(Color.parseColor("#94A3B8"))
                    it.setPadding(12, 0, 4, 0)
                }
            override fun getDropDownView(pos: Int, v: android.view.View?, parent: android.view.ViewGroup): android.view.View =
                (super.getDropDownView(pos, v, parent) as TextView).also {
                    it.textSize = 14f
                    it.setBackgroundColor(Color.parseColor("#132235"))
                    it.setTextColor(Color.parseColor("#F1F5F9"))
                }
        }

    private fun simpleListener(onChange: (Int) -> Unit) =
        object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: android.view.View?, pos: Int, id: Long) = onChange(pos)
            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        }
}
