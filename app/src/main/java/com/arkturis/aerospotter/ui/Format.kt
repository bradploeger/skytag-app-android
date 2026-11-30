package com.arkturis.aerospotter.ui

import com.arkturis.aerospotter.geo.NM_TO_M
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
    fun cardinal(bearing: Double): String {
        val names = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        return names[(((bearing % 360 + 360) % 360 + 22.5) / 45).toInt() % 8]
    }
    fun source(s: String?): String = when {
        s == null -> "—"
        s.startsWith("adsb") -> "ADS-B"
        s.startsWith("mlat") -> "MLAT (multilateration)"
        s.startsWith("tisb") -> "TIS-B"
        s.startsWith("adsr") -> "ADS-R"
        s.startsWith("mode_s") -> "Mode S"
        else -> s
    }
}
