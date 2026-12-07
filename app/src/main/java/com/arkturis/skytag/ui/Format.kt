package com.arkturis.skytag.ui

import com.arkturis.skytag.geo.NM_TO_M
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Fmt {
    fun alt(ft: Int?): String = if (ft == null) "—" else String.format(Locale.getDefault(), "%,d ft", ft)
    fun distNm(m: Double): String {
        val nm = m / NM_TO_M
        return if (nm < 10) String.format(Locale.getDefault(), "%.1f nm", nm) else "${nm.roundToInt()} nm"
    }
    fun deg(d: Double): String = "${((d % 360 + 360) % 360).roundToInt() % 360}°"
    fun elev(d: Double): String = "${d.roundToInt()}°"
    fun speed(kt: Double?): String = if (kt == null) "—" else "${kt.roundToInt()} kt"
    fun vrate(fpm: Int?): String = when {
        fpm == null -> "—"
        abs(fpm) < 100 -> "level"
        fpm > 0 -> String.format(Locale.getDefault(), "climbing %,d ft/min", fpm)
        else -> String.format(Locale.getDefault(), "descending %,d ft/min", -fpm)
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
        return if (nm < 10) String.format(Locale.US, "%.1fNM", nm) else "${nm.roundToInt()}NM"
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
    fun source(s: String?): String = when {
        s == null -> "—"
        s == "forecast" -> "Forecast (ADS-B + radar)"
        s.startsWith("adsb") -> "ADS-B"
        s.startsWith("mlat") -> "MLAT (multilateration)"
        s.startsWith("tisb") -> "TIS-B"
        s.startsWith("adsr") -> "ADS-R"
        s.startsWith("mode_s") -> "Mode S"
        else -> s
    }
}
