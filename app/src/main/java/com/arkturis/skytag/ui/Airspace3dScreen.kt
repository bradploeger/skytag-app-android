package com.arkturis.skytag.ui

import android.content.Intent
import android.net.Uri
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arkturis.skytag.SpotterViewModel
import com.arkturis.skytag.TrafficStatus
import com.arkturis.skytag.data.RetryLaterException
import com.arkturis.skytag.privacy.CoarseLocation
import com.arkturis.skytag.geo.Projector
import com.arkturis.skytag.sensors.OrientationTracker
import com.arkturis.skytag.view3d.AirspaceBridge
import com.arkturis.skytag.view3d.AirspaceWeb
import com.arkturis.skytag.view3d.Map3d
import com.arkturis.skytag.view3d.View3d
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** What the page currently shows, so a selection that came from it isn't sent straight back. */
private class PageState { var hex: String? = null; var moving = false; var look = true }

/**
 * The traffic around the user in 3D, with FAA airspace, charts and terrain (Airspace 3D from bradploeger.com, bundled).
 * It uses the same traffic as the camera view and shares its selected aircraft. The area shown is around that aircraft,
 * so the map servers are never asked for the user's own area.
 */
/** How often the 3D clouds are refreshed: the satellites send a new picture every 5 minutes. */
private const val CLOUD3D_MS = 5 * 60_000L

