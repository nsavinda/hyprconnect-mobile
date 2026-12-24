package dev.hyprconnect.app.service

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import dagger.hilt.android.AndroidEntryPoint
import dev.hyprconnect.app.data.remote.HyprConnectClient
import dev.hyprconnect.app.data.remote.JsonRpcRequest
import dev.hyprconnect.app.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

@AndroidEntryPoint
class HyprNotificationListenerService : NotificationListenerService() {

    @Inject lateinit var client: HyprConnectClient
    @Inject lateinit var settingsRepository: SettingsRepository

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    /** What the desktop shows per notification key, to skip repeats. */
    private val forwarded = ConcurrentHashMap<String, String>()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!isWorthForwarding(sbn)) return
        val extras = sbn.notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        scope.launch {
            if (!settingsRepository.notificationSync.first()) return@launch
            val content = "$title\n$text"
            if (forwarded.put(sbn.key, content) == content) return@launch

            client.sendRequest(JsonRpcRequest(
                method = "notification.push",
                params = buildJsonObject {
                    put("key", sbn.key)
                    put("app", appName(sbn.packageName))
                    put("package", sbn.packageName)
                    put("title", title)
                    put("body", text)
                    put("timestamp", sbn.postTime)
                }
            ))
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (forwarded.remove(sbn.key) == null) return
        scope.launch {
            client.sendRequest(JsonRpcRequest(
                method = "notification.dismiss",
                params = buildJsonObject { put("key", sbn.key) }
            ))
        }
    }

    /**
     * Leaves out status displays such as speed meters, music players and
     * downloads, which update constantly, but keeps incoming calls.
     */
    private fun isWorthForwarding(sbn: StatusBarNotification): Boolean {
        val flags = sbn.notification.flags
        return when {
            sbn.packageName == packageName -> false
            flags and Notification.FLAG_GROUP_SUMMARY != 0 -> false
            sbn.notification.category == Notification.CATEGORY_CALL -> true
            else -> !sbn.isOngoing && flags and Notification.FLAG_FOREGROUND_SERVICE == 0
        }
    }

    private fun appName(packageName: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(packageName)
}
