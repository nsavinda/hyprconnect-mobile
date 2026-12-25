package dev.hyprconnect.app.domain.repository

import dev.hyprconnect.app.domain.model.Device
import dev.hyprconnect.app.domain.model.NowPlaying
import dev.hyprconnect.app.domain.model.Workspace
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface DeviceRepository {
    val discoveredDevices: Flow<List<Device>>
    val pairedDevices: Flow<List<Device>>
    
    fun startDiscovery()
    fun stopDiscovery()
    /** True while looking for desktops on the network. */
    val isDiscovering: StateFlow<Boolean>
    /**
     * Connects to [device] and runs the pairing key check. The returned
     * session carries the code to compare with the desktop. Throws with a
     * displayable message on failure. Replaces any earlier attempt.
     */
    suspend fun startPairing(device: Device): PairingSession
    /** The user confirmed the codes match. */
    suspend fun confirmPairing()
    /** Waits for the attempt to end. An approved desktop is stored and connected. */
    suspend fun awaitPairing(): PairingOutcome
    /** Abandons the attempt in progress, if any. */
    fun cancelPairing()
    /**
     * Drops local pairing for [deviceId]. When [notifyPeer] is true (the
     * default), best-effort notifies the desktop so it removes its trusted
     * cert and forces a fresh pair on next connect. Pass false when the
     * caller is itself reacting to a remote `device.unpaired` notification
     * to avoid notification loops.
     */
    suspend fun unpairDevice(deviceId: String, notifyPeer: Boolean = true)
    suspend fun connectToDevice(device: Device): Boolean
    fun disconnect()
    /** Unpairs every desktop. */
    suspend fun forgetAll()
    suspend fun listWorkspaces(): List<Workspace>
    suspend fun switchWorkspace(id: Int): Boolean
    suspend fun getSystemVolume(): Float?
    suspend fun setSystemVolume(level: Float): Boolean
    suspend fun getSystemBrightness(): Float?
    suspend fun setSystemBrightness(level: Float): Boolean

    // Media control
    suspend fun mediaAction(action: String, player: String? = null): Boolean
    suspend fun getNowPlaying(): NowPlaying?
    suspend fun seekMedia(positionMs: Long, player: String? = null): Boolean
    /** The encoded cover image for [NowPlaying.artId], or null if there is none. */
    suspend fun getMediaArt(artId: String): ByteArray?

    // Remote input
    suspend fun inputMouseMove(dx: Float, dy: Float): Boolean
    suspend fun inputMouseClick(button: String = "left"): Boolean
    suspend fun inputMouseScroll(dx: Float, dy: Float): Boolean
    suspend fun inputKeyboardType(text: String): Boolean
    suspend fun inputKeyboardKey(key: String, modifiers: List<String> = emptyList()): Boolean
}

/** A pairing attempt waiting for the user to compare codes. */
data class PairingSession(
    /** 6-digit code, computed on this phone. */
    val code: String
)

/** How a pairing attempt ended. */
sealed interface PairingOutcome {
    data class Approved(
        val deviceId: String,
        val deviceName: String,
        val plugins: List<String>
    ) : PairingOutcome
    data object Rejected : PairingOutcome
    data object Expired : PairingOutcome
    data object Cancelled : PairingOutcome
    data object ConnectionLost : PairingOutcome
}
