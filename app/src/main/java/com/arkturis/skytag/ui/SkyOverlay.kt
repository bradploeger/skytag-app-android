package com.arkturis.skytag.ui

import android.view.Surface
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import com.arkturis.skytag.SpotterViewModel
import com.arkturis.skytag.camera.LensInfo
import com.arkturis.skytag.data.Aircraft
import com.arkturis.skytag.geo.Astro
import com.arkturis.skytag.geo.Enu
import com.arkturis.skytag.geo.TrafficFilter
import com.arkturis.skytag.geo.EnuFrame
import com.arkturis.skytag.geo.GeoPoint
import com.arkturis.skytag.geo.NM_TO_M
import com.arkturis.skytag.geo.Projector
import com.arkturis.skytag.geo.ScreenPoint
import com.arkturis.skytag.sensors.OrientationTracker
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** One aircraft as placed on screen this frame. [enu] is relative to the user, true-north frame. */
class Projected(val ac: Aircraft, val enu: Enu, val sp: ScreenPoint)

/** What the overlay last drew, shared with the tapes, the tap handler and the details window. */
class OverlayFrame {
    /** Aircraft shown on screen: in range, not below the elevation cutoff (unless selected), not your own. */
    @Volatile var items: List<Projected> = emptyList()
    /** Everything in range except your own aircraft, including traffic below the cutoff (for the NRST list). */
    @Volatile var listed: List<Projected> = emptyList()
    /** True azimuth of the screen centre, degrees. */
    @Volatile var aimAzDeg: Double? = null
    /** Elevation of the screen centre, degrees. */
    @Volatile var aimElDeg: Double? = null
    /** Screen pixels per degree near the centre, so the tapes line up with the world. */
    @Volatile var pxPerDeg: Float = 0f
    /** Width of the view in pixels (for the scope's field-of-view wedge). */
    @Volatile var viewWidthPx: Float = 0f
    /** The sun or moon sighting as last drawn (calibration only). */
    @Volatile var sight: SightFrame? = null
    /** Sun and moon above the horizon, for the Vector Scope (Setup → SHOW SUN AND MOON). */
    @Volatile var bodies: List<Astro.Sighting> = emptyList()
}

private const val MAX_LABELS = 25
private const val MAX_EDGE_ARROWS = 5
private const val FORECAST_MIN = 5
private const val FORECAST_STEP_S = 10.0
private val EMERGENCY_SQUAWKS = setOf("7500", "7600", "7700")

/**
 * 1 for very close traffic, 0 at the edge of the selected range. Log-scaled, so the size changes
 * most where it's easy to see (the first few miles) rather than evenly per mile.
 */
fun nearness(distM: Double, rangeM: Double): Float {
    val nm = (distM / NM_TO_M).coerceAtLeast(0.5)
    val range = (rangeM / NM_TO_M).coerceAtLeast(1.0)
    return (1.0 - ln(nm / 0.5) / ln(range / 0.5)).coerceIn(0.0, 1.0).toFloat()
}

fun trafficColor(ac: Aircraft, selected: Boolean, c: PfdColors): Color = when {
    ac.emergency != null || ac.squawk?.let { it in EMERGENCY_SQUAWKS } == true -> c.warning
    selected -> c.selected
    ac.military -> c.special
    else -> c.target
}