@Composable
fun Airspace3dScreen(vm: SpotterViewModel, orientation: OrientationTracker, cameraGranted: Boolean, lowPower: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val c = LocalPfd.current
    val density = LocalDensity.current
    BackHandler(onBack = onClose)

    val page = remember { PageState() }
    var web by remember { mutableStateOf<AirspaceWeb?>(null) }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<AirspaceBridge.Event.Status?>(null) }
    var other by remember { mutableStateOf<AirspaceBridge.Item?>(null) }   // tapped airspace, airport or aircraft without details
    var areaCount by remember { mutableIntStateOf(0) }
    var map by rememberSaveable { mutableStateOf(Map3d.NONE) }
    var view by rememberSaveable { mutableStateOf(View3d.OVERVIEW) }
    var showCredits by remember { mutableStateOf(false) }
    var topPx by remember { mutableIntStateOf(0) }
    var keysPx by remember { mutableIntStateOf(0) }
    var card by remember { mutableStateOf(IntSize.Zero) }
    // Upright, a card covers the bottom of the scene; sideways, its right.
    val sideways = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val bottomPx = keysPx + if (sideways) 0 else card.height
    val rightPx = if (sideways && card.height > 0) card.width + WindowInsets.safeDrawing.getRight(density, LayoutDirection.Ltr) else 0
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(1000) } }

    val fps = if (lowPower) 15 else 30
    val selected = vm.selectedHex?.let { hex -> vm.traffic.firstOrNull { it.hex == hex } }
    // The 0.1-degree cell the area is centered on. It moves only when the selected aircraft gets far from it.
    var cell by remember { mutableStateOf(selected?.let { CoarseLocation.of(it.lat, it.lon) }) }
    if (selected != null) AirspaceBridge.center(cell, selected.lat, selected.lon).let { if (it != cell) cell = it }
    var shownCell by remember { mutableStateOf(cell) }

    fun onEvent(e: AirspaceBridge.Event) {
        when (e) {
            AirspaceBridge.Event.Ready -> {
                web?.run(AirspaceBridge.options(vm.settings.showGround, map, fps))
                ready = true
            }
            AirspaceBridge.Event.Area -> { page.moving = false; page.hex = null; areaCount++ }
            is AirspaceBridge.Event.Status -> status = e.takeIf { it.text != null }
            is AirspaceBridge.Event.Selected -> {
                // Until it's ready, and while it moves to a new cell, the page has nothing selected; keep the user's choice.
                if (!ready || page.moving) return
                val hex = e.item?.hex?.takeIf { h -> vm.traffic.any { it.hex == h } }
                page.hex = hex
                vm.selectedHex = hex
                other = e.item.takeIf { hex == null }
            }
        }
    }

    val startCell = cell
    if (web == null && !failed && startCell != null) {
        DisposableEffect(Unit) {
            shownCell = startCell
            web = runCatching {
                AirspaceWeb(
                    ctx, startCell, onEvent = ::onEvent,
                    onFailed = { failed = true },
                    onLink = { uri -> runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) } },
                )
            }.getOrNull()                       // no WebView on this phone
            if (web == null) failed = true
            onDispose { }
        }
    }
    LaunchedEffect(failed) { if (failed) { ready = false; val w = web; web = null; w?.close() } }
    DisposableEffect(Unit) { onDispose { web?.close() } }
    LifecycleResumeEffect(web) {
        web?.view?.onResume()
        onPauseOrDispose { if (!failed) web?.view?.onPause() }
    }

    LaunchedEffect(ready, cell) {
        val to = cell ?: return@LaunchedEffect
        if (ready && to != shownCell) { page.moving = true; page.look = true; shownCell = to; web?.run(AirspaceBridge.goTo(to)) }
    }
    LaunchedEffect(ready, areaCount, vm.feedBody) { if (ready) vm.feedBody?.let { web?.run(AirspaceBridge.setTraffic(it)) } }
    // 3D clouds and rain for the area shown, every 5 minutes (the satellites' pace), and again when the area changes.
    // The view works the same without them.
    LaunchedEffect(ready, areaCount) {
        val at = shownCell ?: return@LaunchedEffect
        if (!ready || page.moving) return@LaunchedEffect
        while (true) {
            val wait = try {
                web?.run(AirspaceBridge.setClouds(vm.cloud3d(at)))
                CLOUD3D_MS
            } catch (e: CancellationException) {
                throw e
            } catch (e: RetryLaterException) {
                (e.seconds * 1000).coerceIn(10_000L, CLOUD3D_MS)      // still building its first picture
            } catch (_: Exception) {
                60_000L                                               // keep what's shown; the page drops it once it's old
            }
            delay(wait)
        }
    }
    LaunchedEffect(ready, areaCount, vm.selectedHex) {
        if (!ready || page.moving || vm.selectedHex == page.hex) return@LaunchedEffect
        page.hex = vm.selectedHex
        web?.run(AirspaceBridge.select(vm.selectedHex, vm.feedBody, look = page.look))
        page.look = false
    }
    LaunchedEffect(ready, fps) { if (ready) web?.run(AirspaceBridge.maxFps(fps)) }
    LaunchedEffect(ready, topPx, bottomPx, rightPx) {
        if (ready) with(density) { web?.run(AirspaceBridge.setInsets(topPx.toDp().value.toInt(), bottomPx.toDp().value.toInt(), rightPx.toDp().value.toInt())) }
    }

    // Where the phone points, as the camera view would show it. The page glides between updates.
    var screen by remember { mutableStateOf(IntSize.Zero) }
    val androidView = LocalView.current
    LaunchedEffect(ready, areaCount, vm.settings.showViewIn3d, lowPower) {
        if (!ready) return@LaunchedEffect
        var sent = ""
        while (true) {
            val u = vm.user
            val s = vm.settings
            val m = if (s.showViewIn3d && u != null && screen.width > 0) orientation.screenToWorld(androidView.display?.rotation ?: Surface.ROTATION_0) else null
            val cone = m?.let {
                val w = screen.width.toFloat()
                val h = screen.height.toFloat()
                Projector(it, w, h, focalPx(w, h, vm.lens.takeIf { cameraGranted }, s.scale)).viewCone(orientation.toSensorDeg(u!!.declinationDeg, s.headingOffsetDeg))
            }
            val js = AirspaceBridge.setViewer(u, cone, s.rangeNm)
            if (js != sent) { sent = js; web?.run(js) }
            if (!s.showViewIn3d) break
            delay(if (lowPower) 250L else 100L)
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF070C13)).onSizeChanged { screen = it }) {
        web?.let { w -> AndroidView(factory = { w.view }, modifier = Modifier.fillMaxSize()) }

        Column(Modifier.fillMaxSize()) {
            val safeTop = WindowInsets.safeDrawing.getTop(density)
            val safeBottom = WindowInsets.safeDrawing.getBottom(density)
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(
                    Modifier.fillMaxWidth().padding(6.dp).onSizeChanged { topPx = it.height + safeTop },
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val (text, color) = when {
                        failed -> "3D VIEW UNAVAILABLE" to c.warning
                        !ready -> "LOADING 3D VIEW" to c.advisory
                        status != null -> status?.text.orEmpty().uppercase() to if (status?.error == true) c.warning else c.advisory
                        vm.status == TrafficStatus.Live -> "LIVE ${((nowMs - vm.lastUpdateMs) / 1000).coerceAtLeast(0)}s" to c.value
                        vm.status == TrafficStatus.Loading -> "LOADING TRAFFIC" to c.advisory
                        else -> "NO TRAFFIC DATA" to c.warning
                    }
                    Text(text, Modifier.weight(1f, fill = false).pfdPanel(c).padding(horizontal = 8.dp, vertical = 4.dp), style = pfdText(12, color), maxLines = 2)
                    Text("NOT FOR NAVIGATION", Modifier.pfdPanel(c).padding(horizontal = 8.dp, vertical = 4.dp), style = pfdText(11, c.advisory, bold = false))
                }
                if (failed) {
                    Text(
                        "The 3D view couldn't start or stopped. Go back and try again. If it keeps happening, update " +
                            "Android System WebView in the Play Store.",
                        Modifier.padding(horizontal = 6.dp).widthIn(max = 460.dp).pfdPanel(c).padding(10.dp), style = pfdText(13, c.text, bold = false),
                    )
                }
                Spacer(Modifier.weight(1f))

                val item = other
                Column(Modifier.align(Alignment.End).then(if (sideways) Modifier.fillMaxWidth(0.47f) else Modifier).widthIn(max = CARD_MAX).onSizeChanged { card = it }) {
                    if (selected != null) {
                        DetailsWindow(selected, null, nowMs, onClose = { vm.selectedHex = null }, modifier = Modifier.padding(horizontal = 6.dp))
                    } else if (vm.selectedHex != null && vm.status == TrafficStatus.Live) {
                        LaunchedEffect(vm.selectedHex) { vm.selectedHex = null }   // left the feed
                    } else if (item != null) {
                        ItemWindow(item) { other = null; page.hex = null; web?.run(AirspaceBridge.select(null, null, look = false)) }
                    }
                }
                Row(Modifier.fillMaxWidth().onSizeChanged { keysPx = it.height + safeBottom }.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    val k = Modifier.weight(1f)
                    Softkey("BACK", k, onClick = onClose)
                    Softkey("MAP ${map.label}", k, enabled = ready) { map = Map3d.entries[(map.ordinal + 1) % Map3d.entries.size]; web?.run(AirspaceBridge.map(map)) }
                    Softkey("VIEW ${view.label}", k, enabled = ready) { view = View3d.entries[(view.ordinal + 1) % View3d.entries.size]; web?.run(AirspaceBridge.view(view)) }
                    Softkey("CREDITS", k) { showCredits = true }
                }
            }
        }
        if (showCredits) CreditsSheet { showCredits = false }
    }
}

