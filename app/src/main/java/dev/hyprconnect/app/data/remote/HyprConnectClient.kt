package dev.hyprconnect.app.data.remote

import android.util.Log
import dev.hyprconnect.app.data.local.CertificateStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLSocket

@Singleton
class HyprConnectClient @Inject constructor(
    private val certificateStore: CertificateStore
) {
    private val TAG = "HyprConnectClient"
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private var socket: SSLSocket? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null
    private val writeMutex = Mutex()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    var connectedHost: String? = null
        private set

    /** ID of the paired desktop at the other end, or null when offline. */
    private val _connectedDeviceId = MutableStateFlow<String?>(null)
    val connectedDeviceId: StateFlow<String?> = _connectedDeviceId.asStateFlow()

    private val connectMutex = Mutex()

    private val _incomingRequests = MutableSharedFlow<JsonRpcRequest>(extraBufferCapacity = 64)
    val incomingRequests: SharedFlow<JsonRpcRequest> = _incomingRequests.asSharedFlow()

    private val _incomingMessages = MutableSharedFlow<JsonRpcMessage>(extraBufferCapacity = 64)
    val incomingMessages: SharedFlow<JsonRpcMessage> = _incomingMessages.asSharedFlow()

    // Registered before sending — completed when the matching response arrives.
    private val pendingRequests = ConcurrentHashMap<Int, CompletableDeferred<JsonRpcMessage>>()

    /**
     * Connects to a paired desktop, accepting only the certificate stored for
     * it. Everything sent through this client goes to a verified device.
     */
    suspend fun connect(
        deviceId: String,
        host: String,
        port: Int,
        connectTimeoutMs: Int = 6000
    ): Boolean = connectMutex.withLock {
        withContext(Dispatchers.IO) {
            val pin = certificateStore.getTrustedCertificate(deviceId) ?: return@withContext false
            try {
                val newSocket = TlsConnector(certificateStore).openPinned(host, port, pin, connectTimeoutMs)
                disconnect()
                val newReader = BufferedReader(InputStreamReader(newSocket.inputStream))
                socket = newSocket
                reader = newReader
                writer = BufferedWriter(OutputStreamWriter(newSocket.outputStream))
                connectedHost = host
                _connectedDeviceId.value = deviceId
                _isConnected.value = true
                startListening(newSocket, newReader)
                true
            } catch (e: Exception) {
                Log.w(TAG, "Connection to $host:$port failed: ${e.message}")
                false
            }
        }
    }

    private fun startListening(source: SSLSocket, input: BufferedReader) {
        scope.launch {
            try {
                while (isActive) {
                    val line = input.readLine() ?: break
                    try {
                        val message = json.decodeFromString<JsonRpcMessage>(line)
                        // Complete any awaiting deferred first — before SharedFlow emission
                        // so sendRequestAwait() callers never miss a response.
                        message.id?.let { id -> pendingRequests[id]?.complete(message) }

                        _incomingMessages.emit(message)

                        if (message.isRequest()) {
                            val request = JsonRpcRequest(
                                jsonrpc = message.jsonrpc,
                                method = message.method!!,
                                params = message.params,
                                id = message.id
                            )
                            _incomingRequests.emit(request)
                        }
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to parse message", e)
                    }
                }
            } catch (e: Exception) {
                Log.d(TAG, "Read ended: ${e.message}")
            } finally {
                // A newer connection may have replaced this one already.
                if (socket === source) disconnect()
            }
        }
    }

    /**
     * Send a request and reliably await its response.
     *
     * Registers a CompletableDeferred keyed by request ID *before* sending, so the
     * response can never arrive and be dropped between the send and the collect.
     */
    suspend fun sendRequestAwait(
        request: JsonRpcRequest,
        timeoutMs: Long = 10_000
    ): JsonRpcMessage? {
        val id = request.id ?: return run {
            sendRequest(request)
            null
        }
        val deferred = CompletableDeferred<JsonRpcMessage>()
        pendingRequests[id] = deferred
        return try {
            if (!sendRequest(request)) {
                Log.w(TAG, "sendRequestAwait: failed to send request id=$id")
                return null
            }
            withTimeout(timeoutMs) { deferred.await() }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "sendRequestAwait: request id=$id timed out after ${timeoutMs}ms")
            null
        } catch (e: Exception) {
            Log.w(TAG, "sendRequestAwait: request id=$id cancelled: ${e.message}")
            null
        } finally {
            pendingRequests.remove(id)
        }
    }

    suspend fun sendRequest(request: JsonRpcRequest): Boolean = withContext(Dispatchers.IO) {
        if (!_isConnected.value) return@withContext false
        try {
            val line = json.encodeToString(request)
            writeMutex.withLock {
                val currentWriter = writer ?: return@withContext false
                currentWriter.write(line)
                currentWriter.newLine()
                currentWriter.flush()
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Send request failed: ${e.message}")
            disconnect()
            false
        }
    }

    suspend fun sendResponse(response: JsonRpcResponse): Boolean = withContext(Dispatchers.IO) {
        if (!_isConnected.value) return@withContext false
        try {
            val line = json.encodeToString(response)
            writeMutex.withLock {
                val currentWriter = writer ?: return@withContext false
                currentWriter.write(line)
                currentWriter.newLine()
                currentWriter.flush()
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Send response failed: ${e.message}")
            false
        }
    }

    @Synchronized
    fun disconnect() {
        if (!_isConnected.value && socket == null) return
        Log.d(TAG, "Disconnecting client...")
        _isConnected.value = false
        _connectedDeviceId.value = null
        connectedHost = null
        // Cancel all pending request deferreds so callers don't hang.
        pendingRequests.values.forEach { it.cancel() }
        pendingRequests.clear()
        val closing = socket
        socket = null
        reader = null
        writer = null
        // Closing TLS writes to the network, which the main thread may not do.
        scope.launch { runCatching { closing?.close() } }
    }
}
