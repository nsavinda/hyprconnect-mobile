package dev.wayconnect.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Makes the phone findable: rings at full alarm volume, which is heard even
 * when the phone is muted, until stopped or [DURATION_MS] have passed.
 * [RingActivity] covers the screen meanwhile, where Android lets it.
 */
@Singleton
class Ringer @Inject constructor(@ApplicationContext private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    private val _isRinging = MutableStateFlow(false)
    val isRinging: StateFlow<Boolean> = _isRinging.asStateFlow()

    private var player: MediaPlayer? = null
    private var volumeBefore: Int? = null
    private var timeout: Job? = null

    fun start() {
        scope.launch {
            silence()
            _isRinging.value = true
            notifications.notify(NOTIFICATION_ID, notification())
            showScreen()
            timeout = launch {
                delay(DURATION_MS)
                stopNow()
            }

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            // The ringtone is missing if the user chose "silent".
            player = listOf(RingtoneManager.TYPE_RINGTONE, RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_NOTIFICATION)
                .firstNotNullOfOrNull { type ->
                    RingtoneManager.getActualDefaultRingtoneUri(context, type)?.let { uri ->
                        MediaPlayer.create(context, uri, null, attributes, audio.generateAudioSessionId())
                    }
                }
            val ringing = player
            if (ringing == null) {
                Log.w(TAG, "No sound to ring with")
                return@launch
            }
            runCatching {
                volumeBefore = audio.getStreamVolume(AudioManager.STREAM_ALARM)
                audio.setStreamVolume(AudioManager.STREAM_ALARM, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0)
            }
            ringing.setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
            ringing.isLooping = true
            ringing.start()
        }
    }

    /**
     * The notification opens the screen only if the phone is locked or not in
     * use. Otherwise this does, if WayConnect is open or may display over other
     * apps; if not, Android ignores it and the notification has to do.
     */
    private fun showScreen() {
        runCatching { context.startActivity(ringScreen()) }
            .onFailure { Log.w(TAG, "Cannot show the ringing screen: ${it.message}") }
    }

    private fun ringScreen() =
        Intent(context, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun stop() {
        scope.launch { stopNow() }
    }

    private fun stopNow() {
        silence()
        notifications.cancel(NOTIFICATION_ID)
        _isRinging.value = false
    }

    private fun silence() {
        player?.release()
        player = null
        volumeBefore?.let { runCatching { audio.setStreamVolume(AudioManager.STREAM_ALARM, it, 0) } }
        volumeBefore = null
        timeout?.cancel()
        timeout = null
    }

    private fun notification() = run {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Find my phone", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null) // the ringing is the sound
            }
        )
        val stop = PendingIntent.getService(
            context,
            0,
            Intent(context, WayConnectService::class.java).setAction(WayConnectService.ACTION_STOP_RINGING),
            PendingIntent.FLAG_IMMUTABLE
        )
        NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Your desktop is looking for this phone")
            .setContentText("Tap to stop ringing")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setContentIntent(stop)
            .setFullScreenIntent(
                PendingIntent.getActivity(context, 0, ringScreen(), PendingIntent.FLAG_IMMUTABLE),
                true
            )
            .setDeleteIntent(stop)
            .addAction(0, "Stop", stop)
            .build()
    }

    private companion object {
        const val TAG = "Ringer"
        const val CHANNEL_ID = "wayconnect_ring"
        const val NOTIFICATION_ID = 2
        const val DURATION_MS = 30_000L
    }
}
