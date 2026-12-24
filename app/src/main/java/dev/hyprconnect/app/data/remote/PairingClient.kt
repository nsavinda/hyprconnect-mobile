package dev.hyprconnect.app.data.remote

import android.util.Log
import dev.hyprconnect.app.data.local.CertificateStore
import dev.hyprconnect.app.domain.repository.PairingOutcome
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A pairing step failed; [message] is fit to show to the user. */
class PairingException(message: String) : Exception(message)

/** Opens [PairingConnection]s. */
class PairingClient @Inject constructor(private val certificateStore: CertificateStore) {

    /** Connects and runs the key check. Afterwards the user compares codes. */
    suspend fun start(host: String, port: Int, deviceName: String): PairingConnection =
        withContext(Dispatchers.IO) {
            val socket = TlsConnector(certificateStore).openForPairing(host, port, CONNECT_TIMEOUT_MS)
            val connection = PairingConnection(socket, certificateStore.getSelfCertificate())
            try {
                connection.exchange(deviceName)
                connection
            } catch (e: Exception) {
                connection.close()
                throw e
            }
        }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 6000
    }
}

/**
 * One pairing attempt on its own connection. The desktop at the other end is
 * unverified, so this is kept apart from [HyprConnectClient]: notifications,
 * clipboard and battery data can never reach it.
 */
class PairingConnection internal constructor(
    private val socket: SSLSocket,
    private val selfCertificate: X509Certificate
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val writer = socket.outputStream.bufferedWriter()
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonRpcMessage>>()
    private val nextId = AtomicInteger(1)
    @Volatile private var sessionId = ""

    @Volatile private var confirmed = false

    /** The certificate the code vouches for, and the only one to store. */
    val desktopCertificate = socket.session.peerCertificates.first() as X509Certificate

    lateinit var code: String
        private set

    /** Completes once, when the attempt ends for whatever reason. */
    val outcome = CompletableDeferred<PairingOutcome>()

    init {
        scope.launch { readLoop() }
    }

    internal suspend fun exchange(deviceName: String) {
        val phoneNonce = PairingCrypto.newNonce()
        val offer = call("pair.request", buildJsonObject {
            put("protocol", PairingCrypto.PROTOCOL_VERSION)
            put("device_name", deviceName)
            put("device_type", "phone")
            put("commitment", PairingCrypto.toHex(PairingCrypto.commitment(phoneNonce)))
        })
        if (offer["protocol"]?.jsonPrimitive?.contentOrNull != PairingCrypto.PROTOCOL_VERSION.toString()) {
            throw PairingException("The desktop runs an older HyprConnect. Update it and try again.")
        }
        // The phone's nonce may only be revealed once the desktop's is known.
        val desktopNonce = PairingCrypto.parseNonce(offer["nonce"]?.jsonPrimitive?.contentOrNull)
            ?: throw PairingException("The desktop sent an invalid reply.")
        sessionId = offer["session_id"]?.jsonPrimitive?.contentOrNull
            ?: throw PairingException("The desktop sent an invalid reply.")

        code = PairingCrypto.verificationCode(
            PairingCrypto.fingerprint(selfCertificate.encoded),
            PairingCrypto.fingerprint(desktopCertificate.encoded),
            phoneNonce,
            desktopNonce
        )
        call("pair.reveal", buildJsonObject {
            put("session_id", sessionId)
            put("nonce", PairingCrypto.toHex(phoneNonce))
        })
    }

    /** The user says the codes match. The result arrives through [outcome]. */
    suspend fun confirm() {
        confirmed = true
        val result = call("pair.complete", buildJsonObject { put("session_id", sessionId) })
        if (result["status"]?.jsonPrimitive?.contentOrNull == "approved") approve(result)
    }

    fun close() {
        outcome.complete(PairingOutcome.Cancelled)
        // Closing the connection is what cancels the request on the desktop.
        scope.launch { runCatching { socket.close() } }
    }

    private suspend fun call(method: String, params: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val id = nextId.getAndIncrement()
        val reply = CompletableDeferred<JsonRpcMessage>()
        pending[id] = reply
        try {
            val line = json.encodeToString(JsonRpcRequest(method = method, params = params, id = id))
            synchronized(writer) {
                writer.write(line)
                writer.newLine()
                writer.flush()
            }
            val message = withTimeoutOrNull(CALL_TIMEOUT_MS) { reply.await() }
                ?: throw PairingException("The desktop did not answer.")
            message.error?.let { throw PairingException(it.message.replaceFirstChar(Char::uppercase)) }
            message.result as? JsonObject ?: throw PairingException("The desktop sent an invalid reply.")
        } finally {
            pending.remove(id)
        }
    }

    private fun readLoop() {
        try {
            socket.inputStream.bufferedReader().forEachLine { line ->
                val message = runCatching { json.decodeFromString<JsonRpcMessage>(line) }.getOrNull()
                    ?: return@forEachLine
                message.id?.let { pending[it]?.complete(message) }
                val params = message.params as? JsonObject ?: return@forEachLine
                if (params["session_id"] != JsonPrimitive(sessionId)) return@forEachLine
                when (message.method) {
                    "pair.approved" -> approve(params)
                    "pair.closed" -> outcome.complete(
                        when (params["reason"]?.jsonPrimitive?.contentOrNull) {
                            "rejected" -> PairingOutcome.Rejected
                            "expired" -> PairingOutcome.Expired
                            else -> PairingOutcome.Cancelled
                        }
                    )
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "Pairing connection ended: ${e.message}")
        } finally {
            outcome.complete(PairingOutcome.ConnectionLost)
            val lost = PairingException("The connection to the desktop was lost.")
            pending.values.forEach { it.completeExceptionally(lost) }
        }
    }

    private fun approve(payload: JsonObject) {
        // The desktop cannot finish a pairing this phone's user has not confirmed.
        if (!confirmed) return
        val id = payload["device_id"]?.jsonPrimitive?.contentOrNull ?: return
        outcome.complete(
            PairingOutcome.Approved(
                deviceId = id,
                deviceName = payload["device_name"]?.jsonPrimitive?.contentOrNull ?: id,
                plugins = runCatching {
                    payload["plugins"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }
                }.getOrNull().orEmpty()
            )
        )
    }

    private companion object {
        const val TAG = "PairingConnection"
        const val CALL_TIMEOUT_MS = 10_000L
    }
}
