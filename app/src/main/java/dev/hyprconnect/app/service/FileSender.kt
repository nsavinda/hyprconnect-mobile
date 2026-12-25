package dev.hyprconnect.app.service

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.hyprconnect.app.data.remote.HyprConnectClient
import dev.hyprconnect.app.data.remote.JsonRpcMessage
import dev.hyprconnect.app.data.remote.JsonRpcRequest
import dev.hyprconnect.app.data.remote.QuicFileUploader
import dev.hyprconnect.app.domain.model.FileTransfer
import dev.hyprconnect.app.domain.model.FileTransfer.State
import dev.hyprconnect.app.domain.model.FolderBatch
import dev.hyprconnect.app.domain.repository.SettingsRepository
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Sends files to the paired desktop. Lives as long as the app process, which
 * [HyprConnectService] keeps running, so uploads continue and stay listed
 * whichever screen is open.
 */
@Singleton
class FileSender @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: HyprConnectClient,
    private val quicUploader: QuicFileUploader,
    private val settingsRepository: SettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val contentResolver get() = context.contentResolver

    // Far away from the IDs other requests on this connection use.
    private val requestIds = AtomicInteger(1_000_000_000)

    private class PendingUpload(
        val uri: Uri,
        val sentName: String,
        val fileSize: Long,
        val localId: String,
        val batchId: String?
    )

    private class OfferResult(val transferId: String, val uploadToken: String?, val quicPort: Int?)

    private sealed interface OfferOutcome {
        class Success(val result: OfferResult) : OfferOutcome
        class Failed(val reason: String) : OfferOutcome
    }

    private enum class FinalizeOutcome { SUCCESS, TIMEOUT, ERROR }

    private val _transfers = MutableStateFlow<List<FileTransfer>>(emptyList())
    val transfers: StateFlow<List<FileTransfer>> = _transfers.asStateFlow()

    val batches: StateFlow<List<FolderBatch>> = _transfers
        .map { aggregateBatches(it) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    val activeCount: StateFlow<Int> = _transfers
        .map { list -> list.count { it.isActive } }
        .stateIn(scope, SharingStarted.Eagerly, 0)

    private val overallStartMs = MutableStateFlow<Long?>(null)
    private val overallEndMs = MutableStateFlow<Long?>(null)
    private val ticks = flow {
        while (true) {
            emit(Unit)
            delay(1000)
        }
    }

    val overallElapsedMs: StateFlow<Long> = combine(overallStartMs, overallEndMs, ticks) { start, end, _ ->
        if (start == null) 0L else ((end ?: System.currentTimeMillis()) - start).coerceAtLeast(0L)
    }.stateIn(scope, SharingStarted.WhileSubscribed(5000), 0L)

    private val canceledTransfers = ConcurrentHashMap.newKeySet<String>()
    private val canceledBatches = ConcurrentHashMap.newKeySet<String>()

    // By local ID: what the desktop calls the transfer, and how to break off
    // its running HTTP upload.
    private val remoteIds = ConcurrentHashMap<String, String>()
    private val runningUploads = ConcurrentHashMap<String, () -> Unit>()

    // Caps in-flight uploads so a folder pick of N files doesn't overrun the
    // JSON-RPC channel and the daemon. Resized when the user changes the
    // setting; in-flight uploads continue against the old semaphore.
    @Volatile private var gate = Semaphore(4)

    // FIFO pending queue feeding a fixed pool of workers. Producers
    // (folder walk, file picker) submit files as they are discovered; workers
    // start with the first one instead of waiting for the whole folder.
    private val pendingMutex = Mutex()
    private val pending = ArrayDeque<PendingUpload>()
    private val pendingSignal = Channel<Unit>(Channel.UNLIMITED)

    private var lastShare: List<Uri>? = null

    init {
        scope.launch {
            settingsRepository.maxConcurrentTransfers.collect { gate = Semaphore(it.coerceIn(1, MAX_WORKERS)) }
        }
        repeat(MAX_WORKERS) {
            scope.launch {
                while (true) runUpload(nextPending())
            }
        }
    }

    fun sendFile(uri: Uri) = enqueue(uri, relativePath = null, batchId = null, batchRoot = null)

    /**
     * Sends files shared from another app. The screen calls this whenever it
     * opens, so the same share (the same list object) is sent only once.
     */
    @Synchronized
    fun sendShared(uris: List<Uri>) {
        if (uris === lastShare) return
        lastShare = uris
        uris.forEach(::sendFile)
    }

    /** For a share that was already sent before the activity was recreated. */
    @Synchronized
    fun skipShared(uris: List<Uri>) {
        lastShare = uris
    }

    /**
     * Sends every file in a picked folder, preserving the folder structure.
     * The daemon creates subdirectories as needed.
     */
    fun sendFolder(treeUri: Uri) {
        scope.launch {
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root == null || !root.isDirectory) return@launch
            val rootName = root.name?.takeIf { it.isNotBlank() } ?: "folder"
            walkAndSend(root, rootName, UUID.randomUUID().toString(), rootName)
        }
    }

    private fun walkAndSend(dir: DocumentFile, relPath: String, batchId: String, batchRoot: String) {
        for (child in dir.listFiles()) {
            if (batchId in canceledBatches) return
            if (child.isDirectory) {
                val name = child.name?.takeIf { it.isNotBlank() } ?: continue
                walkAndSend(child, "$relPath/$name", batchId, batchRoot)
            } else if (child.isFile) {
                enqueue(child.uri, relPath, batchId, batchRoot)
            }
        }
    }

    fun cancel(id: String) = cancelWhere { it.id == id }

    fun cancelBatch(batchId: String) {
        // Also stops files of the folder that are not listed yet.
        canceledBatches.add(batchId)
        cancelWhere { it.batchId == batchId }
    }

    private fun cancelWhere(match: (FileTransfer) -> Boolean) {
        val ids = _transfers.value.filter { it.isActive && match(it) }.map { it.id }
        canceledTransfers.addAll(ids)
        ids.forEach { finish(it, "Canceled", State.CANCELED) }
        // Closing connections is network work, which the main thread may not do.
        scope.launch {
            pendingMutex.withLock { pending.removeAll { it.localId in canceledTransfers } }
            ids.forEach {
                runningUploads.remove(it)?.invoke()
                cancelOnDesktop(it)
            }
        }
    }

    /** Lets the desktop delete the partial file at once. */
    private suspend fun cancelOnDesktop(localId: String) {
        val transferId = remoteIds.remove(localId) ?: return
        client.sendRequest(
            JsonRpcRequest(
                method = "file.cancel",
                params = buildJsonObject {
                    put("transfer_id", transferId)
                    put("reason", "canceled on the phone")
                },
                id = requestIds.incrementAndGet()
            )
        )
    }

    /** Removes finished transfers from the list. Folders stay until all of their files are done. */
    fun clearFinished() {
        _transfers.update { list ->
            val activeBatches = list.filter { it.isActive }.mapNotNull { it.batchId }.toSet()
            list.filter { it.isActive || it.batchId in activeBatches }
        }
        if (_transfers.value.isEmpty()) {
            overallStartMs.value = null
            overallEndMs.value = null
        }
    }

    private fun enqueue(uri: Uri, relativePath: String?, batchId: String?, batchRoot: String?) {
        scope.launch {
            if (batchId != null && batchId in canceledBatches) return@launch
            val localId = UUID.randomUUID().toString()
            val (displayName, fileSize) = try {
                queryFile(uri)
            } catch (e: Exception) {
                Log.w(TAG, "Cannot read $uri: ${e.message}")
                null to 0L
            }
            val sentName = listOfNotNull(relativePath?.trim('/')?.takeIf { it.isNotBlank() }, displayName ?: "shared-file")
                .joinToString("/")

            if (overallStartMs.value == null || overallEndMs.value != null) {
                overallStartMs.value = System.currentTimeMillis()
                overallEndMs.value = null
            }
            _transfers.update {
                it + FileTransfer(
                    id = localId,
                    name = sentName,
                    size = fileSize,
                    status = "Queued",
                    batchId = batchId,
                    batchRoot = batchRoot,
                    startMs = System.currentTimeMillis()
                )
            }

            if (!client.isConnected.value) {
                finish(localId, "Not Connected", State.FAILED)
                return@launch
            }
            pendingMutex.withLock { pending.add(PendingUpload(uri, sentName, fileSize, localId, batchId)) }
            pendingSignal.trySend(Unit)
        }
    }

    private suspend fun nextPending(): PendingUpload {
        while (true) {
            pendingMutex.withLock { pending.removeFirstOrNull() }?.let { return it }
            pendingSignal.receive()
        }
    }

    private suspend fun runUpload(task: PendingUpload) {
        val id = task.localId
        try {
            if (checkCanceled(task)) return
            val quicEnabled = settingsRepository.quicTransfer.first()

            // The gate covers the offer and the data only. Finalizing runs on
            // its own, so the worker can pick up the next file as soon as the
            // bytes are on the wire.
            var viaQuic = false
            val offer = gate.withPermit {
                if (checkCanceled(task)) return
                updateStatus(id, "Starting")
                val offer = when (val outcome = offerTransfer(task.sentName, task.fileSize, quicEnabled)) {
                    is OfferOutcome.Failed -> return finish(id, outcome.reason, State.FAILED)
                    is OfferOutcome.Success -> outcome.result
                }
                remoteIds[id] = offer.transferId
                if (checkCanceled(task)) return

                viaQuic = quicEnabled && offer.uploadToken != null && offer.quicPort != null &&
                    sendViaQuic(task, offer.uploadToken, offer.quicPort)
                if (checkCanceled(task)) return
                if (!viaQuic && !sendViaTcpChunks(task, offer.transferId)) return
                offer
            }
            if (checkCanceled(task)) return
            scope.launch { finalizeUpload(task, offer.transferId, if (viaQuic) "QUIC" else "TCP") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Upload failed: ${e.message}", e)
            finish(id, "Failed: ${e.message}", State.FAILED)
            cancelOnDesktop(id)
        }
    }

    private suspend fun finalizeUpload(task: PendingUpload, transferId: String, method: String) {
        val id = task.localId
        try {
            update(id) { it.copy(status = "Finalizing", progress = 1f, speed = 0L) }
            val hash = computeHash(task.uri, task.fileSize)
            var outcome = completeTransfer(transferId, task.sentName, hash)
            if (outcome == FinalizeOutcome.TIMEOUT) outcome = completeTransfer(transferId, task.sentName, hash)
            when (outcome) {
                FinalizeOutcome.SUCCESS -> finish(id, "Completed ($method)", State.DONE)
                FinalizeOutcome.TIMEOUT -> finish(id, "Completed (Confirmation Timeout)", State.DONE)
                FinalizeOutcome.ERROR -> finish(id, "Finalize Failed", State.FAILED)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            finish(id, "Failed: ${e.message}", State.FAILED)
        } finally {
            remoteIds.remove(id)
        }
    }

    /** Returns false to fall back to TCP, unless the transfer was canceled. */
    private suspend fun sendViaQuic(task: PendingUpload, uploadToken: String, quicPort: Int): Boolean {
        val host = client.connectedHost ?: return false
        updateStatus(task.localId, "Uploading (QUIC)")
        val meter = ProgressMeter(task, everyMs = 500)
        val result = try {
            quicUploader.upload(
                host = host,
                quicPort = quicPort,
                uploadToken = uploadToken,
                uri = task.uri,
                fileSize = task.fileSize,
                contentResolver = contentResolver,
                shouldCancel = { isCanceled(task) },
                onStart = { abort -> runningUploads[task.localId] = abort },
                onProgress = meter::report
            )
        } finally {
            runningUploads.remove(task.localId)
        }
        if (!result.success && !isCanceled(task)) {
            Log.w(TAG, "QUIC upload failed: ${result.error}, falling back to TCP")
            updateStatus(task.localId, "QUIC Failed, Using TCP")
        }
        return result.success
    }

    private suspend fun sendViaTcpChunks(task: PendingUpload, transferId: String): Boolean {
        val input = contentResolver.openInputStream(task.uri)
        if (input == null) {
            finish(task.localId, "Cannot Open File", State.FAILED)
            cancelOnDesktop(task.localId)
            return false
        }
        input.use {
            val meter = ProgressMeter(task, everyMs = 1000)
            val buffer = ByteArray(CHUNK_SIZE)
            var offset = 0L
            while (true) {
                if (checkCanceled(task)) return false
                val read = input.read(buffer)
                if (read <= 0) return true
                if (!sendChunk(transferId, offset, Base64.encodeToString(buffer, 0, read, Base64.NO_WRAP))) {
                    finish(task.localId, "Chunk Upload Failed", State.FAILED)
                    return false
                }
                offset += read
                meter.report(offset)
            }
        }
    }

    /** Publishes progress and speed, at most once per [everyMs]. */
    private inner class ProgressMeter(private val task: PendingUpload, private val everyMs: Long) {
        private var lastMs = System.currentTimeMillis()
        private var lastBytes = 0L

        fun report(bytesSent: Long) {
            val now = System.currentTimeMillis()
            if (now - lastMs < everyMs) return
            val speed = (bytesSent - lastBytes) * 1000 / (now - lastMs)
            val progress = if (task.fileSize > 0) (bytesSent.toFloat() / task.fileSize).coerceIn(0f, 1f) else 0f
            update(task.localId) { it.copy(progress = progress, speed = speed) }
            lastMs = now
            lastBytes = bytesSent
        }
    }

    private fun computeHash(uri: Uri, fileSize: Long): String? {
        if (fileSize !in 1..HASH_LIMIT) return null
        return contentResolver.openInputStream(uri)?.use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }

    private suspend fun offerTransfer(fileName: String, fileSize: Long, quicEnabled: Boolean): OfferOutcome {
        val request = JsonRpcRequest(
            method = "file.offer",
            params = buildJsonObject {
                put("filename", fileName)
                put("size", fileSize)
                put("mime_type", "application/octet-stream")
                put("quic", quicEnabled)
            },
            id = requestIds.incrementAndGet()
        )
        val response = awaitResponse(request) {
            return OfferOutcome.Failed("Failed to send offer (connection lost)")
        } ?: return OfferOutcome.Failed("Offer timed out (no response from daemon)")

        response.error?.let { return OfferOutcome.Failed("Daemon rejected offer: ${it.message}") }
        val result = response.result as? JsonObject
            ?: return OfferOutcome.Failed("Invalid offer response format")
        if (result["accepted"]?.jsonPrimitive?.booleanOrNull == false) {
            return OfferOutcome.Failed("Offer rejected by daemon")
        }
        val transferId = result["transfer_id"]?.jsonPrimitive?.contentOrNull
            ?: return OfferOutcome.Failed("Missing transfer_id in response")
        return OfferOutcome.Success(
            OfferResult(
                transferId,
                uploadToken = result["upload_token"]?.jsonPrimitive?.contentOrNull,
                quicPort = result["quic_port"]?.jsonPrimitive?.intOrNull
            )
        )
    }

    private suspend fun sendChunk(transferId: String, offset: Long, base64Data: String): Boolean =
        client.sendRequest(
            JsonRpcRequest(
                method = "file.chunk",
                params = buildJsonObject {
                    put("transfer_id", transferId)
                    put("offset", offset)
                    put("data", base64Data)
                }
            )
        )

    private suspend fun completeTransfer(transferId: String, fileName: String, sha256: String?): FinalizeOutcome {
        val request = JsonRpcRequest(
            method = "file.complete",
            params = buildJsonObject {
                put("transfer_id", transferId)
                put("filename", fileName)
                if (!sha256.isNullOrBlank()) put("sha256", sha256)
            },
            id = requestIds.incrementAndGet()
        )
        val response = awaitResponse(request) { return FinalizeOutcome.ERROR } ?: return FinalizeOutcome.TIMEOUT
        val success = (response.result as? JsonObject)?.get("success")?.jsonPrimitive?.booleanOrNull
        return if (response.error != null || success == false) FinalizeOutcome.ERROR else FinalizeOutcome.SUCCESS
    }

    /** Sends [request] and returns its response, or null if none came in time. */
    private suspend inline fun awaitResponse(request: JsonRpcRequest, onSendFailed: () -> Nothing): JsonRpcMessage? {
        // Listen before sending, so that a quick response is not missed.
        val response = scope.async(start = CoroutineStart.UNDISPATCHED) {
            withTimeoutOrNull(20_000) {
                client.incomingMessages.first { it.id == request.id && it.isResponse() }
            }
        }
        if (!client.sendRequest(request)) {
            response.cancel()
            onSendFailed()
        }
        return response.await()
    }

    private fun isCanceled(task: PendingUpload): Boolean =
        task.localId in canceledTransfers || (task.batchId != null && task.batchId in canceledBatches)

    private suspend fun checkCanceled(task: PendingUpload): Boolean {
        if (!isCanceled(task)) return false
        finish(task.localId, "Canceled", State.CANCELED)
        // The desktop may have accepted the offer only after the user canceled.
        cancelOnDesktop(task.localId)
        return true
    }

    /** Changes a transfer that is still active; finished ones stay as they are. */
    private fun update(id: String, change: (FileTransfer) -> FileTransfer) {
        _transfers.update { list -> list.map { if (it.id == id && it.isActive) change(it) else it } }
    }

    private fun updateStatus(id: String, status: String) = update(id) { it.copy(status = status, speed = 0L) }

    private fun finish(id: String, status: String, state: State) {
        update(id) { it.copy(status = status, state = state, speed = 0L, endMs = System.currentTimeMillis()) }
        if (overallEndMs.value == null && _transfers.value.none { it.isActive }) {
            overallEndMs.value = System.currentTimeMillis()
        }
    }

    private fun queryFile(uri: Uri): Pair<String?, Long> {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val size = cursor.getColumnIndex(OpenableColumns.SIZE)
                return (if (name >= 0) cursor.getString(name) else null) to (if (size >= 0) cursor.getLong(size) else 0L)
            }
        }
        return null to 0L
    }

    companion object {
        private const val TAG = "FileSender"
        private const val MAX_WORKERS = 16
        private const val CHUNK_SIZE = 2 * 1024 * 1024
        private const val HASH_LIMIT = 32L * 1024 * 1024

        internal fun aggregateBatches(list: List<FileTransfer>): List<FolderBatch> =
            list.filter { it.batchId != null }.groupBy { it.batchId!! }.map { (id, files) ->
                val active = files.any { it.isActive }
                FolderBatch(
                    id = id,
                    rootName = files.firstNotNullOfOrNull { it.batchRoot } ?: "folder",
                    totalFiles = files.size,
                    completedFiles = files.count { it.state == State.DONE },
                    totalSize = files.sumOf { it.size },
                    transferredBytes = files.sumOf { (it.size.toDouble() * it.progress.coerceIn(0f, 1f)).toLong() },
                    activeSpeed = files.filter { it.isActive }.sumOf { it.speed },
                    active = active,
                    startMs = files.mapNotNull { it.startMs }.minOrNull(),
                    endMs = if (active) null else files.mapNotNull { it.endMs }.maxOrNull()
                )
            }.sortedBy { it.rootName }
    }
}
