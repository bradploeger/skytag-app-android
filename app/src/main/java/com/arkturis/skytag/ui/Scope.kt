package com.arkturis.skytag.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.arkturis.skytag.geo.NM_TO_M
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// Vector Scope skin: an original retro space-sim cockpit look, drawn in the current colour scheme.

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
        val rangeM = rangeNm * NM_TO_M
        for (p in frame.items) {
            val rel = Math.toRadians(wrap180(p.enu.bearingDeg - aim))
            val d = (p.enu.groundDistM / rangeM).coerceAtMost(1.0) * (r - 4 * density)
            val pos = Offset(cx + (d * sin(rel)).toFloat(), cy - (d * cos(rel)).toFloat())
            val sel = p.ac.hex == selectedHex
            val col = trafficColor(p.ac, sel, c)
            val s = (if (sel) 4f else 3f) * density
            if (p.enu.elevationDeg >= 0) drawRect(col, Offset(pos.x - s, pos.y - s), Size(2 * s, 2 * s))
            else drawRect(col, Offset(pos.x - s, pos.y - s), Size(2 * s, 2 * s), style = Stroke(1.5f * density))
            if (sel) drawCircle(col, s + 5 * density, pos, style = Stroke(1.5f * density))
        }
        drawCircle(c.boresight, 2.5f * density, Offset(cx, cy))  // you
        val t = tm.measure("${rangeNm.roundToInt()}NM", monoText(10, line))
        drawText(t, topLeft = Offset(size.width - t.size.width, size.height - t.size.height))
        val h = tm.measure("${((aim.roundToInt() % 360) + 360) % 360}".padStart(3, '0'), monoText(11, c.value))
        drawText(h, topLeft = Offset(cx - h.size.width / 2, 0f))
    }
}

/** One line of terminal-style text across the top: view direction, elevation and the selected target. */
@Composable
fun ScopeReadout(frame: OverlayFrame, frameTick: State<Long>, selectedHex: String?, colors: PfdColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 8)
    Canvas(modifier) {
        if (frameTick.value < 0L) return@Canvas
        val c = colors
        drawRect(Color.Black.copy(alpha = 0.55f))
        drawLine(c.target, Offset(0f, size.height - 1), Offset(size.width, size.height - 1), strokeWidth = 1f * density)
        val az = frame.aimAzDeg; val el = frame.aimElDeg
        val view = if (az == null || el == null) "VIEW ---  EL ---"
        else "VIEW ${((az.roundToInt() % 360) + 360) % 360}".padEnd(8) + " EL ${Fmt.elLabel(el.roundToInt())}"
        val sel = frame.items.firstOrNull { it.ac.hex == selectedHex }
        val tgt = if (sel == null) "NO LOCK" else "LOCK ${sel.ac.label} ${Fmt.distShort(sel.enu.groundDistM)}"
        val a = tm.measure("> $view", monoText(13, c.value))
        val b = tm.measure(tgt, monoText(13, if (sel == null) c.text.copy(alpha = 0.6f) else c.selected))
        val y = (size.height - a.size.height) / 2
        drawText(a, topLeft = Offset(8 * density, y))
        drawText(b, topLeft = Offset(size.width - b.size.width - 8 * density, y))
    }
}

/** Gunsight-style centre reticle: a ring with four ticks and a dot. */
fun DrawScope.drawScopeReticle(c: PfdColors) {
    val cx = size.width / 2; val cy = size.height / 2; val r = 18 * density
    val col = c.boresight
    drawCircle(Color.Black.copy(alpha = 0.4f), r, Offset(cx, cy), style = Stroke(4f * density))
    drawCircle(col, r, Offset(cx, cy), style = Stroke(1.5f * density))
    for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
        drawLine(col, Offset(cx + dx * (r + 3 * density), cy + dy * (r + 3 * density)), Offset(cx + dx * (r + 12 * density), cy + dy * (r + 12 * density)), strokeWidth = 2f * density)
    }
    drawCircle(col, 1.8f * density, Offset(cx, cy))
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
