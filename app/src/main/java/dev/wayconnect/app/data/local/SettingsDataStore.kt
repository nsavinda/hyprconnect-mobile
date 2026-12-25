package dev.wayconnect.app.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.wayconnect.app.domain.model.Device
import dev.wayconnect.app.domain.model.DeviceStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

@Singleton
class SettingsDataStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val NOTIFICATION_SYNC = booleanPreferencesKey("notification_sync")
        val CLIPBOARD_SYNC = booleanPreferencesKey("clipboard_sync")
        val FILE_TRANSFER = booleanPreferencesKey("file_transfer")
        val MEDIA_CONTROL = booleanPreferencesKey("media_control")
        val BATTERY_REPORTING = booleanPreferencesKey("battery_reporting")
        val SHOW_WORKSPACES = booleanPreferencesKey("show_workspaces")
        val QUIC_TRANSFER = booleanPreferencesKey("quic_transfer")
        val MAX_CONCURRENT_TRANSFERS = intPreferencesKey("max_concurrent_transfers")
        val PAIRED_DEVICES = stringPreferencesKey("paired_devices")
    }

    val deviceName: Flow<String> = context.dataStore.data.map { it[DEVICE_NAME] ?: android.os.Build.MODEL }
    val notificationSync: Flow<Boolean> = context.dataStore.data.map { it[NOTIFICATION_SYNC] ?: true }
    val clipboardSync: Flow<Boolean> = context.dataStore.data.map { it[CLIPBOARD_SYNC] ?: true }
    val fileTransfer: Flow<Boolean> = context.dataStore.data.map { it[FILE_TRANSFER] ?: true }
    val mediaControl: Flow<Boolean> = context.dataStore.data.map { it[MEDIA_CONTROL] ?: true }
    val batteryReporting: Flow<Boolean> = context.dataStore.data.map { it[BATTERY_REPORTING] ?: true }
    /** Off by default: only Hyprland desktops have them. */
    val showWorkspaces: Flow<Boolean> = context.dataStore.data.map { it[SHOW_WORKSPACES] ?: false }
    val quicTransfer: Flow<Boolean> = context.dataStore.data.map { it[QUIC_TRANSFER] ?: true }
    val maxConcurrentTransfers: Flow<Int> = context.dataStore.data.map {
        (it[MAX_CONCURRENT_TRANSFERS] ?: 4).coerceIn(1, 16)
    }

    /** Paired desktops, without their connection status. */
    val pairedDevices: Flow<List<Device>> = context.dataStore.data.map { decodeDevices(it[PAIRED_DEVICES]) }

    suspend fun updatePairedDevices(transform: (List<Device>) -> List<Device>) {
        context.dataStore.edit { prefs ->
            val updated = transform(decodeDevices(prefs[PAIRED_DEVICES]))
                .map { it.copy(status = DeviceStatus.Disconnected) }
            prefs[PAIRED_DEVICES] = json.encodeToString(updated)
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun decodeDevices(stored: String?): List<Device> =
        stored?.let { runCatching { json.decodeFromString<List<Device>>(it) }.getOrNull() }.orEmpty()

    suspend fun updateDeviceName(name: String) {
        context.dataStore.edit { it[DEVICE_NAME] = name }
    }

    suspend fun setNotificationSync(enabled: Boolean) {
        context.dataStore.edit { it[NOTIFICATION_SYNC] = enabled }
    }

    suspend fun setClipboardSync(enabled: Boolean) {
        context.dataStore.edit { it[CLIPBOARD_SYNC] = enabled }
    }

    suspend fun setFileTransfer(enabled: Boolean) {
        context.dataStore.edit { it[FILE_TRANSFER] = enabled }
    }

    suspend fun setMediaControl(enabled: Boolean) {
        context.dataStore.edit { it[MEDIA_CONTROL] = enabled }
    }

    suspend fun setBatteryReporting(enabled: Boolean) {
        context.dataStore.edit { it[BATTERY_REPORTING] = enabled }
    }

    suspend fun setShowWorkspaces(enabled: Boolean) {
        context.dataStore.edit { it[SHOW_WORKSPACES] = enabled }
    }

    suspend fun setQuicTransfer(enabled: Boolean) {
        context.dataStore.edit { it[QUIC_TRANSFER] = enabled }
    }

    suspend fun setMaxConcurrentTransfers(value: Int) {
        context.dataStore.edit { it[MAX_CONCURRENT_TRANSFERS] = value.coerceIn(1, 16) }
    }

    suspend fun clearAll() {
        context.dataStore.edit { it.clear() }
    }
}
