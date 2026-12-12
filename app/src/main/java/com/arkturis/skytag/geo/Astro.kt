package com.arkturis.skytag.geo

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Sun and Moon positions, computed on the phone from the time and the user's position, for compass
 * calibration. Nothing is fetched.
 *
 * Sun: Meeus, Astronomical Algorithms, ch. 25 (about 0.01°). Moon: Meeus ch. 47 with the largest
 * periodic terms (a few hundredths of a degree), then corrected for parallax, which moves the Moon
 * by up to 1° depending on where you stand. Elevations include standard atmospheric refraction.
 */
object Astro {
    enum class Body { SUN, MOON }

    /** A body as seen by the observer. [dir] is a unit vector in the true-north East-North-Up frame. */
    data class Sighting(
        val body: Body,
        val dir: Enu,
        /** Apparent diameter, degrees. */
        val diameterDeg: Double,
        /** Illuminated fraction of the Moon's disc, 0..1 (1 for the Sun). */
        val illuminated: Double,
        /** True while the Moon's lit fraction is growing. */
        val waxing: Boolean,
    ) {
        val azimuthDeg get() = dir.bearingDeg
        val elevationDeg get() = dir.elevationDeg
    }

    /** Geocentric equatorial position of date. */
    internal data class Equatorial(val raDeg: Double, val decDeg: Double, val distKm: Double)

    private const val AU_KM = 149_597_870.7
    /** TT − UT, close enough for a decade either side of 2026. */
    private const val DELTA_T_S = 69.0

    fun julianDay(epochMs: Long): Double = epochMs / 86_400_000.0 + 2_440_587.5

    private fun rad(d: Double) = Math.toRadians(d)
    private fun deg(r: Double) = Math.toDegrees(r)
    private fun norm360(d: Double) = ((d % 360) + 360) % 360

    private fun centuries(jdTT: Double) = (jdTT - 2_451_545.0) / 36_525.0

    private fun obliquityDeg(t: Double): Double {
        val omega = 125.04 - 1934.136 * t
        val e0 = 23.0 + 26.0 / 60 + (21.448 - 46.8150 * t - 0.00059 * t * t + 0.001813 * t * t * t) / 3600
        return e0 + 0.00256 * cos(rad(omega))
    }

    /** Apparent ecliptic longitude (degrees) and distance (km) of the Sun. */
    internal fun sunEcliptic(jdTT: Double): Pair<Double, Double> {
        val t = centuries(jdTT)
        val l0 = 280.46646 + 36000.76983 * t + 0.0003032 * t * t
        val m = 357.52911 + 35999.05029 * t - 0.0001537 * t * t
        val e = 0.016708634 - 0.000042037 * t - 0.0000001267 * t * t
        val mr = rad(m)
        val c = (1.914602 - 0.004817 * t - 0.000014 * t * t) * sin(mr) +
            (0.019993 - 0.000101 * t) * sin(2 * mr) + 0.000289 * sin(3 * mr)
        val trueLon = l0 + c
        val v = rad(m + c)
        val r = 1.000001018 * (1 - e * e) / (1 + e * cos(v))
        val omega = 125.04 - 1934.136 * t
        return norm360(trueLon - 0.00569 - 0.00478 * sin(rad(omega))) to r * AU_KM
    }

    internal fun sunEquatorial(jdTT: Double): Equatorial {
        val (lon, dist) = sunEcliptic(jdTT)
        val eps = rad(obliquityDeg(centuries(jdTT)))
        val l = rad(lon)
        return Equatorial(norm360(deg(atan2(cos(eps) * sin(l), cos(l)))), deg(asin(sin(eps) * sin(l))), dist)
    }