@Composable
fun SkyOverlay(
    vm: SpotterViewModel,
    orientation: OrientationTracker,
    lens: LensInfo?,
    cameraOn: Boolean,
    out: OverlayFrame,
    frameTick: State<Long>,
    colors: PfdColors,
    skin: Skin,
    modifier: Modifier = Modifier,
    sighting: SightingSession? = null,
) {
    val view = LocalView.current
    val measurer = rememberTextMeasurer(cacheSize = 256)
    val rot = remember { FloatArray(9) }

    Canvas(modifier) {
        if (frameTick.value < 0L) return@Canvas // reading the tick makes the canvas redraw every frame
        val u = vm.user
        val displayRotation = view.display?.rotation ?: Surface.ROTATION_0
        val matrix = orientation.screenToWorld(displayRotation, rot)
        if (u == null || matrix == null) {
            out.items = emptyList(); out.listed = emptyList(); out.aimAzDeg = null; out.aimElDeg = null; out.sight = null
            return@Canvas
        }
        val s = vm.settings
        val baseFocal = if (cameraOn && lens != null) {
            Projector.focalForPreview(size.width, size.height, lens.focalMm, lens.sensorLongMm, lens.streamAspect)
        } else {
            Projector.focalForFov(size.width, size.height, 60f)
        }
        val focal = baseFocal * s.scale
        val projector = Projector(matrix, size.width, size.height, focal)
        // The sensor's "north" is magnetic north; rotate true-north vectors into that frame, plus the user's trim.
        val toSensor = u.declinationDeg + s.headingOffsetDeg
        val aim = projector.aim()
        out.aimAzDeg = ((aim.first + toSensor) % 360 + 360) % 360
        out.aimElDeg = aim.second
        out.pxPerDeg = (focal * Math.PI / 180).toFloat()
        out.viewWidthPx = size.width

        drawHorizon(projector, toSensor, colors)
        out.bodies = if (s.showSunMoon) {
            val t = System.currentTimeMillis()
            listOf(Astro.Body.SUN, Astro.Body.MOON)
                .map { Astro.sight(it, t, u.lat, u.lon, u.heightM) }
                .filter { it.elevationDeg >= -1.0 }
        } else emptyList()
        if (sighting == null) {
            out.sight = null
            if (s.showSunMoon) drawSkyBodies(System.currentTimeMillis(), u.lat, u.lon, u.heightM, projector, toSensor, out.pxPerDeg, colors, measurer)
        }
        when (skin) {
            Skin.PFD -> drawBoresight(colors)
            Skin.SCOPE -> Unit  // no centre reticle on the scope skin
            Skin.MINIMAL -> drawMinimalCross(colors)
        }

        val frame = EnuFrame(GeoPoint(u.lat, u.lon, u.heightM))
        val now = System.currentTimeMillis()
        val rangeM = s.rangeNm * NM_TO_M
        val selected = vm.selectedHex
        val listed = vm.traffic.asSequence()
            .filter { s.showGround || !it.onGround }
            .mapNotNull { ac ->
                val enu = frame.toEnu(ac.positionAt(now, u.heightM, u.geoidSepM))
                when {
                    enu.groundDistM > rangeM -> null
                    TrafficFilter.isOwnAircraft(enu, u.speedMps) -> null   // the plane you're on
                    else -> Projected(ac, enu, projector.project(enu.rotatedBearing(toSensor)))
                }
            }
            .sortedByDescending { it.enu.rangeM } // far first, so near ones draw on top
            .toList()
        // Traffic low in the sky is usually hidden by buildings and trees: leave it off unless it's selected.
        val minEl = s.minElevationDeg.toDouble()
        val items = listed.filter { !TrafficFilter.belowCutoff(it.enu, minEl) || it.ac.hex == selected }
        out.listed = listed
        out.items = items

        // Where the selected aircraft is expected to fly in the next 5 minutes, under the brackets.
        items.firstOrNull { it.ac.hex == selected }?.let { p ->
            val ahead = p.ac.pathAhead(now, u.heightM, u.geoidSepM, aheadS = FORECAST_MIN * 60.0, stepS = FORECAST_STEP_S)
                .map { projector.project(frame.toEnu(it).rotatedBearing(toSensor)) }
            drawForecast(ahead, trafficColor(p.ac, true, colors), colors, measurer)
        }
        val onScreen = items.filter { it.sp.onScreen }
        val labelled = onScreen.sortedBy { it.enu.rangeM }.take(MAX_LABELS).map { it.ac.hex }.toHashSet()
        for (p in onScreen) {
            val isSel = p.ac.hex == selected
            if (!isSel) drawSkinTarget(skin, p, false, p.ac.hex in labelled, rangeM, colors, measurer)
        }
        // Selected target last, on top of everything.
        onScreen.firstOrNull { it.ac.hex == selected }?.let { drawSkinTarget(skin, it, true, true, rangeM, colors, measurer) }

        val offScreen = items.filter { !it.sp.onScreen }
        val arrows = (offScreen.sortedBy { it.enu.rangeM }.take(MAX_EDGE_ARROWS) +
            offScreen.filter { it.ac.hex == selected }).distinctBy { it.ac.hex }
        for (p in arrows) drawEdgeArrow(p, p.ac.hex == selected, colors, measurer)

        if (sighting != null) {
            val body = Astro.sight(sighting.body, now, u.lat, u.lon, u.heightM)
            val sun = if (sighting.body == Astro.Body.MOON) Astro.sight(Astro.Body.SUN, now, u.lat, u.lon, u.heightM).dir else null
            val sp = projector.project(body.dir.rotatedBearing(toSensor))
            val sf = SightFrame(
                body, if (sp.x.isNaN()) null else Offset(sp.x, sp.y), projector, u.declinationDeg, size.width, size.height,
            )
            out.sight = sf
            drawSighting(sighting, sf, sun, toSensor, out.pxPerDeg, colors, measurer)
        }
    }
}

