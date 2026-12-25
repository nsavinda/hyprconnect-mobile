package dev.wayconnect.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.IntentCompat
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dagger.hilt.android.AndroidEntryPoint
import dev.wayconnect.app.service.ClipboardMonitor
import dev.wayconnect.app.service.FileSender
import dev.wayconnect.app.service.WayConnectService
import dev.wayconnect.app.ui.navigation.NavGraph
import dev.wayconnect.app.ui.theme.WayConnectTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject lateinit var clipboardMonitor: ClipboardMonitor
    @Inject lateinit var fileSender: FileSender

    private var sharedUris by mutableStateOf<List<Uri>>(emptyList())

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // The service is already running; let it show its notification now.
            if (granted) startService()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sharedUris = extractSharedUris(intent)
        // Recreated, e.g. by rotating: the intent is still the old one.
        if (savedInstanceState != null) fileSender.skipShared(sharedUris)

        // Start WayConnectService when the app opens
        startService()
        if (savedInstanceState == null) askForNotifications()

        setContent {
            WayConnectTheme {
                // Each screen paints its own backdrop (GlassScaffold).
                NavGraph(sharedUris = sharedUris)
            }
        }
    }

    private fun startService() {
        startForegroundService(Intent(this, WayConnectService::class.java))
    }

    /**
     * Without this permission, received files and ringing stay invisible.
     * Someone who said no is not asked again.
     */
    private fun askForNotifications() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return
        if (shouldShowRequestPermissionRationale(permission)) return
        notificationPermission.launch(permission)
    }

    override fun onResume() {
        super.onResume()
        // Reliable foreground signal: check if clipboard changed while we were away
        // and push it to the PC. This handles the common case of copying in another app.
        clipboardMonitor.onAppForeground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        sharedUris = extractSharedUris(intent)
    }

    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()

        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (uri != null) listOf(uri) else emptyList()
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
            }
            else -> emptyList()
        }
    }
}
