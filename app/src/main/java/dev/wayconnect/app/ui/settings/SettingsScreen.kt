package dev.wayconnect.app.ui.settings

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import dev.wayconnect.app.service.WayConnectAccessibilityService
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.wayconnect.app.ui.components.*
import dev.wayconnect.app.ui.theme.*

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val deviceName     by viewModel.deviceName.collectAsState()
    val notificationSync by viewModel.notificationSync.collectAsState()
    val clipboardSync  by viewModel.clipboardSync.collectAsState()
    val showWorkspaces by viewModel.showWorkspaces.collectAsState()
    val quicTransfer   by viewModel.quicTransfer.collectAsState()
    val maxConcurrent  by viewModel.maxConcurrentTransfers.collectAsState()
    var showClearDialog by remember { mutableStateOf(false) }

    // The field owns its text while typing: storage answers late, and feeding
    // that back would move the cursor and drop characters.
    var editedName by remember { mutableStateOf<String?>(null) }

    // Re-check on every resume so indicators update after returning from system settings.
    var canDrawOverApps by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var accessibilityEnabled by remember { mutableStateOf(isAccessibilityServiceEnabled(context)) }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            canDrawOverApps = Settings.canDrawOverlays(context)
            accessibilityEnabled = isAccessibilityServiceEnabled(context)
        }
    }

    if (showClearDialog) {
        GlassConfirmDialog(
            title = "Clear app data?",
            text = "This will clear all settings, paired devices, and cached discovery data. You will need to re-pair your devices.",
            confirmLabel = "Clear",
            onConfirm = {
                showClearDialog = false
                viewModel.clearAllData { onNavigateBack() }
            },
            onDismiss = { showClearDialog = false }
        )
    }

    GlassScaffold(
        title = "Settings",
        onNavigateBack = onNavigateBack,
        behindDialog = showClearDialog
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = padding.listPadding(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Device information section
            item { SectionLabel("Device") }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "Device name",
                            style = MaterialTheme.typography.bodySmall,
                            color = WaySubtext1
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = editedName ?: deviceName,
                            onValueChange = {
                                editedName = it
                                viewModel.updateDeviceName(it)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            textStyle = LocalTextStyle.current.copy(
                                color = WayText
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor   = WayBlue,
                                unfocusedBorderColor = WayGlassBorder,
                                cursorColor          = WayBlue,
                                focusedContainerColor   = WayGlassDeep,
                                unfocusedContainerColor = WayGlassDeep
                            ),
                            shape = RoundedCornerShape(12.dp)
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(4.dp)) }

            // Features section
            item { SectionLabel("Features") }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        WayToggleItem(
                            title       = "Notification sync",
                            description = "Mirror phone notifications to desktop",
                            checked     = notificationSync,
                            onCheckedChange = { viewModel.setNotificationSync(it) }
                        )
                        GlassDivider()
                        WayToggleItem(
                            title       = "Workspaces",
                            description = "Show and switch workspaces (Hyprland only)",
                            checked     = showWorkspaces,
                            onCheckedChange = { viewModel.setShowWorkspaces(it) }
                        )
                        GlassDivider()
                        WayToggleItem(
                            title       = "Clipboard sync",
                            description = "Share clipboard between devices",
                            checked     = clipboardSync,
                            onCheckedChange = { viewModel.setClipboardSync(it) }
                        )
                        if (clipboardSync) {
                            // Accessibility service row (recommended — works on all OEMs)
                            GlassDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        "Accessibility service",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = WayText
                                    )
                                    Text(
                                        if (accessibilityEnabled) "Background clipboard sync is on"
                                        else "Recommended: syncs the clipboard in the background",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = WaySubtext1
                                    )
                                }
                                if (!accessibilityEnabled) {
                                    Spacer(Modifier.width(8.dp))
                                    TextButton(
                                        onClick = {
                                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                        },
                                        colors = ButtonDefaults.textButtonColors(contentColor = WayBlue)
                                    ) {
                                        Text("Enable", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }

                        }

                        // Needed for RingActivity while the phone is in use, and a fallback
                        // for reading the clipboard in the background
                        GlassDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Display over other apps",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = WayText
                                )
                                Text(
                                    if (canDrawOverApps) "Ringing covers the screen"
                                    else "Shows ringing on the whole screen while you use the phone",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WaySubtext1
                                )
                            }
                            if (!canDrawOverApps) {
                                Spacer(Modifier.width(8.dp))
                                TextButton(
                                    onClick = {
                                        context.startActivity(Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        ))
                                    },
                                    colors = ButtonDefaults.textButtonColors(contentColor = WayBlue)
                                ) {
                                    Text("Grant", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(4.dp)) }

            // Transfer section
            item { SectionLabel("Transfer") }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Column {
                        WayToggleItem(
                            title       = "QUIC file transfer",
                            description = "Faster transfers via QUIC protocol",
                            checked     = quicTransfer,
                            onCheckedChange = { viewModel.setQuicTransfer(it) }
                        )
                        GlassDivider()
                        WayStepperItem(
                            title = "Parallel transfers",
                            description = "Files sent at the same time",
                            value = maxConcurrent,
                            range = 1..16,
                            onValueChange = { viewModel.setMaxConcurrentTransfers(it) }
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(4.dp)) }

            // About section
            item { SectionLabel("About") }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Version",
                            style = MaterialTheme.typography.titleSmall,
                            color = WayText
                        )
                        Text("0.1.0", style = MaterialTheme.typography.bodyMedium, color = WaySubtext1)
                    }
                }
            }

            item { Spacer(Modifier.height(4.dp)) }

            // Danger zone
            item { SectionLabel("Data") }

            item {
                GlassButton(
                    label = "Clear app data",
                    onClick = { showClearDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                    accent = WayPink
                )
            }
        }
    }
}

private fun isAccessibilityServiceEnabled(context: android.content.Context): Boolean {
    val name = ComponentName(context, WayConnectAccessibilityService::class.java)
        .flattenToString()
    val enabled = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    return enabled.split(":").any { it.equals(name, ignoreCase = true) }
}

@Composable
private fun WayStepperItem(
    title: String,
    description: String,
    value: Int,
    range: IntRange,
    onValueChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = WayText
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = WaySubtext1
            )
        }
        Spacer(Modifier.width(12.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(WayGlassDeep)
        ) {
            IconButton(onClick = { onValueChange(value - 1) }, enabled = value > range.first) {
                Icon(
                    Icons.Default.Remove,
                    "Fewer",
                    Modifier.size(18.dp),
                    tint = if (value > range.first) WayBlue else WayOverlay
                )
            }
            Text(
                value.toString(),
                style = MaterialTheme.typography.titleSmall,
                color = WayText,
                modifier = Modifier.widthIn(min = 24.dp),
                textAlign = TextAlign.Center
            )
            IconButton(onClick = { onValueChange(value + 1) }, enabled = value < range.last) {
                Icon(
                    Icons.Default.Add,
                    "More",
                    Modifier.size(18.dp),
                    tint = if (value < range.last) WayBlue else WayOverlay
                )
            }
        }
    }
}

@Composable
private fun WayToggleItem(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = WayText
            )
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = WaySubtext1
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor  = WayText,
                checkedTrackColor  = WayBlue,
                uncheckedThumbColor = WaySubtext1,
                uncheckedTrackColor = WayGlassRaised,
                uncheckedBorderColor = WayGlassBorder
            )
        )
    }
}