/** Dashed line through [pts] (one every [FORECAST_STEP_S] seconds, starting at the aircraft), with a dot and label each minute. */
private fun DrawScope.drawForecast(pts: List<ScreenPoint>, color: Color, c: PfdColors, tm: TextMeasurer) {
    if (pts.size < 2) return
    // Points behind the camera have no place on screen, and those far off to the side blow up: leave gaps there.
    fun drawable(p: ScreenPoint) = !p.x.isNaN() && abs(p.x) < size.width * 4 && abs(p.y) < size.height * 4
    val line = Path()
    var pen = false
    for (p in pts) {
        if (!drawable(p)) { pen = false; continue }
        if (pen) line.lineTo(p.x, p.y) else line.moveTo(p.x, p.y)
        pen = true
    }
    val dash = PathEffect.dashPathEffect(floatArrayOf(10f * density, 7f * density))
    drawPath(line, Color.Black.copy(alpha = 0.45f), style = Stroke(width = 5f * density, pathEffect = dash))
    drawPath(line, color, style = Stroke(width = 2.6f * density, pathEffect = dash))

    val perMinute = (60 / FORECAST_STEP_S).toInt()
    var last: Offset? = null
    for (m in 1..FORECAST_MIN) {
        val p = pts.getOrNull(m * perMinute) ?: break
        if (!p.onScreen) continue
        val at = Offset(p.x, p.y)
        drawCircle(Color.Black.copy(alpha = 0.5f), 5f * density, at)
        drawCircle(color, 3.5f * density, at)
        // Far-off traffic covers little sky in 5 minutes: skip labels that would pile up.
        if (last != null && (at - last).getDistance() < 34f * density) continue
        val t = tm.measure("+${m}M", pfdText(11, c.text))
        val left = (at.x + 8f * density).coerceAtMost(size.width - t.size.width)
        val top = (at.y - t.size.height - 3f * density).coerceIn(0f, (size.height - t.size.height).coerceAtLeast(0f))
        drawRect(Color.Black.copy(alpha = 0.45f), Offset(left - 2f * density, top), Size(t.size.width + 4f * density, t.size.height.toFloat()))
        drawText(t, topLeft = Offset(left, top))
        last = at
    }
}

/** Corner brackets around the target, sized by distance, with a three-line data tag beside them. */
private fun DrawScope.drawSkinTarget(
    skin: Skin, p: Projected, selected: Boolean, withLabel: Boolean, rangeM: Double, c: PfdColors, tm: TextMeasurer,
) {
    if (skin == Skin.SCOPE) drawScopeTarget(p, selected, withLabel, nearness(p.enu.groundDistM, rangeM), c, tm)
    else drawTarget(p, selected, withLabel, rangeM, c, tm)
}

/** Minimal skin's centre mark: a small open cross. */
private fun DrawScope.drawMinimalCross(c: PfdColors) {
    val cx = size.width / 2; val cy = size.height / 2
    for ((col, w) in listOf(Color.Black.copy(alpha = 0.45f) to 4f, c.boresight to 2f)) {
        drawLine(col, Offset(cx - 14 * density, cy), Offset(cx - 5 * density, cy), strokeWidth = w * density)
        drawLine(col, Offset(cx + 5 * density, cy), Offset(cx + 14 * density, cy), strokeWidth = w * density)
        drawLine(col, Offset(cx, cy - 14 * density), Offset(cx, cy - 5 * density), strokeWidth = w * density)
        drawLine(col, Offset(cx, cy + 5 * density), Offset(cx, cy + 14 * density), strokeWidth = w * density)
    }
}

