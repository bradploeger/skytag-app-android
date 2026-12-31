package com.arkturis.skytag

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.data.Aircraft
import com.arkturis.skytag.camera.LensInfo
import com.arkturis.skytag.data.Models
import com.arkturis.skytag.ui.SightingSession
import com.arkturis.skytag.data.Names
import com.arkturis.skytag.data.RetryLaterException
import com.arkturis.skytag.geo.CloudReport
import com.arkturis.skytag.geo.FT_TO_M
import com.arkturis.skytag.geo.Haze
import com.arkturis.skytag.geo.PoorVisibility
import com.arkturis.skytag.geo.SatCloud
import com.arkturis.skytag.privacy.CoarseCell
import com.arkturis.skytag.view3d.AirspaceBridge
import com.arkturis.skytag.privacy.CoarseLocation
import com.arkturis.skytag.sensors.OrientationTracker
import com.arkturis.skytag.sensors.UserPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

enum class TrafficStatus { WaitingForLocation, Loading, Live, Error,
    /** The feed's daily quota is used up; polling is paused until [SpotterViewModel.pausedUntilMs]. */
    Paused }

class SpotterViewModel(app: Application) : AndroidViewModel(app) {
    private val client = AdsbClient()

    var user by mutableStateOf<UserPosition?>(null)
        private set
    var traffic by mutableStateOf<List<Aircraft>>(emptyList())
        private set
    var status by mutableStateOf(TrafficStatus.WaitingForLocation)
        private set
    /** Airport cloud and visibility reports nearby. Empty when both checks are off, or until there are some. */
    var clouds by mutableStateOf<List<CloudReport>>(emptyList())
        private set
    /** Live satellite cloud cover around here, or null when there's none (or the check is off). */
    var sat by mutableStateOf<SatCloud?>(null)
        private set
    var lastUpdateMs by mutableLongStateOf(0L)
        private set
    var pausedUntilMs by mutableLongStateOf(0L)
        private set
    private val store = SettingsStore(app)
    private var current by mutableStateOf(Settings())
    private var saveJob: Job? = null

    /** True once saved settings have been read (or found missing), so launch-time prompts see them. */
    var settingsLoaded by mutableStateOf(false)
        private set

    /** Whether the "sight the sun or moon?" prompt has already been dealt with this launch. */
    var launchSightPromptDone by mutableStateOf(false)

    /** Display settings and calibration. Saved on the phone (a moment after the last change, so a slider
     *  drag is written once) and loaded again on the next launch. */
    var settings: Settings
        get() = current
        set(value) {
            current = value.sanitized()
            saveJob?.cancel()
            saveJob = viewModelScope.launch {
                delay(SAVE_DELAY_MS)
                runCatching { store.save(current) }
            }
        }

    /** Back to the defaults, and forget the saved copy. */
    fun resetSettings() {
        saveJob?.cancel()
        current = Settings()
        viewModelScope.launch { runCatching { store.clear() } }
    }
    var selectedHex by mutableStateOf<String?>(null)

    /**
     * Which way the phone points: the gyro stable platform. Kept here, not in the screen, so turning the phone (which
     * rebuilds the screen) doesn't throw its alignment away.
     */
    val orientation = OrientationTracker(app)

    override fun onCleared() {
        orientation.release()
    }

    /** The sun or moon sighting under way, if any. */
    var sighting by mutableStateOf<SightingSession?>(null)

    /** The camera's lens, once the preview has started. The 3D view uses it to draw what the camera covers. */
    var lens by mutableStateOf<LensInfo?>(null)

    /** What Volume Up does instead of changing the volume. Set only while sighting the sun or moon. */
    var onVolumeUp: (() -> Unit)? = null

    /** The latest feed as text, kept only while the 3D view is open. */
    var feedBody by mutableStateOf<String?>(null)
        private set

    /** Whether the 3D view is open instead of the camera view. */
    var view3d by mutableStateOf(false)
        private set

    fun open3d() {
        view3d = true
        // Fetch now: the text of the last answer wasn't kept.
        if (pollJob?.isActive == true) { stop(); start() }
    }

    /** The 3D clouds and rain around the 3D view's area (never the user's own cell), or null outside the lower 48. */
    suspend fun cloud3d(cell: CoarseCell): ByteArray? = client.fetchCloud3d(cell, AirspaceBridge.RADIUS_NM)

    fun close3d() {
        view3d = false
        feedBody = null
    }

    private var pollJob: Job? = null
    private var cloudJob: Job? = null
    private var cloudCell: CoarseCell? = null
    private var cloudsDueMs = 0L

    init {
        viewModelScope.launch(Dispatchers.IO) { Names.preload(); Models.preload() }
        // The 3D view wipes its map cache when it closes; this covers the app being killed while it was open.
        viewModelScope.launch(Dispatchers.IO) {
            for (name in listOf("WebView", "org.chromium.android_webview")) runCatching { File(app.cacheDir, name).deleteRecursively() }
        }
        // Saved settings arrive within a few milliseconds of launch; a change made before then wins.
        viewModelScope.launch {
            val saved = runCatching { store.load() }.getOrNull()
            if (saved != null && saveJob == null) current = saved
            settingsLoaded = true
        }
    }

