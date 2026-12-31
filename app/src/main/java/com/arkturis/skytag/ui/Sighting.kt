package com.arkturis.skytag.ui

import android.graphics.Bitmap
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.arkturis.skytag.Settings
import com.arkturis.skytag.camera.PreviewReader
import com.arkturis.skytag.sensors.OrientationTracker
import com.arkturis.skytag.geo.Astro
import com.arkturis.skytag.geo.Calibration
import com.arkturis.skytag.geo.Enu
import com.arkturis.skytag.geo.BrightSpots
import com.arkturis.skytag.geo.Platform
import com.arkturis.skytag.geo.Projector
import com.arkturis.skytag.geo.SkyLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Compass calibration by sighting the Sun or Moon. The app draws the body where the compass says it
 * should be, at its true size and (for the Moon) phase, looks for the real one in the camera picture and moves the marker
 * onto it. You check it and press SET, or drag the marker yourself if it picked the wrong thing. A second sighting with the body near the top or bottom edge sets the scale.
 */
class SightingSession(start: Astro.Body, val before: Settings) {
    enum class Step { HEADING, SCALE, DONE }

    var body by mutableStateOf(start)
    var step by mutableStateOf(Step.HEADING)
    /** How far the user has dragged the marker from its predicted spot, in pixels. */
    var drag by mutableStateOf(Offset.Zero)
    var message by mutableStateOf<String?>(null)
    /** The marker is on a bright spot the app found. */
    var locked by mutableStateOf(false)
    /** The user has dragged the marker, so the app leaves it alone. */
    var byHand by mutableStateOf(false)
    /** The gyro platform's alignment before this sighting moved it, to put back on CANCEL. */
    var platformBefore: Platform.Snapshot? = null
    /** This sighting aligned the gyro platform (rather than only trimming the compass). */
    var alignedPlatform by mutableStateOf(false)

    fun dragBy(delta: Offset) { drag += delta; byHand = true; locked = false }

    /** Back to looking for the body, for a new step or the other body. */
    fun restart() { drag = Offset.Zero; message = null; locked = false; byHand = false }
}

/** Width the camera picture is shrunk to before looking for the sun or moon. */
private const val SEARCH_WIDTH = 360

/** Keeps the marker on the real sun or moon, several times a second, until the user drags it or finishes. */
@Composable
fun AutoLock(session: SightingSession, frame: OverlayFrame, reader: PreviewReader) {
    val view = LocalView.current
    LaunchedEffect(session, session.body, session.step, session.byHand) {
        if (session.byHand || session.step == SightingSession.Step.DONE) return@LaunchedEffect
        val lock = SkyLock()
        while (true) {
            delay(200)
            val sf = frame.sight?.takeIf { it.sight.body == session.body && it.sight.elevationDeg >= 1.0 }
            val at = sf?.predicted
            val picture = if (at != null) reader.picture() else null
            if (sf == null || at == null || picture == null) { lock.reset(); session.locked = false; continue }
            val spots = withContext(Dispatchers.Default) {
                val h = (picture.height * SEARCH_WIDTH / picture.width).coerceAtLeast(1)
                val small = Bitmap.createScaledBitmap(picture, SEARCH_WIDTH, h, true)
                val px = IntArray(SEARCH_WIDTH * h)
                small.getPixels(px, 0, SEARCH_WIDTH, 0, 0, SEARCH_WIDTH, h)
                small.recycle(); picture.recycle()
                BrightSpots.find(px, SEARCH_WIDTH, h).map { it.copy(x = it.x * sf.width / SEARCH_WIDTH, y = it.y * sf.height / h) }
            }
            val hit = lock.offer(spots, sf.projector, at.x, at.y, compassSet = session.step == SightingSession.Step.SCALE)
            if (hit != null) {
                session.drag = Offset(hit.x, hit.y) - at
                if (!session.locked) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            session.locked = hit != null
        }
    }
}

/** What the overlay last drew for a sighting, so a SET press can be turned into corrections. */
class SightFrame(
    val sight: Astro.Sighting,
    /** Screen point where the body is drawn before dragging (null when it's behind the camera). */
    val predicted: Offset?,
    val projector: Projector,
    val declinationDeg: Double,
    /** What was added to true bearings to draw this frame (see OrientationTracker.toSensorDeg). */
    val toSensorDeg: Double,
    val width: Float,
    val height: Float,
)

/** Draws the sighting marker: true-size disc with phase, a ring to find it by, and a centre crosshair. */
fun DrawScope.drawSighting(
    session: SightingSession, sf: SightFrame, sunDir: Enu?, toSensor: Double, pxPerDeg: Float,
    c: PfdColors, tm: TextMeasurer,
) {
    // Crosshair at the centre while sighting, on every skin.
    val cx = size.width / 2; val cy = size.height / 2; val arm = 14 * density
    for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
        drawLine(c.boresight, Offset(cx + dx * 5 * density, cy + dy * 5 * density), Offset(cx + dx * arm, cy + dy * arm), strokeWidth = 1.5f * density)
    }
    val p0 = sf.predicted
    val col = c.selected
    val name = if (sf.sight.body == Astro.Body.SUN) "SUN" else "MOON"
    if (p0 == null || p0.x.isNaN()) {
        val t = tm.measure("$name IS BEHIND YOU", monoText(13, c.advisory))
        drawText(t, topLeft = Offset(cx - t.size.width / 2, cy + 30 * density))
        return
    }
    val p = p0 + session.drag
    val onScreen = p.x in 0f..size.width && p.y in 0f..size.height
    if (!onScreen) {
        // Arrow at the edge pointing toward the body.
        val ang = atan2((p.y - cy).toDouble(), (p.x - cx).toDouble())
        val ex = (cx + cos(ang) * (size.width / 2 - 40 * density)).toFloat()
        val ey = (cy + sin(ang) * (size.height / 2 - 60 * density)).toFloat()
        rotate(Math.toDegrees(ang).toFloat(), Offset(ex, ey)) {
            val path = Path().apply {
                moveTo(ex + 16 * density, ey); lineTo(ex - 8 * density, ey - 11 * density); lineTo(ex - 8 * density, ey + 11 * density); close()
            }
            drawPath(path, col)
        }
        val t = tm.measure(name, monoText(12, col))
        drawText(t, topLeft = Offset(ex - t.size.width / 2, ey + 14 * density))
        return
    }
    if (session.step == SightingSession.Step.SCALE) drawScaleTargets(p, name, c, tm)
    drawBody(p, p0, sf.sight, sunDir, toSensor, sf.projector, pxPerDeg, col, ring = 22 * density, label = if (session.locked) "$name LOCKED" else name, labelSize = 11, tm = tm)
}

