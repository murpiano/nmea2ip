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
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var fixRow: LinearLayout
    private lateinit var fixRing: View
    private lateinit var fixCore: View
    private lateinit var fixLabel: TextView
    private lateinit var satList: LinearLayout
    private lateinit var latText: TextView
    private lateinit var lonText: TextView
    private lateinit var lastNmeaText: TextView
    private lateinit var receiversBadge: TextView

    // Segment state
    private var coordSystem = CoordSystem.WGS84
    private var coordFormat = CoordFormat.D

    // Sat bar views: key → (bar fill view, count label)
    private data class SatRow(val fill: View, val count: TextView, val maxSats: Int = 20)
    private val satRows = mutableMapOf<String, SatRow>()

    private lateinit var locationManager: LocationManager
    private val uiHandler = Handler(Looper.getMainLooper())

    private var hasFixEver = false
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var lastFixTime = 0L
    private var gnssFixType = 0
    private val satCounts = mutableMapOf("GPS" to 0,"GLO" to 0,"BDS" to 0,"GAL" to 0,"QZSS" to 0,"OTH" to 0)

    private val staleMs = 5000L

    private val batchBuilder = StringBuilder()
    private val batchFlushRunnable = Runnable {
        if (batchBuilder.isNotEmpty()) {
            lastNmeaText.text = batchBuilder.toString().trimEnd('\n')
            batchBuilder.clear()
        }
    }

    private lateinit var ringAnim: ObjectAnimator

    private val nmeaListener = OnNmeaMessageListener { message, _ ->
        val trimmed = message.trim()
        NmeaHub.onNmea(trimmed)
        if (trimmed.startsWith("\$GPGGA") || trimmed.startsWith("\$GNGGA")) {
            val parts = trimmed.split(",")
            if (parts.size > 6) gnssFixType = if ((parts[6].toIntOrNull() ?: 0) >= 1) 2 else 0
        }
        uiHandler.post {
            batchBuilder.append(trimmed).append('\n')
            uiHandler.removeCallbacks(batchFlushRunnable)
            uiHandler.postDelayed(batchFlushRunnable, 300)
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
            val c = mutableMapOf("GPS" to 0,"GLO" to 0,"BDS" to 0,"GAL" to 0,"QZSS" to 0,"OTH" to 0)
            for (i in 0 until status.satelliteCount) {
                when (status.getConstellationType(i)) {
                    GnssStatus.CONSTELLATION_GPS -> c["GPS"] = c["GPS"]!! + 1
                    GnssStatus.CONSTELLATION_GLONASS -> c["GLO"] = c["GLO"]!! + 1
                    GnssStatus.CONSTELLATION_BEIDOU -> c["BDS"] = c["BDS"]!! + 1
                    GnssStatus.CONSTELLATION_GALILEO -> c["GAL"] = c["GAL"]!! + 1
                    GnssStatus.CONSTELLATION_QZSS -> c["QZSS"] = c["QZSS"]!! + 1
                    else -> c["OTH"] = c["OTH"]!! + 1
                }
            }
            uiHandler.post {
                satCounts.putAll(c)
                updateSatBars()
            }
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() { updateUi(); uiHandler.postDelayed(this, 1000) }
    }

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) startGps() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        fixRow = findViewById(R.id.fixRow)
        fixRing = findViewById(R.id.fixRing)
        fixCore = findViewById(R.id.fixCore)
        fixLabel = findViewById(R.id.fixLabel)
        satList = findViewById(R.id.satList)
        latText = findViewById(R.id.latText)
        lonText = findViewById(R.id.lonText)
        lastNmeaText = findViewById(R.id.lastNmeaText)
        receiversBadge = findViewById(R.id.receiversBadge)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        buildSatBars()
        setupSegments()

        findViewById<LinearLayout>(R.id.receiversBtn).setOnClickListener {
            startActivity(Intent(this, ConsumersActivity::class.java))
        }
        fixRow.setOnClickListener { showFixPopup() }

        // Pulsing ring animation
        ringAnim = ObjectAnimator.ofPropertyValuesHolder(
            fixRing,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.5f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.5f, 1f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.55f, 0.08f, 0.55f)
        ).apply { duration = 2400; repeatCount = ObjectAnimator.INFINITE }
        ringAnim.start()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED) startGps()
        else requestPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)

        uiHandler.post(tickRunnable)
    }

    override fun onResume() { super.onResume(); NmeaHub.refresh(this); updateBadge() }
    override fun onDestroy() {
        super.onDestroy()
        ringAnim.cancel()
        uiHandler.removeCallbacks(tickRunnable)
        locationManager.removeNmeaListener(nmeaListener)
        locationManager.removeUpdates(locationListener)
        locationManager.unregisterGnssStatusCallback(gnssCallback)
    }

    private fun startGps() {
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
        locationManager.addNmeaListener(nmeaListener, null)
        locationManager.registerGnssStatusCallback(gnssCallback, Handler(Looper.getMainLooper()))
        NmeaHub.refresh(this)
    }

    private fun updateBadge() {
        val count = NmeaHub.activeConsumerCount(this)
        receiversBadge.text = count.toString()
    }

    private fun currentState(): String {
        val age = if (hasFixEver) System.currentTimeMillis() - lastFixTime else Long.MAX_VALUE
        return when {
            !hasFixEver -> "bad"
            age > staleMs -> "stale"
            gnssFixType >= 2 -> "ok"
            else -> "warn"
        }
    }

    private fun updateUi() {
        val state = currentState()
        val color = stateColor(state)
        val colorInt = Color.parseColor(color)

        // Fix label
        val age = if (hasFixEver) (System.currentTimeMillis() - lastFixTime) / 1000 else 0
        val total = satCounts.values.sum()
        fixLabel.text = when (state) {
            "ok"    -> "3D FIX · $total sats"
            "warn"  -> "2D FIX · $total sats"
            "stale" -> "Stale · last fix ${age}s ago"
            else    -> "No fix"
        }
        fixLabel.setTextColor(colorInt)

        // Fix ring + core color
        fixRing.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colorInt))
        fixCore.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colorInt))

        // Ring pulse speed: fast when bad
        ringAnim.duration = if (state == "bad") 1000 else 2400

        // Coordinates
        if (!hasFixEver) {
            latText.text = "—"; lonText.text = "—"
            latText.setTextColor(Color.parseColor("#4A6080"))
            lonText.setTextColor(Color.parseColor("#4A6080"))
            return
        }
        val (lat, lon) = if (coordSystem == CoordSystem.SK42) Datum.wgs84ToSk42(lastLat, lastLon)
                         else Pair(lastLat, lastLon)
        latText.text = Datum.format(lat, coordFormat)
        lonText.text = Datum.format(lon, coordFormat)
        latText.setTextColor(colorInt)
        lonText.setTextColor(colorInt)
    }

    private fun stateColor(state: String) = when (state) {
        "ok"    -> "#34D399"
        "warn", "stale" -> "#F59E0B"
        else    -> "#F87171"
    }

    private fun updateSatBars() {
        val systems = listOf("GPS","GLO","BDS","GAL","QZSS","OTH")
        for (key in systems) {
            val n = satCounts[key] ?: 0
            val row = satRows[key] ?: continue
            row.count.text = n.toString()
            val pct = (n.toFloat() / row.maxSats).coerceIn(0f, 1f)
            (row.fill.layoutParams as FrameLayout.LayoutParams).also {
                it.width = 0
            }
            row.fill.post {
                val parent = row.fill.parent as FrameLayout
                val w = (parent.width * pct).toInt()
                row.fill.layoutParams = FrameLayout.LayoutParams(w.coerceAtLeast(0), FrameLayout.LayoutParams.MATCH_PARENT)
            }
        }
    }

    private fun buildSatBars() {
        val systems = listOf(
            Triple("GPS",     "#22D3EE", 20),
            Triple("GLONASS", "#A78BFA", 24),
            Triple("BeiDou",  "#FB923C", 20),
            Triple("Galileo", "#34D399", 20),
            Triple("QZSS",    "#F472B6", 10),
            Triple("Other",   "#64748B", 10),
        )
        val keys = listOf("GPS","GLO","BDS","GAL","QZSS","OTH")

        val dp = resources.displayMetrics.density
        fun dp(v: Int) = (v * dp + 0.5f).toInt()

        systems.forEachIndexed { i, (name, color, maxN) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(5), 0, dp(5))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            }

            val nameLabel = TextView(this).apply {
                text = name
                textSize = 11f
                setTextColor(Color.parseColor("#94A3B8"))
                typeface = android.graphics.Typeface.MONOSPACE
                layoutParams = LinearLayout.LayoutParams(dp(68), LinearLayout.LayoutParams.WRAP_CONTENT)
            }

            // Track (background bar)
            val track = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(5), 1f)
                setBackgroundColor(Color.parseColor("#132235"))
                val bg = android.graphics.drawable.GradientDrawable()
                bg.cornerRadius = dp(3).toFloat()
                bg.setColor(Color.parseColor("#132235"))
                background = bg
                clipToOutline = true
            }
            // Fill
            val fill = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
                val bg = android.graphics.drawable.GradientDrawable()
                bg.cornerRadius = dp(3).toFloat()
                bg.setColor(Color.parseColor(color))
                background = bg
            }
            track.addView(fill)

            val countLabel = TextView(this).apply {
                text = "0"
                textSize = 12f
                setTextColor(Color.parseColor(color))
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(dp(22), LinearLayout.LayoutParams.WRAP_CONTENT).also { it.marginStart = dp(10) }
            }

            row.addView(nameLabel)
            row.addView(track)
            row.addView(countLabel)
            satList.addView(row)

            if (i < systems.size - 1) {
                val spacer = View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
                }
                satList.addView(spacer)
            }

            satRows[keys[i]] = SatRow(fill, countLabel, maxN)
        }
    }

    private fun setupSegments() {
        val segSysWgs = findViewById<TextView>(R.id.segSysWgs)
        val segSysSk  = findViewById<TextView>(R.id.segSysSk)
        val segFmtD   = findViewById<TextView>(R.id.segFmtD)
        val segFmtDm  = findViewById<TextView>(R.id.segFmtDm)
        val segFmtDms = findViewById<TextView>(R.id.segFmtDms)

        fun setActive(views: List<TextView>, active: TextView) {
            views.forEach {
                if (it === active) {
                    it.setTextColor(Color.parseColor("#22D3EE"))
                    it.setBackgroundResource(R.drawable.bg_seg_active)
                } else {
                    it.setTextColor(Color.parseColor("#94A3B8"))
                    it.background = null
                }
            }
        }

        val sysViews = listOf(segSysWgs, segSysSk)
        val fmtViews = listOf(segFmtD, segFmtDm, segFmtDms)

        segSysWgs.setOnClickListener { coordSystem = CoordSystem.WGS84; setActive(sysViews, segSysWgs); updateUi() }
        segSysSk .setOnClickListener { coordSystem = CoordSystem.SK42;  setActive(sysViews, segSysSk);  updateUi() }
        segFmtD  .setOnClickListener { coordFormat = CoordFormat.D;   setActive(fmtViews, segFmtD);   updateUi() }
        segFmtDm .setOnClickListener { coordFormat = CoordFormat.DM;  setActive(fmtViews, segFmtDm);  updateUi() }
        segFmtDms.setOnClickListener { coordFormat = CoordFormat.DMS; setActive(fmtViews, segFmtDms); updateUi() }
    }

    private fun showFixPopup() {
        val state = currentState()
        val age = if (hasFixEver) (System.currentTimeMillis() - lastFixTime) / 1000 else 0
        val (title, msg) = when (state) {
            "ok"    -> "3D Fix" to "Full 3D position fix.\nLatitude, longitude and altitude are all valid and accurate."
            "warn"  -> "2D Fix only" to "Horizontal position is valid but altitude cannot be reliably determined.\n\n→ Not enough satellites above horizon\n→ Move to a location with clearer sky view"
            "stale" -> "Signal temporarily lost" to "Showing last known position. Live fix has not been updated for ${age}s.\n\n→ Obstruction: building, tunnel or dense tree cover\n→ Signal should recover once obstruction clears"
            else    -> "No satellite fix" to "Unable to determine position.\n\n→ Move to open sky away from buildings\n→ Wait for cold start to complete (up to 60s)\n→ Check that Location permission is granted"
        }
        AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton("OK", null)
            .show()
    }
}
