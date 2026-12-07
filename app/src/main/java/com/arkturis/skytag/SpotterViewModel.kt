package com.arkturis.skytag

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arkturis.skytag.data.AdsbClient
import com.arkturis.skytag.data.Aircraft
import com.arkturis.skytag.data.Names
import com.arkturis.skytag.privacy.CoarseLocation
import com.arkturis.skytag.sensors.UserPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TrafficStatus { WaitingForLocation, Loading, Live, Error }

/** User settings. Held in memory only and reset when the app closes: the app writes nothing to storage. */
data class Settings(
    val rangeNm: Float = 30f,
    /** Multiplies the camera focal length, to fine-tune how far labels sit from the centre. */
    val scale: Float = 1f,
    /** Added to the compass heading, degrees, to correct a compass that reads off. */
    val headingOffsetDeg: Float = 0f,
    val showGround: Boolean = false,
    /** Display colour scheme id, see ui.PfdPalettes. */
    val paletteId: String = "g1000",
)

class SpotterViewModel : ViewModel() {
    private val client = AdsbClient()

    var user by mutableStateOf<UserPosition?>(null)
        private set
    var traffic by mutableStateOf<List<Aircraft>>(emptyList())
        private set
    var status by mutableStateOf(TrafficStatus.WaitingForLocation)
        private set
    var lastUpdateMs by mutableLongStateOf(0L)
        private set
    var settings by mutableStateOf(Settings())
    var selectedHex by mutableStateOf<String?>(null)

    private var pollJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { Names.preload() }
    }

    fun onLocation(p: UserPosition) {
        user = p
    }

    /** Polls only while the app is on screen. */
    fun start() {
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
                try {
                    traffic = client.fetch(CoarseLocation.of(u.lat, u.lon))
                    lastUpdateMs = System.currentTimeMillis()
                    status = TrafficStatus.Live
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    status = TrafficStatus.Error
                }
                delay(if (status == TrafficStatus.Error) ERROR_RETRY_MS else POLL_MS)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
    }

    /** Called when the app leaves the screen: forget the position as well. */
    fun forgetLocation() {
        user = null
    }

    private companion object {
        const val POLL_MS = 5_000L
        const val ERROR_RETRY_MS = 10_000L
    }
}