    /**
     * IMC reduction: leave out aircraft lost in haze, and ask for less traffic, when a nearby airport reports poor visibility.
     * Deliberately not a saved setting: it's on again at every launch, so turning it off one day can't carry over, and
     * nothing it does ever changes the range in Setup.
     */
    var imcReduction by mutableStateOf(true)

    /** Poor visibility around the user, or null when it's good or unknown, IMC reduction is off, or they're up above it. */
    fun poorVisibility(nowMs: Long): PoorVisibility? {
        val u = user ?: return null
        if (!imcReduction || clouds.isEmpty()) return null
        val v = Haze.near(CoarseLocation.of(u.lat, u.lon), clouds, nowMs) ?: return null
        return v.takeUnless { u.hasAltitude && Haze.isAbove(it, (u.heightM - u.geoidSepM) / FT_TO_M) }
    }

    /** The airport whose visibility the haze check goes by, or null if there's none or the check is off. */
    fun hazeStation(nowMs: Long): String? {
        val u = user ?: return null
        return if (imcReduction) Haze.station(CoarseLocation.of(u.lat, u.lon), clouds, nowMs)?.station else null
    }

    fun onLocation(p: UserPosition) {
        user = p
    }

    /** Cloud reports change slowly, so this asks every 5 minutes, or on moving to another grid cell. The app works the same without them. */
    private fun startClouds() {
        if (cloudJob?.isActive == true) return
        cloudJob = viewModelScope.launch {
            while (isActive) {
                val cell = user?.let { CoarseLocation.of(it.lat, it.lon) }
                if (!settingsLoaded || !(current.cloudCheck || imcReduction)) {
                    clouds = emptyList(); sat = null; cloudCell = null
                } else if (cell != null && (cell != cloudCell || SystemClock.elapsedRealtime() >= cloudsDueMs)) {
                    cloudCell = cell
                    cloudsDueMs = SystemClock.elapsedRealtime() + CLOUDS_MS
                    try {
                        val got = client.fetchClouds(cell)
                        clouds = got.reports
                        sat = got.sat
                    } catch (e: CancellationException) {
                        cloudCell = null
                        throw e
                    } catch (_: Exception) {
                        // Keep the last ones: each says how old it is, and is ignored once it's too old.
                    }
                }
                delay(1_000)
            }
        }
    }

    /** Polls only while the app is on screen. */
    fun start() {
        startClouds()
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                val u = user
                if (u == null) {
                    status = TrafficStatus.WaitingForLocation
                    delay(500)
                    continue
                }
                if (traffic.isEmpty() && status != TrafficStatus.Error) status = TrafficStatus.Loading
                var wait = if (lowPower) POLL_LOW_POWER_MS else POLL_MS
                try {
                    val feed = client.fetch(
                        CoarseLocation.of(u.lat, u.lon),
                        // The 3D view isn't about what you can see, so it always gets everything.
                        seeNm = if (view3d) null else poorVisibility(System.currentTimeMillis())?.let(Haze::farthestNm),
                    )
                    traffic = feed.aircraft
                    feedBody = feed.body.takeIf { view3d }
                    lastUpdateMs = System.currentTimeMillis()
                    status = TrafficStatus.Live
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RetryLaterException) {
                    // Respect the service's Retry-After (checking again at least every 5 minutes, so a
                    // long pause ends promptly if the server recovers sooner).
                    wait = (e.seconds * 1000).coerceIn(ERROR_RETRY_MS, MAX_PAUSE_MS)
                    pausedUntilMs = System.currentTimeMillis() + wait
                    status = TrafficStatus.Paused
                } catch (e: Exception) {
                    status = TrafficStatus.Error
                    wait = ERROR_RETRY_MS
                }
                delay(wait)
            }
        }
    }

    /**
     * True while low power mode is on (the setting, or Android's Battery Saver). Set by the screen; polls
     * every 20 s instead of 5 s.
     */
    var lowPower by mutableStateOf(false)

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        cloudJob?.cancel()
        cloudJob = null
    }

    /** Called when the app leaves the screen: forget the position as well. */
    fun forgetLocation() {
        user = null
        clouds = emptyList()
        sat = null
        cloudCell = null
    }

    private companion object {
        const val SAVE_DELAY_MS = 500L
        /** 5 s: the forecaster budgets its own upstream requests; forecast paths keep markers moving in between. */
        const val POLL_MS = 5_000L
        const val CLOUDS_MS = 300_000L
        const val POLL_LOW_POWER_MS = 20_000L
        const val ERROR_RETRY_MS = 15_000L
        const val MAX_PAUSE_MS = 300_000L
    }
}
