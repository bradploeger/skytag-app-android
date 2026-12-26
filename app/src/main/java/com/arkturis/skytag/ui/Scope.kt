package com.arkturis.skytag.ui

import androidx.compose.foundation.Canvas
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.arkturis.skytag.geo.Astro
import com.arkturis.skytag.geo.NM_TO_M
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// The 3D scope and the lock markers that go with it, drawn in the current colour scheme.

/** Half a turn of the scope's sweep ring. The ring reaches both sides of you, so it passes every contact this often. */
private const val SWEEP_PERIOD_MS = 5_000L

/** Signed a − b in degrees, wrapped to −180..180. */
private fun wrap180(d: Double) = ((d % 360) + 540) % 360 - 180

/**
 * Stalk height for an elevation angle, as a fraction of the tallest stalk: square-root scaled so the low
 * angles where most traffic sits (2°–15°) stay easy to tell apart. Negative below the horizon.
 */
internal fun stalkFraction(elevationDeg: Double): Float {
    val f = kotlin.math.sqrt((kotlin.math.abs(elevationDeg) / 90.0).coerceAtMost(1.0)).toFloat()
    return if (elevationDeg < 0) -f else f
}

/** Where a distance sits between you (0) and the rim (1). Bends outward so nearby traffic isn't bunched in the middle. */
internal fun ringFraction(distM: Double, rangeM: Double): Double = (distM / rangeM).coerceIn(0.0, 1.0).pow(0.7)

/** Compass points shown on the scope, every 45°. */
private val CARDINALS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

/** How far either side of straight ahead the scope labels compass points. */
internal const val CARDINAL_HALF_DEG = 60.0

/**
 * The compass points within [halfDeg] of where the phone points ([aimDeg], true degrees), as each name with
 * its bearing relative to straight ahead (negative to the left).
 */
internal fun cardinalsInView(aimDeg: Double, halfDeg: Double = CARDINAL_HALF_DEG): List<Pair<String, Double>> =
    CARDINALS.mapIndexedNotNull { i, name ->
        val rel = wrap180(i * 45.0 - aimDeg)
        if (kotlin.math.abs(rel) <= halfDeg) name to rel else null
    }

/** 1 as the sweep ring passes a bearing, fading to 0 by the time it comes round again. */
internal fun sweepGlow(relDeg: Double, sweepDeg: Double): Float = (1 - (((sweepDeg - relDeg) % 180 + 180) % 180) / 180).toFloat()

/**
 * The Vector Scope, a 3D scope: an oval volume with you at its centre, seen from behind and above. The flat oval across its
 * middle is your level; up is where the phone points, so contacts ahead are in its far half and those behind you in its
 * near half. A contact's spot on that oval gives its direction and distance, and a stalk gives its elevation angle
 * (square-root scaled; dashed and hanging down below the horizon). A ring standing on edge turns around you like the
 * sweep of a radar, and contacts light up as it passes. The brighter part of the rim is what the camera sees. The sun
 * and moon sit on the outside of the volume.
 */
