package com.arkturis.skytag.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arkturis.skytag.SpotterViewModel
import com.arkturis.skytag.TrafficStatus
import com.arkturis.skytag.privacy.CoarseLocation
import com.arkturis.skytag.view3d.AirspaceBridge
import com.arkturis.skytag.view3d.AirspaceWeb
import com.arkturis.skytag.view3d.Map3d
import com.arkturis.skytag.view3d.View3d
import kotlinx.coroutines.delay

/** What the page currently shows, so a selection that came from it isn't sent straight back. */
private class PageState { var hex: String? = null; var moving = false; var firstLook = true }

/**
 * The traffic around the user in 3D, with FAA airspace, charts and terrain (Airspace 3D from bradploeger.com, bundled).
 * It covers the user's 0.1-degree cell, uses the same traffic as the camera view, and shares its selected aircraft.
 */
@Composable
fun Airspace3dScreen(vm: SpotterViewModel, lowPower: Boolean, onClose: () -> Unit) {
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
    var map by rememberSaveable { mutableStateOf(Map3d.CHART) }
    var view by rememberSaveable { mutableStateOf(View3d.OVERVIEW) }
    var showCredits by remember { mutableStateOf(false) }
    var topPx by remember { mutableIntStateOf(0) }
    var bottomPx by remember { mutableIntStateOf(0) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { nowMs = System.currentTimeMillis(); delay(1000) } }

    val fps = if (lowPower) 15 else 30
    val user = vm.user
    // Only the rounded cell is used from here on. It outlives a pause, when the exact position is dropped.
    var cell by remember { mutableStateOf(user?.let { CoarseLocation.of(it.lat, it.lon) }) }
    if (user != null) CoarseLocation.of(user.lat, user.lon).let { if (it != cell) cell = it }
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

    // Start once there is a rough position.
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

    // The user moved to another cell.
    LaunchedEffect(ready, cell) {
        val to = cell ?: return@LaunchedEffect
        if (ready && to != shownCell) { page.moving = true; shownCell = to; web?.run(AirspaceBridge.goTo(to)) }
    }
    LaunchedEffect(ready, areaCount, vm.feedBody) { if (ready) vm.feedBody?.let { web?.run(AirspaceBridge.setTraffic(it)) } }
    LaunchedEffect(ready, areaCount, vm.selectedHex) {
        if (!ready || page.moving || vm.selectedHex == page.hex) return@LaunchedEffect
        page.hex = vm.selectedHex
        web?.run(AirspaceBridge.select(vm.selectedHex, vm.feedBody, look = page.firstLook))
        page.firstLook = false
    }
    LaunchedEffect(ready, fps) { if (ready) web?.run(AirspaceBridge.maxFps(fps)) }
    LaunchedEffect(ready, topPx, bottomPx) {
        if (ready) with(density) { web?.run(AirspaceBridge.setInsets(topPx.toDp().value.toInt(), bottomPx.toDp().value.toInt())) }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF070C13))) {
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
                        cell == null -> "WAITING FOR GPS" to c.advisory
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

                Column(Modifier.fillMaxWidth().onSizeChanged { bottomPx = it.height + safeBottom }) {
                    val selected = vm.selectedHex?.let { hex -> vm.traffic.firstOrNull { it.hex == hex } }
                    val item = other
                    if (selected != null) {
                        DetailsWindow(selected, null, nowMs, onClose = { vm.selectedHex = null }, modifier = Modifier.padding(horizontal = 6.dp).widthIn(max = 460.dp))
                    } else if (vm.selectedHex != null && vm.status == TrafficStatus.Live) {
                        LaunchedEffect(vm.selectedHex) { vm.selectedHex = null }   // left the feed
                    } else if (item != null) {
                        ItemWindow(item) { other = null; page.hex = null; web?.run(AirspaceBridge.select(null, null, look = false)) }
                    }
                    Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val k = Modifier.weight(1f)
                        Softkey("BACK", k, onClick = onClose)
                        Softkey("MAP ${map.label}", k, enabled = ready) { map = Map3d.entries[(map.ordinal + 1) % Map3d.entries.size]; web?.run(AirspaceBridge.map(map)) }
                        Softkey("VIEW ${view.label}", k, enabled = ready) { view = View3d.entries[(view.ordinal + 1) % View3d.entries.size]; web?.run(AirspaceBridge.view(view)) }
                        Softkey("CREDITS", k) { showCredits = true }
                    }
                }
            }
        }
        if (showCredits) CreditsSheet { showCredits = false }
    }
}

@Composable
private fun ItemWindow(item: AirspaceBridge.Item, onClose: () -> Unit) {
    val c = LocalPfd.current
    // The empty pointerInput keeps taps on the window from reaching the scene behind it.
    Column(Modifier.padding(horizontal = 6.dp).widthIn(max = 460.dp).fillMaxWidth().pointerInput(Unit) {}.pfdPanel(c, highlight = c.selected)) {
        Row(Modifier.fillMaxWidth().background(c.border.copy(alpha = 0.35f)).padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(item.title, style = pfdText(16, c.target), modifier = Modifier.weight(1f))
            Softkey("CLR", Modifier.width(64.dp), onClick = onClose)
        }
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) { item.lines.forEach { Text(it, style = pfdText(13, c.text, bold = false)) } }
    }
}

/** Shown once before the first use, because the maps come from other organizations' servers. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Allow3dSheet(onAllow: () -> Unit, onDismiss: () -> Unit) {
    val c = LocalPfd.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xF2050505), shape = RectangleShape) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("OPEN THE 3D VIEW?", style = pfdText(18, c.target))
            Text(
                "It loads charts, airspace, satellite imagery and terrain for your area from the FAA, Esri, the U.S. " +
                    "Geological Survey and Amazon Web Services. They can see your IP address and roughly which area you're " +
                    "looking at, rounded to 0.1° (about 11 km). Your exact location stays on this phone, and they " +
                    "aren't told which aircraft you tap.",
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CreditsSheet(onDismiss: () -> Unit) {
    val c = LocalPfd.current
    val ctx = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Color(0xF2050505), shape = RectangleShape) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("3D VIEW CREDITS", style = pfdText(18, c.target))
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
}
