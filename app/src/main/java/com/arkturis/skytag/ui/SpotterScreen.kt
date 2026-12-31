package com.arkturis.skytag.ui

import androidx.core.content.ContextCompat
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import android.os.PowerManager
import android.content.IntentFilter
import android.content.Context
import android.content.BroadcastReceiver
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import com.arkturis.skytag.SpotterViewModel
import com.arkturis.skytag.TrafficStatus
import com.arkturis.skytag.ContactPing
import com.arkturis.skytag.ContactWatch
import com.arkturis.skytag.camera.CameraPreview
import com.arkturis.skytag.camera.PreviewReader
import com.arkturis.skytag.geo.Astro
import com.arkturis.skytag.geo.GeoPoint
import com.arkturis.skytag.geo.Platform
import com.arkturis.skytag.geo.TrafficFilter
import com.arkturis.skytag.sensors.LocationTracker
import com.arkturis.skytag.sensors.OrientationTracker
import kotlinx.coroutines.delay

private const val COMPASS_MSG = "COMPASS CAL – TAP FOR HELP"
private const val ALIGN_LOST_MSG = "PLATFORM RESET – TAP TO REALIGN"
private const val ALIGN_CHECK_MSG = "GYROS PAUSED – CHECK ALIGNMENT"

@Composable
fun SpotterScreen(
    vm: SpotterViewModel,
    cameraGranted: Boolean,
    preciseLocation: Boolean,
    onRequestCamera: () -> Unit,
) {
    val ctx = LocalContext.current
    val c = LocalPfd.current
    val orientation = vm.orientation
    val location = remember { LocationTracker(ctx) { vm.onLocation(it) } }
    var lens by vm::lens
    val frame = remember { OverlayFrame() }
    val reader = remember { PreviewReader() }
    var showList by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showCompassHelp by rememberSaveable { mutableStateOf(false) }
    var showAlign by rememberSaveable { mutableStateOf(false) }
    var showWeather by rememberSaveable { mutableStateOf(false) }
    var ask3d by rememberSaveable { mutableStateOf(false) }
    var sighting by vm::sighting   // kept there so turning the phone doesn't end it
    LaunchedEffect(Unit) { sighting?.restart() }   // the marker's place was for the old screen shape
    var launchPrompt by remember { mutableStateOf<Astro.Body?>(null) }
    var launchAlign by remember { mutableStateOf(false) }
    // Once per launch, after saved settings are in. With a gyro: offer to align the platform (sun or moon if one is up,
    // a known direction, or the compass). Without one: offer a sighting if the sun or moon is up.
    val hasFix = vm.user != null
    LaunchedEffect(vm.settingsLoaded, hasFix, cameraGranted) {
        if (vm.launchSightPromptDone || !vm.settingsLoaded) return@LaunchedEffect
        val gyro = orientation.hasGyro
        if (!gyro && (!hasFix || !cameraGranted)) return@LaunchedEffect
        // Give GPS a few seconds so the sun or moon can be offered; a fix arriving restarts this at once.
        if (gyro && !hasFix) delay(6_000)
        vm.launchSightPromptDone = true
        if (!vm.settings.askSightOnLaunch || sighting != null) return@LaunchedEffect
        if (gyro) launchAlign = true
        else vm.user?.let { u -> launchPrompt = bodyToSight(System.currentTimeMillis(), u.lat, u.lon, u.heightM) }
    }
    // The sun or moon worth sighting now, if any (needs a fix and the camera).
    fun sightable(): Astro.Body? = vm.user?.takeIf { cameraGranted }?.let { u -> bodyToSight(System.currentTimeMillis(), u.lat, u.lon, u.heightM) }

    // Low power mode: the setting, or Android's Battery Saver.
    val systemPowerSave = rememberSystemPowerSave()
    val lowPower = vm.settings.lowPower || systemPowerSave
    SideEffect { vm.lowPower = lowPower }

    LifecycleResumeEffect(Unit) {
        vm.start()
        onPauseOrDispose { vm.stop() }
    }
    // In the 3D view the camera is off, and so is the compass unless it's drawing where the phone points.
    val needCompass = !vm.view3d || vm.settings.showViewIn3d
    LifecycleResumeEffect(needCompass) {
        if (needCompass) orientation.start()
        onPauseOrDispose { orientation.stop() }
    }
    LifecycleResumeEffect(lowPower) {
        location.start(lowPower)
        onPauseOrDispose { location.stop() }
    }
    // Once the app is fully in the background, drop the position from memory too.
    LifecycleStartEffect(Unit) { onStopOrDispose { vm.forgetLocation() } }

    // One shared frame clock for the overlay and scope, capped at 15 redraws a second (low power
    // mode too). Redrawing at the display's full rate (up to 120 Hz on many phones) costs a lot of
    // battery for no visible gain, and keeps the display from dropping to a lower refresh rate.
    val frameTick = remember { mutableLongStateOf(0L) }
    val frameIntervalMs = 66L
    LaunchedEffect(frameIntervalMs, vm.view3d) {
        while (!vm.view3d) {
            withFrameMillis { frameTick.longValue = it }
            delay(frameIntervalMs - 10)   // the next frame callback adds up to one refresh on top
        }
    }
    // Slower tick for text fields ("updated 3 s ago", details window).
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(1000) } }

    val ping = remember { ContactPing(ctx.applicationContext) }
    DisposableEffect(Unit) { onDispose { ping.release() } }
    val watch = remember { ContactWatch() }
    LaunchedEffect(nowMs) {
        val s = vm.settings
        // The 3D view stops the overlay, so its list would be out of date.
        if (vm.view3d || sighting != null) return@LaunchedEffect
        // A selected aircraft shows even below the cutoff; picking one isn't an arrival.
        val contacts = frame.items.filter { !TrafficFilter.belowCutoff(it.enu, s.minElevationDeg.toDouble()) }.map { it.ac.hex }
        val new = watch.look(contacts, listOf(s.rangeNm, s.minElevationDeg, s.showGround, vm.poorVisibility(System.currentTimeMillis())), SystemClock.elapsedRealtime())
        if (new) ping.play(s.contactAlert, s.alertLong)
    }

    val tapRadiusPx = with(LocalDensity.current) { 44.dp.toPx() }
    val skin = Skin.byId(vm.settings.skinId)

    if (vm.view3d) {
        Airspace3dScreen(vm, orientation, cameraGranted, lowPower, onClose = { vm.close3d() })
        return
    }

    Box(Modifier.fillMaxSize().background(if (cameraGranted) Color.Black else Color(0xFF070C13))) {
        if (cameraGranted) CameraPreview(Modifier.fillMaxSize(), lowExposure = sighting != null, reader = reader) { lens = it }

        SkyOverlay(
            vm = vm, orientation = orientation, lens = lens, cameraOn = cameraGranted, out = frame,
            frameTick = frameTick, colors = c, skin = skin, sighting = sighting,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(sighting) {
                    val s = sighting
                    // While sighting, dragging anywhere moves the sun/moon marker.
                    if (s != null) detectDragGestures { change, delta -> change.consume(); s.dragBy(delta) }
                    else detectTapGestures { tap ->
                        val hit = frame.items
                            .filter { it.sp.onScreen }
                            .map { it to (Offset(it.sp.x, it.sp.y) - tap).getDistance() }
                            .filter { it.second <= tapRadiusPx }
                            .minByOrNull { it.second }
                        if (hit != null) vm.selectedHex = hit.first.ac.hex
                    }
                },
        )

        val selected = vm.selectedHex?.let { hex -> vm.traffic.firstOrNull { it.hex == hex } }
        BackHandler(enabled = sighting == null && (showList || selected != null)) { if (showList) showList = false else vm.selectedHex = null }
        SpotterLayout(
            cardOpen = sighting != null || showList || selected != null,
            onCover = { right, bottom -> frame.clearRight = right; frame.clearBottom = bottom },
            top = {
                // The Vector Scope display shows these beside its scope instead.
                if (skin != Skin.SCOPE) DataBar(vm, frame, nowMs)
                Advisories(
                    vm, orientation, preciseLocation, cameraGranted, frame, nowMs,
                    onCompassHelp = { showCompassHelp = true }, onWeather = { showWeather = true }, onAlign = { showAlign = true },
                )
            },
            card = {
                val session = sighting
                if (session != null) {
                    AutoLock(session, frame, reader)
                    val view = LocalView.current
                    val set = {
                        applySighting(session, frame.sight, vm.settings, orientation)?.let {
                            vm.settings = it
                            view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        }
                        Unit
                    }
                    // Volume Up presses SET, and then DONE, so you don't have to look away from the sky.
                    DisposableEffect(session) {
                        vm.onVolumeUp = { if (session.step == SightingSession.Step.DONE) sighting = null else set() }
                        onDispose { vm.onVolumeUp = null }
                    }
                    SightingPanel(
                        session, frame.sight?.sight, vm.settings,
                        onSet = set,
                        onSkip = { session.step = SightingSession.Step.DONE; session.message = null },
                        onCancel = {
                            vm.settings = vm.settings.copy(headingOffsetDeg = session.before.headingOffsetDeg, scale = session.before.scale)
                            session.platformBefore?.let { orientation.restore(it) }
                            sighting = null
                        },
                        onDone = { sighting = null },
                    )
                } else if (showList) {
                    ContactsWindow(
                        frame.listed, vm.selectedHex, nowMs, onPick = { vm.selectedHex = it; showList = false }, onClose = { showList = false },
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                } else {
                    val sel = selected?.let { s -> frame.items.firstOrNull { it.ac.hex == s.hex } }
                    if (selected != null) {
                        DetailsWindow(
                            selected, sel?.enu, nowMs, onClose = { vm.selectedHex = null },
                            modifier = Modifier.padding(horizontal = 6.dp), clouds = sel?.clouds,
                            on3d = { if (vm.settings.allow3d) vm.open3d() else ask3d = true },
                        )
                    } else if (vm.selectedHex != null && vm.status == TrafficStatus.Live) {
                        // Aircraft left the feed (landed, out of range or out of coverage).
                        LaunchedEffect(vm.selectedHex) { vm.selectedHex = null }
                    }
                }
            },
            console = if (sighting != null) null else {
                {
                    if (skin == Skin.SCOPE && selected == null && !showList) ScopeBottom(vm, frame, frameTick, nowMs)
                    SoftkeyBar(
                        cameraGranted = cameraGranted, contactsOpen = showList,
                        onNearby = { showList = !showList },
                        onWeather = { showWeather = true },
                        onSetup = { showSettings = true },
                        onCamera = onRequestCamera,
                    )
                }
            },
        )

        if (showWeather) {
            WeatherSheet(
                vm.user?.let { GeoPoint(it.lat, it.lon, it.heightM) }, vm.clouds, nowMs, frame, frameTick,
                checksOn = vm.settings.cloudCheck || vm.imcReduction, hazeStation = vm.hazeStation(nowMs),
                imcReduction = vm.imcReduction, onImcReduction = { vm.imcReduction = it },
                onDismiss = { showWeather = false },
            )
        }
        if (showSettings) {
            SettingsSheet(
                vm.settings, onChange = { vm.settings = it }, onDismiss = { showSettings = false },
                onReset = { vm.resetSettings() },
                onCompassHelp = { showSettings = false; showCompassHelp = true },
                gpsAccuracyM = vm.user?.accuracyM,
                systemPowerSave = systemPowerSave,
                canVibrate = ping.canVibrate, onAlert = ping::play,
                onSight = { showSettings = false; sighting = startSighting(vm) },
                hasGyro = orientation.hasGyro,
                platformStatus = platformStatus(orientation),
                onAlign = { showSettings = false; showAlign = true },
                onManifesto = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MANIFESTO_URL)))
                },
            )
        }
        launchPrompt?.let { body ->
            LaunchSightSheet(
                body,
                onSight = { again ->
                    if (!again) vm.settings = vm.settings.copy(askSightOnLaunch = false)
                    launchPrompt = null
                    sighting = SightingSession(body, vm.settings)
                },
                onSkip = { again ->
                    if (!again) vm.settings = vm.settings.copy(askSightOnLaunch = false)
                    launchPrompt = null
                },
            )
        }
        if (launchAlign || showAlign) {
            val fromLaunch = launchAlign
            AlignSheet(
                orientation, nowMs, sightable(), askAgain = if (fromLaunch) vm.settings.askSightOnLaunch else null,
                onSight = { again ->
                    if (fromLaunch && !again) vm.settings = vm.settings.copy(askSightOnLaunch = false)
                    launchAlign = false; showAlign = false
                    sightable()?.let { sighting = SightingSession(it, vm.settings) }
                },
                onDone = { again ->
                    if (fromLaunch && !again) vm.settings = vm.settings.copy(askSightOnLaunch = false)
                    launchAlign = false; showAlign = false
                },
            )
        }
        if (ask3d) {
            Allow3dSheet(
                onAllow = { ask3d = false; vm.settings = vm.settings.copy(allow3d = true); vm.open3d() },
                onDismiss = { ask3d = false },
            )
        }
        if (showCompassHelp) {
            CompassHelpSheet(
                orientation, nowMs, onDismiss = { showCompassHelp = false },
                onSight = { showCompassHelp = false; sighting = startSighting(vm) },
                onAlign = if (orientation.hasGyro) ({ showCompassHelp = false; showAlign = true }) else null,
            )
        }
    }
}

