package com.arkturis.aerospotter.geo

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

const val FT_TO_M = 0.3048
const val NM_TO_M = 1852.0
const val KT_TO_MPS = 1852.0 / 3600.0

/** A position on the WGS84 ellipsoid. [hM] is height above the ellipsoid, in metres. */
data class GeoPoint(val lat: Double, val lon: Double, val hM: Double)

/** A vector in a local East-North-Up frame, in metres. */
data class Enu(val e: Double, val n: Double, val u: Double) {
    val groundDistM: Double get() = hypot(e, n)
    val rangeM: Double get() = sqrt(e * e + n * n + u * u)
    /** True bearing, degrees clockwise from north, 0..360. */
    val bearingDeg: Double get() = (Math.toDegrees(atan2(e, n)) + 360.0) % 360.0
    /** Angle above the local horizontal plane, degrees. */
    val elevationDeg: Double get() = Math.toDegrees(atan2(u, groundDistM))

    /** Rotates the vector about the vertical axis so that bearings drop by [deg] (true → magnetic frame). */
    fun rotatedBearing(deg: Double): Enu {
        val r = Math.toRadians(deg)
        val c = cos(r); val s = sin(r)
        return Enu(e * c - n * s, n * c + e * s, u)
    }
}

/**
 * Converts positions into East-North-Up offsets from a fixed observer, through Earth-centred
 * Earth-fixed coordinates. Exact for the ellipsoid; atmospheric refraction is ignored.
 */
class EnuFrame(origin: GeoPoint) {
    private val o = ecef(origin.lat, origin.lon, origin.hM)
    private val sLat = sin(Math.toRadians(origin.lat))
    private val cLat = cos(Math.toRadians(origin.lat))
    private val sLon = sin(Math.toRadians(origin.lon))
    private val cLon = cos(Math.toRadians(origin.lon))

    fun toEnu(p: GeoPoint): Enu {
        val x = ecef(p.lat, p.lon, p.hM)
        val dx = x[0] - o[0]; val dy = x[1] - o[1]; val dz = x[2] - o[2]
        val e = -sLon * dx + cLon * dy
        val n = -sLat * cLon * dx - sLat * sLon * dy + cLat * dz
        val u = cLat * cLon * dx + cLat * sLon * dy + sLat * dz
        return Enu(e, n, u)
    }

    companion object {
        private const val A = 6378137.0
        private const val E2 = 6.69437999014e-3

        fun ecef(latDeg: Double, lonDeg: Double, h: Double): DoubleArray {
            val lat = Math.toRadians(latDeg); val lon = Math.toRadians(lonDeg)
            val sl = sin(lat)
            val n = A / sqrt(1 - E2 * sl * sl)
            return doubleArrayOf(
                (n + h) * cos(lat) * cos(lon),
                (n + h) * cos(lat) * sin(lon),
                (n * (1 - E2) + h) * sl,
            )
        }
    }
}

object Geo {
    private const val R = 6371008.8

    /** Point reached by travelling [distM] metres from (lat, lon) on true bearing [bearingDeg] (spherical). */
    fun destination(lat: Double, lon: Double, bearingDeg: Double, distM: Double): Pair<Double, Double> {
        val d = distM / R
        val b = Math.toRadians(bearingDeg)
        val la1 = Math.toRadians(lat); val lo1 = Math.toRadians(lon)
        val la2 = asin(sin(la1) * cos(d) + cos(la1) * sin(d) * cos(b))
        val lo2 = lo1 + atan2(sin(b) * sin(d) * cos(la1), cos(d) - sin(la1) * sin(la2))
        return Math.toDegrees(la2) to ((Math.toDegrees(lo2) + 540.0) % 360.0 - 180.0)
    }
}
