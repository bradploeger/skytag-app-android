package com.arkturis.skytag.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.arkturis.skytag.geo.Astro
import com.arkturis.skytag.geo.NM_TO_M
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// Vector Scope skin: an original retro space-sim cockpit look, drawn in the current colour scheme.

/** One full turn of the scope's sweep line. */
private const val SWEEP_PERIOD_MS = 4_000L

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

/** Half-width of the scope's forward fan, degrees either side of the view direction. */
private const val FAN_HALF_DEG = 60.0
/** How far the ground plane is tilted toward you: vertical squash of the range rings. */
private const val TILT = 0.50f
/** Radius of the rear disc as a fraction of the forward fan's. */
private const val REAR_SCALE = 0.30f

/**
 * DRADIS-style 3D scope. The forward 120° (60° either side of where the phone points) is a large fan on a
 * tilted ground plane: an aircraft's spot on the plane gives its azimuth and distance, and a stalk rising
 * from it gives its elevation angle (square-root scaled; dashed and hanging down below the horizon). The other 240° is a small disc behind you with plain marks, so you know what's
 * there without it competing for space. An arch-shaped sweep rises from you over a bearing to the fan's
 * rim and scans back and forth across the fan; blips brighten as it nears them. The sun and moon stand
 * on the rim, on stalks when they're in the fan.
 */