@Composable
fun RadarScope(frame: OverlayFrame, frameTick: State<Long>, selectedHex: String?, rangeNm: Float, colors: PfdColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 16)
    Canvas(modifier) {
        if (frameTick.value < 0L) return@Canvas
        val c = colors
        val line = c.target
        val pad = 3 * density
        val cx = size.width / 2
        val rx = size.width / 2 - pad
        // Shares of the height left over: the level oval's depth, and how far the volume rises above and drops below it.
        val unit = (size.height - 2 * pad) / 0.595f
        val ry = 0.17f * unit; val up = 0.36f * unit; val down = 0.10f * unit
        val topY = hypot(ry, up); val lowY = hypot(ry, down)   // the outline seen from this angle
        val cy = pad + topY                                    // you

        /** Relative bearing (0 = ahead), distance from the centre 0..1, height -1..1. */
        fun at(relDeg: Double, r: Double, h: Float): Offset {
            val a = Math.toRadians(relDeg)
            return Offset(cx + (r * sin(a)).toFloat() * rx, cy - (r * cos(a)).toFloat() * ry - h * (if (h >= 0) up else down))
        }
        fun level(r: Float, h: Float = 0f, from: Double = 0.0, to: Double = 360.0) = Path().apply {
            for (i in 0..60) at(from + (to - from) * i / 60, r.toDouble(), h).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(4 * density, 4 * density))
        val thin = Stroke(1f * density)

        // The volume: a dark oval with a faint outline, the level oval inside it, and one level ring higher up.
        val outline = Path().apply {
            for (i in 0..72) {
                val t = Math.PI * 2 * i / 72
                val y = sin(t).toFloat()
                val q = Offset(cx + cos(t).toFloat() * rx, cy - y * (if (y >= 0) topY else lowY))
                if (i == 0) moveTo(q.x, q.y) else lineTo(q.x, q.y)
            }
            close()
        }
        drawPath(outline, c.panel.copy(alpha = 0.55f))
        drawPath(outline, line.copy(alpha = 0.35f), style = thin)
        drawPath(level(1f), line.copy(alpha = 0.08f))
        val high = stalkFraction(30.0)
        drawPath(level(sqrt(1 - high * high), high), line.copy(alpha = 0.16f), style = thin)
        for (k in listOf(1.0 / 3, 2.0 / 3)) drawPath(level(ringFraction(k, 1.0).toFloat()), line.copy(alpha = 0.32f), style = Stroke(1f * density, pathEffect = dash))
        drawPath(level(1f), line.copy(alpha = 0.65f), style = Stroke(1.4f * density))

        val aim = frame.aimAzDeg
        if (aim == null || frame.pxPerDeg <= 0f) {
            val t = tm.measure("NO COMPASS", monoText(11, c.advisory))
            drawText(t, topLeft = Offset(cx - t.size.width / 2, cy - t.size.height / 2))
            return@Canvas
        }
        // What the camera sees: a brighter stretch of the far rim.
        val halfFov = (frame.viewWidthPx / frame.pxPerDeg / 2).coerceIn(5f, 80f).toDouble()
        drawPath(level(1f, from = -halfFov, to = halfFov), line, style = Stroke(3.2f * density))

        // Compass points on the far rim, only in the 120° ahead of you: a tick across the rim and the name above it,
        // fading over the last 10° at each side. N, E, S and W are larger than the points between them.
        for ((name, rel) in cardinalsInView(aim)) {
            val fade = ((CARDINAL_HALF_DEG - kotlin.math.abs(rel)) / 10.0).coerceIn(0.0, 1.0).toFloat()
            val major = name.length == 1
            val rim = at(rel, 1.0, 0f)
            drawLine(c.text.copy(alpha = 0.9f * fade), at(rel, 0.9, 0f), at(rel, 1.06, 0f), strokeWidth = (if (major) 1.6f else 1.1f) * density)
            val t = tm.measure(name, monoText(if (major) 11 else 9, c.text.copy(alpha = fade), bold = major))
            val x = (rim.x - t.size.width / 2).coerceIn(pad, size.width - pad - t.size.width)
            val y = rim.y - 3 * density - t.size.height
            drawText(t, topLeft = Offset(x, y), shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.7f * fade), blurRadius = 3 * density))
        }

        // The sweep ring, with a trail of fainter ones behind it. Its far side is dimmer than its near side.
        val sweep = (frameTick.value % (2 * SWEEP_PERIOD_MS)).toDouble() / SWEEP_PERIOD_MS * 180
        fun halfRing(bearing: Double) = Path().apply {
            for (i in 0..32) {
                val t = -Math.PI / 2 + Math.PI * i / 32
                at(bearing, cos(t), sin(t).toFloat()).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) }
            }
        }
        fun ring(bearing: Double, alpha: Float, width: Float) {
            for (side in listOf(bearing, bearing + 180)) {
                val near = (1 - cos(Math.toRadians(side)).toFloat()) / 2   // 0 straight ahead (far), 1 behind you (near)
                drawPath(halfRing(side), line.copy(alpha = alpha * (0.45f + 0.55f * near)), style = Stroke(width * density))
            }
        }
        for (k in 9 downTo 1) ring(sweep - k * 3.0, 0.20f * (1 - k / 10f), 1.6f)
        ring(sweep, 0.22f, 5f)
        ring(sweep, 0.95f, 1.6f)

        // Contacts, far to near, so nearer ones draw over farther ones.
        val rangeM = rangeNm * NM_TO_M
        val placed = frame.items.map { p ->
            val rel = wrap180(p.enu.bearingDeg - aim)
            Triple(p, rel, at(rel, ringFraction(p.enu.groundDistM, rangeM), 0f))
        }.sortedBy { it.third.y }
        for ((p, rel, base) in placed) {
            val sel = p.ac.hex == selectedHex
            val col = trafficColor(p.ac, sel, c, p.hidden).let { if (sel) it else it.copy(alpha = it.alpha * (0.5f + 0.5f * sweepGlow(rel, sweep))) }
            val f = stalkFraction(p.enu.elevationDeg)
            val top = Offset(base.x, base.y - f * (if (f >= 0) up else down))
            val below = f < 0
            drawBox(col.copy(alpha = col.alpha * 0.8f), base, 1.4f * density)   // its spot on the level oval
            drawLine(col.copy(alpha = col.alpha * 0.8f), base, top, strokeWidth = (if (sel) 1.6f else 1.1f) * density,
                pathEffect = if (below) dash else null)
            // Half-size 2.2 dp far → 5.2 dp close.
            val s = (2.2f + 3.0f * nearness(p.enu.groundDistM, rangeM) + if (sel) 0.8f else 0f) * density
            if (below) drawBox(col, top, s, Stroke(1.5f * density)) else drawBox(col, top, s)
            if (sel) drawBox(col, top, s + 4 * density, Stroke(1.5f * density))
        }

        // The sun and moon, on the outside of the volume.
        fun bodyAt(b: Astro.Sighting): Offset {
            val f = stalkFraction(b.elevationDeg)
            return at(wrap180(b.azimuthDeg - aim), sqrt(1.0 - f * f), f)
        }
        val sunAt = frame.bodies.firstOrNull { it.body == Astro.Body.SUN }?.let { bodyAt(it) }
        for (b in frame.bodies) {
            val top = bodyAt(b)
            val br = 4f * density
            drawCircle(Color.Black.copy(alpha = 0.6f), br + 2 * density, top)
            if (b.body == Astro.Body.SUN) drawCircle(c.advisory, br, top)
            else {
                val limb = sunAt?.let { atan2(it.y - top.y, it.x - top.x) } ?: if (b.waxing) 0f else Math.PI.toFloat()
                drawPhase(top, br, b.illuminated, limb, c.text)
            }
        }

        drawCircle(c.boresight, 2.5f * density, Offset(cx, cy))  // you
    }
}

