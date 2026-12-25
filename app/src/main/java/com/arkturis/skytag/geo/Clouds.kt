package com.arkturis.skytag.geo

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln

/** One layer in an airport's report. [baseFt] is feet above that airport. */
data class CloudLayer(val cover: Cover, val baseFt: Int) {
    enum class Cover { FEW, SCT, BKN, OVC }
}

/**
 * The sky as an airport last reported it. No layers means clear, at least as high as its sensor looks (12,000 ft at many airports).
 * [visSm] is the visibility at ground level in statute miles, where 10 means 10 or more, or null if it isn't given.
 */
class CloudReport(
    val station: String, val lat: Double, val lon: Double, val elevFt: Int, val timeMs: Long, val layers: List<CloudLayer>,
    val visSm: Double? = null,
)

/**
 * What the clouds do to the view of one aircraft. [hidden]: the line of sight probably goes into cloud, so it's probably out of
 * sight. Otherwise it may come and go. [layer] is the layer that blocks most of the view, as [station] reported it at [reportMs].
 * [satellite]: it was seen by the satellite instead, and [layer]'s base is then feet above sea level, not above an airport.
 */
data class CloudCheck(val hidden: Boolean, val layer: CloudLayer, val station: String, val reportMs: Long, val satellite: Boolean = false)

/**
 * Whether clouds are likely to be in the way of an aircraft, treating the sky as a volume of cloud.
 *
 * Where the satellite has a live reading ([SatCloud]), its cover in each height band is the cloud there, now. It sees tops, not
 * bases, so where airport reports put the lowest cloud base partway up a band, the cloud is taken to start there. Elsewhere,
 * or when the scan is old, airport reports alone build the volume, as follows.
 *
 * Each reported layer is a band of cloud from its base up about [THICK_FT] (or to the next layer), filling the share of the
 * sky its cover says: FEW about 2 eighths, SCT 3 or 4, BKN 5 to 7, OVC all of it. Across the area the bands are mixed from
 * the airports around each spot ([Ceiling]), so the deck thins out between an airport under an overcast and one in the clear.
 *
 * The line of sight to an aircraft is followed through that volume, adding up how likely it is to meet cloud. Going straight
 * up through a broken layer, the gaps let it through about a quarter of the time. A shallow look crosses the same layer
 * sideways over miles and meets several clouds, so it's far more likely blocked, even by scattered ones. Under
 * [HIDDEN_BELOW] chance of a clear view the aircraft is probably hidden; under [MAY_HIDE_BELOW], clouds may hide it at times.
 * It's an estimate: a report describes the sky over an airport, up to 65 minutes ago, and gives only cloud bases.
 */
object Clouds {
    /** Reports say little about the sky farther away than this. */
    const val MAX_STATION_NM = 25.0
    /** Reports older than this aren't used for anything: cloud decks, visibility or the Weather screen's IMC count. */
    const val MAX_AGE_MS = 65 * 60_000L
    /** Above this a layer is usually thin cirrus, which airliners and their trails show through in places. */
    const val THIN_ABOVE_FT = 20_000
    /** How much of the view a thin high layer blocks where it is, compared with a low one. */
    const val THIN_OPACITY = 0.7
    /** Assumed depth of a layer. Reports give only bases; low decks are mostly one to three thousand feet thick. */
    const val THICK_FT = 2_000
    /** Typical spacing of clouds in a layer: a look that runs this far sideways inside it meets about one more. */
    const val CELL_NM = 2.0
    const val HIDDEN_BELOW = 0.10
    const val MAY_HIDE_BELOW = 0.35
    /** The aircraft has to be clearly above the user to say anything: heights are rounded and altimeters differ. */
    private const val MARGIN_FT = 300
    /** Points checked along the line of sight, user to aircraft. */
    private const val STEPS = 96
    private const val FT_PER_NM = 6076.12

    /** Share of the sky each cover fills (in eighths: 1.5, 3.5, 6, and nearly 8 so the maths stays finite). */
    fun coverage(c: CloudLayer.Cover) = when (c) {
        CloudLayer.Cover.FEW -> 0.19
        CloudLayer.Cover.SCT -> 0.44
        CloudLayer.Cover.BKN -> 0.75
        CloudLayer.Cover.OVC -> 0.98
    }

    /** One airport's cloud at [msl] feet above sea level: its share of the sky, and which layer it is. */
    private fun at(r: CloudReport, msl: Double): Pair<Double, CloudLayer>? {
        val sorted = r.layers.sortedBy { it.baseFt }
        for ((i, l) in sorted.withIndex()) {
            val bottom = r.elevFt + l.baseFt.toDouble()
            val top = minOf(bottom + THICK_FT, sorted.getOrNull(i + 1)?.let { r.elevFt + it.baseFt.toDouble() } ?: Double.MAX_VALUE)
            if (msl in bottom..top) return coverage(l.cover) * (if (l.baseFt >= THIN_ABOVE_FT) THIN_OPACITY else 1.0) to l
        }
        return null
    }

