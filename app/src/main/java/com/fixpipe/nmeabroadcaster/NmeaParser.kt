package com.fixpipe.nmeabroadcaster

object NmeaParser {

    /** Parse GGA sentence → NmeaFix or null */
    fun parseGga(sentence: String): NmeaFix? {
        if (!sentence.contains("GGA")) return null
        return try {
            val p = sentence.split(",")
            if (p.size < 10) return null
            val fixTypeRaw = p[6].toIntOrNull() ?: return null
            if (fixTypeRaw == 0) return NmeaFix(0, 0, Float.MAX_VALUE)
            val sats  = p[7].toIntOrNull() ?: 0
            val hdop  = p[8].toFloatOrNull() ?: Float.MAX_VALUE
            val lat   = parseDmLat(p[2], p[3])
            val lon   = parseDmLon(p[4], p[5])
            val fixType = when (fixTypeRaw) {
                1, 2 -> 2 // GPS/DGPS → treat as 3D
                4    -> 4 // RTK fixed
                5    -> 3 // RTK float
                6    -> 1 // estimated
                else -> 2
            }
            NmeaFix(fixType, sats, hdop, lat, lon)
        } catch (_: Exception) { null }
    }

    /** Parse RMC sentence → lat/lon pair or null */
    fun parseRmc(sentence: String): Pair<Double, Double>? {
        if (!sentence.contains("RMC")) return null
        return try {
            val p = sentence.split(",")
            if (p.size < 7) return null
            if (p[2] != "A") return null // not active
            val lat = parseDmLat(p[3], p[4])
            val lon = parseDmLon(p[5], p[6])
            Pair(lat, lon)
        } catch (_: Exception) { null }
    }

    private fun parseDmLat(dm: String, hemi: String): Double {
        if (dm.isEmpty()) return 0.0
        val deg = dm.substring(0, 2).toDouble()
        val min = dm.substring(2).toDouble()
        val v = deg + min / 60.0
        return if (hemi == "S") -v else v
    }

    private fun parseDmLon(dm: String, hemi: String): Double {
        if (dm.isEmpty()) return 0.0
        val deg = dm.substring(0, 3).toDouble()
        val min = dm.substring(3).toDouble()
        val v = deg + min / 60.0
        return if (hemi == "W") -v else v
    }
}
