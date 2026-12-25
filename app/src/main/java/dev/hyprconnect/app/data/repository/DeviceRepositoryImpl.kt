package dev.hyprconnect.app.data.repository

import android.util.Base64
import android.util.Log
import dev.hyprconnect.app.data.local.CertificateStore
import dev.hyprconnect.app.data.local.SettingsDataStore
import dev.hyprconnect.app.data.remote.DeviceDiscovery
import dev.hyprconnect.app.data.remote.HyprConnectClient
import dev.hyprconnect.app.data.remote.JsonRpcRequest
import dev.hyprconnect.app.data.remote.PairingClient
import dev.hyprconnect.app.data.remote.PairingConnection
import dev.hyprconnect.app.data.remote.PairingException
import dev.hyprconnect.app.domain.model.Device
import dev.hyprconnect.app.domain.model.DeviceStatus
import dev.hyprconnect.app.domain.model.NowPlaying
import dev.hyprconnect.app.domain.model.Workspace
import dev.hyprconnect.app.domain.repository.DeviceRepository
import dev.hyprconnect.app.domain.repository.PairingOutcome
import dev.hyprconnect.app.domain.repository.PairingSession
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.put
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DeviceRepositoryImpl @Inject constructor(
    private val discovery: DeviceDiscovery,
    private val client: HyprConnectClient,
    private val pairingClient: PairingClient,
    private val certificateStore: CertificateStore,
    private val settings: SettingsDataStore
) : DeviceRepository {

    private val TAG = "DeviceRepository"
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val connectMutex = Mutex()

    private companion object {
        const val RECONNECT_MIN_MS = 2_000L
        const val RECONNECT_MAX_MS = 60_000L
        const val DISCOVERY_MS = 30_000L
        const val REFRESH_MS = 8_000L
    }

    /** Desktop being connected to right now, for its status. */
    private val connectingId = MutableStateFlow<String?>(null)

    private val storedDevices: Flow<List<Device>> = settings.pairedDevices.map { devices ->
        // Without its certificate a desktop cannot be recognised (e.g. after
        // restoring a backup, which leaves certificates out).
        devices.filter { certificateStore.getTrustedCertificate(it.id) != null }
    }

    override val pairedDevices: Flow<List<Device>> =
        combine(storedDevices, client.connectedDeviceId, connectingId) { devices, connected, connecting ->
            devices.map {
                it.copy(
                    status = when (it.id) {
                        connected -> DeviceStatus.Connected
                        connecting -> DeviceStatus.Connecting
                        else -> DeviceStatus.Disconnected
                    }
                )
            }
        }

    private val _discoveredDevices = MutableStateFlow<List<Device>>(emptyList())
    override val discoveredDevices: Flow<List<Device>> = _discoveredDevices.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    override val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private var discoveryJob: Job? = null
    private var nextRequestId: Int = 1000

    /** Off after the user disconnects by hand, until they connect again. */
    @Volatile private var keepConnected = true
    private val reconnectNow = Channel<Unit>(Channel.CONFLATED)

    @Volatile private var pairing: Pair<Device, PairingConnection>? = null

    init {
        scope.launch { reconnectLoop() }
        client.isConnected.drop(1).filter { !it }.onEach { reconnectNow.trySend(Unit) }.launchIn(scope)
    }

    private suspend fun reconnectLoop() {
        var wait = RECONNECT_MIN_MS
        while (true) {
            if (keepConnected && !client.isConnected.value) {
                val connected = storedDevices.first().any { connect(it) }
                wait = if (connected) RECONNECT_MIN_MS else (wait * 2).coerceAtMost(RECONNECT_MAX_MS)
            }
            delay(RECONNECT_MIN_MS)
            withTimeoutOrNull(wait) { reconnectNow.receive() }
        }
    }

    override fun startDiscovery() {
        discoveryJob?.cancel()
        _discoveredDevices.value = emptyList()
        discoveryJob = scope.launch {
            _isDiscovering.value = true
            try {
                withTimeoutOrNull(DISCOVERY_MS) {
                    discovery.discoverDevices().collect { _discoveredDevices.value = it }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Discovery failed", e)
            } finally {
                // A restarted scan has its own job and keeps the flag.
                if (discoveryJob === coroutineContext[Job]) _isDiscovering.value = false
            }
        }
    }

    override fun stopDiscovery() {
        discoveryJob?.cancel()
    }

    override suspend fun startPairing(device: Device): PairingSession {
        cancelPairing()
        val name = settings.deviceName.first().ifBlank { android.os.Build.MODEL }
        var lastError: Exception? = null
        for (host in buildCandidateList(device)) {
            try {
                val connection = pairingClient.start(host, device.port, name)
                pairing = device.copy(host = host) to connection
                return PairingSession(connection.code)
            } catch (e: CancellationException) {
                throw e
            } catch (e: PairingException) {
                // The desktop answered; another address would say the same.
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Pairing connection to $host failed: ${e.message}")
                lastError = e
            }
        }
        Log.w(TAG, "No address of ${device.name} is reachable", lastError)
        throw PairingException("Could not reach ${device.name}. Check that both are on the same network.")
    }

    override suspend fun confirmPairing() {
        val (_, connection) = pairing ?: throw PairingException("This pairing is no longer active.")
        connection.confirm()
    }

    override suspend fun awaitPairing(): PairingOutcome {
        val (target, connection) = pairing ?: return PairingOutcome.Cancelled
        val outcome = connection.outcome.await()
        if (outcome is PairingOutcome.Approved) {
            certificateStore.addTrustedCertificate(outcome.deviceId, connection.desktopCertificate)
            val device = target.copy(
                id = outcome.deviceId,
                name = outcome.deviceName,
                isPaired = true,
                availablePlugins = outcome.plugins
            )
            settings.updatePairedDevices { list -> listOf(device) + list.filter { it.id != device.id } }
            keepConnected = true
            scope.launch {
                client.disconnect()
                connect(device)
            }
        }
        connection.close()
        if (pairing?.second === connection) pairing = null
        return outcome
    }

    override fun cancelPairing() {
        pairing?.second?.close()
        pairing = null
    }

    override suspend fun unpairDevice(deviceId: String, notifyPeer: Boolean) {
        val isCurrent = client.connectedDeviceId.value == deviceId
        // Best-effort: tell the desktop to remove its trusted cert too, and
        // wait for the answer so the message is out before disconnecting.
        if (notifyPeer && isCurrent) {
            sendAndAwait(JsonRpcRequest(method = "device.unpaired", id = nextRpcId()))
        }
        settings.updatePairedDevices { list -> list.filter { it.id != deviceId } }
        certificateStore.removeTrustedCertificate(deviceId)
        if (isCurrent) client.disconnect()
    }

    override suspend fun forgetAll() {
        settings.pairedDevices.first().forEach { unpairDevice(it.id) }
        certificateStore.clearTrustedCertificates()
    }

    override suspend fun connectToDevice(device: Device): Boolean {
        keepConnected = true
        return connect(device)
    }

    /**
     * Tries the last known address and the advertised alternatives, then
     * looks the desktop up again in case its address changed.
     */
    private suspend fun connect(device: Device): Boolean = connectMutex.withLock {
        if (client.connectedDeviceId.value == device.id) return true
        connectingId.value = device.id
        try {
            tryAddresses(device) || findRefreshedDeviceTarget(device)?.let { tryAddresses(it) } == true
        } finally {
            connectingId.value = null
        }
    }

    private suspend fun tryAddresses(device: Device): Boolean {
        for (host in buildCandidateList(device)) {
            if (!client.connect(device.id, host, device.port)) continue
            settings.updatePairedDevices { list ->
                list.map {
                    if (it.id == device.id) it.copy(host = host, port = device.port, addresses = device.addresses) else it
                }
            }
            return true
        }
        return false
    }

    private suspend fun findRefreshedDeviceTarget(original: Device): Device? =
        try {
            withTimeoutOrNull(REFRESH_MS) {
                discovery.discoverDevices()
                    .mapNotNull { found ->
                        found.firstOrNull {
                            it.id == original.id && (it.host != original.host || it.port != original.port)
                        }
                    }
                    .first()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Failed to refresh discovery for ${original.id}: ${e.message}")
            null
        }

    private fun buildCandidateList(device: Device): List<String> {
        val all = LinkedHashSet<String>()
        all += device.host
        all += device.addresses
        if (all.size <= 1) return all.toList()

        val localPrefixes = localSubnetPrefixes()
        // Same-subnet first, then everything else, preserving original order.
        val (sameSubnet, other) = all.partition { ip ->
            localPrefixes.any { prefix -> ip.startsWith(prefix) }
        }
        return sameSubnet + other
    }

    private fun localSubnetPrefixes(): List<String> {
        return try {
            java.net.NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.interfaceAddresses }
                .mapNotNull { ia ->
                    val addr = ia.address ?: return@mapNotNull null
                    if (addr is java.net.Inet4Address && !addr.isLoopbackAddress) {
                        // /24 prefix as a string ("10.39.214.")
                        addr.hostAddress?.substringBeforeLast('.')?.plus('.')
                    } else null
                }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to read local interfaces: ${e.message}")
            emptyList()
        }
    }

    override fun disconnect() {
        keepConnected = false
        client.disconnect()
    }

    override suspend fun listWorkspaces(): List<Workspace> {
        val request = JsonRpcRequest(method = "workspace.list", id = nextRpcId())
        val response = sendAndAwait(request) ?: return emptyList()
        if (response.error != null) {
            Log.w(TAG, "workspace.list error: ${response.error.message}")
            return emptyList()
        }
        val resultObject = response.result as? JsonObject ?: return emptyList()
        val workspaces = resultObject["workspaces"] as? JsonArray ?: return emptyList()
        return workspaces.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            Workspace(
                id = id,
                name = obj["name"]?.jsonPrimitive?.contentOrNull ?: id.toString(),
                monitor = obj["monitor"]?.jsonPrimitive?.contentOrNull,
                windows = obj["windows"]?.jsonPrimitive?.intOrNull ?: 0,
                isActive = obj["active"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }.sortedBy { it.id }
    }

    override suspend fun switchWorkspace(id: Int): Boolean {
        val request = JsonRpcRequest(
            method = "workspace.switch",
            params = buildJsonObject { put("id", id) },
            id = nextRpcId()
        )
        val response = sendAndAwait(request) ?: return false
        if (response.error != null) {
            Log.w(TAG, "workspace.switch error: ${response.error.message}")
            return false
        }
        return true
    }

    override suspend fun getSystemVolume(): Float? {
        val response = sendAndAwait(JsonRpcRequest(method = "system.volume.get", id = nextRpcId())) ?: return null
        if (response.error != null) return null
        val resultObject = response.result as? JsonObject ?: return null
        return resultObject["level"]?.jsonPrimitive?.floatOrNull
    }

    override suspend fun setSystemVolume(level: Float): Boolean {
        val request = JsonRpcRequest(
            method = "system.volume.set",
            params = buildJsonObject { put("level", level) },
            id = nextRpcId()
        )
        val response = sendAndAwait(request) ?: return false
        return response.error == null
    }

    override suspend fun getSystemBrightness(): Float? {
        val response = sendAndAwait(JsonRpcRequest(method = "system.brightness.get", id = nextRpcId())) ?: return null
        if (response.error != null) return null
        val resultObject = response.result as? JsonObject ?: return null
        return resultObject["level"]?.jsonPrimitive?.floatOrNull
    }

    override suspend fun setSystemBrightness(level: Float): Boolean {
        val request = JsonRpcRequest(
            method = "system.brightness.set",
            params = buildJsonObject { put("level", level) },
            id = nextRpcId()
        )
        val response = sendAndAwait(request) ?: return false
        return response.error == null
    }

    override suspend fun mediaAction(action: String, player: String?): Boolean {
        val request = JsonRpcRequest(
            method = "media.$action",
            params = if (player != null) buildJsonObject { put("player", player) } else null,
            id = nextRpcId()
        )
        val response = sendAndAwait(request) ?: return false
        return response.error == null
    }

    override suspend fun getNowPlaying(): NowPlaying? {
        val response = sendAndAwait(JsonRpcRequest(method = "media.now_playing", id = nextRpcId())) ?: return null
        if (response.error != null) return null
        val result = response.result as? JsonObject ?: return null
        return NowPlaying(
            title = result["title"]?.jsonPrimitive?.contentOrNull ?: "",
            artist = result["artist"]?.jsonPrimitive?.contentOrNull ?: "",
            album = result["album"]?.jsonPrimitive?.contentOrNull ?: "",
            status = result["status"]?.jsonPrimitive?.contentOrNull ?: "stopped",
            player = result["player"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null },
            durationMs = result["duration_ms"]?.jsonPrimitive?.longOrNull ?: 0,
            positionMs = result["position_ms"]?.jsonPrimitive?.longOrNull ?: 0,
            artId = result["art_id"]?.jsonPrimitive?.contentOrNull?.ifEmpty { null }
        )
    }

    override suspend fun seekMedia(positionMs: Long, player: String?): Boolean {
        val request = JsonRpcRequest(
            method = "media.seek",
            params = buildJsonObject {
                put("position_ms", positionMs)
                if (player != null) put("player", player)
            },
            id = nextRpcId()
        )
        val result = sendAndAwait(request)?.result as? JsonObject ?: return false
        return result["success"]?.jsonPrimitive?.booleanOrNull ?: false
    }

    override suspend fun getMediaArt(artId: String): ByteArray? {
        val request = JsonRpcRequest(
            method = "media.art",
            params = buildJsonObject { put("art_id", artId) },
            id = nextRpcId()
        )
        // The desktop may have to download the cover first.
        val result = client.sendRequestAwait(request, timeoutMs = 12_000)?.result as? JsonObject ?: return null
        val data = result["data"]?.jsonPrimitive?.contentOrNull ?: return null
        return runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull()
    }

    override suspend fun inputMouseMove(dx: Float, dy: Float): Boolean {
        val request = JsonRpcRequest(
            method = "input.mouse.move",
            params = buildJsonObject {
                put("dx", dx)
                put("dy", dy)
            }
        )
        return client.sendRequest(request)
    }

    override suspend fun inputMouseClick(button: String): Boolean {
        val request = JsonRpcRequest(
            method = "input.mouse.click",
            params = buildJsonObject { put("button", button) },
            id = nextRpcId()
        )
        val response = sendAndAwait(request) ?: return false
        return response.error == null
    }

    override suspend fun inputMouseScroll(dx: Float, dy: Float): Boolean {
        val request = JsonRpcRequest(
            method = "input.mouse.scroll",
            params = buildJsonObject {
                put("dx", dx)
                put("dy", dy)
            }
        )
        return client.sendRequest(request)
    }

    override suspend fun inputKeyboardType(text: String): Boolean {
        val request = JsonRpcRequest(
            method = "input.keyboard.type",
            params = buildJsonObject { put("text", text) },
            id = nextRpcId()
        )
        val response = sendAndAwait(request) ?: return false
        return response.error == null
    }

    override suspend fun inputKeyboardKey(key: String, modifiers: List<String>): Boolean {
        val request = JsonRpcRequest(
            method = "input.keyboard.key",
            params = buildJsonObject {
                put("key", key)
                put("modifiers", kotlinx.serialization.json.JsonArray(modifiers.map { kotlinx.serialization.json.JsonPrimitive(it) }))
            },
            id = nextRpcId()
        )
        val response = sendAndAwait(request) ?: return false
        return response.error == null
    }

    private fun nextRpcId(): Int {
        nextRequestId += 1
        return nextRequestId
    }

    // Registers the deferred BEFORE sending to avoid the race between
    // sendRequest completing and the response arriving on the IO thread.
    private suspend fun sendAndAwait(request: JsonRpcRequest) =
        client.sendRequestAwait(request, timeoutMs = 5_000)
}
