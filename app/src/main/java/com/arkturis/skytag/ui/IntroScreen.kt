package com.arkturis.skytag.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun IntroScreen(askedBefore: Boolean, onContinue: () -> Unit, onOpenSettings: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Spacer(Modifier.height(24.dp))
            Text("Point your phone at a plane", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "SkyTag labels aircraft in the camera view using data from the Arkturis aircraft position " +
                    "forecaster, which gathers positions and flight plans from several public sources, including " +
                    "adsb.lol. Tap any label for the flight, aircraft type, altitude and speed.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text("Your privacy", style = MaterialTheme.typography.titleMedium, color = LocalPfd.current.target)
            Text(
                "• Your exact location never leaves this phone. It's used here to aim the labels.\n" +
                    "• To fetch nearby traffic, the app sends only a rough area, rounded to 0.1° (about 11 km).\n" +
                    "• Each request carries a time-based code (TOTP) that proves it comes from SkyTag. It's the " +
                    "same for every copy of the app, so it can't identify you.\n" +
                    "• No account, no history, no analytics, no ads, no tracking. Only your display settings and " +
                    "compass calibration are saved, on this phone.\n" +
                    "• The camera is only shown on screen. Nothing is recorded.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "The app needs location to work. Camera is optional: without it, labels appear on a dark sky.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
            )
            Spacer(Modifier.height(8.dp))
            Button(onClick = onContinue, modifier = Modifier.fillMaxWidth()) { Text("Continue") }
            if (askedBefore) {
                Text(
                    "Location wasn't allowed. If Android no longer shows the request, allow it in Settings.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = onOpenSettings, modifier = Modifier.fillMaxWidth()) { Text("Open app settings") }
            }
        }
    }
}
