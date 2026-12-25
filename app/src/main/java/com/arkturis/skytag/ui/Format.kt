package com.arkturis.skytag.ui

import com.arkturis.skytag.geo.CloudCheck
import com.arkturis.skytag.geo.CloudLayer
import com.arkturis.skytag.geo.Haze
import com.arkturis.skytag.geo.NM_TO_M
import com.arkturis.skytag.geo.PoorVisibility
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Fmt {
    fun alt(ft: Int?): String = if (ft == null) "—" else String.format(Locale.getDefault(), "%,d ft", ft)
    fun deg(d: Double): String = "${((d % 360 + 360) % 360).roundToInt() % 360}°"
    fun elev(d: Double): String = "${d.roundToInt()}°"
    fun speed(kt: Double?): String = if (kt == null) "—" else "${kt.roundToInt()} kt"
    fun vrate(fpm: Int?): String = when {
        fpm == null -> "—"
        abs(fpm) < 100 -> "Level"
        else -> String.format(Locale.getDefault(), "%s %,d ft/min", if (fpm > 0) "\u2191" else "\u2193", abs(fpm))
    }
    /** Tag altitude: flight level at or above 18,000 ft (US transition altitude), feet below it. */
    fun altShort(ft: Int?): String {
        if (ft == null) return "---"
        val hundreds = Math.floorDiv(ft + 50, 100)
        return if (hundreds >= 180) "FL" + hundreds.toString().padStart(3, '0')
        else String.format(Locale.US, "%,d", hundreds * 100)
    }
    fun trendArrow(fpm: Int?): String = when {
        fpm == null -> ""
        fpm >= 500 -> " \u2191"
        fpm <= -500 -> " \u2193"
        else -> ""
    }
    fun distShort(m: Double): String {
        val nm = m / NM_TO_M
        return if (nm < 10) String.format(Locale.US, "%.1f nm", nm) else "${nm.roundToInt()} nm"
    }
    /** "Probably above the clouds. KLGA: overcast at 2,500 ft, 12 min ago", or from the satellite, "... GOES-East: broken clouds from 5,000 ft MSL, 3 min ago" */
    fun clouds(k: CloudCheck, nowMs: Long): String {
        val cover = when (k.layer.cover) {
            CloudLayer.Cover.FEW -> "a few clouds"
            CloudLayer.Cover.SCT -> "scattered clouds"
            CloudLayer.Cover.BKN -> "broken clouds"
            CloudLayer.Cover.OVC -> "overcast"
        }
        val ago = ((nowMs - k.reportMs) / 60_000).coerceAtLeast(0)
        val where = if (k.satellite) "from ${alt(k.layer.baseFt)} MSL" else "at ${alt(k.layer.baseFt)}"
        return (if (k.hidden) "Probably above the clouds. " else "Clouds may hide it at times. ") + "${k.station}: $cover $where, $ago min ago"
    }
    private fun miles(sm: Double) = String.format(Locale.US, "%.2f", sm).trimEnd('0').trimEnd('.')
    /** "2.5 mi", or "10+ mi", the most airports report. */
    fun visibility(sm: Double?): String = when {
        sm == null -> "—"
        sm >= Haze.UNLIMITED_SM -> "10+ mi"
        sm < 0.25 -> "<¼ mi"
        else -> miles(sm) + " mi"
    }
    /** "Broken 3,300 ft, overcast 4,700 ft" */
    fun sky(layers: List<CloudLayer>): String {
        if (layers.isEmpty()) return "No clouds reported"
        return layers.sortedBy { it.baseFt }.joinToString(", ") { l ->
            val cover = when (l.cover) {
                CloudLayer.Cover.FEW -> "few"
                CloudLayer.Cover.SCT -> "scattered"
                CloudLayer.Cover.BKN -> "broken"
                CloudLayer.Cover.OVC -> "overcast"
            }
            "$cover ${alt(l.baseFt)}"
        }.replaceFirstChar { it.uppercase() }
    }
    /** "VISIBILITY 2.5 MI AT KLGA – 6 AIRCRAFT HIDDEN" */
    fun visibility(v: PoorVisibility, hidden: Int): String {
        val mi = if (v.visSm < 0.25) "UNDER ¼" else miles(v.visSm)
        return "VISIBILITY $mi MI AT ${v.station}" + if (hidden > 0) " – $hidden AIRCRAFT HIDDEN" else ""
    }
    /** Azimuth tape label: compass letters at the cardinal and intercardinal points, else three digits. */
    fun azLabel(deg: Int): String {
        val d = Math.floorMod(deg, 360)
        return when (d) {
            0 -> "N"; 45 -> "NE"; 90 -> "E"; 135 -> "SE"; 180 -> "S"; 225 -> "SW"; 270 -> "W"; 315 -> "NW"
            else -> d.toString().padStart(3, '0')
        }
    }
    fun elLabel(deg: Int): String = when {
        deg > 0 -> "+$deg"
        deg < 0 -> "\u2212${-deg}"
        else -> "0"
    }
    fun cardinal(bearing: Double): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return names[(((bearing % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]
    }
}
