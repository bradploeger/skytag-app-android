package com.arkturis.skytag.geo

import kotlin.math.floor

/**
 * Live cloud cover from the GOES-East satellite, as the forecaster passes it on: the share of the sky covered by cloud in a few
 * height bands above sea level, on a grid of [step]-degree cells whose first one has its north-west corner at [north], [west].
 * Seen from above, so it says which band cloud is in but not where its base is; airport reports give that.
 *
 * [cover] holds [nx] × [ny] bytes per band, band by band, rows north to south: percent 0–100, or [NONE] for no reading.
 * [bandsFt] are the bands' bottoms; the last band goes up to [TOP_FT].
 */
class SatCloud(
    val timeMs: Long, val north: Double, val west: Double, val step: Double, val nx: Int, val ny: Int,
    val bandsFt: IntArray, private val cover: ByteArray,
) {
    init {
        require(nx > 0 && ny > 0 && step > 0 && bandsFt.isNotEmpty() && cover.size == nx * ny * bandsFt.size)
    }

    /** The band [mslFt] is in, or -1 below the first. */
    fun band(mslFt: Double): Int = bandsFt.indexOfLast { mslFt >= it }

    fun bottomFt(band: Int): Double = bandsFt[band].toDouble()
    fun topFt(band: Int): Double = if (band + 1 < bandsFt.size) bandsFt[band + 1].toDouble() else TOP_FT

    /** Share of the sky covered (0 to 1) in [band] over a spot, or null with no reading there. */
    fun at(lat: Double, lon: Double, band: Int): Double? {
        val r = floor((north - lat) / step).toInt()
        val c = floor((lon - west) / step).toInt()
        if (r !in 0 until ny || c !in 0 until nx || band !in bandsFt.indices) return null
        val v = cover[(band * ny + r) * nx + c].toInt() and 0xFF
        return if (v > 100) null else v / 100.0
    }

    companion object {
        const val NONE = 255
        /** Where the top band is taken to end: nearly all cloud is lower. */
        const val TOP_FT = 45_000.0
        /** An older scan isn't live any more; airport reports take over. */
        const val MAX_AGE_MS = 20 * 60_000L
    }
}