/** Where to put the body for the scale sighting, as a fraction of half the screen height from centre. */
const val SCALE_TARGET_FRAC = 0.7f

/**
 * Two dashed target circles, above and below the centre, for the scale step. The one the marker is in
 * turns green.
 */
private fun DrawScope.drawScaleTargets(marker: Offset, name: String, c: PfdColors, tm: TextMeasurer) {
    val cx = size.width / 2; val cy = size.height / 2
    val r = 30 * density
    val dash = PathEffect.dashPathEffect(floatArrayOf(7 * density, 5 * density))
    for (sgn in listOf(-1f, 1f)) {
        val ctr = Offset(cx, cy + sgn * SCALE_TARGET_FRAC * size.height / 2)
        val on = (marker - ctr).getDistance() <= r
        val col = if (on) c.value else c.boresight
        drawCircle(Color.Black.copy(alpha = 0.45f), r, ctr, style = Stroke(3.5f * density))
        drawCircle(col, r, ctr, style = Stroke(2f * density, pathEffect = if (on) null else dash))
        drawCircle(col, 2f * density, ctr)
        val t = tm.measure(if (on) "ON TARGET" else "PUT THE $name HERE", monoText(11, col))
        val ty = if (sgn < 0) ctr.y + r + 4 * density else ctr.y - r - 4 * density - t.size.height
        drawText(t, topLeft = Offset(ctr.x - t.size.width / 2, ty))
    }
}

/**
 * The body at its true size (and, for the Moon, phase and tilt) at [p], with a finder ring and label.
 * [p0] is where the body itself projects, used to orient the Moon's lit side.
 */
fun DrawScope.drawBody(
    p: Offset, p0: Offset, sight: Astro.Sighting, sunDir: Enu?, toSensor: Double, projector: Projector,
    pxPerDeg: Float, col: Color, ring: Float, label: String, labelSize: Int, tm: TextMeasurer,
) {
    val r = max((sight.diameterDeg / 2 * pxPerDeg).toFloat(), 1.5f * density)
    if (sight.body == Astro.Body.MOON) {
        drawPhase(p, r, sight.illuminated, brightLimbAngle(sight, projector, sunDir, toSensor, p0), col)
    } else {
        drawCircle(col, r, p)
    }
    drawCircle(Color.Black.copy(alpha = 0.45f), ring, p, style = Stroke(3.5f * density))
    drawCircle(col, ring, p, style = Stroke(1.5f * density))
    for ((dx, dy) in listOf(1f to 0f, -1f to 0f, 0f to 1f, 0f to -1f)) {
        drawLine(col, Offset(p.x + dx * (ring + 3 * density), p.y + dy * (ring + 3 * density)), Offset(p.x + dx * (ring + 10 * density), p.y + dy * (ring + 10 * density)), strokeWidth = 1.5f * density)
    }
    val t = tm.measure(label, monoText(labelSize, col))
    drawText(t, topLeft = Offset(p.x + ring + 6 * density, p.y - ring - t.size.height / 2))
}