/** A scope contact: a square centred on [c] with half-size [h]. */
private fun DrawScope.drawBox(color: Color, c: Offset, h: Float, style: DrawStyle = Fill) =
    drawRect(color, Offset(c.x - h, c.y - h), Size(2 * h, 2 * h), style = style)

/**
 * Lock marker: cut-corner brackets around the target, sized by distance. A box tolerates the
 * small lag while the heading catches up in a turn better than pointers aimed at a single spot.
 */
fun DrawScope.drawScopeTarget(p: Projected, selected: Boolean, withLabel: Boolean, near: Float, c: PfdColors, tm: TextMeasurer) {
    val center = Offset(p.sp.x, p.sp.y)
    val half = (10f + 22f * near) * density
    val corner = half * 0.45f
    val stroke = (1.6f + 1.4f * near + if (selected) 1f else 0f) * density
    val below = p.enu.elevationDeg < 0
    val col = trafficColor(p.ac, selected, c, p.hidden).copy(alpha = if (below) 0.5f else 1f)
    drawBrackets(center, half, corner, stroke + 2f * density, Color.Black.copy(alpha = 0.4f))
    drawBrackets(center, half, corner, stroke, col)
    if (selected) {
        val d = 3.5f * density
        drawPath(
            Path().apply {
                moveTo(center.x, center.y - d); lineTo(center.x + d, center.y)
                lineTo(center.x, center.y + d); lineTo(center.x - d, center.y); close()
            },
            col,
        )
    }
    if (!withLabel) return
    val size1 = 10 + (4 * near).roundToInt()
    val l1 = tm.measure(p.ac.label, monoText(size1, col))
    val alt = if (p.ac.onGround) "GND" else Fmt.altShort(p.ac.displayAltFt)
    val l2 = tm.measure("$alt ${Fmt.distShort(p.enu.groundDistM)}", monoText(size1 - 1, if (p.hidden) c.muted else c.text, bold = false))
    val l3 = if (p.hidden) tm.measure(ABOVE_CLOUDS, condensedText(size1 - 1, c.muted)) else null
    val w = maxOf(l1.size.width, l2.size.width, l3?.size?.width ?: 0)
    val h = l1.size.height + l2.size.height + (l3?.size?.height ?: 0)
    val pad = 6 * density
    val gap = 4 * density + pad  // clear of the brackets
    val left = center.x + half + gap
    val x = if (left + w + pad < size.width - 4 * density) left else center.x - half - gap - w
    val y = center.y - h / 2f
    drawTag(Offset(x - pad, y - 2 * density), Size(w + 2 * pad, h + 4 * density), col, selected)
    drawText(l1, topLeft = Offset(x, y))
    drawText(l2, topLeft = Offset(x, y + l1.size.height))
    if (l3 != null) drawText(l3, topLeft = Offset(x, y + h - l3.size.height))
}
