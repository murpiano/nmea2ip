package com.fixpipe.nmeabroadcaster

object NmeaParser {

    private val TALKER_KEY = mapOf(
        "GP" to "GPS", "GL" to "GLO", "GA" to "GAL",
        "GB" to "BDS", "BD" to "BDS", "GQ" to "QZSS", "GN" to "OTH"
    )

    private fun talkerId(sentence: String): String =
        sentence.removePrefix("$").substringBefore(",").take(2)

    private fun talkerKey(sentence: String): String = TALKER_KEY[talkerId(sentence)] ?: "OTH"

    // Receivers that output a combined fix ("GN" talker) tag every satellite GSV/GSA
    // entry with the global PRN scheme instead of a per-system talker, so classify by
    // PRN range rather than by talker in that case: GPS 1-32, GLONASS 65-96, QZSS
    // 193-199, BeiDou 201-235, Galileo 301-336; everything else (incl. SBAS) → OTH.
    fun prnToKey(prn: Int): String = when (prn) {
        in 1..32    -> "GPS"
        in 65..96   -> "GLO"
        in 193..199 -> "QZSS"
        in 201..235 -> "BDS"
        in 301..336 -> "GAL"
        else        -> "OTH"
    }

    data class GsvInfo(val talkerId: String, val msgNum: Int, val totalMsgs: Int, val prns: List<Int>)

    /** Parse a GSV sentence: talker, position in the multi-sentence cycle, and the PRNs it lists. */
    fun parseGsv(sentence: String): GsvInfo? {
        if (!sentence.contains("GSV")) return null
        return try {
            val p = sentence.split(",")
            if (p.size < 4) return null
            val totalMsgs = p[1].toIntOrNull() ?: return null
            val msgNum = p[2].toIntOrNull() ?: return null
            val prns = mutableListOf<Int>()
            var i = 4
            while (i < p.size) {
                p[i].toIntOrNull()?.let { prns.add(it) }
                i += 4
            }
            GsvInfo(talkerId(sentence), msgNum, totalMsgs, prns)
        } catch (_: Exception) { null }
    }

    /** Parse GSA sentence → per-constellation satellites used in fix (PRN-classified). */
    fun parseGsaUsed(sentence: String): List<Pair<String, Int>>? {
        if (!sentence.contains("GSA")) return null
        return try {
            val p = sentence.split(",")
            if (p.size < 15) return null
            val prns = (3..14).mapNotNull { p[it].toIntOrNull() }
            if (prns.isNotEmpty()) {
                prns.groupingBy { prnToKey(it) }.eachCount().toList()
            } else {
                val tk = talkerKey(sentence)
                if (tk != "OTH") listOf(tk to 0) else null
            }
        } catch (_: Exception) { null }
    }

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