    /** The cover a share of the sky is reported as. */
    fun coverFor(share: Double) = when {
        share < 0.25 -> CloudLayer.Cover.FEW
        share < 0.5 -> CloudLayer.Cover.SCT
        share < 0.875 -> CloudLayer.Cover.BKN
        else -> CloudLayer.Cover.OVC
    }

    /** Where the airports around a spot put the lowest cloud base, feet above sea level: if those holding at least half the weight report one. */
    private fun lowestBase(shares: List<Ceiling.Share>): Double? {
        var w = 0.0; var sum = 0.0
        for (s in shares) {
            val b = s.report.layers.minOfOrNull { it.baseFt } ?: continue
            w += s.weight; sum += s.weight * (s.report.elevFt + b)
        }
        return if (w >= 0.5) sum / w else null
    }

    /** [user] and [aircraft] have ellipsoid heights; [geoidSepM] turns those into heights above sea level. Null: nothing much in the way, or nothing known. */
    fun check(user: GeoPoint, aircraft: GeoPoint, geoidSepM: Double, reports: List<CloudReport>, nowMs: Long, sat: SatCloud? = null): CloudCheck? {
        val eyeFt = (user.hM - geoidSepM) / FT_TO_M
        val altFt = (aircraft.hM - geoidSepM) / FT_TO_M
        if (altFt <= eyeFt + MARGIN_FT) return null
        val live = sat?.takeIf { nowMs - it.timeMs in -60_000L..SatCloud.MAX_AGE_MS }
        val ceiling = ceilingFor(reports, nowMs)
        if (ceiling == null && live == null) return null
        val k = cos(Math.toRadians(user.lat))
        val stepNm = hypot(aircraft.lat - user.lat, (aircraft.lon - user.lon) * k) * 60 / STEPS
        val stepFt = (altFt - eyeFt) / STEPS
        var logClear = 0.0
        var worst = 0.0
        var worstAt: CloudCheck? = null
        for (i in 0 until STEPS) {
            val f = (i + 0.5) / STEPS
            val msl = eyeFt + (altFt - eyeFt) * f
            val lat = user.lat + (aircraft.lat - user.lat) * f
            val lon = user.lon + (aircraft.lon - user.lon) * f
            val shares = ceiling?.sharesAt(lat, lon) ?: emptyList()
            var cover = 0.0
            var depthFt = THICK_FT.toDouble()
            var what: CloudCheck? = null
            val band = live?.band(msl) ?: -1
            val seen = if (band >= 0) live!!.at(lat, lon, band) else null
            if (seen != null) {
                // The satellite's band, starting at the airports' lowest base where that's partway up it.
                val bottom = maxOf(live!!.bottomFt(band), lowestBase(shares)?.takeIf { it < live.topFt(band) } ?: Double.NEGATIVE_INFINITY)
                if (msl >= bottom && seen > 0) {
                    cover = minOf(seen, 0.98)
                    depthFt = live.topFt(band) - bottom
                    val base = (Math.round(bottom / 100.0) * 100).toInt()
                    what = CloudCheck(false, CloudLayer(coverFor(seen), base), "GOES-East", live.timeMs, satellite = true)
                }
            } else {
                var mainW = 0.0
                for (s in shares) {
                    val (c, layer) = at(s.report, msl) ?: continue
                    cover += s.weight * c
                    if (s.weight * c > mainW) { mainW = s.weight * c; what = CloudCheck(false, layer, s.report.station, s.report.timeMs) }
                }
            }
            if (cover <= 0.0) continue
            // Once for going through a layer's whole depth, once more per cloud spacing sideways.
            val d = ln(1 - cover) * (stepFt / depthFt + stepNm / CELL_NM)
            logClear += d
            if (d < worst) { worst = d; worstAt = what }
        }
        val clear = exp(logClear)
        val w = worstAt ?: return null
        return when {
            clear < HIDDEN_BELOW -> w.copy(hidden = true)
            clear < MAY_HIDE_BELOW -> w
            else -> null
        }
    }

    private var cachedFrom: List<CloudReport> = emptyList()
    private var cached: Ceiling? = null

    /** How the recent reports mix. Built again only when the reports or which of them are recent change. */
    @Synchronized
    private fun ceilingFor(reports: List<CloudReport>, nowMs: Long): Ceiling? {
        val fresh = reports.filter { nowMs - it.timeMs <= MAX_AGE_MS }
        if (fresh.isEmpty()) return null
        if (fresh.size != cachedFrom.size || fresh.indices.any { fresh[it] !== cachedFrom[it] }) {
            cachedFrom = fresh
            cached = Ceiling(fresh, fresh.sumOf { it.lat } / fresh.size, fresh.sumOf { it.lon } / fresh.size)
        }
        return cached
    }
}