/**
 * Sun and Moon in the main view (Setup → SHOW SUN AND MOON), drawn where the compass puts them. If the
 * marker isn't on the real disc, the compass needs calibrating, and aircraft labels will be off by the
 * same amount.
 */
fun DrawScope.drawSkyBodies(
    nowMs: Long, lat: Double, lon: Double, heightM: Double, projector: Projector, toSensor: Double,
    pxPerDeg: Float, c: PfdColors, tm: TextMeasurer,
) {
    val sun = Astro.sight(Astro.Body.SUN, nowMs, lat, lon, heightM)
    val moon = Astro.sight(Astro.Body.MOON, nowMs, lat, lon, heightM)
    for (b in listOf(sun, moon)) {
        if (b.elevationDeg < -1.0) continue
        val sp = projector.project(b.dir.rotatedBearing(toSensor))
        if (!sp.onScreen) continue
        val at = Offset(sp.x, sp.y)
        val isSun = b.body == Astro.Body.SUN
        drawBody(
            at, at, b, if (isSun) null else sun.dir, toSensor, projector, pxPerDeg,
            col = if (isSun) c.advisory else c.text, ring = 14 * density,
            label = if (isSun) "SUN" else "MOON", labelSize = 10, tm = tm,
        )
    }
}

/** Screen angle (radians, from +x toward +y down) from the Moon toward the Sun along the sky. */
private fun brightLimbAngle(sight: Astro.Sighting, projector: Projector, sunDir: Enu?, toSensor: Double, moonPx: Offset): Float {
    if (sunDir == null) return 0f
    val m = sight.dir
    val dot = m.e * sunDir.e + m.n * sunDir.n + m.u * sunDir.u
    var pe = sunDir.e - dot * m.e; var pn = sunDir.n - dot * m.n; var pu = sunDir.u - dot * m.u
    val len = sqrt(pe * pe + pn * pn + pu * pu)
    if (len < 1e-9) return 0f
    pe /= len; pn /= len; pu /= len
    val step = 0.01
    val near = Enu(m.e + step * pe, m.n + step * pn, m.u + step * pu).rotatedBearing(toSensor)
    val sp = projector.project(near)
    if (sp.x.isNaN()) return 0f
    return atan2(sp.y - moonPx.y, sp.x - moonPx.x)
}

/** Moon disc: dim full disc, lit part toward [limbAngle] (screen radians), terminator as a half-ellipse. */
fun DrawScope.drawPhase(center: Offset, r: Float, illuminated: Double, limbAngle: Float, lit: Color) {
    drawCircle(lit.copy(alpha = 0.25f), r, center)
    // In local coordinates the bright limb faces +x. Terminator half-width: + for a crescent, − for gibbous.
    val w = (r * (1 - 2 * illuminated)).toFloat()
    val n = 24
    val pts = ArrayList<Offset>(2 * n + 2)
    for (i in 0..n) {   // bright limb: half circle through +x, top to bottom
        val t = -Math.PI / 2 + Math.PI * i / n
        pts += Offset((r * cos(t)).toFloat(), (r * sin(t)).toFloat())
    }
    for (i in 0..n) {   // terminator, bottom back to top
        val t = Math.PI / 2 - Math.PI * i / n
        pts += Offset((w * cos(t)).toFloat(), (r * sin(t)).toFloat())
    }
    val cosA = cos(limbAngle); val sinA = sin(limbAngle)
    val path = Path()
    pts.forEachIndexed { i, q ->
        val x = center.x + q.x * cosA - q.y * sinA
        val y = center.y + q.x * sinA + q.y * cosA
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    drawPath(path, lit)
}

/** Large phase picture for the panel, so you can check you're looking at the right thing. */
@Composable
private fun BodyIcon(s: Astro.Sighting?, c: PfdColors, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val r = size.minDimension / 2 - 2 * density
        val ctr = Offset(size.width / 2, size.height / 2)
        if (s == null) return@Canvas
        if (s.body == Astro.Body.SUN) {
            drawCircle(c.selected, r * 0.6f, ctr)
            for (k in 0 until 8) {
                val a = k * Math.PI / 4
                drawLine(c.selected, Offset(ctr.x + (r * 0.75f * cos(a)).toFloat(), ctr.y + (r * 0.75f * sin(a)).toFloat()),
                    Offset(ctr.x + (r * cos(a)).toFloat(), ctr.y + (r * sin(a)).toFloat()), strokeWidth = 2f * density)
            }
        } else {
            // In the northern hemisphere a waxing Moon is lit on the right; the sky marker shows the true tilt.
            drawPhase(ctr, r, s.illuminated, if (s.waxing) 0f else Math.PI.toFloat(), c.selected)
        }
    }
}

