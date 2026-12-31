package com.arkturis.skytag.ui

import android.view.HapticFeedbackConstants
import android.view.Surface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.arkturis.skytag.geo.Astro
import com.arkturis.skytag.geo.Platform
import com.arkturis.skytag.sensors.OrientationTracker

/** How the platform is aligned right now, in words, for the align sheet and Setup. */
fun platformStatus(o: OrientationTracker): String {
    val ago = o.alignedAgoMs()?.let { ms ->
        val min = ms / 60_000
        if (min < 1) "just now" else "$min min ago"
    } ?: ""
    return when (o.alignment) {
        Platform.Source.NONE -> "ALIGNING…"
        Platform.Source.COMPASS -> "ALIGNED BY COMPASS $ago".trim().uppercase()
        Platform.Source.DIRECTION -> "ALIGNED BY A KNOWN DIRECTION $ago".trim().uppercase()
        Platform.Source.SKY -> "ALIGNED BY SUN OR MOON $ago".trim().uppercase()
    }
}

/**
 * Aligning the gyro platform: sight the sun or moon, face a known direction, or take the compass once. Offered when the
 * app opens, from Setup, and when the alignment may have been lost.
 *
 * [body] is the sun or moon if one is up to sight, else null. [askAgain] shows the "ask each time" switch when not null.
 */
@Composable
fun AlignSheet(
    orientation: OrientationTracker,
    nowMs: Long,
    body: Astro.Body?,
    askAgain: Boolean?,
    onSight: (askAgain: Boolean) -> Unit,
    onDone: (askAgain: Boolean) -> Unit,
) {
    val c = LocalPfd.current
    val view = LocalView.current
    @Suppress("UNUSED_VARIABLE") val tick = nowMs   // recompose once a second for the status line
    var again by remember { mutableStateOf(askAgain ?: true) }
    var message by remember { mutableStateOf<String?>(null) }
    val warning = when {
        orientation.alignmentLost -> "The sensors were off long enough for Android to restart the gyros, so the platform " +
            "fell back to the compass. Align it again."
        orientation.alignmentSuspect -> "The gyros paused while SkyTag was in the background. Most phones keep their " +
            "alignment through that, but check the sun or moon marker, and realign if it's off."
        else -> null
    }
    PfdSheet("Align the platform", { onDone(again) }) {
        Column(Modifier.fillMaxWidth().pfdPanel(c, highlight = if (warning != null) c.advisory else c.value).padding(10.dp)) {
            Text("PLATFORM", style = pfdText(10, c.text, bold = false))
            Text(platformStatus(orientation), style = pfdText(15, if (warning != null) c.advisory else c.value))
            if (warning != null) Text(warning, style = pfdText(12, c.text, bold = false))
        }
        Text(
            "SkyTag holds direction with the phone's gyros. Once it's aligned, nearby steel can't move it, because the " +
                "compass isn't read again.",
            style = pfdText(12, c.text, bold = false),
        )

        Text("SIGHT THE SUN OR MOON", style = pfdText(13, c.value))
        Text(
            if (body != null) "The most accurate: about 20 seconds, lining a marker up with the real one."
            else "Neither is up here right now (or there's no GPS fix or camera yet).",
            style = pfdText(12, c.text, bold = false),
        )
        Softkey(
            if (body == Astro.Body.MOON) "SIGHT THE MOON" else "SIGHT THE SUN", Modifier.fillMaxWidth(),
            active = body != null, enabled = body != null,
        ) { onSight(again) }

        Text("FACE A KNOWN DIRECTION", style = pfdText(13, c.value))
        Text(
            "Point the camera along a direction you know, such as a road or a landmark, or lay the phone flat with its " +
                "top edge pointing that way, then tap it. As good as your direction is.",
            style = pfdText(12, c.text, bold = false),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((label, bearing) in listOf("N" to 0.0, "E" to 90.0, "S" to 180.0, "W" to 270.0)) {
                Softkey(label, Modifier.weight(1f)) {
                    val rotation = view.display?.rotation ?: Surface.ROTATION_0
                    if (orientation.alignToDirection(bearing, rotation)) {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onDone(again)
                    } else {
                        message = "No reading from the gyros yet. Try again in a moment."
                    }
                }
            }
        }
        message?.let { Text(it, style = pfdText(12, c.advisory)) }

        Text("USE THE COMPASS", style = pfdText(13, c.value))
        Text(
            "Takes the compass heading once, then the gyros hold it. Quick, but off by however much the compass is: " +
                "don't use this next to steel.",
            style = pfdText(12, c.text, bold = false),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Softkey("REALIGN TO COMPASS", Modifier.weight(1f)) { orientation.realignToCompass(); onDone(again) }
            if (warning != null) Softkey("KEEP AS IS", Modifier.weight(1f)) { orientation.dismissAlignmentWarning(); onDone(again) }
        }

        Text(
            "Gyros drift slowly, typically a degree or a few in half an hour depending on the phone. If the sun or moon " +
                "marker slides off the real one, align again.",
            style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false),
        )
        if (askAgain != null) SwitchRow("Ask me each time the app opens", again, note = "You can change this any time in Setup.") { again = it }
        Softkey(if (orientation.alignment == Platform.Source.NONE) "LATER" else "CLOSE", Modifier.fillMaxWidth()) { onDone(again) }
    }
}
