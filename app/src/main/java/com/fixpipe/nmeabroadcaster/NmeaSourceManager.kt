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

    @Volatile private var phoneFix: NmeaFix? = null
    @Volatile private var externalFix: NmeaFix? = null
    @Volatile private var currentWinner: GnssSourceMode = GnssSourceMode.PHONE

    fun onPhoneNmea(sentence: String) {
        NmeaParser.parseGga(sentence)?.let { fix ->
            phoneFix = fix
            onPhoneFix?.invoke(fix)
            if (mode == GnssSourceMode.COMBINED) reevaluateWinner()
        }
        if (shouldForward(GnssSourceMode.PHONE)) NmeaHub.onNmea(sentence)
    }

    fun onExternalNmea(sentence: String) {
        NmeaParser.parseGga(sentence)?.let { fix ->
            externalFix = fix
            onExternalFix?.invoke(fix)
            if (mode == GnssSourceMode.COMBINED) reevaluateWinner()
        }
        if (shouldForward(GnssSourceMode.EXTERNAL)) NmeaHub.onNmea(sentence)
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
    }

    fun getActiveFix(): NmeaFix? = when (mode) {
        GnssSourceMode.PHONE    -> phoneFix
        GnssSourceMode.EXTERNAL -> externalFix
        GnssSourceMode.COMBINED -> if (currentWinner == GnssSourceMode.EXTERNAL) externalFix else phoneFix
    }

    fun getWinner(): GnssSourceMode = currentWinner
}