    // Meeus table 47.A: multiples of D, M, M', F; longitude (1e-6 deg); distance (1e-3 km).
    private val LR = arrayOf(
        intArrayOf(0, 0, 1, 0, 6288774, -20905355),
        intArrayOf(2, 0, -1, 0, 1274027, -3699111),
        intArrayOf(2, 0, 0, 0, 658314, -2955968),
        intArrayOf(0, 0, 2, 0, 213618, -569925),
        intArrayOf(0, 1, 0, 0, -185116, 48888),
        intArrayOf(0, 0, 0, 2, -114332, -3149),
        intArrayOf(2, 0, -2, 0, 58793, 246158),
        intArrayOf(2, -1, -1, 0, 57066, -152138),
        intArrayOf(2, 0, 1, 0, 53322, -170733),
        intArrayOf(2, -1, 0, 0, 45758, -204586),
        intArrayOf(0, 1, -1, 0, -40923, -129620),
        intArrayOf(1, 0, 0, 0, -34720, 108743),
        intArrayOf(0, 1, 1, 0, -30383, 104755),
        intArrayOf(2, 0, 0, -2, 15327, 10321),
        intArrayOf(0, 0, 1, 2, -12528, 0),
        intArrayOf(0, 0, 1, -2, 10980, 79661),
        intArrayOf(4, 0, -1, 0, 10675, -34782),
        intArrayOf(0, 0, 3, 0, 10034, -23210),
        intArrayOf(4, 0, -2, 0, 8548, -21636),
        intArrayOf(2, 1, -1, 0, -7888, 24208),
        intArrayOf(2, 1, 0, 0, -6766, 30824),
        intArrayOf(1, 0, -1, 0, -5163, -8379),
        intArrayOf(1, 1, 0, 0, 4987, -16675),
        intArrayOf(2, -1, 1, 0, 4036, -12831),
        intArrayOf(2, 0, 2, 0, 3994, -10445),
        intArrayOf(4, 0, 0, 0, 3861, -11650),
        intArrayOf(2, 0, -3, 0, 3665, 14403),
        intArrayOf(0, 1, -2, 0, -2689, -7003),
        intArrayOf(2, 0, -1, 2, -2602, 0),
        intArrayOf(2, -1, -2, 0, 2390, 10056),
        intArrayOf(1, 0, 1, 0, -2348, 6322),
        intArrayOf(2, -2, 0, 0, 2236, -9884),
    )

    // Meeus table 47.B: multiples of D, M, M', F; latitude (1e-6 deg).
    private val B = arrayOf(
        intArrayOf(0, 0, 0, 1, 5128122),
        intArrayOf(0, 0, 1, 1, 280602),
        intArrayOf(0, 0, 1, -1, 277693),
        intArrayOf(2, 0, 0, -1, 173237),
        intArrayOf(2, 0, -1, 1, 55413),
        intArrayOf(2, 0, -1, -1, 46271),
        intArrayOf(2, 0, 0, 1, 32573),
        intArrayOf(0, 0, 2, 1, 17198),
        intArrayOf(2, 0, 1, -1, 9266),
        intArrayOf(0, 0, 2, -1, 8822),
        intArrayOf(2, -1, 0, -1, 8216),
        intArrayOf(2, 0, -2, -1, 4324),
        intArrayOf(2, 0, 1, 1, 4200),
        intArrayOf(2, 1, 0, -1, -3359),
        intArrayOf(2, -1, -1, 1, 2463),
        intArrayOf(2, -1, 0, 1, 2211),
        intArrayOf(2, -1, -1, -1, 2065),
        intArrayOf(0, 1, -1, -1, -1870),
        intArrayOf(4, 0, -1, -1, 1828),
        intArrayOf(0, 1, 0, 1, -1794),
    )

    /** Geocentric ecliptic longitude and latitude (degrees, mean equinox of date, no nutation) and distance (km). */
    internal fun moonEcliptic(jdTT: Double): Triple<Double, Double, Double> {
        val t = centuries(jdTT)
        val t2 = t * t; val t3 = t2 * t; val t4 = t3 * t
        val lp = 218.3164477 + 481267.88123421 * t - 0.0015786 * t2 + t3 / 538841 - t4 / 65194000
        val d = 297.8501921 + 445267.1114034 * t - 0.0018819 * t2 + t3 / 545868 - t4 / 113065000
        val m = 357.5291092 + 35999.0502909 * t - 0.0001536 * t2 + t3 / 24490000
        val mp = 134.9633964 + 477198.8675055 * t + 0.0087414 * t2 + t3 / 69699 - t4 / 14712000
        val f = 93.2720950 + 483202.0175233 * t - 0.0036539 * t2 - t3 / 3526000 + t4 / 863310000
        val a1 = 119.75 + 131.849 * t
        val a2 = 53.09 + 479264.290 * t
        val a3 = 313.45 + 481266.484 * t
        val e = 1 - 0.002516 * t - 0.0000074 * t2
        fun eFactor(mMul: Int) = when (kotlin.math.abs(mMul)) { 1 -> e; 2 -> e * e; else -> 1.0 }

        var sl = 0.0; var sr = 0.0; var sb = 0.0
        for (row in LR) {
            val arg = rad(row[0] * d + row[1] * m + row[2] * mp + row[3] * f)
            val k = eFactor(row[1])
            sl += row[4] * k * sin(arg)
            sr += row[5] * k * cos(arg)
        }
        for (row in B) {
            val arg = rad(row[0] * d + row[1] * m + row[2] * mp + row[3] * f)
            sb += row[4] * eFactor(row[1]) * sin(arg)
        }
        sl += 3958 * sin(rad(a1)) + 1962 * sin(rad(lp - f)) + 318 * sin(rad(a2))
        sb += -2235 * sin(rad(lp)) + 382 * sin(rad(a3)) + 175 * sin(rad(a1 - f)) +
            175 * sin(rad(a1 + f)) + 127 * sin(rad(lp - mp)) - 115 * sin(rad(lp + mp))
        return Triple(norm360(lp + sl / 1e6), sb / 1e6, 385000.56 + sr / 1000)
    }