@Composable
fun RadarScope(frame: OverlayFrame, frameTick: State<Long>, selectedHex: String?, rangeNm: Float, colors: PfdColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 16)
    Canvas(modifier) {
        if (frameTick.value < 0L) return@Canvas
        val c = colors
        val line = c.target
        val faint = line.copy(alpha = 0.35f)
        val w = size.width; val h = size.height
        val cx = w / 2
        val rf = (w / 2 - 4 * density) / sin(Math.toRadians(FAN_HALF_DEG)).toFloat()   // fan edges reach the sides
        val rr = rf * REAR_SCALE
        val cy = h - rr * TILT - 12 * density          // you
        val stalkMax = cy - rf * TILT - 6 * density    // tallest stalk (90°)
        val inFan = { rel: Double -> abs(rel) <= FAN_HALF_DEG }
        // Point on the plane for a relative bearing (degrees, 0 = ahead) and fraction of range.
        fun plane(relDeg: Double, frac: Double): Offset {
            val r = if (inFan(relDeg)) rf else rr
            val a = Math.toRadians(relDeg)
            return Offset(cx + (frac * sin(a)).toFloat() * r, cy - (frac * cos(a)).toFloat() * r * TILT)
        }
        fun arc(r: Float, fromDeg: Double, toDeg: Double, close: Boolean = false) = Path().apply {
            if (close) moveTo(cx, cy)
            for (i in 0..48) {
                val a = Math.toRadians(fromDeg + (toDeg - fromDeg) * i / 48)
                val x = cx + sin(a).toFloat() * r; val y = cy - cos(a).toFloat() * r * TILT
                if (i == 0 && !close) moveTo(x, y) else lineTo(x, y)
            }
            if (close) close()
        }
        val dash = PathEffect.dashPathEffect(floatArrayOf(4 * density, 4 * density))

        // Fan and rear disc
        val fan = arc(rf, -FAN_HALF_DEG, FAN_HALF_DEG, close = true)
        val rear = arc(rr, FAN_HALF_DEG, 360 - FAN_HALF_DEG, close = true)
        drawPath(fan, Color.Black.copy(alpha = 0.55f))
        drawPath(rear, Color.Black.copy(alpha = 0.55f))
        for (k in listOf(1f / 3, 2f / 3)) drawPath(arc(rf * k, -FAN_HALF_DEG, FAN_HALF_DEG), faint, style = Stroke(1f * density, pathEffect = dash))
        drawPath(arc(rr * 0.5f, FAN_HALF_DEG, 360 - FAN_HALF_DEG), faint, style = Stroke(1f * density, pathEffect = dash))
        drawPath(fan, line, style = Stroke(1.5f * density))
        drawPath(arc(rr, FAN_HALF_DEG, 360 - FAN_HALF_DEG), line, style = Stroke(1.5f * density))

        val aim = frame.aimAzDeg
        if (aim == null || frame.pxPerDeg <= 0f) {
            val t = tm.measure("NO ATT", monoText(11, c.advisory))
            drawText(t, topLeft = Offset(cx - t.size.width / 2, cy - rf * TILT / 2 - t.size.height / 2))
            return@Canvas
        }
        // Camera field of view inside the fan.
        val halfFov = (frame.viewWidthPx / frame.pxPerDeg / 2).coerceIn(5f, FAN_HALF_DEG.toFloat()).toDouble()
        for (sgn in listOf(-1, 1)) drawLine(line.copy(alpha = 0.55f), Offset(cx, cy), plane(sgn * halfFov, 1.0), strokeWidth = 1f * density, pathEffect = dash)

        // Arch sweep: rises from you, over a bearing, down to the fan's rim; scans back and forth across
        // the fan at a steady rate (one pass per period) with a fading trail.
        val phase = (frameTick.value % (2 * SWEEP_PERIOD_MS)).toDouble() / (2 * SWEEP_PERIOD_MS)
        val tri = if (phase < 0.5) phase * 2 else 2 - phase * 2
        val sweepAz = -FAN_HALF_DEG + 2 * FAN_HALF_DEG * tri
        val dir = if (phase < 0.5) 1.0 else -1.0
        fun arch(az: Double) = Path().apply {
            val a = Math.toRadians(az)
            for (i in 0..36) {
                val t = Math.PI * i / 36
                val f = ((1 - cos(t)) / 2).toFloat(); val ht = sin(t).toFloat()
                val x = cx + f * sin(a).toFloat() * rf
                val y = cy - f * cos(a).toFloat() * rf * TILT - ht * stalkMax
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        for (k in 10 downTo 1) {
            val az = (sweepAz - dir * k * 2.5).coerceIn(-FAN_HALF_DEG, FAN_HALF_DEG)
            drawPath(arch(az), line.copy(alpha = 0.22f * (1 - k / 11f)), style = Stroke((1f + k * 0.35f) * density))
        }
        drawPath(arch(sweepAz), line.copy(alpha = 0.25f), style = Stroke(6f * density))
        drawPath(arch(sweepAz), line, style = Stroke(1.8f * density))

        val rangeM = rangeNm * NM_TO_M
        // Behind you: plain squares on the small disc.
        for (p in frame.items) {
            val rel = wrap180(p.enu.bearingDeg - aim)
            if (inFan(rel)) continue
            val at = plane(rel, (p.enu.groundDistM / rangeM).coerceAtMost(1.0))
            val sel = p.ac.hex == selectedHex
            val col = trafficColor(p.ac, sel, c)
            val h = (1.6f + 1.4f * nearness(p.enu.groundDistM, rangeM) + if (sel) 0.6f else 0f) * density
            drawBox(col.copy(alpha = col.alpha * 0.85f), at, h)
            if (sel) drawBox(col, at, h + 4 * density, Stroke(1.5f * density))
        }
        // In the fan: stalks, back to front so nearer ones draw over farther ones.
        val placed = frame.items.mapNotNull { p ->
            val rel = wrap180(p.enu.bearingDeg - aim)
            if (!inFan(rel)) null else Triple(p, rel, plane(rel, (p.enu.groundDistM / rangeM).coerceAtMost(1.0)))
        }.sortedBy { it.third.y }
        for ((p, rel, base) in placed) {
            val sel = p.ac.hex == selectedHex
            val glow = (1.0 - (abs(rel - sweepAz) / FAN_HALF_DEG).coerceAtMost(1.0) * 0.6).toFloat()
            val col = trafficColor(p.ac, sel, c).let { if (sel) it else it.copy(alpha = it.alpha * glow) }
            val top = Offset(base.x, base.y - stalkFraction(p.enu.elevationDeg) * stalkMax)
            val below = p.enu.elevationDeg < 0
            drawBox(col.copy(alpha = col.alpha * 0.8f), base, 1.4f * density)   // footprint on the plane
            drawLine(col.copy(alpha = col.alpha * 0.8f), base, top, strokeWidth = (if (sel) 1.6f else 1.1f) * density,
                pathEffect = if (below) dash else null)
            // Half-size 2.2 dp far → 5.2 dp close.
            val s = (2.2f + 3.0f * nearness(p.enu.groundDistM, rangeM) + if (sel) 0.8f else 0f) * density
            if (below) drawBox(col, top, s, Stroke(1.5f * density)) else drawBox(col, top, s)
            if (sel) drawBox(col, top, s + 4 * density, Stroke(1.5f * density))
        }

        // Sun and moon on the rim: on stalks in the fan, plain marks behind you.
        fun bodyTop(b: Astro.Sighting): Offset {
            val rel = wrap180(b.azimuthDeg - aim)
            val base = plane(rel, 1.0)
            return if (inFan(rel)) Offset(base.x, base.y - stalkFraction(b.elevationDeg) * stalkMax) else base
        }
        val sunAt = frame.bodies.firstOrNull { it.body == Astro.Body.SUN }?.let { bodyTop(it) }
        for (b in frame.bodies) {
            val rel = wrap180(b.azimuthDeg - aim)
            val top = bodyTop(b)
            val isSun = b.body == Astro.Body.SUN
            if (inFan(rel)) drawLine((if (isSun) c.advisory else c.text).copy(alpha = 0.5f), plane(rel, 1.0), top, strokeWidth = 1f * density, pathEffect = dash)
            val br = (if (inFan(rel)) 4f else 3f) * density
            drawCircle(Color.Black.copy(alpha = 0.6f), br + 2 * density, top)
            if (isSun) drawCircle(c.advisory, br, top)
            else {
                val limb = sunAt?.let { atan2(it.y - top.y, it.x - top.x) } ?: if (b.waxing) 0f else Math.PI.toFloat()
                drawPhase(top, br, b.illuminated, limb, c.text)
            }
        }

        drawCircle(c.boresight, 2.5f * density, Offset(cx, cy))  // you
    }
}

/** A label over a value, terminal style, for the panels either side of the scope. */
@Composable
fun ScopeStat(label: String, value: String, valueColor: Color, colors: PfdColors, alignEnd: Boolean) {
    Column(horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start) {
        Text(label, style = monoText(10, colors.text.copy(alpha = 0.7f), bold = false), maxLines = 1)
        Text(value, style = monoText(13, valueColor), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Column of stats beside the scope, on a translucent black panel with a scope-coloured edge. */
@Composable
fun ScopeSidePanel(colors: PfdColors, alignEnd: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier
            .background(Color.Black.copy(alpha = 0.55f))
            .border(1.dp, colors.target.copy(alpha = 0.6f))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) { content() }
}

/** A scope contact: a square centred on [c] with half-size [h], like the lock brackets in the camera view. */
private fun DrawScope.drawBox(color: Color, c: Offset, h: Float, style: DrawStyle = Fill) =
    drawRect(color, Offset(c.x - h, c.y - h), Size(2 * h, 2 * h), style = style)

/**
 * Lock marker: square corner brackets around the target, sized by distance. A box tolerates the
 * small lag while the heading catches up in a turn better than pointers aimed at a single spot.
 */
fun DrawScope.drawScopeTarget(p: Projected, selected: Boolean, withLabel: Boolean, near: Float, c: PfdColors, tm: TextMeasurer) {
    val center = Offset(p.sp.x, p.sp.y)
    val half = (10f + 22f * near) * density
    val corner = half * 0.45f
    val stroke = (1.6f + 1.4f * near + if (selected) 1f else 0f) * density
    val below = p.enu.elevationDeg < 0
    val col = trafficColor(p.ac, selected, c).copy(alpha = if (below) 0.5f else 1f)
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
    val l2 = tm.measure("$alt ${Fmt.distShort(p.enu.groundDistM)}", monoText(size1 - 1, c.text, bold = false))
    val left = center.x + half + 6 * density
    val x = if (left + maxOf(l1.size.width, l2.size.width) < size.width - 8 * density) left
    else center.x - half - 6 * density - maxOf(l1.size.width, l2.size.width)
    val y = center.y - (l1.size.height + l2.size.height) / 2f
    drawRect(Color.Black.copy(alpha = if (selected) 0.6f else 0.35f), Offset(x - 3 * density, y - 2 * density),
        Size(maxOf(l1.size.width, l2.size.width) + 6 * density, (l1.size.height + l2.size.height) + 4 * density))
    drawText(l1, topLeft = Offset(x, y))
    drawText(l2, topLeft = Offset(x, y + l1.size.height))
}
