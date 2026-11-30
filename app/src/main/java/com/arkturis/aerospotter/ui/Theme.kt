package com.arkturis.aerospotter.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Sky = Color(0xFF7FD4FF)
val Highlight = Color(0xFFFFD54F)
val Alert = Color(0xFFFF5252)
val Military = Color(0xFFFFA040)

@Composable
fun AeroSpotterTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Sky,
            secondary = Highlight,
            background = Color.Black,
            surface = Color(0xFF101820),
        ),
        content = content,
    )
}