/**
 * Where things go over the sky: messages at the top, and at the bottom a card above the [console] (the scope and keys, or
 * null while sighting). When a card is open the console leaves out its scope, so the card takes that space rather than
 * more of the sky. Sideways, they all share the bottom right corner. [onCover] gets the corner of the view left clear of
 * them, in pixels from its top left.
 */
@Composable
internal fun SpotterLayout(
    cardOpen: Boolean, top: @Composable () -> Unit, card: @Composable () -> Unit, console: (@Composable () -> Unit)?,
    onCover: (right: Float, bottom: Float) -> Unit = { _, _ -> },
) {
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val sideways = maxWidth > maxHeight
        val width = when {
            !sideways -> maxWidth
            cardOpen -> minOf(maxWidth * 0.47f, CARD_MAX)   // short of the centre, where the crosshair is while sighting
            else -> minOf(maxWidth * 0.36f, maxHeight * 0.62f)
        }
        Column(Modifier.fillMaxWidth().padding(top = 4.dp)) { top() }
        Column(
            Modifier.align(Alignment.BottomEnd).width(width).onGloballyPositioned {
                val at = it.positionInRoot()
                if (sideways) onCover(at.x, Float.MAX_VALUE) else onCover(Float.MAX_VALUE, at.y)
            },
        ) {
            // The keys are measured first, so a tall card scrolls instead of pushing them off the screen.
            Box(Modifier.weight(1f, fill = false).widthIn(max = CARD_MAX)) { card() }
            console?.invoke()
        }
    }
}