@Composable
private fun ItemWindow(item: AirspaceBridge.Item, onClose: () -> Unit) {
    val c = LocalPfd.current
    Window(item.title, c.target, onClose, Modifier.padding(horizontal = 6.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp)) {
            item.lines.forEach { Text(it, style = pfdText(13, c.text, bold = false)) }
        }
    }
}

/** Shown once before the first use, because the maps come from other organizations' servers. */
@Composable
fun Allow3dSheet(onAllow: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalPfd.current
    PfdSheet("Open the 3D view?", onDismiss) {
            Text(
                "It loads charts, airspace, satellite imagery and terrain from the FAA, Esri, the U.S. Geological Survey and " +
                    "Amazon Web Services. The app asks them for the area around the aircraft you picked, never for " +
                    "yours. They can see your IP address.",
                style = pfdText(13, c.text, bold = false),
            )
            Text("It uses more data and battery than the camera view.", style = pfdText(13, c.text, bold = false))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Softkey("OPEN 3D", Modifier.weight(1f), active = true, onClick = onAllow)
                Softkey("NOT NOW", Modifier.weight(1f), onClick = onDismiss)
            }
            Text("Asked once. RESET ALL SETTINGS in Setup asks again.", style = pfdText(11, c.text.copy(alpha = 0.7f), bold = false))
    }
}

private val CREDITS = listOf(
    "Airspace, airports and charts" to "FAA Aeronautical Information Services",
    "Flight restrictions" to "tfr.faa.gov, copied about twice an hour",
    "Traffic" to "Arkturis aircraft position forecaster, using public sources including adsb.lol (ODbL)",
    "Aircraft type names" to "ICAO Doc 8643 via the Mictronics database",
    "Satellite imagery" to "USGS National Map orthoimagery",
    "Terrain" to "USGS 3DEP, SRTM and GMTED2010, courtesy of the U.S. Geological Survey, and other sources via Terrain Tiles (Mapzen, AWS Open Data)",
    "Boundaries, cities and interstates" to "US Census via us-atlas; Natural Earth",
    "Software and fonts" to "three.js (MIT); Barlow Semi Condensed and JetBrains Mono (SIL Open Font License)",
)

@Composable
private fun CreditsSheet(onDismiss: () -> Unit) {
    val c = LocalPfd.current
    val ctx = LocalContext.current
    PfdSheet("3D view credits", onDismiss) {
            Text(
                "For reference and curiosity only. Not for navigation or flight planning: check official charts and NOTAMs.",
                style = pfdText(12, c.advisory, bold = false),
            )
            CREDITS.forEach { (what, who) ->
                Column {
                    Text(what.uppercase(), style = pfdText(11, c.value))
                    Text(who, style = pfdText(12, c.text, bold = false))
                }
            }
            Softkey("FULL TERRAIN CREDITS", Modifier.fillMaxWidth()) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/tilezen/joerd/blob/master/docs/attribution.md"))) }
            }
            Softkey("CLOSE", Modifier.fillMaxWidth(), onClick = onDismiss)
    }
}