private fun DrawScope.drawTarget(
    p: Projected, selected: Boolean, withLabel: Boolean, rangeM: Double, c: PfdColors, tm: TextMeasurer,
) {
    val near = nearness(p.enu.groundDistM, rangeM)
    val center = Offset(p.sp.x, p.sp.y)
    val half = (11f + 27f * near) * density // bracket half-width: 11 dp far → 38 dp close
    val corner = half * 0.45f
    val stroke = (1.6f + 1.4f * near + if (selected) 1f else 0f) * density
    val below = p.enu.elevationDeg < 0
    val color = trafficColor(p.ac, selected, c).copy(alpha = if (below) 0.5f else 1f)

    // Dark under-stroke so brackets stay visible against bright sky.
    drawBrackets(center, half, corner, stroke + 2f * density, Color.Black.copy(alpha = 0.45f))
    drawBrackets(center, half, corner, stroke, color)
    if (selected) {
        // A small diamond in the middle marks the locked target, like a waypoint bug.
        val d = 3.5f * density
        drawPath(
            Path().apply {
                moveTo(center.x, center.y - d); lineTo(center.x + d, center.y)
                lineTo(center.x, center.y + d); lineTo(center.x - d, center.y); close()
            },
            color,
        )
    }
    if (!withLabel) return

    // Tag text: 10 sp far → 15 sp close, in whole sizes so the text measurer's cache stays useful.
    val big = (11 + (5 * near).roundToInt())
    val small = big - 2
    val ident = p.ac.label
    val alt = if (p.ac.onGround) "GND" else Fmt.altShort(p.ac.displayAltFt) + Fmt.trendArrow(p.ac.verticalRateFpm)
    val dist = Fmt.distShort(p.enu.groundDistM)
    val t1 = tm.measure(ident, pfdText(big, color))
    val t2 = tm.measure(alt, pfdText(small, c.text))
    val t3 = tm.measure(dist, pfdText(small, c.value))
    val w = maxOf(t1.size.width, t2.size.width, t3.size.width).toFloat()
    val h = (t1.size.height + t2.size.height + t3.size.height).toFloat()
    val pad = 3f * density
    val gap = 5f * density
    // Keep tags clear of the elevation tape on the right (62 dp wide + margins).
    val rightLimit = size.width - 76f * density
    val rightSide = center.x + half + gap + w + 2 * pad <= rightLimit || center.x < size.width / 2
    val left = if (rightSide) center.x + half + gap + pad else center.x - half - gap - pad - w
    val top = (center.y - h / 2).coerceIn(pad, size.height - h - pad)

    drawRect(
        Color.Black.copy(alpha = if (selected) 0.7f else 0.45f),
        topLeft = Offset(left - pad, top - pad), size = Size(w + 2 * pad, h + 2 * pad),
    )
    if (selected) {
        drawRect(color, topLeft = Offset(left - pad, top - pad), size = Size(w + 2 * pad, h + 2 * pad), style = Stroke(1f * density))
    }
    drawText(t1, topLeft = Offset(left, top))
    drawText(t2, topLeft = Offset(left, top + t1.size.height))
    drawText(t3, topLeft = Offset(left, top + t1.size.height + t2.size.height))
}

private fun DrawScope.drawBrackets(c: Offset, half: Float, corner: Float, stroke: Float, color: Color) {
    val l = c.x - half; val r = c.x + half; val t = c.y - half; val b = c.y + half
    val path = Path().apply {
        moveTo(l, t + corner); lineTo(l, t); lineTo(l + corner, t)
        moveTo(r - corner, t); lineTo(r, t); lineTo(r, t + corner)
        moveTo(r, b - corner); lineTo(r, b); lineTo(r - corner, b)
        moveTo(l + corner, b); lineTo(l, b); lineTo(l, b - corner)
    }
    drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Square))
}

