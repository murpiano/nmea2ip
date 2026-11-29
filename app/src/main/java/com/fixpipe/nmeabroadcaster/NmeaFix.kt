package com.fixpipe.nmeabroadcaster

data class NmeaFix(
    val fixType: Int,    // 0=none, 1=2D, 2=3D/GPS, 4=RTK fixed, 5=RTK float
    val satellites: Int, // satellites used
    val hdop: Float,     // lower = better; Float.MAX_VALUE = unknown
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val timestamp: Long = System.currentTimeMillis()
) {
    // Higher = better quality
    val score: Int get() = when {
        fixType == 0 -> -1
        else -> fixType * 10000 + satellites * 100 - (if (hdop < 99f) hdop.toInt() * 10 else 0)
    }
}
