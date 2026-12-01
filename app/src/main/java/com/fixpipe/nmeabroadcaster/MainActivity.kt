package com.fixpipe.nmeabroadcaster

import android.Manifest
import android.annotation.SuppressLint
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import androidx.core.content.IntentCompat
import android.graphics.Color
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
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
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat

class MainActivity : AppCompatActivity() {

    // --- UI views ---
    private lateinit var fixRow: LinearLayout
    private lateinit var fixRing: View
    private lateinit var fixCore: View
    private lateinit var fixLabel: TextView
    private lateinit var satList: LinearLayout
    private lateinit var latText: TextView
    private lateinit var lonText: TextView
    private lateinit var lastNmeaText: TextView
    private lateinit var receiversBadge: TextView
    private lateinit var srcPhoneBtn: TextView
    private lateinit var srcExternalBtn: TextView
    private lateinit var srcCombinedBtn: TextView
    private lateinit var usbStatusText: TextView

    private var coordSystem = CoordSystem.WGS84
    private var coordFormat = CoordFormat.D

    private data class SatRow(val fill: View, val count: TextView, val maxSats: Int = 20)
    private val satRows = mutableMapOf<String, SatRow>()

    private lateinit var locationManager: LocationManager
    private val uiHandler = Handler(Looper.getMainLooper())

    // --- GNSS state (populated from active source) ---
    private var hasFixEver = false
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var lastFixTime = 0L
    private var gnssFixType = 0
    private val satCounts = mutableMapOf("GPS" to 0,"GLO" to 0,"BDS" to 0,"GAL" to 0,"QZSS" to 0,"OTH" to 0)
    private val staleMs = 5000L

    private val enabledConstellations: MutableSet<String> by lazy {
        getSharedPreferences("settings", MODE_PRIVATE)
            .getStringSet("gnss_filter", null)?.toMutableSet()
            ?: mutableSetOf("GPS","GLO","BDS","GAL","QZSS","OTH")
    }

    private val batchBuilder = StringBuilder()
    private val batchFlushRunnable = Runnable {
        if (batchBuilder.isNotEmpty()) {
            lastNmeaText.text = batchBuilder.toString().trimEnd('\n')
            batchBuilder.clear()
        }
    }
    private lateinit var ringAnim: ObjectAnimator

