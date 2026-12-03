package com.fixpipe.nmeabroadcaster

import android.content.Context

object NmeaExplainer {

    private val sentenceRes = mapOf(
        "GGA" to R.string.nmea_expl_gga,
        "RMC" to R.string.nmea_expl_rmc,
        "GSA" to R.string.nmea_expl_gsa,
        "GSV" to R.string.nmea_expl_gsv,
        "VTG" to R.string.nmea_expl_vtg,
        "GLL" to R.string.nmea_expl_gll,
        "GNS" to R.string.nmea_expl_gns,
        "ZDA" to R.string.nmea_expl_zda,
        "GST" to R.string.nmea_expl_gst,
        "DTM" to R.string.nmea_expl_dtm,
        "TXT" to R.string.nmea_expl_txt,
    )

    private val talkerRes = mapOf(
        "GP" to R.string.nmea_sys_gp,
        "GL" to R.string.nmea_sys_gl,
        "GA" to R.string.nmea_sys_ga,
        "GB" to R.string.nmea_sys_gb,
        "BD" to R.string.nmea_sys_gb,
        "GQ" to R.string.nmea_sys_gq,
        "GI" to R.string.nmea_sys_gi,
        "GN" to R.string.nmea_sys_gn,
    )

    /** Возвращает текст пояснения (без скобок) для одной NMEA-строки, или null если строка не распознана. */
    fun explain(ctx: Context, rawLine: String): String? {
        val line = rawLine.trim()
        if (line.length < 6) return null
        if (line[0] != '$' && line[0] != '!') return null

        val body = line.substring(1).substringBefore('*')
        val header = body.substringBefore(',')
        if (header.length < 3) return null

        val sentenceId = header.takeLast(3)
        val talkerId = header.dropLast(3)

        val sentenceExpl = sentenceRes[sentenceId]?.let { ctx.getString(it) } ?: return null
        val sysName = talkerRes[talkerId]?.let { ctx.getString(it) }

        return if (sysName != null) "$sentenceId, $sysName — $sentenceExpl" else "$sentenceId — $sentenceExpl"
    }
}