/** Bottom panel shown instead of the softkeys while sighting. */
@Composable
fun SightingPanel(
    session: SightingSession,
    current: Astro.Sighting?,
    settings: Settings,
    onSet: () -> Unit,
    onSkip: () -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = LocalPfd.current
    Column(
        modifier.fillMaxWidth().padding(6.dp).pfdPanel(c).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BodyIcon(current, c, Modifier.size(40.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val name = if (session.body == Astro.Body.SUN) "SUN" else "MOON"
                Text("SIGHT THE $name", style = pfdText(15, c.target))
                if (current != null) {
                    val az = ((current.azimuthDeg.roundToInt() % 360) + 360) % 360
                    val extra = if (current.body == Astro.Body.MOON) {
                        ", ${(current.illuminated * 100).roundToInt()}% ${if (current.waxing) "waxing" else "waning"}"
                    } else ""
                    Text("Bearing $az°, elevation ${Fmt.elLabel(current.elevationDeg.roundToInt())}°$extra", style = condensedText(12, c.value))
                }
            }
        }
        val below = current != null && current.elevationDeg < 1.0
        val how = when {
            session.locked -> "Locked on. If the marker is on it, press SET or Volume Up."
            session.byHand -> "Drag the marker onto it, hold still, and press SET or Volume Up."
            else -> "SkyTag looks for it and locks on. If it can't, drag the marker onto it."
        }
        val text = when {
            below -> "The ${if (session.body == Astro.Body.SUN) "sun" else "moon"} is below the horizon here. Try the other one."
            session.step == SightingSession.Step.HEADING ->
                "Aim the crosshair at the real ${bodyWord(session)}. $how"
            session.step == SightingSession.Step.SCALE ->
                "Now tilt the phone until the real ${bodyWord(session)} sits in one of the dashed circles. $how Or skip this."
            session.alignedPlatform -> "Done. The platform is aligned to the ${bodyWord(session)} and holds that by gyro, so " +
                "nearby steel won't move it. Scale ${String.format(java.util.Locale.US, "%.2f", settings.scale)}×, saved on this phone."
            else -> "Done. Compass ${String.format(java.util.Locale.US, "%+.0f", settings.headingOffsetDeg)}°, " +
                "scale ${String.format(java.util.Locale.US, "%.2f", settings.scale)}×. Saved on this phone."
        }
        Text(text, style = pfdText(12, c.text, bold = false))
        session.message?.let { Text(it, style = pfdText(12, c.advisory)) }
        if (session.body == Astro.Body.SUN && session.step != SightingSession.Step.DONE) {
            Text("Never look at the sun directly. Aim using the screen only.", style = pfdText(11, c.warning, bold = false))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val k = Modifier.weight(1f)
            if (session.step != SightingSession.Step.DONE) {
                Softkey(if (session.body == Astro.Body.SUN) "MOON" else "SUN", k) { session.body = if (session.body == Astro.Body.SUN) Astro.Body.MOON else Astro.Body.SUN; session.restart() }
                Softkey("SET", k, active = session.locked && !below, enabled = !below, onClick = onSet)
                if (session.step == SightingSession.Step.SCALE) Softkey("SKIP", k, onClick = onSkip)
                Softkey("CANCEL", k, onClick = onCancel)
            } else {
                Softkey("DONE", k, onClick = onDone)
            }
        }
    }
}

private fun bodyWord(s: SightingSession) = if (s.body == Astro.Body.SUN) "sun" else "moon"

/**
 * Applies a SET press. Returns the new settings, or null with [SightingSession.message] explaining
 * why nothing changed.
 */
