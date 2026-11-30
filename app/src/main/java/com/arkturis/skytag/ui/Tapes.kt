package com.arkturis.skytag.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/** Signed difference a − b in degrees, wrapped to −180..180. */
private fun angleDiff(a: Double, b: Double): Double = ((a - b) % 360 + 540) % 360 - 180

/**
 * Azimuth tape across the top, like the G1000 heading tape: true azimuth of the view centre in a boxed
 * readout, a scale that moves with the phone at the same degrees-per-pixel as the view (so marks line up
 * with the world straight ahead), and a tick for each aircraft in range at its azimuth.
 */
@Composable
fun AzimuthTape(frame: OverlayFrame, frameTick: State<Long>, selectedHex: String?, colors: PfdColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 96)
    Canvas(modifier) {
        if (frameTick.value < 0L) return@Canvas
        val c = colors
        drawRect(c.tape)
        drawRect(c.border, style = Stroke(1f * density))
        val aim = frame.aimAzDeg
        val ppd = frame.pxPerDeg
        val cx = size.width / 2
        val boxW = 64f * density
        val boxH = 24f * density
        if (aim == null || ppd <= 0f) {
            readoutBox(tm, "---", Rect(cx - boxW / 2, 2f * density, cx + boxW / 2, 2f * density + boxH), c, PointerSide.Bottom)
            return@Canvas
        }
        val halfDeg = cx / ppd
        val labelStep = when {
            ppd * 10 >= 40 * density -> 10
            ppd * 30 >= 40 * density -> 30
            else -> 90
        }
        val tickBase = size.height
        clipRect {
            var d = floor((aim - halfDeg) / 5).toInt() * 5
            val end = ceil(aim + halfDeg).toInt()
            while (d <= end) {
                val x = (cx + (d - aim) * ppd).toFloat()
                val major = d % 10 == 0
                val len = (if (major) 10f else 5f) * density
                drawLine(c.text, Offset(x, tickBase), Offset(x, tickBase - len), strokeWidth = 1.5f * density)
                if (Math.floorMod(d, labelStep) == 0) {
                    val label = Fmt.azLabel(d)
                    val cardinal = label.length <= 2 && label.first().isLetter()
                    val t = tm.measure(label, pfdText(if (cardinal) 15 else 13, if (cardinal) c.value else c.text))
                    drawText(t, topLeft = Offset(x - t.size.width / 2, tickBase - len - 2 * density - t.size.height))
                }
                d += 5
            }
            // Traffic ticks along the bottom edge, selected target as a larger bug.
            for (p in frame.items) {
                val delta = angleDiff(p.enu.bearingDeg, aim)
                if (abs(delta) > halfDeg) continue
                val x = (cx + delta * ppd).toFloat()
                val sel = p.ac.hex == selectedHex
                val col = trafficColor(p.ac, sel, c)
                val s = (if (sel) 7f else 4f) * density
                drawPath(triangle(Offset(x, tickBase - 1), s, up = true), col)
            }
        }
        // Selected target off the tape: a bug clamped to the nearer end shows which way to turn.
        frame.items.firstOrNull { it.ac.hex == selectedHex }?.let { p ->
            val delta = angleDiff(p.enu.bearingDeg, aim)
            if (abs(delta) > halfDeg) {
                val x = if (delta > 0) size.width - 8 * density else 8 * density
                drawPath(sideTriangle(Offset(x, size.height / 2), 7f * density, right = delta > 0), c.selected)
            }
        }
        val text = "${((aim.roundToInt() % 360) + 360) % 360}".padStart(3, '0') + "°"
        readoutBox(tm, text, Rect(cx - boxW / 2, 2f * density, cx + boxW / 2, 2f * density + boxH), c, PointerSide.Bottom)
    }
}

/**
 * Elevation tape down the right side, like the G1000 altitude tape: elevation of the view centre in a
 * boxed readout, a moving scale from −90° to +90°, a heavier mark at the horizon (0°), and a bug for
 * the selected aircraft.
 */
