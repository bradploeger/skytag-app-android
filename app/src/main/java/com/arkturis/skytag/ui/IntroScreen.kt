package com.arkturis.skytag.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PRIVACY_POINTS = listOf(
    "Your exact location never leaves this phone. It's used here to aim the labels.",
    "To fetch nearby traffic, the app sends only a rough area, rounded to 0.1° (about 11 km).",
    "Each request carries a time-based code (TOTP) that proves it comes from SkyTag. It's the same for every copy of " +
        "the app, so it can't identify you.",
    "No account, no history, no analytics, no ads, no tracking. Only your display settings and compass calibration are " +
        "saved, on this phone.",
    "The camera picture never leaves this phone. Nothing is recorded.",
)

@Composable
fun IntroScreen(askedBefore: Boolean, onContinue: () -> Unit, onOpenSettings: () -> Unit) {
    val c = LocalPfd.current
    Column(
        Modifier.fillMaxSize().background(Color(0xFF070C13)).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("SKYTAG", Modifier.padding(top = 20.dp), style = monoText(13, c.text.copy(alpha = 0.7f)))
        Text("POINT YOUR PHONE AT A PLANE", style = monoText(24, c.target).copy(lineHeight = 32.sp))
        Text(
            "SkyTag labels aircraft in the camera view using data from the Arkturis aircraft position " +
                "forecaster, which gathers positions and flight plans from several public sources, including " +
                "adsb.lol. Tap any label for the flight, aircraft type, altitude and speed.",
            style = condensedText(16, c.text),
        )
        Column(Modifier.fillMaxWidth().pfdPanel(c).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("YOUR PRIVACY", style = monoText(14, c.target))
            PRIVACY_POINTS.forEach { Text(it, style = condensedText(14, c.text)) }
        }
        Text(
            "The app needs location to work. Camera is optional: without it, labels appear on a dark sky.",
            style = condensedText(14, c.text.copy(alpha = 0.7f)),
        )
        Softkey("CONTINUE", Modifier.fillMaxWidth(), active = true, onClick = onContinue)
        if (askedBefore) {
            Text("Location wasn't allowed. If Android no longer shows the request, allow it in Settings.", style = condensedText(13, c.advisory))
            Softkey("OPEN APP SETTINGS", Modifier.fillMaxWidth(), onClick = onOpenSettings)
        }
    }
}
