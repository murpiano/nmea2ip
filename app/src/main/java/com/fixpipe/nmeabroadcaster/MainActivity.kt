package com.fixpipe.nmeabroadcaster

import android.Manifest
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
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.Spinner
import android.widget.TableLayout
import android.widget.TableRow
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var satelliteTable: TableLayout
    private lateinit var systemSpinner: Spinner
    private lateinit var formatSpinner: Spinner
    private lateinit var latText: TextView
    private lateinit var lonText: TextView
    private lateinit var lastNmeaText: TextView

    private lateinit var satCountViews: Map<String, TextView>

    private lateinit var locationManager: LocationManager
    private val uiHandler = Handler(Looper.getMainLooper())

    private var hasFixEver = false
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var lastFixTime = 0L

    private val staleMs = 5000L

    private val batchBuilder = StringBuilder()
    private val batchGapMs = 300L
    private val batchFlushRunnable = Runnable {
        if (batchBuilder.isNotEmpty()) {
            lastNmeaText.text = batchBuilder.toString().trimEnd('\n')
            batchBuilder.clear()
        }
    }

    private val nmeaListener = OnNmeaMessageListener { message, _ ->
        val trimmed = message.trim()
        NmeaHub.onNmea(trimmed)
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
        updateLocationUi()
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var gps = 0
            var glonass = 0
            var beidou = 0
            var galileo = 0
            var qzss = 0
            var other = 0
            for (i in 0 until status.satelliteCount) {
                when (status.getConstellationType(i)) {
                    GnssStatus.CONSTELLATION_GPS -> gps++
                    GnssStatus.CONSTELLATION_GLONASS -> glonass++
                    GnssStatus.CONSTELLATION_BEIDOU -> beidou++
                    GnssStatus.CONSTELLATION_GALILEO -> galileo++
                    GnssStatus.CONSTELLATION_QZSS -> qzss++
                    else -> other++
                }
            }
            satCountViews["GPS"]?.text = gps.toString()
            satCountViews["ГЛОНАСС"]?.text = glonass.toString()
            satCountViews["BeiDou"]?.text = beidou.toString()
            satCountViews["Galileo"]?.text = galileo.toString()
            satCountViews["QZSS"]?.text = qzss.toString()
            satCountViews["др."]?.text = other.toString()
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            updateLocationUi()
            uiHandler.postDelayed(this, 1000)
        }
    }

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) startGps() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        satelliteTable = findViewById(R.id.satelliteTable)
        systemSpinner = findViewById(R.id.systemSpinner)
        formatSpinner = findViewById(R.id.formatSpinner)
        latText = findViewById(R.id.latText)
        lonText = findViewById(R.id.lonText)
        lastNmeaText = findViewById(R.id.lastNmeaText)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        satCountViews = buildSatelliteTable(listOf("GPS", "ГЛОНАСС", "BeiDou", "Galileo", "QZSS", "др."))

        systemSpinner.adapter = sizedSpinnerAdapter(
            listOf("Система: WGS-84", "Система: СК-42")
        )
        formatSpinner.adapter = sizedSpinnerAdapter(
            listOf("Формат: градусы (D)", "Формат: град.+мин. (DM)", "Формат: град.+мин.+сек. (DMS)")
        )

        val onSelectionChanged = { _: Int -> updateLocationUi() }
        systemSpinner.onItemSelectedListener = simpleSpinnerListener(onSelectionChanged)
        formatSpinner.onItemSelectedListener = simpleSpinnerListener(onSelectionChanged)

        findViewById<Button>(R.id.translateButton).setOnClickListener {
            startActivity(Intent(this, ConsumersActivity::class.java))
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED
        ) {
            startGps()
        } else {
            requestPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        uiHandler.post(tickRunnable)
    }

    override fun onResume() {
        super.onResume()
        NmeaHub.refresh(this)
    }

    override fun onDestroy() {
        super.onDestroy()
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

    private fun buildSatelliteTable(systems: List<String>): Map<String, TextView> {
        val result = mutableMapOf<String, TextView>()
        for (name in systems) {
            val row = TableRow(this)
            row.addView(TextView(this).apply {
                text = name
                textSize = 18f
                setPadding(16, 10, 64, 10)
            })
            val countView = TextView(this).apply {
                text = "0"
                textSize = 18f
                gravity = Gravity.START
                setPadding(0, 10, 16, 10)
            }
            row.addView(countView)
            satelliteTable.addView(row)
            result[name] = countView
        }
        return result
    }

    private fun updateLocationUi() {
        if (!hasFixEver) {
            latText.text = "—"
            lonText.text = "—"
            latText.setTextColor(Color.GRAY)
            lonText.setTextColor(Color.GRAY)
            return
        }

        val system = if (systemSpinner.selectedItemPosition == 1) CoordSystem.SK42 else CoordSystem.WGS84
        val format = when (formatSpinner.selectedItemPosition) {
            1 -> CoordFormat.DM
            2 -> CoordFormat.DMS
            else -> CoordFormat.D
        }

        val (lat, lon) = if (system == CoordSystem.SK42) {
            Datum.wgs84ToSk42(lastLat, lastLon)
        } else {
            Pair(lastLat, lastLon)
        }

        val age = System.currentTimeMillis() - lastFixTime
        val color = if (age <= staleMs) Color.rgb(0, 150, 0) else Color.RED
        latText.text = "Шир: ${Datum.format(lat, format)}"
        lonText.text = "Долг: ${Datum.format(lon, format)}"
        latText.setTextColor(color)
        lonText.setTextColor(color)
    }

    private fun sizedSpinnerAdapter(items: List<String>): ArrayAdapter<String> {
        return object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_dropdown_item, items) {
            override fun getView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val view = super.getView(position, convertView, parent) as TextView
                view.textSize = 17f
                return view
            }
            override fun getDropDownView(position: Int, convertView: android.view.View?, parent: android.view.ViewGroup): android.view.View {
                val view = super.getDropDownView(position, convertView, parent) as TextView
                view.textSize = 17f
                return view
            }
        }
    }

    private fun simpleSpinnerListener(onChange: (Int) -> Unit) =
        object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                onChange(position)
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        }
}
