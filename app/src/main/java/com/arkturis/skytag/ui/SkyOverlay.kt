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
import com.arkturis.skytag.geo.CloudCheck
import com.arkturis.skytag.geo.Clouds
import com.arkturis.skytag.geo.Haze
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
class Projected(val ac: Aircraft, val enu: Enu, val sp: ScreenPoint, val clouds: CloudCheck? = null) {
    /** Probably above a solid overcast. */
    val hidden: Boolean get() = clouds?.hidden == true
}

/** Added to the label of an aircraft that's grayed out. */
internal const val ABOVE_CLOUDS = "ABOVE CLOUDS"

/** Focal length of the picture in a view this size, in pixels, with the user's scale correction. Without a camera it's 60° wide. */
internal fun focalPx(w: Float, h: Float, lens: LensInfo?, scale: Float) = scale *
    if (lens != null) Projector.focalForPreview(w, h, lens.focalMm, lens.sensorLongMm, lens.streamAspect) else Projector.focalForFov(w, h, 60f)

/** What the overlay last drew, shared with the scope, the tap handler and the details window. */
class OverlayFrame {
    /** Aircraft shown on screen: in range, not below the elevation cutoff (unless selected), not your own. */
    @Volatile var items: List<Projected> = emptyList()
    /** Everything in range except your own aircraft, including traffic below the cutoff (for the contact list). */
    @Volatile var listed: List<Projected> = emptyList()
    /** How many aircraft in range were left out because they're lost in haze. */
    @Volatile var hazed: Int = 0
    /** True azimuth of the screen centre, degrees. */
    @Volatile var aimAzDeg: Double? = null
    /** Elevation of the screen centre, degrees. */
    @Volatile var aimElDeg: Double? = null
    /** Screen pixels per degree near the centre. */
    @Volatile var pxPerDeg: Float = 0f
    /** Width of the view in pixels (for the camera's share of the scope's rim). */
    @Volatile var viewWidthPx: Float = 0f
    /** The part of the view not covered by the panels: from the top left corner to here, in pixels. */
    @Volatile var clearRight: Float = Float.MAX_VALUE
    @Volatile var clearBottom: Float = Float.MAX_VALUE
    /** The sun or moon sighting as last drawn (calibration only). */
    @Volatile var sight: SightFrame? = null
    /** Sun and moon above the horizon, for the scope (Setup → SHOW SUN AND MOON). */
    @Volatile var bodies: List<Astro.Sighting> = emptyList()
}

private const val MAX_LABELS = 25
private const val MAX_EDGE_ARROWS = 5
private const val FORECAST_MIN = 5
private const val FORECAST_STEP_S = 10.0
private val EMERGENCY_SQUAWKS = setOf("7500", "7600", "7700")

private fun isEmergency(ac: Aircraft) = ac.emergency != null || ac.squawk?.let { it in EMERGENCY_SQUAWKS } == true

/**
 * 1 for very close traffic, 0 at the edge of the selected range. Log-scaled, so the size changes
 * most where it's easy to see (the first few miles) rather than evenly per mile.
 */
fun nearness(distM: Double, rangeM: Double): Float {
    val nm = (distM / NM_TO_M).coerceAtLeast(0.5)
    val range = (rangeM / NM_TO_M).coerceAtLeast(1.0)
    return (1.0 - ln(nm / 0.5) / ln(range / 0.5)).coerceIn(0.0, 1.0).toFloat()
}