/** Cards stop growing here on wide screens. */
internal val CARD_MAX = 472.dp
/** The scope's width over its height. */
private const val SCOPE_ASPECT = 1.6f

/** Two thirds of the width it's given, and never bigger than on a phone, so it leaves most of the sky clear. */
internal fun Modifier.scopeSize() = widthIn(max = 420.dp).fillMaxWidth(0.66f).aspectRatio(SCOPE_ASPECT)

/** Top data strip on the Minimal display, which has no scope to show these beside. */
@Composable
private fun DataBar(vm: SpotterViewModel, frame: OverlayFrame, nowMs: Long) {
    val c = LocalPfd.current
    val u = vm.user
    val (stateText, stateColor) = feedState(vm, nowMs, c).let { (t, col) -> (if (t.startsWith("PAUSED")) "FEED $t" else t) to col }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp).pfdPanel(c).padding(horizontal = 8.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Field("CONTACTS", "${frame.items.size}")
        Field("RANGE", "${vm.settings.rangeNm.toInt()} nm")
        Field("GPS", u?.accuracyM?.let { "±${it.toInt()} m" } ?: "—")
        Text(stateText, style = pfdText(13, stateColor))
    }
}

@Composable
private fun Field(label: String, value: String) {
    val c = LocalPfd.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = pfdText(11, c.text, bold = false))
        Spacer(Modifier.width(4.dp))
        Text(value, style = pfdText(13, c.value))
    }
}

