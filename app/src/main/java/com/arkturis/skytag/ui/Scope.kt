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
 * Round proximity scope, seen from above with the view direction at the top. Rings at a third and two
 * thirds of the range, a wedge showing the camera's field of view, and a blip per aircraft: filled when
 * above the horizon, hollow when below. The selected aircraft gets a ring.
 */
@Composable
fun RadarScope(frame: OverlayFrame, frameTick: State<Long>, selectedHex: String?, rangeNm: Float, colors: PfdColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 16)
    Canvas(modifier) {
        if (frameTick.value < 0L) return@Canvas
        val c = colors
        val cx = size.width / 2; val cy = size.height / 2
        val r = min(cx, cy) - 2 * density
        val line = c.target
        drawCircle(Color.Black.copy(alpha = 0.6f), r, Offset(cx, cy))
        drawCircle(line, r, Offset(cx, cy), style = Stroke(1.5f * density))
        val faint = line.copy(alpha = 0.35f)
        for (f in listOf(1f / 3, 2f / 3)) drawCircle(faint, r * f, Offset(cx, cy), style = Stroke(1f * density))
        drawLine(faint, Offset(cx - r, cy), Offset(cx + r, cy), strokeWidth = 1f * density)
        drawLine(faint, Offset(cx, cy - r), Offset(cx, cy + r), strokeWidth = 1f * density)
        // tick marks every 30 degrees around the rim
        for (k in 0 until 12) {
            val a = Math.toRadians(k * 30.0)
            val o = Offset(cx + (r * sin(a)).toFloat(), cy - (r * cos(a)).toFloat())
            val i = Offset(cx + ((r - 6 * density) * sin(a)).toFloat(), cy - ((r - 6 * density) * cos(a)).toFloat())
            drawLine(line, i, o, strokeWidth = 1.5f * density)
        }
        val aim = frame.aimAzDeg
        if (aim == null || frame.pxPerDeg <= 0f) {
            val t = tm.measure("NO ATT", monoText(11, c.advisory))
            drawText(t, topLeft = Offset(cx - t.size.width / 2, cy - t.size.height / 2))
            return@Canvas
        }
        // field-of-view wedge
        val halfFov = (frame.viewWidthPx / frame.pxPerDeg / 2).coerceIn(5f, 80f)
        for (sgn in listOf(-1, 1)) {
            val a = Math.toRadians(sgn * halfFov.toDouble())
            drawLine(
                line.copy(alpha = 0.6f), Offset(cx, cy), Offset(cx + (r * sin(a)).toFloat(), cy - (r * cos(a)).toFloat()),
                strokeWidth = 1f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * density, 4 * density)),
            )
        }
        // Rotating sweep with a fading trail. Blips light up as the sweep passes and dim until the next pass,
        // like phosphor on an old radar screen (positions themselves stay live).
        val sweepDeg = ((frameTick.value % SWEEP_PERIOD_MS) * 360.0 / SWEEP_PERIOD_MS).toFloat()
        rotate(sweepDeg - 90f, Offset(cx, cy)) {
            // sweepGradient starts at 3 o'clock and runs clockwise; the trail sits behind (anticlockwise of) the line.
            drawCircle(
                Brush.sweepGradient(
                    0f to Color.Transparent, 0.75f to Color.Transparent, 1f to line.copy(alpha = 0.35f),
                    center = Offset(cx, cy),
                ),
                r - 1 * density, Offset(cx, cy),
            )
            drawLine(line, Offset(cx, cy), Offset(cx + r, cy), strokeWidth = 2f * density)
        }
        val rangeM = rangeNm * NM_TO_M
        for (p in frame.items) {
            val relDeg = wrap180(p.enu.bearingDeg - aim)
            val since = (((sweepDeg - relDeg) % 360) + 360) % 360   // degrees since the sweep last passed it
            val glow = (1.0 - since / 360.0 * 0.7).toFloat()
            val rel = Math.toRadians(relDeg)
            val d = (p.enu.groundDistM / rangeM).coerceAtMost(1.0) * (r - 4 * density)
            val pos = Offset(cx + (d * sin(rel)).toFloat(), cy - (d * cos(rel)).toFloat())
            val sel = p.ac.hex == selectedHex
            val col = trafficColor(p.ac, sel, c).let { if (sel) it else it.copy(alpha = it.alpha * glow) }
            val s = (if (sel) 4f else 3f) * density
            if (p.enu.elevationDeg >= 0) drawRect(col, Offset(pos.x - s, pos.y - s), Size(2 * s, 2 * s))
            else drawRect(col, Offset(pos.x - s, pos.y - s), Size(2 * s, 2 * s), style = Stroke(1.5f * density))
            if (sel) drawCircle(col, s + 5 * density, pos, style = Stroke(1.5f * density))
        }
        // Sun and moon on the rim at their compass direction (they're too far away for any range ring).
        val rimR = r - 9 * density
        fun rimPos(azDeg: Double): Offset {
            val a = Math.toRadians(wrap180(azDeg - aim))
            return Offset(cx + (rimR * sin(a)).toFloat(), cy - (rimR * cos(a)).toFloat())
        }
        val sunAt = frame.bodies.firstOrNull { it.body == Astro.Body.SUN }?.let { rimPos(it.azimuthDeg) }
        for (b in frame.bodies) {
            val at = rimPos(b.azimuthDeg)
            val br = 4f * density
            drawCircle(Color.Black.copy(alpha = 0.6f), br + 2 * density, at)
            if (b.body == Astro.Body.SUN) {
                drawCircle(c.advisory, br, at)
            } else {
                // Lit side toward the sun's mark on the rim when it's up; otherwise the usual waxing/waning side.
                val limb = sunAt?.let { atan2(it.y - at.y, it.x - at.x) } ?: if (b.waxing) 0f else Math.PI.toFloat()
                drawPhase(at, br, b.illuminated, limb, c.text)
            }
        }
        drawCircle(c.boresight, 2.5f * density, Offset(cx, cy))  // you
        val t = tm.measure("${rangeNm.roundToInt()}NM", monoText(10, line))
        drawText(t, topLeft = Offset(size.width - t.size.width, size.height - t.size.height))
        val h = tm.measure("${((aim.roundToInt() % 360) + 360) % 360}".padStart(3, '0'), monoText(11, c.value))
        drawText(h, topLeft = Offset(cx - h.size.width / 2, 0f))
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