fun trafficColor(ac: Aircraft, selected: Boolean, c: PfdColors, hidden: Boolean = false): Color = when {
    isEmergency(ac) -> c.warning
    selected -> c.selected
    hidden -> c.muted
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
        val focal = focalPx(size.width, size.height, lens.takeIf { cameraOn }, s.scale)
        val projector = Projector(matrix, size.width, size.height, focal)
        // Rotate true-north vectors into the frame the phone's attitude is in: true north once the platform is aligned by
        // a sighting or a known direction, else magnetic north plus the user's compass trim.
        val toSensor = orientation.toSensorDeg(u.declinationDeg, s.headingOffsetDeg)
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
            Skin.SCOPE -> Unit  // no centre reticle on the scope skin
            Skin.MINIMAL -> drawMinimalCross(colors)
        }

        val me = GeoPoint(u.lat, u.lon, u.heightM)
        val frame = EnuFrame(me)
        val now = System.currentTimeMillis()
        val rangeM = s.rangeNm * NM_TO_M
        val selected = vm.selectedHex
        val reports = if (s.cloudCheck) vm.clouds else emptyList()
        val sat = if (s.cloudCheck) vm.sat else null
        val murk = vm.poorVisibility(now)
        var hazed = 0
        val listed = vm.traffic.asSequence()
            .filter { s.showGround || !it.onGround }
            .mapNotNull { ac ->
                val at = ac.positionAt(now, u.heightM, u.geoidSepM)
                val enu = frame.toEnu(at)
                when {
                    enu.groundDistM > rangeM -> null
                    TrafficFilter.isOwnAircraft(enu, u.speedMps) -> null   // the plane you're on
                    murk != null && Haze.hides(murk, enu) && ac.hex != selected && !isEmergency(ac) -> { hazed++; null }
                    else -> Projected(
                        ac, enu, projector.project(enu.rotatedBearing(toSensor)),
                        if (ac.onGround || ac.displayAltFt == null) null else Clouds.check(me, at, u.geoidSepM, reports, now, sat),
                    )
                }
            }
            .sortedByDescending { it.enu.rangeM } // far first, so near ones draw on top
            .toList()
        // Traffic low in the sky is usually hidden by buildings and trees: leave it off unless it's selected.
        val minEl = s.minElevationDeg.toDouble()
        val items = listed.filter { !TrafficFilter.belowCutoff(it.enu, minEl) || it.ac.hex == selected }
        out.listed = listed
        out.hazed = hazed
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

        // Arrows at the edge toward off-screen traffic. On the Vector Scope skin the scope shows that, but it's hidden while an aircraft is
        // selected, so that one gets an arrow.
        if (sighting == null) {
            val offScreen = items.filter { !it.sp.onScreen }
            val arrows = ((if (skin == Skin.MINIMAL) offScreen.sortedBy { it.enu.rangeM }.take(MAX_EDGE_ARROWS) else emptyList()) +
                offScreen.filter { it.ac.hex == selected }).distinctBy { it.ac.hex }
            for (p in arrows) drawEdgeArrow(p, p.ac.hex == selected, Size(min(size.width, out.clearRight), min(size.height, out.clearBottom)), colors, measurer)
        }

        if (sighting != null) {
            val body = Astro.sight(sighting.body, now, u.lat, u.lon, u.heightM)
            val sun = if (sighting.body == Astro.Body.MOON) Astro.sight(Astro.Body.SUN, now, u.lat, u.lon, u.heightM).dir else null
            val sp = projector.project(body.dir.rotatedBearing(toSensor))
            val sf = SightFrame(
                body, if (sp.x.isNaN()) null else Offset(sp.x, sp.y), projector, u.declinationDeg, toSensor, size.width, size.height,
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
    val minutes = (1..FORECAST_MIN).mapNotNull { m -> pts.getOrNull(m * perMinute)?.takeIf { it.onScreen }?.let { m to Offset(it.x, it.y) } }
    for ((_, at) in minutes) {
        drawCircle(Color.Black.copy(alpha = 0.5f), 5f * density, at)
        drawCircle(color, 3.5f * density, at)
    }
    // Labels go over the dots.
    var last: Offset? = null
    for ((m, at) in minutes) {
        // Far-off traffic covers little sky in 5 minutes: skip labels that would pile up.
        if (last != null && (at - last).getDistance() < 46f * density) continue
        val t = tm.measure("+${m}M", pfdText(11, c.text))
        val left = (at.x + 11f * density).coerceAtMost(size.width - t.size.width - 5f * density)
        val top = (at.y - t.size.height - 3f * density).coerceIn(0f, (size.height - t.size.height).coerceAtLeast(0f))
        drawTag(Offset(left - 5f * density, top), Size(t.size.width + 10f * density, t.size.height.toFloat()), color)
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
    val color = trafficColor(p.ac, selected, c, p.hidden).copy(alpha = if (below) 0.5f else 1f)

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
    val t2 = tm.measure(alt, pfdText(small, if (p.hidden) c.muted else c.text))
    val t3 = tm.measure(dist, pfdText(small, if (p.hidden) c.muted else c.value))
    val t4 = if (p.hidden) tm.measure(ABOVE_CLOUDS, condensedText(small - 1, c.muted)) else null
    val w = maxOf(t1.size.width, t2.size.width, t3.size.width).coerceAtLeast(t4?.size?.width ?: 0).toFloat()
    val h = (t1.size.height + t2.size.height + t3.size.height + (t4?.size?.height ?: 0)).toFloat()
    val pad = 6f * density
    val gap = 4f * density
    val rightLimit = size.width - 8f * density
    val rightSide = center.x + half + gap + w + 2 * pad <= rightLimit || center.x < size.width / 2
    val left = if (rightSide) center.x + half + gap + pad else center.x - half - gap - pad - w
    val top = (center.y - h / 2).coerceIn(pad, size.height - h - pad)

    drawTag(Offset(left - pad, top - pad / 2), Size(w + 2 * pad, h + pad), color, selected)
    drawText(t1, topLeft = Offset(left, top))
    drawText(t2, topLeft = Offset(left, top + t1.size.height))
    drawText(t3, topLeft = Offset(left, top + t1.size.height + t2.size.height))
    if (t4 != null) drawText(t4, topLeft = Offset(left, top + h - t4.size.height))
}

/** Lock brackets: the four corners of a box, cut off like those of the labels and keys. */
internal fun DrawScope.drawBrackets(c: Offset, half: Float, corner: Float, stroke: Float, color: Color) {
    val l = c.x - half; val r = c.x + half; val t = c.y - half; val b = c.y + half
    val cut = corner * 0.5f
    val path = Path().apply {
        moveTo(l, t + corner); lineTo(l, t + cut); lineTo(l + cut, t); lineTo(l + corner, t)
        moveTo(r - corner, t); lineTo(r - cut, t); lineTo(r, t + cut); lineTo(r, t + corner)
        moveTo(r, b - corner); lineTo(r, b - cut); lineTo(r - cut, b); lineTo(r - corner, b)
        moveTo(l + corner, b); lineTo(l + cut, b); lineTo(l, b - cut); lineTo(l, b - corner)
    }
    drawPath(path, color, style = Stroke(width = stroke, cap = StrokeCap.Square))
}

/** [area] is the part of the view, from its top left corner, that the panels leave clear. */
internal fun DrawScope.drawEdgeArrow(p: Projected, selected: Boolean, area: Size, c: PfdColors, tm: TextMeasurer) {
    val inset = 30 * density
    val cx = area.width / 2; val cy = area.height / 2
    val dx = cos(p.sp.edgeAngle); val dy = -sin(p.sp.edgeAngle)
    val tx = if (abs(dx) < 1e-4f) Float.MAX_VALUE else (cx - inset) / abs(dx)
    val ty = if (abs(dy) < 1e-4f) Float.MAX_VALUE else (cy - inset) / abs(dy)
    val t = min(tx, ty)
    val tip = Offset(cx + dx * t, cy + dy * t)
    val dir = Offset(dx, dy)
    val normal = Offset(-dy, dx)
    val len = (if (selected) 18f else 12f) * density
    val color = trafficColor(p.ac, selected, c, p.hidden).copy(alpha = if (selected) 1f else 0.75f)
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
        // Far enough back that the label clears the arrow whichever way it points.
        val pos = tip - dir * (len + 8 * density + abs(dx) * label.size.width / 2 + abs(dy) * label.size.height / 2)
        val left = (pos.x - label.size.width / 2).coerceIn(8 * density, area.width - label.size.width - 8 * density)
        val top = (pos.y - label.size.height / 2).coerceIn(4 * density, area.height - label.size.height - 4 * density)
        drawTag(Offset(left - 6 * density, top - density), Size(label.size.width + 12 * density, label.size.height + 2 * density), color, selected = true)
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
