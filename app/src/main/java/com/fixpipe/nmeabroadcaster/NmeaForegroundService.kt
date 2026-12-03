package com.fixpipe.nmeabroadcaster

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.location.GnssStatus
import android.location.LocationListener
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.hoho.android.usbserial.driver.UsbSerialProber

/**
 * Owns the GNSS/NMEA pipeline (phone location, GnssStatus, external USB serial) as a
 * foreground service so forwarding keeps running — like a VPN connection — when the
 * screen is off or the Activity is backgrounded/destroyed, independent of the UI.
 */
class NmeaForegroundService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): NmeaForegroundService = this@NmeaForegroundService
    }
    private val binder = LocalBinder()
    override fun onBind(intent: Intent?): IBinder = binder

    companion object {
        private const val CHANNEL_ID = "nmea_broadcast"
        private const val NOTIF_ID = 1
        private const val ACTION_USB_PERMISSION = "com.fixpipe.nmeabroadcaster.USB_PERMISSION"
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var locationManager: LocationManager

    // Re-asserts startForeground every 4 s so the status bar icon survives
    // notification dismissal (Android 14 allows swiping location-type notices).
    private val foregroundHeartbeat = object : Runnable {
        override fun run() {
            syncForegroundState()
            handler.postDelayed(this, 4000)
        }
    }

    // UI pulls a fresh snapshot of this state whenever this fires.
    var onStateChanged: (() -> Unit)? = null
    // Notified (regardless of source mode) whenever a USB device is plugged in or
    // unplugged, so an open Settings dialog can enable/disable the baud selector live.
    var onUsbPresenceChanged: (() -> Unit)? = null

    var hasFixEver = false
    var lastLat = 0.0
    var lastLon = 0.0
    var lastFixTime = 0L
    var gnssFixType = 0
    val satCounts = mutableMapOf("GPS" to 0, "GLO" to 0, "BDS" to 0, "GAL" to 0, "QZSS" to 0, "OTH" to 0)
    val usedInFixCounts = mutableMapOf("GPS" to 0, "GLO" to 0, "BDS" to 0, "GAL" to 0, "QZSS" to 0, "OTH" to 0)
    var lastNmeaBatch = ""
    var usbConnected = false
    var currentUsbDevice: UsbDevice? = null

    // Удержание показаний спутников: одиночный нулевой/низкий отсчёт GnssStatus не должен
    // мгновенно сбрасывать индикатор — так делают штатные GNSS-приёмники.
    private val satHoldMs = 3000L
    private val lastVisibleCount = mutableMapOf("GPS" to 0, "GLO" to 0, "BDS" to 0, "GAL" to 0, "QZSS" to 0, "OTH" to 0)
    private val lastVisibleAt = mutableMapOf("GPS" to 0L, "GLO" to 0L, "BDS" to 0L, "GAL" to 0L, "QZSS" to 0L, "OTH" to 0L)
    private val lastUsedCount = mutableMapOf("GPS" to 0, "GLO" to 0, "BDS" to 0, "GAL" to 0, "QZSS" to 0, "OTH" to 0)
    private val lastUsedAt = mutableMapOf("GPS" to 0L, "GLO" to 0L, "BDS" to 0L, "GAL" to 0L, "QZSS" to 0L, "OTH" to 0L)

    private var usbReader: UsbNmeaReader? = null
    private val batchBuilder = StringBuilder()
    private val batchFlushRunnable = Runnable {
        if (batchBuilder.isNotEmpty()) {
            lastNmeaBatch = batchBuilder.toString().trimEnd('\n')
            batchBuilder.clear()
            onStateChanged?.invoke()
        }
    }

    private fun holdSmooth(raw: Int, key: String, lastCount: MutableMap<String, Int>, lastAt: MutableMap<String, Long>): Int {
        val now = System.currentTimeMillis()
        if (raw > 0) { lastCount[key] = raw; lastAt[key] = now; return raw }
        val heldSince = lastAt[key] ?: 0L
        if (now - heldSince < satHoldMs) return lastCount[key] ?: 0
        lastCount[key] = 0
        return 0
    }

    private fun isExternalActive(): Boolean {
        val mode = NmeaSourceManager.mode
        return mode == GnssSourceMode.EXTERNAL ||
            (mode == GnssSourceMode.COMBINED && NmeaSourceManager.getWinner() == GnssSourceMode.EXTERNAL)
    }

    private fun resetSatHold() {
        for (key in satCounts.keys) {
            lastVisibleCount[key] = 0; lastVisibleAt[key] = 0L
            lastUsedCount[key] = 0; lastUsedAt[key] = 0L
        }
    }

    private val nmeaListener = OnNmeaMessageListener { message, _ ->
        val trimmed = message.trim()
        NmeaSourceManager.onPhoneNmea(trimmed)
        if (trimmed.contains("GGA")) {
            val parts = trimmed.split(",")
            if (parts.size > 6) {
                val ft = parts[6].toIntOrNull() ?: 0
                gnssFixType = if (ft >= 1) 2 else 0
            }
        }
        handler.post {
            batchBuilder.append(trimmed).append('\n')
            handler.removeCallbacks(batchFlushRunnable)
            handler.postDelayed(batchFlushRunnable, 300)
            onStateChanged?.invoke()
        }
    }

    private val locationListener = LocationListener { loc ->
        if (NmeaSourceManager.mode == GnssSourceMode.EXTERNAL) return@LocationListener
        hasFixEver = true
        lastLat = loc.latitude
        lastLon = loc.longitude
        lastFixTime = System.currentTimeMillis()
        if (loc.altitude != 0.0) gnssFixType = 2 else if (gnssFixType == 0) gnssFixType = 1
        onStateChanged?.invoke()
    }

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            if (NmeaSourceManager.mode == GnssSourceMode.EXTERNAL) return
            if (NmeaSourceManager.mode == GnssSourceMode.COMBINED &&
                NmeaSourceManager.getWinner() == GnssSourceMode.EXTERNAL) return
            // GnssStatus содержит одну запись на каждый отслеживаемый СИГНАЛ, а не на физический
            // спутник: многочастотный приёмник даёт несколько записей с одинаковым svid.
            val seenVisible = mutableMapOf("GPS" to mutableSetOf<Int>(), "GLO" to mutableSetOf(), "BDS" to mutableSetOf(), "GAL" to mutableSetOf(), "QZSS" to mutableSetOf(), "OTH" to mutableSetOf<Int>())
            val seenUsed = mutableMapOf("GPS" to mutableSetOf<Int>(), "GLO" to mutableSetOf(), "BDS" to mutableSetOf(), "GAL" to mutableSetOf(), "QZSS" to mutableSetOf(), "OTH" to mutableSetOf<Int>())
            for (i in 0 until status.satelliteCount) {
                val key = when (status.getConstellationType(i)) {
                    GnssStatus.CONSTELLATION_GPS     -> "GPS"
                    GnssStatus.CONSTELLATION_GLONASS -> "GLO"
                    GnssStatus.CONSTELLATION_BEIDOU  -> "BDS"
                    GnssStatus.CONSTELLATION_GALILEO -> "GAL"
                    GnssStatus.CONSTELLATION_QZSS    -> "QZSS"
                    else                              -> "OTH"
                }
                val svid = status.getSvid(i)
                seenVisible[key]!!.add(svid)
                if (status.usedInFix(i)) seenUsed[key]!!.add(svid)
            }
            val c    = seenVisible.mapValues { it.value.size }
            val used = seenUsed.mapValues { it.value.size }
            handler.post {
                val smoothedC = c.mapValues { (k, v) -> holdSmooth(v, k, lastVisibleCount, lastVisibleAt) }
                val smoothedUsed = used.mapValues { (k, v) -> holdSmooth(v, k, lastUsedCount, lastUsedAt) }
                satCounts.putAll(smoothedC); usedInFixCounts.putAll(smoothedUsed)
                onStateChanged?.invoke()
            }
        }
    }

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device = androidx.core.content.IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && device != null) {
                        connectUsbDevice(device)
                    } else {
                        setUsbStatus(false)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = androidx.core.content.IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (device != null && NmeaSourceManager.mode != GnssSourceMode.PHONE) {
                        requestUsbPermission(device)
                    }
                    onUsbPresenceChanged?.invoke()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    stopUsbReader()
                    setUsbStatus(false)
                    onUsbPresenceChanged?.invoke()
                }
            }
        }
    }

    // Apply fix from external GNSS to the shared state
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

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIF_ID, buildNotification())

        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        NmeaSourceManager.onExternalFix = { fix -> handler.post { applyExternalFix(fix); onStateChanged?.invoke() } }
        NmeaSourceManager.onExternalSatVisible = { key, count ->
            handler.post {
                if (isExternalActive()) {
                    satCounts[key] = holdSmooth(count, key, lastVisibleCount, lastVisibleAt)
                    onStateChanged?.invoke()
                }
            }
        }
        NmeaSourceManager.onExternalSatUsed = { key, count ->
            handler.post {
                if (isExternalActive()) {
                    usedInFixCounts[key] = holdSmooth(count, key, lastUsedCount, lastUsedAt)
                    onStateChanged?.invoke()
                }
            }
        }

        NmeaHub.onRefresh = { handler.post { syncForegroundState() } }
        startGps()
        syncForegroundState()
        handler.postDelayed(foregroundHeartbeat, 4000)
    }

    private fun syncForegroundState() {
        val hasActive = NmeaHub.activeConsumerCount(this) > 0
        if (hasActive) {
            val shown = getSystemService(NotificationManager::class.java)
                .activeNotifications.any { it.id == NOTIF_ID }
            if (!shown) startForeground(NOTIF_ID, buildNotification())
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        syncForegroundState()
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(foregroundHeartbeat)
        NmeaHub.onRefresh = null
        locationManager.removeNmeaListener(nmeaListener)
        locationManager.removeUpdates(locationListener)
        locationManager.unregisterGnssStatusCallback(gnssCallback)
        stopUsbReader()
        unregisterReceiver(usbReceiver)
        super.onDestroy()
    }

    @android.annotation.SuppressLint("MissingPermission") // Service is only ever started after permission is granted.
    fun startGps() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION)
            != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, locationListener, Looper.getMainLooper())
        locationManager.addNmeaListener(nmeaListener, null)
        locationManager.registerGnssStatusCallback(gnssCallback, handler)
        NmeaHub.refresh(this)
    }

    fun switchSource(mode: GnssSourceMode) {
        NmeaSourceManager.mode = mode
        NmeaSourceManager.reset()
        satCounts.keys.forEach { satCounts[it] = 0; usedInFixCounts[it] = 0 }
        resetSatHold()
        when (mode) {
            GnssSourceMode.PHONE -> { stopUsbReader(); hasFixEver = false; gnssFixType = 0 }
            GnssSourceMode.EXTERNAL -> { hasFixEver = false; gnssFixType = 0; tryConnectAnyUsb() }
            GnssSourceMode.COMBINED -> tryConnectAnyUsb()
        }
        onStateChanged?.invoke()
    }

    fun handleUsbAttachIntent(device: UsbDevice) {
        if (NmeaSourceManager.mode != GnssSourceMode.PHONE) requestUsbPermission(device)
    }

    // Physically plugged in and recognized as a serial GNSS device, regardless of
    // the active source mode or whether the app has opened/permission for it yet.
    fun isUsbGnssDevicePresent(): Boolean {
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        return UsbSerialProber.getDefaultProber().findAllDrivers(usbManager).isNotEmpty()
    }

    fun tryConnectAnyUsb() {
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        val device = usbManager.deviceList.values.firstOrNull() ?: run { setUsbStatus(false); return }
        requestUsbPermission(device)
    }

    fun requestUsbPermission(device: UsbDevice) {
        val usbManager = getSystemService(USB_SERVICE) as UsbManager
        if (usbManager.hasPermission(device)) {
            connectUsbDevice(device)
        } else {
            val pi = PendingIntent.getBroadcast(
                this, 0, Intent(ACTION_USB_PERMISSION), PendingIntent.FLAG_IMMUTABLE
            )
            usbManager.requestPermission(device, pi)
            setUsbStatus(false)
        }
    }

    fun connectUsbDevice(device: UsbDevice) {
        stopUsbReader()
        currentUsbDevice = device
        setUsbStatus(false)
        val baudRate = getSharedPreferences("settings", MODE_PRIVATE).getInt("usb_baud_rate", 9600)
        usbReader = UsbNmeaReader(
            context    = this,
            device     = device,
            baudRate   = baudRate,
            onSentence = { sentence ->
                NmeaSourceManager.onExternalNmea(sentence)
                handler.post {
                    batchBuilder.append(sentence).append('\n')
                    handler.removeCallbacks(batchFlushRunnable)
                    handler.postDelayed(batchFlushRunnable, 300)
                }
            },
            onDisconnect = { handler.post { stopUsbReader(); setUsbStatus(false) } }
        ).also { it.start() }
        setUsbStatus(true)
    }

    fun stopUsbReader() {
        usbReader?.stop()
        usbReader = null
        currentUsbDevice = null
        setUsbStatus(false)
    }

    private fun setUsbStatus(connected: Boolean) {
        usbConnected = connected
        onStateChanged?.invoke()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setOngoing(true)
            .setContentIntent(openIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
