package com.fixpipe.nmeabroadcaster

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object Datum {

    // WGS-84
    private const val A1 = 6378137.0
    private const val F1 = 1.0 / 298.257223563

    // Krassovsky 1940 (СК-42)
    private const val A2 = 6378245.0
    private const val F2 = 1.0 / 298.3

    // Молоденский, WGS84 -> СК-42 (параметры сдвига датума)
    private const val DX = -23.92
    private const val DY = 141.27
    private const val DZ = 80.9

    /** Возвращает (широта, долгота) в СК-42 (градусы) по широте/долготе WGS-84 (градусы). */
    fun wgs84ToSk42(latDeg: Double, lonDeg: Double): Pair<Double, Double> {
        val phi = Math.toRadians(latDeg)
        val lambda = Math.toRadians(lonDeg)
        val h = 0.0

        val a1 = A1
        val f1 = F1
        val b1 = a1 * (1 - f1)
        val e2 = f1 * (2 - f1)

        val da = A2 - A1
        val df = F2 - F1

        val sinPhi = sin(phi)
        val cosPhi = cos(phi)
        val sinLambda = sin(lambda)
        val cosLambda = cos(lambda)
        val sin2Phi = sinPhi * sinPhi

        val m = a1 * (1 - e2) / Math.pow(1 - e2 * sin2Phi, 1.5)
        val n = a1 / sqrt(1 - e2 * sin2Phi)

        val dPhi = (-DX * sinPhi * cosLambda - DY * sinPhi * sinLambda + DZ * cosPhi
                + da * (n * e2 * sinPhi * cosPhi) / a1
                + df * (m * (a1 / b1) + n * (b1 / a1)) * sinPhi * cosPhi) / (m + h)

        val dLambda = (-DX * sinLambda + DY * cosLambda) / ((n + h) * cosPhi)

        return Pair(latDeg + Math.toDegrees(dPhi), lonDeg + Math.toDegrees(dLambda))
    }

    /** Градусы -> "D°M′S.ss″" (DMS) или "D°M.mmm′" (DM) или "D.dddddd°" (D). */
    fun format(deg: Double, format: CoordFormat): String {
        val sign = if (deg < 0) "-" else ""
        val a = Math.abs(deg)
        return when (format) {
            CoordFormat.D -> "$sign%.6f°".format(a)
            CoordFormat.DM -> {
                val d = a.toInt()
                val m = (a - d) * 60.0
                "$sign%d°%.4f′".format(d, m)
            }
            CoordFormat.DMS -> {
                val d = a.toInt()
                val mFull = (a - d) * 60.0
                val m = mFull.toInt()
                val s = (mFull - m) * 60.0
                "$sign%d°%d′%.2f″".format(d, m, s)
            }
        }
    }
}

enum class CoordFormat { D, DM, DMS }

enum class CoordSystem { WGS84, SK42 }
