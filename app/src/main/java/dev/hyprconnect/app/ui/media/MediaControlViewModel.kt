package dev.hyprconnect.app.ui.media

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.hyprconnect.app.domain.model.NowPlaying
import dev.hyprconnect.app.domain.repository.DeviceRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/** What the desktop reported at [receivedAt] (elapsed realtime). */
data class Playback(val track: NowPlaying, val receivedAt: Long = SystemClock.elapsedRealtime()) {
    /** Where the track is now: the desktop is asked only every few seconds. */
    fun positionMs(now: Long = SystemClock.elapsedRealtime()): Long {
        val elapsed = if (track.isPlaying) now - receivedAt else 0
        return (track.positionMs + elapsed).coerceIn(0, track.durationMs.coerceAtLeast(0))
    }
}

/** A cover and [glow], a blurred miniature of it for the background. */
class Cover(val image: ImageBitmap, val glow: ImageBitmap)

@HiltViewModel
class MediaControlViewModel @Inject constructor(
    private val deviceRepository: DeviceRepository
) : ViewModel() {

    private val _playback = MutableStateFlow<Playback?>(null)
    val playback: StateFlow<Playback?> = _playback.asStateFlow()

    private val _cover = MutableStateFlow<Cover?>(null)
    val cover: StateFlow<Cover?> = _cover.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private var pollingJob: Job? = null
    private var coverJob: Job? = null
    private var coverId: String? = null

    fun startPolling() {
        pollingJob?.cancel()
        pollingJob = viewModelScope.launch {
            while (isActive) {
                refresh()
                delay(3000)
            }
        }
    }

    fun stopPolling() {
        pollingJob?.cancel()
        pollingJob = null
    }

    private suspend fun refresh() {
        try {
            val track = deviceRepository.getNowPlaying()
            _playback.value = track?.let { Playback(it) }
            _error.value = null
            showCover(track?.artId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _error.value = e.message
        }
    }

    private fun showCover(id: String?) {
        if (id == coverId) return
        coverId = id
        coverJob?.cancel()
        if (id == null) {
            _cover.value = null
            return
        }
        coverJob = viewModelScope.launch {
            repeat(3) { attempt ->
                delay(attempt * 2000L)
                val data = deviceRepository.getMediaArt(id)
                _cover.value = data?.let { withContext(Dispatchers.Default) { decodeCover(it) } }
                if (_cover.value != null) return@launch
            }
        }
    }

    fun play() = act("play")
    fun pause() = act("pause")
    fun next() = act("next", settleMs = 500)
    fun previous() = act("previous", settleMs = 500)

    /** Players need a moment before they report the new state. */
    private fun act(action: String, settleMs: Long = 300) {
        viewModelScope.launch {
            deviceRepository.mediaAction(action, _playback.value?.track?.player)
            delay(settleMs)
            refresh()
        }
    }

    fun seekTo(positionMs: Long) {
        val current = _playback.value ?: return
        // Show the new position at once instead of jumping back until the reply.
        _playback.value = Playback(current.track.copy(positionMs = positionMs))
        viewModelScope.launch {
            deviceRepository.seekMedia(positionMs, current.track.player)
            delay(300)
            refresh()
        }
    }

    override fun onCleared() {
        super.onCleared()
        stopPolling()
    }
}

internal fun decodeCover(data: ByteArray): Cover? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    val longest = maxOf(bounds.outWidth, bounds.outHeight)
    if (longest <= 0) return null
    var sample = 1
    while (longest / (sample * 2) >= 640) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val image = BitmapFactory.decodeByteArray(data, 0, data.size, options) ?: return null
    // Shrinking to a few pixels and enlarging again is a blur that costs
    // nothing while drawing and works on every Android version.
    var glow = image
    for (side in intArrayOf(64, 8, 32, 128)) glow = Bitmap.createScaledBitmap(glow, side, side, true)
    return Cover(image.asImageBitmap(), glow.asImageBitmap())
}