    // --- USB ---
    private val ACTION_USB_PERMISSION = "com.fixpipe.nmeabroadcaster.USB_PERMISSION"
    private var usbReader: UsbNmeaReader? = null
    private var usbConnected = false

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                        connectUsbDevice(device)
                    } else {
                        setUsbStatus(false, "USB: permission denied")
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (device != null && NmeaSourceManager.mode != GnssSourceMode.PHONE) {
                        requestUsbPermission(device)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    stopUsbReader()
                    setUsbStatus(false, "USB: disconnected")
                }
            }
        }
    }

    // --- Phone NMEA listener → routes through NmeaSourceManager ---
    private val nmeaListener = OnNmeaMessageListener { message, _ ->
        val trimmed = message.trim()
        NmeaSourceManager.onPhoneNmea(trimmed)
        // Update fix type from raw GGA for phone source
        if (trimmed.contains("GGA")) {
            val parts = trimmed.split(",")
            if (parts.size > 6) {
                val ft = parts[6].toIntOrNull() ?: 0
                gnssFixType = if (ft >= 1) 2 else 0
            }
        }
        uiHandler.post {
            batchBuilder.append(trimmed).append('\n')
            uiHandler.removeCallbacks(batchFlushRunnable)
            uiHandler.postDelayed(batchFlushRunnable, 300)
        }
    }

    private val locationListener = LocationListener { loc ->
        if (NmeaSourceManager.mode == GnssSourceMode.EXTERNAL) return@LocationListener
        hasFixEver = true
        lastLat = loc.latitude
        lastLon = loc.longitude
        lastFixTime = System.currentTimeMillis()
        if (loc.altitude != 0.0) gnssFixType = 2 else if (gnssFixType == 0) gnssFixType = 1
        updateUi()
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            if (NmeaSourceManager.mode == GnssSourceMode.EXTERNAL) return
            val c = mutableMapOf("GPS" to 0,"GLO" to 0,"BDS" to 0,"GAL" to 0,"QZSS" to 0,"OTH" to 0)
            for (i in 0 until status.satelliteCount) {
                when (status.getConstellationType(i)) {
                    GnssStatus.CONSTELLATION_GPS     -> c["GPS"]  = c["GPS"]!!  + 1
                    GnssStatus.CONSTELLATION_GLONASS -> c["GLO"]  = c["GLO"]!!  + 1
                    GnssStatus.CONSTELLATION_BEIDOU  -> c["BDS"]  = c["BDS"]!!  + 1
                    GnssStatus.CONSTELLATION_GALILEO -> c["GAL"]  = c["GAL"]!!  + 1
                    GnssStatus.CONSTELLATION_QZSS    -> c["QZSS"] = c["QZSS"]!! + 1
                    else                             -> c["OTH"]  = c["OTH"]!!  + 1
                }
            }
            uiHandler.post { satCounts.putAll(c); updateSatBars() }
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() { updateUi(); uiHandler.postDelayed(this, 1000) }
    }

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) startGps() }

    override fun onCreate(savedInstanceState: Bundle?) {
        val preferences = getSharedPreferences("settings", MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(if (preferences.getBoolean("light_theme", false)) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        fixRow         = findViewById(R.id.fixRow)
        fixRing        = findViewById(R.id.fixRing)
        fixCore        = findViewById(R.id.fixCore)
        fixLabel       = findViewById(R.id.fixLabel)
        satList        = findViewById(R.id.satList)
        latText        = findViewById(R.id.latText)
        lonText        = findViewById(R.id.lonText)
        lastNmeaText   = findViewById(R.id.lastNmeaText)
        receiversBadge = findViewById(R.id.receiversBadge)
        srcPhoneBtn    = findViewById(R.id.srcPhone)
        srcExternalBtn = findViewById(R.id.srcExternal)
        srcCombinedBtn = findViewById(R.id.srcCombined)
        usbStatusText  = findViewById(R.id.usbStatusText)
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        buildSatBars()
        setupSegments()
        setupSourceSelector()

        // NmeaSourceManager callbacks → update UI from external source
        NmeaSourceManager.onExternalFix = { fix -> uiHandler.post { applyExternalFix(fix) } }
        NmeaSourceManager.onWinnerChanged = { winner ->
            uiHandler.post {
                usbStatusText.text = if (winner == GnssSourceMode.EXTERNAL)
                    getString(R.string.source_external) else getString(R.string.source_phone)
                usbStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            }
        }

        findViewById<LinearLayout>(R.id.receiversBtn).setOnClickListener {
            startActivity(Intent(this, ConsumersActivity::class.java))
        }
        findViewById<View>(R.id.settingsBtn).setOnClickListener {
            showSettingsDialog()
        }
        fixRow.setOnClickListener { showFixPopup() }

        ringAnim = ObjectAnimator.ofPropertyValuesHolder(
            fixRing,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.5f, 1f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.5f, 1f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.55f, 0.08f, 0.55f)
        ).apply { duration = 2400; repeatCount = ObjectAnimator.INFINITE }
        ringAnim.start()

        // Register USB receiver — flag required on API 34+
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED) startGps()
        else requestPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)

        uiHandler.post(tickRunnable)

        // If launched by USB_DEVICE_ATTACHED intent, handle it
        handleUsbIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUsbIntent(intent)
    }

    override fun onResume() { super.onResume(); NmeaHub.refresh(this); updateBadge() }

    override fun onDestroy() {
        super.onDestroy()
        ringAnim.cancel()
        uiHandler.removeCallbacks(tickRunnable)
        locationManager.removeNmeaListener(nmeaListener)
        locationManager.removeUpdates(locationListener)
        locationManager.unregisterGnssStatusCallback(gnssCallback)
        stopUsbReader()
        unregisterReceiver(usbReceiver)
    }

    // --- Source selector ---

    private fun setupSourceSelector() {
        setActiveSource(GnssSourceMode.PHONE)
        usbStatusText.text = android.os.Build.MODEL
        srcPhoneBtn.setOnClickListener    { switchSource(GnssSourceMode.PHONE)    }
        srcExternalBtn.setOnClickListener { switchSource(GnssSourceMode.EXTERNAL) }
        srcCombinedBtn.setOnClickListener { switchSource(GnssSourceMode.COMBINED) }
    }

    private fun switchSource(mode: GnssSourceMode) {
        NmeaSourceManager.mode = mode
        NmeaSourceManager.reset()
        setActiveSource(mode)
        when (mode) {
            GnssSourceMode.PHONE -> {
                usbStatusText.text = android.os.Build.MODEL
                usbStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
                stopUsbReader()
                hasFixEver = false; gnssFixType = 0
            }
            GnssSourceMode.EXTERNAL -> {
                usbStatusText.text = "USB: no device"
                usbStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
                hasFixEver = false; gnssFixType = 0
                satCounts.keys.forEach { satCounts[it] = 0 }
                updateSatBars()
                tryConnectAnyUsb()
            }
            GnssSourceMode.COMBINED -> {
                usbStatusText.text = getString(R.string.source_phone)
                usbStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
                tryConnectAnyUsb()
            }
        }
    }

    private fun setActiveSource(mode: GnssSourceMode) {
        val dim = ContextCompat.getColor(this, R.color.text_secondary)
        listOf(
            srcPhoneBtn    to GnssSourceMode.PHONE,
            srcExternalBtn to GnssSourceMode.EXTERNAL,
            srcCombinedBtn to GnssSourceMode.COMBINED
        ).forEach { (btn, m) ->
            btn.setTextColor(if (m == mode) ContextCompat.getColor(this, R.color.accent) else dim)
            btn.setTypeface(null, if (m == mode) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            btn.contentDescription = (if (m == mode) getString(R.string.selected_source) else btn.text.toString()) + ": " + btn.text.toString()
        }
    }

    // --- USB ---

    private fun handleUsbIntent(intent: Intent?) {
        if (intent?.action == UsbManager.ACTION_USB_DEVICE_ATTACHED) {
            val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            if (device != null && NmeaSourceManager.mode != GnssSourceMode.PHONE) {
                requestUsbPermission(device)
            }
        }
    }

    private fun tryConnectAnyUsb() {
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull() ?: run {
            setUsbStatus(false, "USB: no device connected")
            return
        }
        requestUsbPermission(device)
    }

    private fun requestUsbPermission(device: UsbDevice) {
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        if (usbManager.hasPermission(device)) {
            connectUsbDevice(device)
        } else {
            val pi = PendingIntent.getBroadcast(
                this, 0, Intent(ACTION_USB_PERMISSION),
                PendingIntent.FLAG_IMMUTABLE
            )
            usbManager.requestPermission(device, pi)
            setUsbStatus(false, "USB: waiting for permission…")
        }
    }

    private fun connectUsbDevice(device: UsbDevice) {
        stopUsbReader()
        setUsbStatus(false, "USB: connecting…")
        usbReader = UsbNmeaReader(
            context    = this,
            device     = device,
            baudRate   = 9600,
            onSentence = { sentence ->
                NmeaSourceManager.onExternalNmea(sentence)
                uiHandler.post {
                    batchBuilder.append(sentence).append('\n')
                    uiHandler.removeCallbacks(batchFlushRunnable)
                    uiHandler.postDelayed(batchFlushRunnable, 300)
                }
            },
            onDisconnect = {
                uiHandler.post { stopUsbReader(); setUsbStatus(false, "USB: disconnected") }
            }
        ).also { it.start() }
        setUsbStatus(true, "USB: ${device.productName ?: device.deviceName}")
    }

    private fun stopUsbReader() {
        usbReader?.stop()
        usbReader = null
        usbConnected = false
    }

    private fun setUsbStatus(connected: Boolean, text: String) {
        usbConnected = connected
        uiHandler.post {
            if (NmeaSourceManager.mode != GnssSourceMode.PHONE) {
                usbStatusText.text = text
                usbStatusText.setTextColor(
                    if (connected) Color.parseColor("#34D399") else Color.parseColor("#94A3B8")
                )
            }
        }
    }

    // Apply fix from external GNSS to main UI state
    private fun applyExternalFix(fix: NmeaFix) {
        if (NmeaSourceManager.mode == GnssSourceMode.PHONE) return
        if (NmeaSourceManager.mode == GnssSourceMode.COMBINED &&
            NmeaSourceManager.getWinner() == GnssSourceMode.PHONE) return
        if (fix.fixType > 0) {
            hasFixEver = true
            lastLat = fix.lat
            lastLon = fix.lon
            lastFixTime = System.currentTimeMillis()
            gnssFixType = fix.fixType
        }
    }

    // --- GPS ---

    @SuppressLint("MissingPermission") // Permission is checked immediately before every location API call below.
    private fun startGps() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) return
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
        locationManager.addNmeaListener(nmeaListener, null)
        locationManager.registerGnssStatusCallback(gnssCallback, Handler(Looper.getMainLooper()))
        NmeaHub.refresh(this)
    }

    private fun updateBadge() {
        receiversBadge.text = NmeaHub.activeConsumerCount(this).toString()
    }

    private fun currentState(): String {
        val age = if (hasFixEver) System.currentTimeMillis() - lastFixTime else Long.MAX_VALUE
        return when {
            !hasFixEver     -> "bad"
            age > staleMs   -> "stale"
            gnssFixType >= 2 -> "ok"
            else            -> "warn"
        }
    }

    private fun updateUi() {
        val state    = currentState()
        val color    = stateColor(state)
        val colorInt = Color.parseColor(color)
        val age      = if (hasFixEver) (System.currentTimeMillis() - lastFixTime) / 1000 else 0
        val total    = satCounts.filter { it.key in enabledConstellations }.values.sum()
        fixLabel.text = when (state) {
            "ok"    -> "3D FIX · $total sats"
            "warn"  -> "2D FIX · $total sats"
            "stale" -> "Stale · last fix ${age}s ago"
            else    -> "No fix"
        }
        fixLabel.setTextColor(colorInt)
        fixRing.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colorInt))
        fixCore.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colorInt))
        ringAnim.duration = if (state == "bad") 1000 else 2400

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
        "ok"           -> "#34D399"
        "warn","stale" -> "#F59E0B"
        else           -> "#F87171"
    }

    private fun updateSatBars() {
        for (key in listOf("GPS","GLO","BDS","GAL","QZSS","OTH")) {
            val n   = satCounts[key] ?: 0
            val row = satRows[key]  ?: continue
            row.count.text = n.toString()
            val pct = (n.toFloat() / row.maxSats).coerceIn(0f, 1f)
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
                text = name; textSize = 11f
                setTextColor(Color.parseColor("#94A3B8"))
                typeface = android.graphics.Typeface.MONOSPACE
                layoutParams = LinearLayout.LayoutParams(dp(68), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val track = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(5), 1f)
                val bg = android.graphics.drawable.GradientDrawable()
                bg.cornerRadius = dp(3).toFloat(); bg.setColor(Color.parseColor("#132235"))
                background = bg; clipToOutline = true
            }
            val fill = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
                val bg = android.graphics.drawable.GradientDrawable()
                bg.cornerRadius = dp(3).toFloat(); bg.setColor(Color.parseColor(color))
                background = bg
            }
            track.addView(fill)
            val countLabel = TextView(this).apply {
                text = "0"; textSize = 12f
                setTextColor(Color.parseColor(color))
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(dp(22), LinearLayout.LayoutParams.WRAP_CONTENT).also { it.marginStart = dp(10) }
            }
            val checkbox = android.widget.CheckBox(this).apply {
                isChecked = keys[i] in enabledConstellations
                buttonTintList = android.content.res.ColorStateList.valueOf(Color.parseColor(color))
                layoutParams = LinearLayout.LayoutParams(dp(32), LinearLayout.LayoutParams.WRAP_CONTENT)
                setOnCheckedChangeListener { _, checked ->
                    if (checked) enabledConstellations.add(keys[i]) else enabledConstellations.remove(keys[i])
                    getSharedPreferences("settings", MODE_PRIVATE)
                        .edit().putStringSet("gnss_filter", enabledConstellations).apply()
                    updateUi()
                }
            }
            row.addView(checkbox); row.addView(nameLabel); row.addView(track); row.addView(countLabel)
            satList.addView(row)
            if (i < systems.size - 1) {
                satList.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
                })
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
                if (it === active) { it.setTextColor(ContextCompat.getColor(this, R.color.bg)); it.setBackgroundResource(R.drawable.bg_seg_active) }
                else               { it.setTextColor(ContextCompat.getColor(this, R.color.text_secondary)); it.background = null }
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

    private fun showSettingsDialog() {
        val prefs = getSharedPreferences("settings", MODE_PRIVATE)
        val isLight = prefs.getBoolean("light_theme", false)
        val isRu = AppCompatDelegate.getApplicationLocales().toLanguageTags().startsWith("ru")
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density + .5f).toInt()

        val accent   = ContextCompat.getColor(this, R.color.accent)
        val bgCol    = ContextCompat.getColor(this, R.color.bg)
        val surface2 = ContextCompat.getColor(this, R.color.surface2)
        val border   = ContextCompat.getColor(this, R.color.divider)
        val secondary = ContextCompat.getColor(this, R.color.text_secondary)
        val muted    = ContextCompat.getColor(this, R.color.text_muted)
        val primary  = ContextCompat.getColor(this, R.color.text_primary)

        fun rounded(fill: Int, stroke: Int, radius: Int) =
            android.graphics.drawable.GradientDrawable().apply {
                setColor(fill); setStroke(dp(1), stroke); cornerRadius = dp(radius).toFloat()
            }

        fun segToggle(options: List<String>, selectedIdx: Int, onSelect: (Int) -> Unit): LinearLayout {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                background = rounded(surface2, border, 10)
                setPadding(dp(3), dp(3), dp(3), dp(3))
            }
            val buttons = mutableListOf<TextView>()
            options.forEachIndexed { index, label ->
                val btn = TextView(this).apply {
                    text = label; textSize = 13f; gravity = Gravity.CENTER
                    setPadding(dp(14), dp(7), dp(14), dp(7))
                    isClickable = true; isFocusable = true
                }
                btn.background = if (index == selectedIdx) rounded(accent, accent, 8) else null
                btn.setTextColor(if (index == selectedIdx) bgCol else secondary)
                btn.setOnClickListener {
                    buttons.forEachIndexed { i, b ->
                        b.background = if (i == index) rounded(accent, accent, 8) else null
                        b.setTextColor(if (i == index) bgCol else secondary)
                    }
                    onSelect(index)
                }
                buttons.add(btn)
                container.addView(btn)
            }
            return container
        }

        fun sectionLabel(text: String) = TextView(this).apply {
            this.text = text; textSize = 11f; letterSpacing = .1f
            setTextColor(muted); setPadding(0, 0, 0, dp(6))
        }

        // Header row: title + ✕ close (reference set after dialog.create())
        var dismissFn: (() -> Unit)? = null
        val closeBtn = TextView(this).apply {
            text = "✕"; textSize = 20f; gravity = Gravity.CENTER
            setTextColor(secondary)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { dismissFn?.invoke() }
        }
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(16))
        }
        headerRow.addView(TextView(this).apply {
            text = getString(R.string.settings); textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(primary)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(closeBtn)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(4), dp(20), dp(16))
        }
        root.addView(headerRow)

        // Language + Theme controls in one horizontal row
        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(20))
        }

        val langGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        langGroup.addView(sectionLabel(getString(R.string.settings_language).uppercase()))
        val langToggle = segToggle(
            listOf(getString(R.string.settings_language_russian), getString(R.string.settings_language_english)),
            if (isRu) 0 else 1
        ) { choice ->
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (choice == 0) "ru" else "en"))
            dismissFn?.invoke()
        }
        langGroup.addView(langToggle)
        controlsRow.addView(langGroup, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        controlsRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(16), 1) })

        val themeGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        themeGroup.addView(sectionLabel(getString(R.string.settings_palette).uppercase()).apply { gravity = Gravity.END })
        val themeToggle = segToggle(
            listOf(getString(R.string.settings_dark), getString(R.string.settings_light)),
            if (isLight) 1 else 0
        ) { choice ->
            val light = choice == 1
            prefs.edit().putBoolean("light_theme", light).apply()
            AppCompatDelegate.setDefaultNightMode(if (light) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES)
            dismissFn?.invoke()
        }
        themeGroup.addView(themeToggle)
        controlsRow.addView(themeGroup, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        root.addView(controlsRow)

        // Authorship — full width of dialog content, HTML internally constrains to 90%
        val sig = WebView(this).apply {
            settings.javaScriptEnabled = true
            setBackgroundColor(0x00000000)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val url = request?.url?.toString() ?: return false
                    if (url.startsWith("https://")) {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))); return true
                    }
                    return false
                }
            }
            loadUrl("file:///android_asset/murpiano_signature.html")
        }
        root.addView(sig, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(72)))

        val dialog = AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog)
            .setView(root)
            .create()
        dialog.show()
        dismissFn = { dialog.dismiss() }
    }

    private fun showFixPopup() {
        val state = currentState()
        val age   = if (hasFixEver) (System.currentTimeMillis() - lastFixTime) / 1000 else 0
        val source = when (NmeaSourceManager.mode) {
            GnssSourceMode.PHONE    -> "Source: Phone GPS"
            GnssSourceMode.EXTERNAL -> "Source: External GNSS" + if (!usbConnected) " (not connected)" else ""
            GnssSourceMode.COMBINED -> "Source: Combined · active = ${NmeaSourceManager.getWinner().name.lowercase()}"
        }
        val (title, msg) = when (state) {
            "ok"    -> "3D Fix" to "Full 3D position fix.\nLatitude, longitude and altitude are all valid.\n\n$source"
            "warn"  -> "2D Fix only" to "Horizontal fix only — altitude unreliable.\n\n→ Move to clearer sky\n\n$source"
            "stale" -> "Signal lost" to "Last fix was ${age}s ago.\n\n→ Obstruction or signal loss\n\n$source"
            else    -> "No fix" to "No position.\n\n→ Move to open sky\n→ Wait up to 60s for cold start\n→ Check Location permission\n\n$source"
        }
        AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog)
            .setTitle(title).setMessage(msg).setPositiveButton("OK", null).show()
    }
}