    internal fun moonEquatorial(jdTT: Double): Equatorial {
        val (lon0, lat, dist) = moonEcliptic(jdTT)
        val t = centuries(jdTT)
        val lon = lon0 - 0.00478 * sin(rad(125.04 - 1934.136 * t))   // nutation in longitude (main term)
        val eps = rad(obliquityDeg(t))
        val l = rad(lon); val b = rad(lat)
        val ra = atan2(sin(l) * cos(eps) - tan(b) * sin(eps), cos(l))
        val dec = asin(sin(b) * cos(eps) + cos(b) * sin(eps) * sin(l))
        return Equatorial(norm360(deg(ra)), deg(dec), dist)
    }

    /** Greenwich mean sidereal time, degrees. */
    internal fun gmstDeg(jdUT: Double): Double {
        val t = (jdUT - 2_451_545.0) / 36_525.0
        return norm360(280.46061837 + 360.98564736629 * (jdUT - 2_451_545.0) + 0.000387933 * t * t - t * t * t / 38_710_000)
    }

    /**
     * Topocentric direction of a body, in the true-north ENU frame at the observer. Works in
     * Earth-fixed coordinates so the Moon's parallax comes out exactly.
     */
    internal fun topocentric(eq: Equatorial, jdUT: Double, latDeg: Double, lonDeg: Double, heightM: Double): Enu {
        val ha = rad(eq.raDeg - gmstDeg(jdUT))       // right ascension measured from Greenwich
        val dec = rad(eq.decDeg)
        val r = eq.distKm * 1000.0
        val bx = r * cos(dec) * cos(ha); val by = r * cos(dec) * sin(ha); val bz = r * sin(dec)
        val o = EnuFrame.ecef(latDeg, lonDeg, heightM)
        val dx = bx - o[0]; val dy = by - o[1]; val dz = bz - o[2]
        val sLat = sin(rad(latDeg)); val cLat = cos(rad(latDeg))
        val sLon = sin(rad(lonDeg)); val cLon = cos(rad(lonDeg))
        val e = -sLon * dx + cLon * dy
        val n = -sLat * cLon * dx - sLat * sLon * dy + cLat * dz
        val u = cLat * cLon * dx + cLat * sLon * dy + sLat * dz
        val len = sqrt(e * e + n * n + u * u)
        return Enu(e / len, n / len, u / len)
    }

    /** Lifts a direction by standard atmospheric refraction (Bennett), leaving its azimuth alone. */
    internal fun refracted(dir: Enu): Enu {
        val h = dir.elevationDeg
        if (h < -1.0) return dir
        val r = 1.0 / tan(rad(h + 7.31 / (h + 4.4))) / 60.0
        val ha = rad(h + r)
        val g = hypot(dir.e, dir.n)
        if (g < 1e-9) return dir
        return Enu(dir.e / g * cos(ha), dir.n / g * cos(ha), sin(ha))
    }

    fun sight(body: Body, epochMs: Long, latDeg: Double, lonDeg: Double, heightM: Double): Sighting {
        val jdUT = julianDay(epochMs)
        val jdTT = jdUT + DELTA_T_S / 86_400.0
        val sun = sunEquatorial(jdTT)
        return when (body) {
            Body.SUN -> Sighting(
                body, refracted(topocentric(sun, jdUT, latDeg, lonDeg, heightM)),
                diameterDeg = 2 * 959.63 / 3600.0 * AU_KM / sun.distKm, illuminated = 1.0, waxing = true,
            )
            Body.MOON -> {
                val moon = moonEquatorial(jdTT)
                val (k, waxing) = moonPhase(sun, moon)
                Sighting(
                    body, refracted(topocentric(moon, jdUT, latDeg, lonDeg, heightM)),
                    diameterDeg = 2 * deg(asin(1737.4 / moon.distKm)), illuminated = k, waxing = waxing,
                )
            }
        }
    }

    /** Illuminated fraction of the Moon and whether it is waxing (Meeus ch. 48). */
    internal fun moonPhase(sun: Equatorial, moon: Equatorial): Pair<Double, Boolean> {
        val ds = rad(sun.decDeg); val dm = rad(moon.decDeg); val da = rad(sun.raDeg - moon.raDeg)
        val cosPsi = (sin(ds) * sin(dm) + cos(ds) * cos(dm) * cos(da)).coerceIn(-1.0, 1.0)
        val psi = kotlin.math.acos(cosPsi)
        val i = atan2(sun.distKm * sin(psi), moon.distKm - sun.distKm * cos(psi))
        // Waxing while the Moon is east of the Sun (its RA ahead of the Sun's by less than 180°).
        val waxing = norm360(moon.raDeg - sun.raDeg) < 180.0
        return (1 + cos(i)) / 2 to waxing
    }
}
