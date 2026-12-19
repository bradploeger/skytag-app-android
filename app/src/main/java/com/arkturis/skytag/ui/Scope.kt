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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.arkturis.skytag.geo.Astro
import com.arkturis.skytag.geo.NM_TO_M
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

/**
 * 3D proximity scope, seen from behind and above the user with the view direction straight ahead (top).
 * The range rings lie on a tilted ground plane, so each aircraft's spot on the plane gives its azimuth
 * and distance, and a stalk rising from that spot gives its elevation angle (dashed and hanging down for
 * aircraft below the horizon). A ladder on the left marks the stalk heights for 10°, 30° and 60°. An
 * arc sweep, a vertical loop through the zenith, turns around you; blips brighten as it passes. The sun
 * and moon stand on the rim on stalks of their own.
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
        // Ground plane: an ellipse low in the box, leaving headroom above for stalks.
        val ladderW = 22 * density
        val cx = ladderW + (w - ladderW) / 2
        val rx = (w - ladderW) / 2 - 3 * density
        val ry = rx * 0.36f
        val cy = h - ry - 14 * density
        val stalkMax = cy - ry - 4 * density   // tallest stalk (90°) reaches near the top of the box
        // Point on the plane for a relative bearing (radians, 0 = straight ahead) and fraction of range.
        fun plane(rel: Double, d: Double) = Offset(cx + (d * sin(rel)).toFloat() * rx, cy - (d * cos(rel)).toFloat() * ry)

        // Plane fill and rings
        drawOval(Color.Black.copy(alpha = 0.55f), Offset(cx - rx, cy - ry), Size(2 * rx, 2 * ry))
        for (k in listOf(1f / 3, 2f / 3)) {
            drawOval(faint, Offset(cx - rx * k, cy - ry * k), Size(2 * rx * k, 2 * ry * k), style = Stroke(1f * density))
        }
        drawOval(line, Offset(cx - rx, cy - ry), Size(2 * rx, 2 * ry), style = Stroke(1.5f * density))
        drawLine(faint, Offset(cx - rx, cy), Offset(cx + rx, cy), strokeWidth = 1f * density)
        drawLine(faint, Offset(cx, cy - ry), Offset(cx, cy + ry), strokeWidth = 1f * density)

        // Elevation ladder: stalk heights for 10°, 30°, 60°, with minor ticks every 5° to 30° and every 10°
        // above, whose crowding toward the top shows the scale isn't linear.
        val lx = ladderW - 4 * density
        drawLine(faint, Offset(lx, cy), Offset(lx, cy - stalkMax), strokeWidth = 1f * density)
        for (e in listOf(5.0, 15.0, 20.0, 25.0, 40.0, 50.0, 70.0, 80.0, 90.0)) {
            val y = cy - stalkFraction(e) * stalkMax
            drawLine(faint, Offset(lx - 2 * density, y), Offset(lx, y), strokeWidth = 1f * density)
        }
        for (e in listOf(10.0, 30.0, 60.0)) {
            val y = cy - stalkFraction(e) * stalkMax
            drawLine(line.copy(alpha = 0.6f), Offset(lx - 4 * density, y), Offset(lx, y), strokeWidth = 1f * density)
            val t = tm.measure("${e.toInt()}", monoText(8, line.copy(alpha = 0.7f), bold = false))
            drawText(t, topLeft = Offset(lx - 5 * density - t.size.width, y - t.size.height / 2))
        }

        val aim = frame.aimAzDeg
        if (aim == null || frame.pxPerDeg <= 0f) {
            val t = tm.measure("NO ATT", monoText(11, c.advisory))
            drawText(t, topLeft = Offset(cx - t.size.width / 2, cy - t.size.height / 2))
            return@Canvas
        }
        // Field-of-view wedge on the plane.
        val halfFov = (frame.viewWidthPx / frame.pxPerDeg / 2).coerceIn(5f, 80f).toDouble()
        val dash = PathEffect.dashPathEffect(floatArrayOf(4 * density, 4 * density))
        for (sgn in listOf(-1, 1)) {
            drawLine(line.copy(alpha = 0.6f), Offset(cx, cy), plane(Math.toRadians(sgn * halfFov), 1.0), strokeWidth = 1f * density, pathEffect = dash)
        }

        // Arc sweep: a vertical loop that rises from the rim, passes over the zenith above you and comes
        // down the far side, turning around you. It sweeps every elevation at once, like a beam scanning
        // the sky, and leaves a fading trail. One loop covers two opposite bearings, so a full turn takes
        // twice the period and each direction is still swept once per period.
        val sweepDeg = ((frameTick.value % (2 * SWEEP_PERIOD_MS)) * 360.0 / (2 * SWEEP_PERIOD_MS))
        fun loop(azDeg: Double): Path {
            val a = Math.toRadians(azDeg)
            val sa = sin(a).toFloat(); val ca = cos(a).toFloat()
            return Path().apply {
                for (i in 0..36) {
                    val t = Math.PI * i / 36   // 0 = rim ahead of the arc, π/2 = zenith, π = rim behind
                    val ht = cos(t).toFloat(); val vt = sin(t).toFloat()
                    val x = cx + ht * sa * rx
                    val y = cy - ht * ca * ry - vt * stalkMax
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
        }
        for (k in 12 downTo 1) {
            drawPath(loop(sweepDeg - k * 2.5), line.copy(alpha = 0.22f * (1 - k / 13f)), style = Stroke((1f + k * 0.35f) * density))
        }
        drawPath(loop(sweepDeg), line.copy(alpha = 0.25f), style = Stroke(6f * density))   // glow
        drawPath(loop(sweepDeg), line, style = Stroke(1.8f * density))

        // Aircraft, back to front so nearer stalks draw over farther ones.
        val rangeM = rangeNm * NM_TO_M
        val placed = frame.items.map { p ->
            val relDeg = wrap180(p.enu.bearingDeg - aim)
            Triple(p, relDeg, plane(Math.toRadians(relDeg), (p.enu.groundDistM / rangeM).coerceAtMost(1.0)))
        }.sortedBy { it.third.y }
        for ((p, relDeg, base) in placed) {
            // Degrees since either side of the loop last passed this bearing.
            val since = (((sweepDeg - relDeg) % 180) + 180) % 180
            val glow = (1.0 - since / 180.0 * 0.7).toFloat()
            val sel = p.ac.hex == selectedHex
            val col = trafficColor(p.ac, sel, c).let { if (sel) it else it.copy(alpha = it.alpha * glow) }
            val top = Offset(base.x, base.y - stalkFraction(p.enu.elevationDeg) * stalkMax)
            val below = p.enu.elevationDeg < 0
            drawCircle(col.copy(alpha = col.alpha * 0.8f), 1.6f * density, base)   // footprint on the plane
            drawLine(col.copy(alpha = col.alpha * 0.8f), base, top, strokeWidth = (if (sel) 1.6f else 1.1f) * density,
                pathEffect = if (below) dash else null)
            val s = (if (sel) 4f else 3f) * density
            if (below) drawRect(col, Offset(top.x - s, top.y - s), Size(2 * s, 2 * s), style = Stroke(1.5f * density))
            else drawRect(col, Offset(top.x - s, top.y - s), Size(2 * s, 2 * s))
            if (sel) drawCircle(col, s + 5 * density, top, style = Stroke(1.5f * density))
        }

        // Sun and moon on the rim, on stalks at their elevation.
        val sunAt = frame.bodies.firstOrNull { it.body == Astro.Body.SUN }?.let {
            val b = plane(Math.toRadians(wrap180(it.azimuthDeg - aim)), 1.0)
            Offset(b.x, b.y - stalkFraction(it.elevationDeg) * stalkMax)
        }
        for (b in frame.bodies) {
            val base = plane(Math.toRadians(wrap180(b.azimuthDeg - aim)), 1.0)
            val top = Offset(base.x, base.y - stalkFraction(b.elevationDeg) * stalkMax)
            val col = if (b.body == Astro.Body.SUN) c.advisory else c.text
            drawLine(col.copy(alpha = 0.5f), base, top, strokeWidth = 1f * density, pathEffect = dash)
            val br = 4f * density
            drawCircle(Color.Black.copy(alpha = 0.6f), br + 2 * density, top)
            if (b.body == Astro.Body.SUN) drawCircle(c.advisory, br, top)
            else {
                val limb = sunAt?.let { atan2(it.y - top.y, it.x - top.x) } ?: if (b.waxing) 0f else Math.PI.toFloat()
                drawPhase(top, br, b.illuminated, limb, c.text)
            }
        }

        drawCircle(c.boresight, 2.5f * density, Offset(cx, cy))  // you
        val t = tm.measure("${rangeNm.roundToInt()}NM", monoText(10, line))
        drawText(t, topLeft = Offset(w - t.size.width, h - t.size.height))
        val hd = tm.measure("${((aim.roundToInt() % 360) + 360) % 360}".padStart(3, '0'), monoText(11, c.value))
        drawText(hd, topLeft = Offset(cx - hd.size.width / 2, 0f))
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

/** Lock marker: four small inward-pointing triangles around the target, sized by distance. */
fun DrawScope.drawScopeTarget(p: Projected, selected: Boolean, withLabel: Boolean, near: Float, c: PfdColors, tm: TextMeasurer) {
    val center = Offset(p.sp.x, p.sp.y)
    val half = (10f + 22f * near) * density
    val t = (3f + 3f * near + if (selected) 1.5f else 0f) * density
    val below = p.enu.elevationDeg < 0
    val col = trafficColor(p.ac, selected, c).copy(alpha = if (below) 0.5f else 1f)
    for ((dx, dy) in listOf(0f to -1f, 1f to 0f, 0f to 1f, -1f to 0f)) {
        val tip = Offset(center.x + dx * half * 0.55f, center.y + dy * half * 0.55f)
        val base = Offset(center.x + dx * half, center.y + dy * half)
        val nx = -dy; val ny = dx
        val path = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(base.x + nx * t, base.y + ny * t)
            lineTo(base.x - nx * t, base.y - ny * t)
            close()
        }
        drawPath(path, Color.Black.copy(alpha = 0.4f), style = Stroke(3f * density))
        drawPath(path, col)
    }
    if (selected) drawCircle(col, half + 6 * density, center, style = Stroke(1.2f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * density, 5 * density))))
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