fun applySighting(session: SightingSession, sf: SightFrame?, settings: Settings, orientation: OrientationTracker? = null): Settings? {
    session.message = null
    val pred = sf?.predicted
    if (sf == null || pred == null || pred.x.isNaN()) {
        session.message = "Point the phone toward the ${bodyWord(session)} first."
        return null
    }
    val placed = pred + session.drag
    return when (session.step) {
        SightingSession.Step.HEADING -> {
            val measured = sf.projector.unproject(placed.x, placed.y).bearingDeg
            if (orientation != null && orientation.hasGyro) return alignPlatform(session, sf, measured, settings, orientation)
            val off = Calibration.headingOffset(sf.sight.azimuthDeg, measured, sf.declinationDeg)
            if (abs(off) > Calibration.MAX_OFFSET_DEG) {
                session.message = "The compass is more than 30° off. Do the figure 8 (see HELP) and try again."
                return null
            }
            session.restart()
            session.step = SightingSession.Step.SCALE
            settings.copy(headingOffsetDeg = off.roundToInt().toFloat())
        }
        SightingSession.Step.SCALE -> {
            val cy = sf.height / 2
            val s = Calibration.scale(settings.scale, pred.y - cy, placed.y - cy, minPx = 0.3f * sf.height / 2)
            when {
                s == null -> { session.message = "Move the ${bodyWord(session)} closer to the top or bottom edge."; null }
                s !in Calibration.MIN_SCALE..Calibration.MAX_SCALE -> {
                    session.message = "That scale (${String.format(java.util.Locale.US, "%.2f", s)}) is out of range. Check the marker is on the ${bodyWord(session)}."
                    null
                }
                else -> {
                    session.restart()
                    session.step = SightingSession.Step.DONE
                    settings.copy(scale = (s * 100).roundToInt() / 100f)
                }
            }
        }
        SightingSession.Step.DONE -> null
    }
}

/**
 * A sighting on a phone with a gyro: the platform turns so the body sits where it really is, however far off the compass
 * was, and the gyros hold it from then on. When the platform was only just aligned by the compass, the sighting also
 * shows how far off the compass read, and that's kept as the compass trim for the next start.
 */
private fun alignPlatform(session: SightingSession, sf: SightFrame, measured: Double, settings: Settings, orientation: OrientationTracker): Settings {
    if (session.platformBefore == null) session.platformBefore = orientation.snapshot()
    val fromCompass = orientation.alignment == Platform.Source.COMPASS &&
        (orientation.alignedAgoMs() ?: Long.MAX_VALUE) < COMPASS_TRIM_WINDOW_MS
    orientation.alignToSky(measured, sf.sight.azimuthDeg)
    session.alignedPlatform = true
    session.restart()
    session.step = SightingSession.Step.SCALE
    if (!fromCompass) return settings
    // The frame was magnetic: what the compass trim would have had to be for this sighting.
    val off = Calibration.headingOffset(sf.sight.azimuthDeg, measured, sf.declinationDeg)
    return if (abs(off) <= Calibration.MAX_OFFSET_DEG) settings.copy(headingOffsetDeg = off.roundToInt().toFloat()) else settings
}

/** Gyro drift since a compass alignment makes it a poor guide to the compass trim after this long. */
private const val COMPASS_TRIM_WINDOW_MS = 10 * 60_000L

/** The body worth sighting right now (sun first), or null when neither is usefully above the horizon. */
fun bodyToSight(nowMs: Long, lat: Double, lon: Double, heightM: Double): Astro.Body? {
    val minEl = 2.0
    if (Astro.sight(Astro.Body.SUN, nowMs, lat, lon, heightM).elevationDeg > minEl) return Astro.Body.SUN
    if (Astro.sight(Astro.Body.MOON, nowMs, lat, lon, heightM).elevationDeg > minEl) return Astro.Body.MOON
    return null
}

/**
 * Asked when the app opens with the sun or moon up (Setup → ASK TO SIGHT WHEN THE APP OPENS).
 * Unticking "Ask me each time" turns the prompt off; Setup turns it back on.
 */
@Composable
fun LaunchSightSheet(body: Astro.Body, onSight: (askAgain: Boolean) -> Unit, onSkip: (askAgain: Boolean) -> Unit) {
    val c = LocalPfd.current
    var askAgain by remember { mutableStateOf(true) }
    val word = if (body == Astro.Body.SUN) "sun" else "moon"
    PfdSheet("Line up with the $word?", { onSkip(askAgain) }) {
        Text(
            "The $word is up. Phone compasses drift, and a quick sighting (about 20 seconds) " +
                "makes the aircraft labels line up with the real aircraft.",
            style = pfdText(13, c.text, bold = false),
        )
        SwitchRow("Ask me each time", askAgain, note = "You can change this any time in Setup.") { askAgain = it }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Softkey("SIGHT NOW", Modifier.weight(1f), active = true) { onSight(askAgain) }
            Softkey("NOT NOW", Modifier.weight(1f)) { onSkip(askAgain) }
        }
    }
}