@Composable
fun ElevationTape(frame: OverlayFrame, frameTick: State<Long>, selectedHex: String?, colors: PfdColors, modifier: Modifier = Modifier) {
    val tm = rememberTextMeasurer(cacheSize = 64)
    Canvas(modifier) {
        if (frameTick.value < 0L) return@Canvas
        val c = colors
        drawRect(c.tape)
        drawRect(c.border, style = Stroke(1f * density))
        val aim = frame.aimElDeg
        val ppd = frame.pxPerDeg
        val cy = size.height / 2
        val boxH = 26f * density
        val box = Rect(8f * density, cy - boxH / 2, size.width - 1f * density, cy + boxH / 2)
        if (aim == null || ppd <= 0f) {
            readoutBox(tm, "---", box, c, PointerSide.Left)
            return@Canvas
        }
        val halfDeg = cy / ppd
        val labelStep = if (ppd * 10 >= 26 * density) 10 else 30
        clipRect {
            var e = floor((aim - halfDeg) / 5).toInt() * 5
            val end = ceil(aim + halfDeg).toInt()
            while (e <= end) {
                if (e in -90..90) {
                    val y = (cy - (e - aim) * ppd).toFloat()
                    val major = e % 10 == 0
                    val horizon = e == 0
                    val len = (if (horizon) 18f else if (major) 10f else 5f) * density
                    drawLine(
                        if (horizon) c.value else c.text, Offset(0f, y), Offset(len, y),
                        strokeWidth = (if (horizon) 2.5f else 1.5f) * density,
                    )
                    if (Math.floorMod(e, labelStep) == 0) {
                        val t = tm.measure(Fmt.elLabel(e), pfdText(13, if (horizon) c.value else c.text))
                        drawText(t, topLeft = Offset(len + 4 * density, y - t.size.height / 2))
                    }
                }
                e += 5
            }
            // Selected target's elevation, pinned to the end of the tape when it's off scale.
            frame.items.firstOrNull { it.ac.hex == selectedHex }?.let { p ->
                val y = (cy - (p.enu.elevationDeg - aim) * ppd).toFloat().coerceIn(6 * density, size.height - 6 * density)
                drawPath(sideTriangle(Offset(7f * density, y), 7f * density, right = false), c.selected)
                drawLine(c.selected, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5f * density)
            }
        }
        readoutBox(tm, Fmt.elLabel(aim.roundToInt()) + "°", box, c, PointerSide.Left)
    }
}

private enum class PointerSide { Bottom, Left }

/** Black readout window with a white frame and a pointer onto the scale, as on the G1000 tapes. */
private fun DrawScope.readoutBox(tm: TextMeasurer, text: String, r: Rect, c: PfdColors, side: PointerSide) {
    val p = 6f * density
    val path = Path().apply {
        when (side) {
            PointerSide.Bottom -> {
                moveTo(r.left, r.top); lineTo(r.right, r.top); lineTo(r.right, r.bottom)
                lineTo(r.center.x + p, r.bottom); lineTo(r.center.x, r.bottom + p); lineTo(r.center.x - p, r.bottom)
                lineTo(r.left, r.bottom); close()
            }
            PointerSide.Left -> {
                moveTo(r.left, r.top); lineTo(r.right, r.top); lineTo(r.right, r.bottom); lineTo(r.left, r.bottom)
                lineTo(r.left, r.center.y + p); lineTo(r.left - p, r.center.y); lineTo(r.left, r.center.y - p); close()
            }
        }
    }
    drawPath(path, Color.Black)
    drawPath(path, Color.White, style = Stroke(1.5f * density))
    val t = tm.measure(text, pfdText(16, Color.White))
    drawText(t, topLeft = Offset(r.center.x - t.size.width / 2, r.center.y - t.size.height / 2))
}

private fun triangle(tip: Offset, s: Float, up: Boolean) = Path().apply {
    val dir = if (up) 1 else -1
    moveTo(tip.x, tip.y - dir * s * 1.4f)
    lineTo(tip.x + s, tip.y); lineTo(tip.x - s, tip.y); close()
}

private fun sideTriangle(center: Offset, s: Float, right: Boolean) = Path().apply {
    val dir = if (right) 1 else -1
    moveTo(center.x + dir * s, center.y)
    lineTo(center.x - dir * s, center.y - s); lineTo(center.x - dir * s, center.y + s); close()
}