/** Fixed centre symbol, like the G1000's aircraft reference: two wings and a dot. */
private fun DrawScope.drawBoresight(c: PfdColors) {
    val cx = size.width / 2; val cy = size.height / 2
    val w = 3f * density
    val shadow = Color.Black.copy(alpha = 0.5f)
    for ((col, sw) in listOf(shadow to w + 2 * density, c.boresight to w)) {
        drawLine(col, Offset(cx - 34 * density, cy), Offset(cx - 12 * density, cy), strokeWidth = sw)
        drawLine(col, Offset(cx - 12 * density, cy), Offset(cx - 12 * density, cy + 7 * density), strokeWidth = sw)
        drawLine(col, Offset(cx + 34 * density, cy), Offset(cx + 12 * density, cy), strokeWidth = sw)
        drawLine(col, Offset(cx + 12 * density, cy), Offset(cx + 12 * density, cy + 7 * density), strokeWidth = sw)
    }
    drawCircle(shadow, 3.5f * density, Offset(cx, cy))
    drawCircle(c.boresight, 2.5f * density, Offset(cx, cy))
}

private fun DrawScope.drawEdgeArrow(p: Projected, selected: Boolean, c: PfdColors, tm: TextMeasurer) {
    val inset = 30 * density
    val cx = size.width / 2; val cy = size.height / 2
    val dx = cos(p.sp.edgeAngle); val dy = -sin(p.sp.edgeAngle)
    val tx = if (abs(dx) < 1e-4f) Float.MAX_VALUE else (cx - inset) / abs(dx)
    val ty = if (abs(dy) < 1e-4f) Float.MAX_VALUE else (cy - inset) / abs(dy)
    val t = min(tx, ty)
    val tip = Offset(cx + dx * t, cy + dy * t)
    val dir = Offset(dx, dy)
    val normal = Offset(-dy, dx)
    val len = (if (selected) 18f else 12f) * density
    val color = trafficColor(p.ac, selected, c).copy(alpha = if (selected) 1f else 0.75f)
    // Open chevron, matching the bracket line style.
    val back = tip - dir * len
    val chevron = Path().apply {
        moveTo(back.x + normal.x * len * 0.6f, back.y + normal.y * len * 0.6f)
        lineTo(tip.x, tip.y)
        lineTo(back.x - normal.x * len * 0.6f, back.y - normal.y * len * 0.6f)
    }
    drawPath(chevron, Color.Black.copy(alpha = 0.45f), style = Stroke(width = 5f * density))
    drawPath(chevron, color, style = Stroke(width = (if (selected) 3f else 2.2f) * density))
    if (selected) {
        val label = tm.measure("${p.ac.label} ${Fmt.distShort(p.enu.groundDistM)}", pfdText(13, c.selected))
        val pos = tip - dir * (len + 12 * density)
        val left = (pos.x - label.size.width / 2).coerceIn(4 * density, size.width - label.size.width - 4 * density)
        val top = (pos.y - label.size.height / 2).coerceIn(4 * density, size.height - label.size.height - 4 * density)
        drawRect(Color.Black.copy(alpha = 0.6f), Offset(left - 3 * density, top), Size(label.size.width + 6 * density, label.size.height.toFloat()))
        drawText(label, topLeft = Offset(left, top))
    }
}

/** The true horizon, so the overlay can be seen to line up with the world. */
private fun DrawScope.drawHorizon(projector: Projector, toSensor: Double, c: PfdColors) {
    var prev: ScreenPoint? = null
    var b = 0
    while (b <= 360) {
        val rad = Math.toRadians(b.toDouble())
        val sp = projector.project(Enu(sin(rad) * 1e4, cos(rad) * 1e4, 0.0).rotatedBearing(toSensor))
        val pv = prev
        if (pv != null && !pv.x.isNaN() && !sp.x.isNaN() &&
            abs(pv.x - sp.x) < size.width * 2 && abs(pv.y - sp.y) < size.height * 2
        ) {
            drawLine(c.horizon, Offset(pv.x, pv.y), Offset(sp.x, sp.y), strokeWidth = 1.5f * density)
        }
        prev = sp
        b += 5
    }
}
