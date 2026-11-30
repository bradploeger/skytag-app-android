package com.arkturis.aerospotter.ui

import android.hardware.SensorManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import com.arkturis.aerospotter.SpotterViewModel
import com.arkturis.aerospotter.TrafficStatus
import com.arkturis.aerospotter.camera.CameraPreview
import com.arkturis.aerospotter.camera.LensInfo
import com.arkturis.aerospotter.sensors.LocationTracker
import com.arkturis.aerospotter.sensors.OrientationTracker
import kotlinx.coroutines.delay

@Composable
fun SpotterScreen(
    vm: SpotterViewModel,
    cameraGranted: Boolean,
    preciseLocation: Boolean,
    onRequestCamera: () -> Unit,
) {
    val ctx = LocalContext.current
    val orientation = remember { OrientationTracker(ctx) }
    val location = remember { LocationTracker(ctx) { vm.onLocation(it) } }
    var lens by remember { mutableStateOf<LensInfo?>(null) }
    val frame = remember { OverlayFrame() }
    var showList by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        orientation.start(); location.start(); vm.start()
        onPauseOrDispose { orientation.stop(); location.stop(); vm.stop() }
    }
    // Once the app is fully in the background, drop the position from memory too.
    LifecycleStartEffect(Unit) { onStopOrDispose { vm.forgetLocation() } }

    // Ticks once a second for "updated 3 s ago" and the details panel's live distance.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(1000) } }

    val tapRadiusPx = with(LocalDensity.current) { 40.dp.toPx() }

    Box(Modifier.fillMaxSize().background(if (cameraGranted) Color.Black else Color(0xFF06101C))) {
        if (cameraGranted) CameraPreview(Modifier.fillMaxSize()) { lens = it }

        SkyOverlay(
            vm = vm, orientation = orientation, lens = lens, cameraOn = cameraGranted, out = frame,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val hit = frame.items
                            .filter { it.sp.onScreen }
                            .map { it to (Offset(it.sp.x, it.sp.y) - tap).getDistance() }
                            .filter { it.second <= tapRadiusPx }
                            .minByOrNull { it.second }
                        if (hit != null) vm.selectedHex = hit.first.ac.hex
                    }
                },
        )

        Column(
            Modifier.safeDrawingPadding().fillMaxSize().padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            StatusBar(vm, orientation, frame, preciseLocation, cameraGranted, onRequestCamera, nowMs)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val selected = vm.selectedHex?.let { hex -> vm.traffic.firstOrNull { it.hex == hex } }
                val sel = selected?.let { s -> frame.items.firstOrNull { it.ac.hex == s.hex } }
                if (selected != null) {
                    DetailsCard(selected, sel?.enu, nowMs, onClose = { vm.selectedHex = null })
                } else if (vm.selectedHex != null && vm.status == TrafficStatus.Live) {
                    // Aircraft left the feed (landed, out of range or out of coverage).
                    LaunchedEffect(vm.selectedHex) { vm.selectedHex = null }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { showList = true }, modifier = Modifier.weight(1f)) {
                        Text("Nearby (${frame.items.size})")
                    }
                    FilledTonalButton(onClick = { showSettings = true }, modifier = Modifier.weight(1f)) {
                        Text("Settings")
                    }
                }
            }
        }

        if (showList) {
            NearbySheet(frame.items, vm.selectedHex, onPick = { vm.selectedHex = it; showList = false }, onDismiss = { showList = false })
        }
        if (showSettings) {
            SettingsSheet(vm.settings, onChange = { vm.settings = it }, onDismiss = { showSettings = false })
        }
    }
}

@Composable
private fun StatusBar(
    vm: SpotterViewModel,
    orientation: OrientationTracker,
    frame: OverlayFrame,
    precise: Boolean,
    cameraGranted: Boolean,
    onRequestCamera: () -> Unit,
    nowMs: Long,
) {
    val u = vm.user
    val main = when (vm.status) {
        TrafficStatus.WaitingForLocation -> "Finding your location…"
        TrafficStatus.Loading -> "Loading nearby traffic…"
        TrafficStatus.Live -> {
            val age = ((nowMs - vm.lastUpdateMs) / 1000).coerceAtLeast(0)
            "${frame.items.size} aircraft within ${vm.settings.rangeNm.toInt()} nm · updated ${age}s ago"
        }
        TrafficStatus.Error -> "Can't reach the traffic service. Retrying…"
    }
    val hints = buildList {
        if (!orientation.available) add("This phone has no orientation sensor, so labels can't be aimed.")
        val acc = orientation.headingAccuracyDeg
        if (orientation.accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW || (acc != null && acc > 20f)) {
            add("Compass needs calibrating: move the phone in a figure-8.")
        }
        if (!precise) add("Approximate location only: labels may be off by several degrees.")
        else if (u != null && (u.accuracyM ?: 0f) > 200f) add("Location accuracy is low (±${u.accuracyM?.toInt()} m).")
        if (u != null && !u.hasAltitude) add("No GPS altitude yet: labels may sit a little high or low.")
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Pill(main)
        frame.aimTrueDeg?.let { b ->
            Pill("Facing ${Fmt.cardinal(b)} ${Fmt.deg(b)} · ${Fmt.elev(frame.aimElevDeg ?: 0.0)} up", alpha = 0.35f)
        }
        hints.forEach { Pill(it, color = Highlight) }
        if (!cameraGranted) {
            FilledTonalButton(onClick = onRequestCamera) { Text("Show camera view") }
        }
    }
}

@Composable
private fun Pill(text: String, color: Color = Color.White, alpha: Float = 0.5f) {
    Text(
        text,
        color = color,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .background(Color.Black.copy(alpha = alpha), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}
