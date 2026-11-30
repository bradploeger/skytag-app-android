package com.arkturis.aerospotter.ui

import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import com.arkturis.aerospotter.SpotterViewModel
import com.arkturis.aerospotter.camera.LensInfo
import com.arkturis.aerospotter.data.Aircraft
import com.arkturis.aerospotter.geo.Enu
import com.arkturis.aerospotter.geo.EnuFrame
import com.arkturis.aerospotter.geo.GeoPoint
import com.arkturis.aerospotter.geo.NM_TO_M
import com.arkturis.aerospotter.geo.Projector
import com.arkturis.aerospotter.geo.ScreenPoint
import com.arkturis.aerospotter.sensors.OrientationTracker
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** One aircraft as placed on screen this frame. [enu] is relative to the user, true-north frame. */
class Projected(val ac: Aircraft, val enu: Enu, val sp: ScreenPoint)

/** What the overlay last drew, read by the tap handler and the details panel. */
class OverlayFrame {
    @Volatile var items: List<Projected> = emptyList()
    @Volatile var aimTrueDeg: Double? = null
    @Volatile var aimElevDeg: Double? = null
}

private const val MAX_LABELS = 25
private const val MAX_EDGE_ARROWS = 5
private val EMERGENCY_SQUAWKS = setOf("7500", "7600", "7700")

@Composable
fun SkyOverlay(
    vm: SpotterViewModel,
    orientation: OrientationTracker,
    lens: LensInfo?,
    cameraOn: Boolean,
    out: OverlayFrame,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val measurer = rememberTextMeasurer(cacheSize = 128)
    var frameMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameMillis { frameMs = it } }
    val rot = remember { FloatArray(9) }

    Canvas(modifier) {
        if (frameMs < 0L) return@Canvas // reading frameMs makes the canvas redraw every frame
        val u = vm.user
        val displayRotation = view.display?.rotation ?: Surface.ROTATION_0
        val matrix = orientation.screenToWorld(displayRotation, rot)
        if (u == null || matrix == null) {
            out.items = emptyList(); out.aimTrueDeg = null; out.aimElevDeg = null
            return@Canvas
        }
        val s = vm.settings
        val baseFocal = if (cameraOn && lens != null) {
            Projector.focalForPreview(size.width, size.height, lens.focalMm, lens.sensorLongMm, lens.streamAspect)
        } else {
            Projector.focalForFov(size.width, size.height, 60f)
        }
        val projector = Projector(matrix, size.width, size.height, baseFocal * s.scale)
        // The sensor's "north" is magnetic north; rotate true-north vectors into that frame, plus the user's trim.
        val toSensor = u.declinationDeg + s.headingOffsetDeg
        val aim = projector.aim()
        out.aimTrueDeg = aim.first + toSensor
        out.aimElevDeg = aim.second

        drawHorizon(projector, toSensor, measurer)

        val frame = EnuFrame(GeoPoint(u.lat, u.lon, u.heightM))
        val now = System.currentTimeMillis()
        val rangeM = s.rangeNm * NM_TO_M
        val items = vm.traffic.asSequence()
            .filter { s.showGround || !it.onGround }
            .mapNotNull { ac ->
                val enu = frame.toEnu(ac.positionAt(now, u.heightM, u.geoidSepM))
                if (enu.groundDistM > rangeM) null else Projected(ac, enu, projector.project(enu.rotatedBearing(toSensor)))
            }
            .sortedByDescending { it.enu.rangeM } // far first, so near ones draw on top
            .toList()
        out.items = items

        val selected = vm.selectedHex
        val onScreen = items.filter { it.sp.onScreen }
        val labelled = onScreen.sortedBy { it.enu.rangeM }.take(MAX_LABELS).map { it.ac.hex }.toHashSet()
        for (p in onScreen) {
            drawAircraft(p, p.ac.hex == selected, p.ac.hex in labelled || p.ac.hex == selected, rangeM, measurer)
        }
        val offScreen = items.filter { !it.sp.onScreen }
        val arrows = (offScreen.sortedBy { it.enu.rangeM }.take(MAX_EDGE_ARROWS) +
            offScreen.filter { it.ac.hex == selected }).distinctBy { it.ac.hex }
        for (p in arrows) drawEdgeArrow(p, p.ac.hex == selected, measurer)
    }
}

private val labelStyle = TextStyle(
    color = Color.White, fontSize = 12.sp, lineHeight = 14.sp,
    shadow = Shadow(Color.Black, Offset(1f, 1f), 3f),
)
private val labelStyleBold = labelStyle.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp)

private fun colorFor(ac: Aircraft, selected: Boolean): Color = when {
    selected -> Highlight
    ac.emergency != null || ac.squawk?.let { it in EMERGENCY_SQUAWKS } == true -> Alert
    ac.military -> Military
    else -> Sky
}

