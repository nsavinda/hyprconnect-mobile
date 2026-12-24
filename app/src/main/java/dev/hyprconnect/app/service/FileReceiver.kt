package dev.hyprconnect.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.hyprconnect.app.data.remote.HyprConnectClient
import dev.hyprconnect.app.data.remote.JsonRpcRequest
import dev.hyprconnect.app.data.remote.QuicFileUploader
import java.io.File
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Fetches files the paired desktop offers and saves them to Downloads/HyprConnect. */
@Singleton
class FileReceiver @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: HyprConnectClient,
    private val files: QuicFileUploader
) {
    private val notifications = context.getSystemService(NotificationManager::class.java)

    suspend fun receive(offer: JsonObject) {
        val transferId = offer.text("transfer_id") ?: return
        val token = offer.text("token") ?: return
        val port = offer["port"]?.jsonPrimitive?.intOrNull ?: return
        val size = offer["size"]?.jsonPrimitive?.longOrNull ?: return
        val host = client.connectedHost ?: return
        val name = safeName(offer.text("filename"))
        val notificationId = transferId.hashCode()

        createChannel()
        val error = try {
            showProgress(notificationId, name, 0)
            var shown = 0
            val saved = save(name) { out ->
                files.download(host, port, token, size, out) { received ->
                    val percent = if (size > 0) (received * 100 / size).toInt() else 100
                    // Android drops notifications that are updated too often.
                    if (percent >= shown + 5) {
                        shown = percent
                        showProgress(notificationId, name, percent)
                    }
                }
            }
            showSaved(notificationId, name, saved)
            null
        } catch (e: CancellationException) {
            notifications.cancel(notificationId)
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Receiving failed: ${e.message}")
            notifications.notify(
                notificationId,
                base("Could not receive $name").setContentText(e.message).setAutoCancel(true).build()
            )
            e.message ?: "the phone could not save the file"
        }

        client.sendRequest(JsonRpcRequest(
            method = "file.received",
            params = buildJsonObject {
                put("transfer_id", transferId)
                put("success", error == null)
                error?.let { put("error", it) }
            }
        ))
    }

    /** Creates the file, lets [write] fill it and removes it again on failure. */
    private suspend fun save(name: String, write: suspend (OutputStream) -> Unit): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // Shared Downloads would need a storage permission here.
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), FOLDER).apply { mkdirs() }
            val file = generateSequence(0) { it + 1 }
                .map { File(dir, if (it == 0) name else "($it) $name") }
                .first { !it.exists() }
            try {
                file.outputStream().use { write(it) }
            } catch (e: Exception) {
                file.delete()
                throw e
            }
            return null
        }

        val resolver = context.contentResolver
        val extension = name.substringAfterLast('.', "").lowercase()
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE,
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }) ?: throw IOException("The phone's storage is not available")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("The phone's storage is not available")).use { write(it) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun createChannel() = notifications.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, "Received files", NotificationManager.IMPORTANCE_DEFAULT).apply {
            setSound(null, null)
        }
    )

    private fun base(title: String) = NotificationCompat.Builder(context, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_download_done)
        .setContentTitle(title)

    private fun showProgress(id: Int, name: String, percent: Int) = notifications.notify(
        id,
        base("Receiving $name")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setProgress(100, percent, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    )

    private fun showSaved(id: Int, name: String, uri: Uri?) {
        val note = base("Received $name").setAutoCancel(true)
        if (uri != null) {
            val open = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, context.contentResolver.getType(uri))
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            note.setContentText("Saved in Downloads/$FOLDER. Tap to open.")
                .setContentIntent(PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_IMMUTABLE))
        }
        notifications.notify(id, note.build())
    }

    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull

    companion object {
        private const val TAG = "FileReceiver"
        private const val CHANNEL_ID = "hyprconnect_files"
        private const val FOLDER = "HyprConnect"

        /** Reduces a name chosen by the desktop to a plain file name. */
        fun safeName(name: String?): String = name.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .filterNot { it.isISOControl() || it in "<>:\"|?*" }
            .trim().trimStart('.')
            .take(120)
            .ifEmpty { "file" }
    }
}
