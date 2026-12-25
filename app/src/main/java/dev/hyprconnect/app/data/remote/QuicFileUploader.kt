package dev.hyprconnect.app.data.remote

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import dev.hyprconnect.app.data.local.CertificateStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.io.OutputStream
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.SSLContext

/**
 * Uploads files over HTTPS using OkHttp with the daemon's pinned certificate.
 *
 * Trusts only the certificates stored by pairing, so no manual CA installation
 * is needed.
 */
@Singleton
class QuicFileUploader @Inject constructor(
    private val certificateStore: CertificateStore
) {
    private val TAG = "QuicFileUploader"

    private val client: OkHttpClient by lazy {
        // Looks the pins up per connection, so newly paired desktops work.
        val trustManager = PinnedTrustManager(certificateStore::getTrustedCertificates)
        val sslContext = SSLContext.getInstance("TLSv1.3")
        sslContext.init(null, arrayOf(trustManager), SecureRandom())

        // Permit enough parallel uploads for our app-level gate (capped at 16).
        // OkHttp's defaults (maxRequestsPerHost=5) would otherwise serialize folder
        // uploads onto the same daemon regardless of our chosen concurrency.
        val dispatcher = Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 16
        }

        OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .sslSocketFactory(sslContext.socketFactory, trustManager)
            .hostnameVerifier { _, _ -> true } // the exact certificate is pinned
            .connectTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.MINUTES)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    data class UploadResult(
        val success: Boolean,
        val bytesReceived: Long = 0,
        val sha256: String? = null,
        val error: String? = null
    )

    /**
     * Upload a file via HTTPS to the daemon.
     *
     * @param host         daemon IP address
     * @param quicPort     daemon upload port (typically 17540)
     * @param uploadToken  one-time token from file.offer response
     * @param uri          content URI of the file to upload
     * @param fileSize     known file size in bytes
     * @param contentResolver for opening the URI stream
     * @param onStart      receives a function that aborts the upload at once
     * @param onProgress   called with bytes sent so far
     * @return UploadResult with success/failure and server response
     */
    suspend fun upload(
        host: String,
        quicPort: Int,
        uploadToken: String,
        uri: Uri,
        fileSize: Long,
        contentResolver: ContentResolver,
        shouldCancel: (() -> Boolean)? = null,
        onStart: ((abort: () -> Unit) -> Unit)? = null,
        onProgress: ((bytesSent: Long) -> Unit)? = null
    ): UploadResult = withContext(Dispatchers.IO) {
        val url = "https://$host:$quicPort/upload/$uploadToken"
        Log.d(TAG, "Starting HTTPS upload to $url ($fileSize bytes)")

        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = fileSize

            override fun writeTo(sink: BufferedSink) {
                contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(256 * 1024)
                    var bytesSent = 0L
                    while (true) {
                        if (shouldCancel?.invoke() == true) {
                            throw IOException("Canceled")
                        }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        bytesSent += read
                        onProgress?.invoke(bytesSent)
                    }
                } ?: throw IllegalStateException("Cannot open file URI")
            }
        }

        val request = Request.Builder()
            .url(url)
            .put(body)
            .build()

        try {
            val call = client.newCall(request)
            onStart?.invoke(call::cancel)
            call.execute().use { response ->
                val responseBody = response.body?.string() ?: ""
                Log.d(TAG, "Upload response: status=${response.code} protocol=${response.protocol} body=$responseBody")

                if (response.isSuccessful) {
                    parseUploadResponse(responseBody)
                } else {
                    UploadResult(false, error = "HTTP ${response.code}: $responseBody")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "HTTPS upload failed: ${e.message}", e)
            UploadResult(false, error = e.message ?: "Upload failed")
        }
    }

    /**
     * Downloads a file the desktop offered with `file.incoming` into [out].
     * Throws if it could not be fetched completely.
     */
    suspend fun download(
        host: String,
        port: Int,
        token: String,
        size: Long,
        out: OutputStream,
        onProgress: (received: Long) -> Unit
    ) = withContext(Dispatchers.IO) {
        val url = HttpUrl.Builder().scheme("https").host(host).port(port)
            .addPathSegment("download").addPathSegment(token).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("The desktop no longer offers this file")
            val input = response.body?.byteStream() ?: throw IOException("Empty reply")
            val buffer = ByteArray(256 * 1024)
            var received = 0L
            while (true) {
                ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                received += read
                onProgress(received)
            }
            if (received != size) throw IOException("The file arrived incomplete")
        }
    }

    private fun parseUploadResponse(body: String): UploadResult {
        return try {
            val bytesReceived = Regex("\"bytes_received\"\\s*:\\s*(\\d+)")
                .find(body)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val sha256 = Regex("\"sha256\"\\s*:\\s*\"([a-f0-9]+)\"")
                .find(body)?.groupValues?.get(1)
            UploadResult(success = true, bytesReceived = bytesReceived, sha256 = sha256)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse upload response: $body", e)
            UploadResult(success = true, bytesReceived = 0)
        }
    }
}