private fun DrawScope.drawAircraft(p: Projected, selected: Boolean, withLabel: Boolean, rangeM: Double, tm: TextMeasurer) {
    val c = Offset(p.sp.x, p.sp.y)
    val near = (1.0 - (p.enu.groundDistM / rangeM)).coerceIn(0.0, 1.0).toFloat()
    val r = (5f + 9f * near) * density
    val belowHorizon = p.enu.elevationDeg < 0
    val color = colorFor(p.ac, selected).copy(alpha = if (belowHorizon) 0.45f else 1f)

    drawCircle(Color.Black.copy(alpha = 0.35f), r + 2 * density, c)
    drawCircle(color, r, c, style = Stroke(width = 2.5f * density))
    drawCircle(color, r * 0.35f, c)
    if (selected) drawCircle(Highlight, r + 7 * density, c, style = Stroke(width = 1.5f * density))

    if (!withLabel) return
    val line1 = p.ac.label
    val line2 = buildString {
        append(if (p.ac.onGround) "ground" else Fmt.alt(p.ac.displayAltFt))
        append(" · ")
        append(Fmt.distNm(p.enu.groundDistM))
    }
    val t1 = tm.measure(line1, labelStyleBold)
    val t2 = tm.measure(line2, labelStyle)
    val w = maxOf(t1.size.width, t2.size.width).toFloat()
    val h = (t1.size.height + t2.size.height).toFloat()
    val pad = 4 * density
    val left = (c.x + r + 6 * density).coerceAtMost(size.width - w - pad)
    val top = c.y - h / 2
    drawRoundRect(
        Color.Black.copy(alpha = if (selected) 0.6f else 0.4f),
        topLeft = Offset(left - pad, top - pad), size = Size(w + 2 * pad, h + 2 * pad),
        cornerRadius = CornerRadius(6 * density),
    )
    drawText(t1, color = if (selected) Highlight else Color.White, topLeft = Offset(left, top))
    drawText(t2, topLeft = Offset(left, top + t1.size.height))
}

private fun DrawScope.drawEdgeArrow(p: Projected, selected: Boolean, tm: TextMeasurer) {
    val inset = 28 * density
    val cx = size.width / 2; val cy = size.height / 2
    val dx = cos(p.sp.edgeAngle); val dy = -sin(p.sp.edgeAngle)
    val tx = if (abs(dx) < 1e-4f) Float.MAX_VALUE else (cx - inset) / abs(dx)
    val ty = if (abs(dy) < 1e-4f) Float.MAX_VALUE else (cy - inset) / abs(dy)
    val t = min(tx, ty)
    val tip = Offset(cx + dx * t, cy + dy * t)
    val dir = Offset(dx, dy)
    val normal = Offset(-dy, dx)
    val len = (if (selected) 18f else 12f) * density
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        val back = tip - dir * len
        lineTo(back.x + normal.x * len * 0.55f, back.y + normal.y * len * 0.55f)
        lineTo(back.x - normal.x * len * 0.55f, back.y - normal.y * len * 0.55f)
        close()
    }
    val color = colorFor(p.ac, selected).copy(alpha = if (selected) 1f else 0.7f)
    drawPath(path, color)
    if (selected) {
        val label = tm.measure("${p.ac.label} · ${Fmt.distNm(p.enu.groundDistM)}", labelStyleBold)
        val pos = tip - dir * (len + 10 * density)
        val left = (pos.x - label.size.width / 2).coerceIn(4 * density, size.width - label.size.width - 4 * density)
        val top = (pos.y - label.size.height / 2).coerceIn(4 * density, size.height - label.size.height - 4 * density)
        drawText(label, color = Highlight, topLeft = Offset(left, top))
    }
}

/** Horizon line with compass points, so the user can see the overlay is lined up with the world. */
private fun DrawScope.drawHorizon(projector: Projector, toSensor: Double, tm: TextMeasurer) {
    val color = Color.White.copy(alpha = 0.35f)
    var prev: ScreenPoint? = null
    var b = 0
    while (b <= 360) {
        val rad = Math.toRadians(b.toDouble())
        val sp = projector.project(Enu(sin(rad) * 1e4, cos(rad) * 1e4, 0.0).rotatedBearing(toSensor))
        val pv = prev
        if (pv != null && !pv.x.isNaN() && !sp.x.isNaN() &&
            abs(pv.x - sp.x) < size.width * 2 && abs(pv.y - sp.y) < size.height * 2
        ) {
            drawLine(color, Offset(pv.x, pv.y), Offset(sp.x, sp.y), strokeWidth = 1.5f * density)
        }
        if (b % 45 == 0 && b < 360 && sp.onScreen) {
            val name = Fmt.cardinal(b.toDouble())
            val t = tm.measure(name, labelStyleBold)
            drawLine(color, Offset(sp.x, sp.y - 6 * density), Offset(sp.x, sp.y + 6 * density), strokeWidth = 2f * density)
            drawText(t, color = Color.White.copy(alpha = 0.8f), topLeft = Offset(sp.x - t.size.width / 2, sp.y + 8 * density))
        }
        prev = sp
        b += 5
    }
}
