package com.fixpipe.nmeabroadcaster

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import androidx.core.content.IntentCompat
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListPopupWindow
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

    private var settingsDialog: androidx.appcompat.app.AlertDialog? = null
    private var coordSystem = CoordSystem.WGS84
    private var coordFormat = CoordFormat.D

    private data class SatRow(val fill: View, val count: TextView, val usedLabel: TextView, val maxSats: Int = 20)
    private val satRows = mutableMapOf<String, SatRow>()

    private val uiHandler = Handler(Looper.getMainLooper())
    private val staleMs = 5000L

    private lateinit var ringAnim: ObjectAnimator

    // --- Foreground service binding ---
    // All GNSS/USB listening lives in NmeaForegroundService so it keeps running when
    // the screen is off or this Activity is backgrounded/destroyed; this Activity only
    // reads its state for display and forwards user actions (source switch, USB connect).
    private var service: NmeaForegroundService? = null
    private var serviceBound = false
    private var pendingUsbDevice: UsbDevice? = null

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = (binder as NmeaForegroundService.LocalBinder).getService()
            serviceBound = true
            service?.onStateChanged = { refreshFromService() }
            pendingUsbDevice?.let { service?.handleUsbAttachIntent(it); pendingUsbDevice = null }
            refreshFromService()
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            serviceBound = false
        }
    }

    private fun startAndBindService() {
        val intent = Intent(this, NmeaForegroundService::class.java)
        ContextCompat.startForegroundService(this, intent)
        bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
    }

    private val tickRunnable = object : Runnable {
        override fun run() { updateUi(); uiHandler.postDelayed(this, 1000) }
    }

    private val requestPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) startAndBindService() }

    // Purely cosmetic: without it the persistent notification just won't show on
    // API 33+; the service still runs and forwarding still works either way.
    private val requestNotificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        val preferences = getSharedPreferences("settings", MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(if (preferences.getBoolean("light_theme", false)) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        if (preferences.getBoolean("reopen_settings", false)) {
            preferences.edit().putBoolean("reopen_settings", false).apply()
            window.decorView.post { showSettingsDialog() }
        }

        fixRow         = findViewById(R.id.fixRow)
        fixRing        = findViewById(R.id.fixRing)
        fixCore        = findViewById(R.id.fixCore)
        fixLabel       = findViewById(R.id.fixLabel)
        satList        = findViewById(R.id.satList)
        latText        = findViewById(R.id.latText)
        lonText        = findViewById(R.id.lonText)
        lastNmeaText   = findViewById(R.id.lastNmeaText)
        findViewById<View>(R.id.nmeaHelpBtn).setOnClickListener { showNmeaDetailsPopup() }
        receiversBadge = findViewById(R.id.receiversBadge)
        srcPhoneBtn    = findViewById(R.id.srcPhone)
        srcExternalBtn = findViewById(R.id.srcExternal)
        srcCombinedBtn = findViewById(R.id.srcCombined)
        usbStatusText  = findViewById(R.id.usbStatusText)

        buildSatBars()
        setupSegments()
        setupSourceSelector()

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

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED) startAndBindService()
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
        if (serviceBound) {
            service?.onStateChanged = null
            unbindService(serviceConnection)
            serviceBound = false
        }
    }

    // Pulls a fresh snapshot from the service and repaints the UI. The service is
    // the single source of truth for GNSS/USB state; this never mutates it directly.
    private fun refreshFromService() {
        updateUi()
        updateSatBars()
        val svc = service
        svc?.lastNmeaBatch?.let { if (it.isNotEmpty()) lastNmeaText.text = it }
        if (NmeaSourceManager.mode != GnssSourceMode.PHONE) {
            val connected = svc?.usbConnected ?: false
            usbStatusText.text = if (connected)
                "USB: ${svc?.currentUsbDevice?.productName ?: svc?.currentUsbDevice?.deviceName}"
            else getString(R.string.usb_no_device)
            usbStatusText.setTextColor(ContextCompat.getColor(this, if (connected) R.color.ok else R.color.text_secondary))
        }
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
        setActiveSource(mode)
        when (mode) {
            GnssSourceMode.PHONE -> {
                usbStatusText.text = android.os.Build.MODEL
                usbStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            }
            GnssSourceMode.EXTERNAL -> {
                usbStatusText.text = getString(R.string.usb_no_device)
                usbStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            }
            GnssSourceMode.COMBINED -> {
                usbStatusText.text = getString(R.string.source_phone)
                usbStatusText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            }
        }
        service?.switchSource(mode)
        updateSatBars()
        updateUi()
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
            btn.setBackgroundResource(if (m == mode) R.drawable.bg_seg_selected else R.drawable.bg_seg)
            btn.contentDescription = (if (m == mode) getString(R.string.selected_source) else btn.text.toString()) + ": " + btn.text.toString()
        }
    }

    // --- USB ---

    private fun handleUsbIntent(intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java) ?: return
        val svc = service
        if (svc != null) svc.handleUsbAttachIntent(device) else pendingUsbDevice = device
    }

    // --- GPS / state display ---

    private fun updateBadge() {
        receiversBadge.text = NmeaHub.activeConsumerCount(this).toString()
    }

    private fun currentState(): String {
        val svc = service
        val hasFix = svc?.hasFixEver ?: false
        val age = if (hasFix) System.currentTimeMillis() - (svc?.lastFixTime ?: 0L) else Long.MAX_VALUE
        return when {
            !hasFix          -> "bad"
            age > staleMs    -> "stale"
            (svc?.gnssFixType ?: 0) >= 2 -> "ok"
            else             -> "warn"
        }
    }

    private fun updateUi() {
        val svc      = service
        val state    = currentState()
        val colorInt = stateColor(state)
        val hasFix   = svc?.hasFixEver ?: false
        val age      = if (hasFix) (System.currentTimeMillis() - (svc?.lastFixTime ?: 0L)) / 1000 else 0
        val total    = svc?.satCounts?.values?.sum() ?: 0
        fixLabel.text = when (state) {
            "ok"    -> getString(R.string.fix_3d, total)
            "warn"  -> getString(R.string.fix_2d, total)
            "stale" -> getString(R.string.fix_stale, age)
            else    -> getString(R.string.fix_none)
        }
        fixLabel.setTextColor(colorInt)
        fixRing.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colorInt))
        fixCore.setBackgroundTintList(android.content.res.ColorStateList.valueOf(colorInt))
        ringAnim.duration = if (state == "bad") 1000 else 2400

        if (!hasFix) {
            latText.text = "—"; lonText.text = "—"
            latText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            lonText.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            return
        }
        val rawLat = svc?.lastLat ?: 0.0
        val rawLon = svc?.lastLon ?: 0.0
        val (lat, lon) = if (coordSystem == CoordSystem.SK42) Datum.wgs84ToSk42(rawLat, rawLon)
                         else Pair(rawLat, rawLon)
        latText.text = Datum.format(lat, coordFormat)
        lonText.text = Datum.format(lon, coordFormat)
        val coordColor = ContextCompat.getColor(this, R.color.accent)
        latText.setTextColor(coordColor)
        lonText.setTextColor(coordColor)
    }

    private fun stateColor(state: String) = ContextCompat.getColor(this, when (state) {
        "ok"           -> R.color.ok
        "warn","stale" -> R.color.warn
        else           -> R.color.danger
    })

    private fun updateSatBars() {
        val svc = service
        for (key in listOf("GPS","GLO","BDS","GAL","QZSS","OTH")) {
            val n   = svc?.satCounts?.get(key) ?: 0
            val row = satRows[key]  ?: continue
            row.count.text = n.toString()
            row.usedLabel.text = (svc?.usedInFixCounts?.get(key) ?: 0).toString()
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
            Triple("GPS",     ContextCompat.getColor(this, R.color.sat_gps), 20),
            Triple("GLONASS", ContextCompat.getColor(this, R.color.sat_glo), 24),
            Triple("BeiDou",  ContextCompat.getColor(this, R.color.sat_bei), 20),
            Triple("Galileo", ContextCompat.getColor(this, R.color.sat_gal), 20),
            Triple("QZSS",    ContextCompat.getColor(this, R.color.sat_qzs), 10),
            Triple("Other",   ContextCompat.getColor(this, R.color.sat_oth), 10),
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
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                typeface = android.graphics.Typeface.MONOSPACE
                layoutParams = LinearLayout.LayoutParams(dp(68), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val track = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(5), 1f)
                val bg = android.graphics.drawable.GradientDrawable()
                bg.cornerRadius = dp(3).toFloat(); bg.setColor(ContextCompat.getColor(this@MainActivity, R.color.surface2))
                background = bg; clipToOutline = true
            }
            val fill = View(this).apply {
                layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
                val bg = android.graphics.drawable.GradientDrawable()
                bg.cornerRadius = dp(3).toFloat(); bg.setColor(color)
                background = bg
            }
            track.addView(fill)
            val countLabel = TextView(this).apply {
                text = "0"; textSize = 12f
                setTextColor(color)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(dp(22), LinearLayout.LayoutParams.WRAP_CONTENT).also { it.marginStart = dp(10) }
            }
            val usedLabel = TextView(this).apply {
                text = "0"; textSize = 12f
                setTextColor(color)
                typeface = android.graphics.Typeface.MONOSPACE
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(32), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            row.addView(usedLabel); row.addView(nameLabel); row.addView(track); row.addView(countLabel)
            satList.addView(row)
            if (i < systems.size - 1) {
                satList.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(4))
                })
            }
            satRows[keys[i]] = SatRow(fill, countLabel, usedLabel, maxN)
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
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val isRu = if (appLocales.isEmpty) java.util.Locale.getDefault().language == "ru"
                   else appLocales.toLanguageTags().startsWith("ru")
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

        val transparent = android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT)
        fun segToggle(options: List<String>, selectedIdx: Int, enabled: Boolean = true, onSelect: (Int) -> Unit): LinearLayout {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val buttons = mutableListOf<TextView>()
            options.forEachIndexed { index, label ->
                val btn = TextView(this).apply {
                    text = label; textSize = 13f; gravity = Gravity.CENTER
                    setPadding(dp(14), dp(7), dp(14), dp(7))
                    isClickable = enabled; isFocusable = enabled
                }
                val fg = if (!enabled) muted else if (index == selectedIdx) primary else secondary
                btn.background = if (enabled && index == selectedIdx) rounded(surface2, border, 8) else transparent
                btn.setTextColor(fg)
                if (enabled) {
                    btn.setOnClickListener {
                        buttons.forEachIndexed { i, b ->
                            b.background = if (i == index) rounded(surface2, border, 8) else transparent
                            b.setTextColor(if (i == index) primary else secondary)
                        }
                        onSelect(index)
                    }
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
            prefs.edit().putBoolean("reopen_settings", true).apply()
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(if (choice == 0) "ru" else "en"))
        }
        langGroup.addView(langToggle)
        controlsRow.addView(langGroup, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        controlsRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })

        val themeGroup = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        themeGroup.addView(sectionLabel(getString(R.string.settings_palette).uppercase()))
        val themeToggle = segToggle(
            listOf(getString(R.string.settings_dark), getString(R.string.settings_light)),
            if (isLight) 1 else 0
        ) { choice ->
            val light = choice == 1
            prefs.edit().putBoolean("light_theme", light).putBoolean("reopen_settings", true).apply()
            AppCompatDelegate.setDefaultNightMode(if (light) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES)
        }
        themeGroup.addView(themeToggle)
        controlsRow.addView(themeGroup, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        root.addView(controlsRow)

        // External GNSS baud rate — available whenever a serial GNSS device is
        // physically plugged in, regardless of the currently active source mode.
        // Live-updates while the dialog is open via service.onUsbPresenceChanged.
        val baudRates = listOf(4800, 9600, 19200, 38400, 57600, 115200)
        var savedBaudIdx = baudRates.indexOf(prefs.getInt("usb_baud_rate", 9600)).coerceAtLeast(0)
        var selectedBaudIdx = savedBaudIdx
        val baudGroup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, dp(20))
        }
        baudGroup.addView(sectionLabel(getString(R.string.settings_usb_baud).uppercase()))

        val baudRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        }
        val baudField = TextView(this).apply {
            textSize = 13f
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val doneBtn = TextView(this).apply {
            text = getString(R.string.settings_usb_apply)
            textSize = 13f; gravity = Gravity.CENTER
            setPadding(dp(16), dp(7), dp(16), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(10) }
        }
        fun refreshBaudUi() {
            val present = service?.isUsbGnssDevicePresent() ?: false
            baudGroup.alpha = if (present) 1f else 0.4f
            baudField.isClickable = present; baudField.isFocusable = present
            baudField.background = rounded(surface2, border, 8)
            baudField.setTextColor(if (present) primary else muted)
            baudField.text = baudRates[selectedBaudIdx].toString()
            val active = present && selectedBaudIdx != savedBaudIdx
            doneBtn.isClickable = active; doneBtn.isFocusable = active
            doneBtn.background = if (active) rounded(accent, accent, 8) else rounded(surface2, border, 8)
            doneBtn.setTextColor(if (active) bgCol else muted)
        }
        refreshBaudUi()
        service?.onUsbPresenceChanged = { refreshBaudUi() }

        baudField.setOnClickListener {
            if (service?.isUsbGnssDevicePresent() != true) return@setOnClickListener
            val popupAdapter = object : ArrayAdapter<String>(
                this@MainActivity, android.R.layout.simple_list_item_1, baudRates.map { it.toString() }
            ) {
                override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                    val tv = (convertView as? TextView) ?: TextView(this@MainActivity)
                    tv.text = getItem(position); tv.textSize = 13f
                    tv.setTextColor(primary); tv.setBackgroundColor(bgCol)
                    tv.setPadding(dp(14), dp(10), dp(14), dp(10))
                    return tv
                }
            }
            val popup = ListPopupWindow(this).apply {
                anchorView = baudField
                setAdapter(popupAdapter)
                width = baudField.width
                isModal = true
                // Dropped straight below the field's bottom edge (not aligned to
                // the selected item), so the current value stays visible above it.
                verticalOffset = dp(2)
            }
            popup.setOnItemClickListener { _, _, position, _ ->
                selectedBaudIdx = position
                refreshBaudUi()
                popup.dismiss()
            }
            popup.show()
        }
        doneBtn.setOnClickListener {
            val newBaud = baudRates[selectedBaudIdx]
            prefs.edit().putInt("usb_baud_rate", newBaud).apply()
            savedBaudIdx = selectedBaudIdx
            service?.currentUsbDevice?.let { service?.connectUsbDevice(it) }
            refreshBaudUi()
        }
        baudRow.addView(baudField)
        baudRow.addView(doneBtn)
        baudGroup.addView(baudRow)
        root.addView(baudGroup)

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
        dialog.setOnDismissListener { settingsDialog = null; service?.onUsbPresenceChanged = null }
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.86f).toInt(),
            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
        )
        settingsDialog = dialog
        dismissFn = { dialog.dismiss() }
    }

    private fun showFixPopup() {
        val state = currentState()
        val age   = if (service?.hasFixEver == true) (System.currentTimeMillis() - (service?.lastFixTime ?: 0L)) / 1000 else 0
        val source = when (NmeaSourceManager.mode) {
            GnssSourceMode.PHONE    -> getString(R.string.source_phone_gps)
            GnssSourceMode.EXTERNAL -> getString(R.string.source_external_gnss) + if (service?.usbConnected != true) getString(R.string.source_not_connected) else ""
            GnssSourceMode.COMBINED -> getString(R.string.source_combined_fmt, NmeaSourceManager.getWinner().name.lowercase())
        }
        val (title, msg) = when (state) {
            "ok"    -> getString(R.string.fix_popup_3d_title) to getString(R.string.fix_popup_3d_msg, source)
            "warn"  -> getString(R.string.fix_popup_2d_title) to getString(R.string.fix_popup_2d_msg, source)
            "stale" -> getString(R.string.fix_popup_stale_title) to getString(R.string.fix_popup_stale_msg, age, source)
            else    -> getString(R.string.fix_popup_none_title) to getString(R.string.fix_popup_none_msg, source)
        }
        AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog)
            .setTitle(title).setMessage(msg).setPositiveButton(getString(R.string.ok_button), null).show()
    }

    private fun showNmeaDetailsPopup() {
        val raw = lastNmeaText.text.toString()
        val lines = raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() && it != "—" }
        val title = getString(R.string.nmea_details_title)

        if (lines.isEmpty()) {
            AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog)
                .setTitle(title)
                .setMessage(getString(R.string.nmea_details_empty))
                .setPositiveButton(getString(R.string.ok_button), null).show()
            return
        }

        val lineColor = ContextCompat.getColor(this, R.color.text_primary)
        val explColor = ContextCompat.getColor(this, R.color.accent)
        val sb = SpannableStringBuilder()
        for (line in lines) {
            val lineStart = sb.length
            sb.append(line)
            sb.setSpan(ForegroundColorSpan(lineColor), lineStart, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            val expl = NmeaExplainer.explain(this, line)
            if (expl != null) {
                sb.append("\n")
                val explStart = sb.length
                sb.append("($expl)")
                sb.setSpan(ForegroundColorSpan(explColor), explStart, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            sb.append("\n\n")
        }

        val dp = resources.displayMetrics.density
        fun dpPx(v: Int) = (v * dp + 0.5f).toInt()

        val textView = TextView(this).apply {
            text = sb
            textSize = 12f
            typeface = android.graphics.Typeface.MONOSPACE
            setLineSpacing(0f, 1.3f)
            setPadding(dpPx(18), dpPx(16), dpPx(18), dpPx(16))
            setTextIsSelectable(true)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(textView) }

        val dialog = AlertDialog.Builder(this, R.style.Theme_Nmea2ip_Dialog)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton(getString(R.string.ok_button), null)
            .create()
        dialog.show()
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.95f).toInt(),
            (resources.displayMetrics.heightPixels * 0.9f).toInt()
        )
    }
}
