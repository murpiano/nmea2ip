package com.fixpipe.nmeabroadcaster

/**
 * Routes NMEA sentences from phone and/or external USB GNSS to NmeaHub.
 *
 * PHONE    → only phone sentences forwarded
 * EXTERNAL → only external sentences forwarded
 * COMBINED → both parsed for quality; better source forwarded each epoch
 */
object NmeaSourceManager {

    var mode: GnssSourceMode = GnssSourceMode.PHONE

    // Callbacks for UI updates
    var onPhoneFix: ((NmeaFix) -> Unit)? = null
    var onExternalFix: ((NmeaFix) -> Unit)? = null
    var onWinnerChanged: ((GnssSourceMode) -> Unit)? = null
    var onExternalSatVisible: ((String, Int) -> Unit)? = null
    var onExternalSatUsed: ((String, Int) -> Unit)? = null

    @Volatile private var phoneFix: NmeaFix? = null
    @Volatile private var externalFix: NmeaFix? = null
    @Volatile private var currentWinner: GnssSourceMode = GnssSourceMode.PHONE

    // GSV is paginated (up to 4 satellites per sentence) and, on a combined-fix receiver,
    // every page is tagged with the same "GN" talker — so satellites are grouped by their
    // own talker id for cycle bookkeeping, classified by PRN (not talker) into a
    // constellation key, and the running totals re-summed across talkers on every page.
    private val gsvCycles = mutableMapOf<String, MutableMap<String, MutableSet<Int>>>()
    private val satKeys = listOf("GPS", "GLO", "BDS", "GAL", "QZSS", "OTH")

    // In COMBINED mode, sentences are held per source until that source's GGA closes
    // the epoch and the winner is decided — so a whole epoch is forwarded atomically,
    // never a mix of sentences from both sources within what looks like one fix cycle.
    private val phoneEpochBuffer = mutableListOf<String>()
    private val externalEpochBuffer = mutableListOf<String>()

    fun onPhoneNmea(sentence: String) {
        if (mode == GnssSourceMode.COMBINED) {
            phoneEpochBuffer.add(sentence)
            NmeaParser.parseGga(sentence)?.let { fix ->
                phoneFix = fix
                onPhoneFix?.invoke(fix)
                reevaluateWinner()
                flushEpoch(GnssSourceMode.PHONE, phoneEpochBuffer)
            }
            return
        }
        NmeaParser.parseGga(sentence)?.let { fix ->
            phoneFix = fix
            onPhoneFix?.invoke(fix)
        }
        if (shouldForward(GnssSourceMode.PHONE)) NmeaHub.onNmea(sentence)
    }

    fun onExternalNmea(sentence: String) {
        if (mode == GnssSourceMode.COMBINED) externalEpochBuffer.add(sentence)
        NmeaParser.parseGga(sentence)?.let { fix ->
            externalFix = fix
            onExternalFix?.invoke(fix)
            if (mode == GnssSourceMode.COMBINED) {
                reevaluateWinner()
                flushEpoch(GnssSourceMode.EXTERNAL, externalEpochBuffer)
            }
        }
        NmeaParser.parseGsv(sentence)?.let { info ->
            val cycle = gsvCycles.getOrPut(info.talkerId) { mutableMapOf() }
            if (info.msgNum <= 1) cycle.clear()
            for (prn in info.prns) cycle.getOrPut(NmeaParser.prnToKey(prn)) { mutableSetOf() }.add(prn)
            if (info.msgNum >= info.totalMsgs) {
                for (key in satKeys) {
                    val total = gsvCycles.values.sumOf { it[key]?.size ?: 0 }
                    onExternalSatVisible?.invoke(key, total)
                }
            }
        }
        NmeaParser.parseGsaUsed(sentence)?.forEach { (key, count) -> onExternalSatUsed?.invoke(key, count) }
        if (mode != GnssSourceMode.COMBINED && shouldForward(GnssSourceMode.EXTERNAL)) NmeaHub.onNmea(sentence)
    }

    private fun flushEpoch(source: GnssSourceMode, buffer: MutableList<String>) {
        if (currentWinner == source) buffer.forEach { NmeaHub.onNmea(it) }
        buffer.clear()
    }

    private fun shouldForward(source: GnssSourceMode): Boolean = when (mode) {
        GnssSourceMode.PHONE    -> source == GnssSourceMode.PHONE
        GnssSourceMode.EXTERNAL -> source == GnssSourceMode.EXTERNAL
        GnssSourceMode.COMBINED -> source == currentWinner
    }

    private fun reevaluateWinner() {
        val pScore = phoneFix?.score ?: -1
        val eScore = externalFix?.score ?: -1
        // External wins on tie — dedicated receiver preferred
        val newWinner = if (eScore >= pScore) GnssSourceMode.EXTERNAL else GnssSourceMode.PHONE
        if (newWinner != currentWinner) {
            currentWinner = newWinner
            onWinnerChanged?.invoke(newWinner)
        }
    }

    fun reset() {
        phoneFix = null
        externalFix = null
        currentWinner = GnssSourceMode.PHONE
        gsvCycles.clear()
        phoneEpochBuffer.clear()
        externalEpochBuffer.clear()
    }

    fun getActiveFix(): NmeaFix? = when (mode) {
        GnssSourceMode.PHONE    -> phoneFix
        GnssSourceMode.EXTERNAL -> externalFix
        GnssSourceMode.COMBINED -> if (currentWinner == GnssSourceMode.EXTERNAL) externalFix else phoneFix
    }

    fun getWinner(): GnssSourceMode = currentWinner
}