/** Advisory messages. */
@Composable
private fun Advisories(
    vm: SpotterViewModel, orientation: OrientationTracker, precise: Boolean, cameraGranted: Boolean, frame: OverlayFrame, nowMs: Long,
    onCompassHelp: () -> Unit = {}, onWeather: () -> Unit = {}, onAlign: () -> Unit = {},
) {
    val c = LocalPfd.current
    val u = vm.user
    val murk = vm.poorVisibility(nowMs)
    // Shown whenever IMC reduction is cutting anything, even before it hides an aircraft, so the shorter reach is never a mystery.
    val visibility = murk?.let { Fmt.visibility(it, frame.hazed) }
    val msgs = buildList {
        if (!orientation.available) add("NO ORIENTATION SENSOR – LABELS CAN'T BE AIMED" to c.warning)
        if (orientation.alignmentLost) add(ALIGN_LOST_MSG to c.advisory)
        else if (orientation.alignmentSuspect) add(ALIGN_CHECK_MSG to c.advisory)
        else if (orientation.hasGyro && orientation.alignment == Platform.Source.NONE) add("ALIGNING PLATFORM…" to c.text)
        if (orientation.needsCalibration()) add(COMPASS_MSG to c.advisory)
        if (!precise) add("APPROX LOCATION – LABELS MAY BE OFF" to c.advisory)
        else if (u != null && (u.accuracyM ?: 0f) > 200f) add("GPS ACCURACY LOW" to c.advisory)
        if (u != null && !u.hasAltitude) add("NO GPS ALTITUDE YET" to c.advisory)
        if (visibility != null) add(visibility to c.text)
        if (!cameraGranted) add("CAMERA OFF – PRESS CAMERA TO ENABLE" to c.text)
    }
    if (msgs.isEmpty()) return
    Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        msgs.forEach { (text, color) ->
            val tap = when (text) {
                COMPASS_MSG -> Modifier.clickable(onClick = onCompassHelp)
                ALIGN_LOST_MSG, ALIGN_CHECK_MSG -> Modifier.clickable(onClickLabel = "Align the platform", onClick = onAlign)
                visibility -> Modifier.clickable(onClickLabel = "Airport weather", onClick = onWeather)
                else -> Modifier
            }
            Text(text, style = pfdText(12, color), modifier = tap.pfdPanel(c).padding(horizontal = 8.dp, vertical = 4.dp))
        }
    }
}

