package com.arkturis.skytag.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.arkturis.skytag.data.Models
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Radians a second: one turn in about 14 seconds, as on the website. */
private const val TURN_RATE = 0.45f
/** How far above the aircraft it's seen from. */
private const val TILT_RAD = 0.42f

/** A slowly turning model of the aircraft's class, drawn in [color]. Drag sideways to turn it. */
@Composable
fun ModelView(shape: String, color: Color, colors: PfdColors, modifier: Modifier = Modifier) {
    val faces = remember(shape) { Models.faces(shape) }
    val reach = remember(shape) { faces.maxOfOrNull { f -> (f.pts.indices step 3).maxOf { hypot(f.pts[it], f.pts[it + 2]) } } ?: 1f }
    var angle by remember { mutableFloatStateOf(0.6f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameMillis { t ->
                if (last != 0L && !dragging) angle += min(t - last, 200L) / 1000f * TURN_RATE
                last = t
            }
            delay(40)   // about 20 times a second is smooth enough at this speed
        }
    }
    val path = remember { Path() }
    Canvas(
        modifier.semantics { contentDescription = "3D model of this kind of aircraft" }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true }, onDragEnd = { dragging = false }, onDragCancel = { dragging = false },
                ) { change, dx -> change.consume(); angle += dx / density * 0.012f }
            },
    ) {
        val ca = cos(angle); val sa = sin(angle); val ct = cos(TILT_RAD); val st = sin(TILT_RAD)
        val scale = min(size.width * 0.47f / reach, size.height * 0.80f / (reach * st * 2))
        val mid = Offset(size.width / 2, size.height * 0.52f)

        // The deck it turns above, like the scope's range rings.
        for (k in listOf(1f, 0.6f)) {
            val rx = reach * scale * k; val ry = rx * st
            drawOval(color.copy(alpha = 0.22f), Offset(mid.x - rx, mid.y + reach * 0.12f * scale - ry), Size(rx * 2, ry * 2), style = Stroke(1f * density))
        }

        class Drawn(val face: Models.Face, val xy: FloatArray, val depth: Float, val light: Float)
        val drawn = ArrayList<Drawn>(faces.size)
        for (f in faces) {
            val n = f.pts.size / 3
            val v = FloatArray(n * 3)   // turned: x right, y up, z toward the viewer
            for (i in 0 until n) {
                val x = f.pts[i * 3]; val y = f.pts[i * 3 + 1]; val z = f.pts[i * 3 + 2]
                val x1 = x * ca + z * sa; val z1 = -x * sa + z * ca
                v[i * 3] = x1; v[i * 3 + 1] = y * ct - z1 * st; v[i * 3 + 2] = y * st + z1 * ct
            }
            val ux = v[3] - v[0]; val uy = v[4] - v[1]; val uz = v[5] - v[2]
            val wx = v[6] - v[0]; val wy = v[7] - v[1]; val wz = v[8] - v[2]
            val nx = uy * wz - uz * wy; val ny = uz * wx - ux * wz; val nz = ux * wy - uy * wx
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len < 1e-9f || nz <= 0f) continue   // facing away
            var depth = 0f
            val xy = FloatArray(n * 2)
            for (i in 0 until n) {
                xy[i * 2] = mid.x + v[i * 3] * scale; xy[i * 2 + 1] = mid.y - v[i * 3 + 1] * scale
                depth += v[i * 3 + 2] / n
            }
            drawn += Drawn(f, xy, depth, 0.30f + 0.45f * max(ny / len, 0f) + 0.25f * (nz / len))
        }
        drawn.sortBy { it.depth }   // far to near
        val dark = Color(0xFF04090F)
        for (d in drawn) {
            path.rewind()
            for (i in 0 until d.xy.size / 2) if (i == 0) path.moveTo(d.xy[0], d.xy[1]) else path.lineTo(d.xy[i * 2], d.xy[i * 2 + 1])
            path.close()
            val amount = when {
                abs(d.face.tone - Models.TONE_GLASS) < 0.05f -> 0.06f
                abs(d.face.tone - Models.TONE_FIN) < 0.05f -> d.light
                else -> d.light * 0.62f
            }
            drawPath(path, lerp(dark, color, amount.coerceIn(0f, 1f)))
            drawPath(path, color.copy(alpha = 0.55f), style = Stroke(0.7f * density, join = StrokeJoin.Round))
        }
    }
}
