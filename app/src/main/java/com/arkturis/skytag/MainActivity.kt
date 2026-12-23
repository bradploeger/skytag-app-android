package com.arkturis.skytag

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.arkturis.skytag.ui.PfdPalettes
import com.arkturis.skytag.ui.SkyTagTheme
import com.arkturis.skytag.ui.IntroScreen
import com.arkturis.skytag.ui.SpotterScreen

class MainActivity : ComponentActivity() {
    private val vm: SpotterViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // The overlay redraws at most 15 times a second, so there's no need for a 90/120 Hz display mode.
        window.attributes = window.attributes.also { it.preferredRefreshRate = 60f }
        setContent {
            SkyTagTheme(PfdPalettes.byId(vm.settings.paletteId)) { App(vm) }
        }
    }

    /** While sighting the sun or moon, Volume Up presses SET. Everywhere else it changes the volume. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val press = vm.onVolumeUp
        if (keyCode != KeyEvent.KEYCODE_VOLUME_UP || press == null) return super.onKeyDown(keyCode, event)
        if (event.repeatCount == 0) press()   // holding it down counts once
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && vm.onVolumeUp != null) true else super.onKeyUp(keyCode, event)
}

@Composable
private fun App(vm: SpotterViewModel) {
    val ctx = LocalContext.current
    fun granted(p: String) = ContextCompat.checkSelfPermission(ctx, p) == PackageManager.PERMISSION_GRANTED
    fun locationGranted() = granted(Manifest.permission.ACCESS_FINE_LOCATION) || granted(Manifest.permission.ACCESS_COARSE_LOCATION)

    var hasLocation by remember { mutableStateOf(locationGranted()) }
    var hasPrecise by remember { mutableStateOf(granted(Manifest.permission.ACCESS_FINE_LOCATION)) }
    var hasCamera by remember { mutableStateOf(granted(Manifest.permission.CAMERA)) }
    var asked by rememberSaveable { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasLocation = locationGranted()
        hasPrecise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        hasCamera = granted(Manifest.permission.CAMERA)
        asked = true
    }

    // Pick up permissions granted from system Settings while the app was in the background.
    LifecycleResumeEffect(Unit) {
        hasLocation = locationGranted()
        hasPrecise = granted(Manifest.permission.ACCESS_FINE_LOCATION)
        hasCamera = granted(Manifest.permission.CAMERA)
        onPauseOrDispose { }
    }

    if (!hasLocation) {
        IntroScreen(
            askedBefore = asked,
            onContinue = {
                launcher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION,
                        Manifest.permission.CAMERA,
                    ),
                )
            },
            onOpenSettings = {
                ctx.startActivity(
                    Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            },
        )
    } else {
        SpotterScreen(
            vm = vm,
            cameraGranted = hasCamera,
            preciseLocation = hasPrecise,
            onRequestCamera = { launcher.launch(arrayOf(Manifest.permission.CAMERA)) },
        )
    }
}