/** The keys along the bottom. Range and ground traffic live in Setup. */
@Composable
private fun SoftkeyBar(
    cameraGranted: Boolean,
    contactsOpen: Boolean,
    onNearby: () -> Unit,
    onWeather: () -> Unit,
    onSetup: () -> Unit,
    onCamera: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // On its own row: sideways, four keys side by side are too narrow for their names.
        if (!cameraGranted) Softkey("CAMERA", Modifier.fillMaxWidth(), onClick = onCamera)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val k = Modifier.weight(1f)
            Softkey("CONTACTS", k, active = contactsOpen, onClick = onNearby)
            Softkey("WEATHER", k, onClick = onWeather)
            Softkey("SETUP", k, onClick = onSetup)
        }
    }
}

/** Feed status text and colour, shared by the data bar and the scope panels. */
private fun feedState(vm: SpotterViewModel, nowMs: Long, c: PfdColors): Pair<String, Color> = when (vm.status) {
    TrafficStatus.WaitingForLocation -> "GPS WAIT" to c.advisory
    TrafficStatus.Loading -> "LOADING" to c.advisory
    TrafficStatus.Live -> "LIVE ${((nowMs - vm.lastUpdateMs) / 1000).coerceAtLeast(0)}s" to c.value
    TrafficStatus.Error -> "NO DATA" to c.warning
    TrafficStatus.Paused -> "PAUSED ${((vm.pausedUntilMs - nowMs) / 1000).coerceAtLeast(0)}s" to c.advisory
}

/**
 * Vector Scope bottom row, kept sparse: feed age and traffic count on the left, the scope in the centre,
 * and the locked aircraft on the right only while there is a lock. Range and GPS accuracy are in Setup.
 */
@Composable
private fun ScopeBottom(vm: SpotterViewModel, frame: OverlayFrame, frameTick: State<Long>, nowMs: Long) {
    val c = LocalPfd.current
    val (feed, feedColor) = feedState(vm, nowMs, c)
    // The scope, with the feed status bottom left and the traffic count bottom right as plain text.
    Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp).padding(top = 4.dp), contentAlignment = Alignment.BottomCenter) {
        RadarScope(frame, frameTick, vm.selectedHex, vm.settings.rangeNm, c, Modifier.scopeSize())
        Text(feed, style = monoText(13, feedColor), modifier = Modifier.align(Alignment.BottomStart))
        Row(Modifier.align(Alignment.BottomEnd), verticalAlignment = Alignment.Bottom) {
            Text("CONTACTS ", style = condensedText(10, c.text.copy(alpha = 0.7f)))
            Text("${frame.items.size}", style = monoText(13, c.value))
        }
    }
}

/** Starts a sighting on the sun if it's up, otherwise the moon. */
private fun startSighting(vm: SpotterViewModel): SightingSession {
    val u = vm.user
    val sunUp = u == null || Astro.sight(Astro.Body.SUN, System.currentTimeMillis(), u.lat, u.lon, u.heightM).elevationDeg > 2.0
    return SightingSession(if (sunUp) Astro.Body.SUN else Astro.Body.MOON, vm.settings)
}

/** Whether Android's Battery Saver is on, kept up to date while the screen is shown. */
@Composable
private fun rememberSystemPowerSave(): Boolean {
    val ctx = LocalContext.current
    val pm = remember { ctx.getSystemService(PowerManager::class.java) }
    var on by remember { mutableStateOf(pm?.isPowerSaveMode == true) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { on = pm?.isPowerSaveMode == true }
        }
        ContextCompat.registerReceiver(
            ctx, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        onDispose { ctx.unregisterReceiver(receiver) }
    }
    return on
}
