package dev.wayconnect.app.ui.device

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.hilt.navigation.compose.hiltViewModel
import dev.wayconnect.app.domain.model.DeviceStatus
import dev.wayconnect.app.domain.model.Workspace
import dev.wayconnect.app.ui.components.*
import dev.wayconnect.app.ui.theme.*
import kotlin.math.roundToInt

@Composable
fun DeviceDetailScreen(
    deviceId: String,
    viewModel: DeviceDetailViewModel = hiltViewModel(),
    onNavigateBack: () -> Unit,
    onNavigateToFileTransfer: () -> Unit,
    onNavigateToMediaControl: () -> Unit = {},
    onNavigateToRemoteInput: () -> Unit = {},
    onNavigateToClipboard: () -> Unit = {}
) {
    val device by viewModel.device.collectAsState()
    val showWorkspaces by viewModel.showWorkspaces.collectAsState()
    val workspaces by viewModel.workspaces.collectAsState()
    val isWorkspaceLoading by viewModel.isWorkspaceLoading.collectAsState()
    val workspaceActionError by viewModel.workspaceActionError.collectAsState()
    val systemVolume by viewModel.systemVolume.collectAsState()
    val systemBrightness by viewModel.systemBrightness.collectAsState()
    val controlsError by viewModel.controlsError.collectAsState()

    val connectError by viewModel.connectError.collectAsState()
    val isGone by viewModel.isGone.collectAsState()
    var confirmUnpair by remember { mutableStateOf(false) }
    val context = LocalContext.current
    // Labels need the full width on small screens and with large text.
    val actionColumns = with(LocalConfiguration.current) { if (screenWidthDp / fontScale < 320) 1 else 2 }

    LaunchedEffect(deviceId) { viewModel.loadDevice(deviceId) }
    LaunchedEffect(isGone) { if (isGone) onNavigateBack() }

    if (confirmUnpair) {
        GlassConfirmDialog(
            title = "Unpair ${device?.name.orEmpty()}?",
            text = "Both devices forget each other. To use them together again you have to compare a new code.",
            confirmLabel = "Unpair",
            onConfirm = {
                confirmUnpair = false
                viewModel.unpair()
            },
            onDismiss = { confirmUnpair = false }
        )
    }

    LaunchedEffect(device?.status) {
        if (device?.status is DeviceStatus.Connected) {
            viewModel.loadSystemControls()
        }
    }
    LaunchedEffect(device?.status, showWorkspaces) {
        if (showWorkspaces && device?.status is DeviceStatus.Connected) viewModel.loadWorkspaces()
    }

    GlassScaffold(
        title = device?.name ?: "Device",
        onNavigateBack = onNavigateBack,
        behindDialog = confirmUnpair
    ) { padding ->
        device?.let { dev ->
            val isConnected = dev.status is DeviceStatus.Connected

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = padding.listPadding()
            ) {
                // Status card
                item { DeviceCard(dev, title = dev.host) }

                // Available Actions grid
                val plugins = dev.availablePlugins
                if (plugins.isNotEmpty()) {
                    item {
                        SectionLabel("Actions")
                    }

                    val actions = buildList {
                        if ("file_transfer" in plugins) add(Action(Icons.Default.Share, "Send files", onNavigateToFileTransfer))
                        if ("media" in plugins) add(Action(Icons.Default.MusicNote, "Media", onNavigateToMediaControl))
                        if ("input" in plugins) add(Action(Icons.Default.TouchApp, "Remote input", onNavigateToRemoteInput))
                        if ("clipboard" in plugins) add(Action(Icons.Default.ContentPaste, "Clipboard", onNavigateToClipboard))
                        if ("notification" in plugins) add(Action(Icons.Default.Notifications, "Notifications") {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        })
                    }

                    actions.chunked(actionColumns).forEach { row ->
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                row.forEach { action ->
                                    ActionCard(
                                        icon = action.icon,
                                        label = action.label,
                                        // An odd one out takes the full width.
                                        modifier = Modifier.weight(1f),
                                        onClick = action.onClick
                                    )
                                }
                            }
                        }
                    }
                }

                // System controls
                if (isConnected) {
                    item { SectionLabel("System") }

                    if (controlsError != null) {
                        item {
                            Text(controlsError!!, style = MaterialTheme.typography.bodySmall, color = WayPink)
                        }
                    }

                    item {
                        GlassCard(Modifier.fillMaxWidth()) {
                            GlassSlider(
                                title = "Volume",
                                icon  = Icons.AutoMirrored.Filled.VolumeUp,
                                value = systemVolume,
                                onValueChange  = { viewModel.setSystemVolume(it) },
                                onValueChangeFinished = { viewModel.commitSystemVolume(systemVolume) }
                            )
                            GlassDivider()
                            GlassSlider(
                                title = "Brightness",
                                icon  = Icons.Default.LightMode,
                                value = systemBrightness,
                                onValueChange  = { viewModel.setSystemBrightness(it) },
                                onValueChangeFinished = { viewModel.commitSystemBrightness(systemBrightness) }
                            )
                        }
                    }
                }

                // Workspaces
                if (isConnected && showWorkspaces) {
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                SectionLabel("Workspaces")
                                Text(
                                    "Tap to switch, hold and drag to reorder",
                                    modifier = Modifier.padding(start = 4.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WaySubtext1
                                )
                            }
                            TextButton(
                                onClick = { viewModel.loadWorkspaces() },
                                colors = ButtonDefaults.textButtonColors(contentColor = WayBlue)
                            ) {
                                Text("Refresh", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }

                    if (workspaceActionError != null) {
                        item {
                            Text(workspaceActionError!!, style = MaterialTheme.typography.bodySmall, color = WayPink)
                        }
                    }

                    if (isWorkspaceLoading) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(
                                    color = WayBlue,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    } else if (workspaces.isNotEmpty()) {
                        item {
                            WorkspacesByDesktop(
                                workspaces = workspaces,
                                onSwitch   = { viewModel.switchWorkspace(it) }
                            )
                        }
                    }
                }

                // Connect / Disconnect
                item {
                    Spacer(Modifier.height(4.dp))
                    if (connectError != null && !isConnected) {
                        Text(
                            connectError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = WayPink,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    GlassButton(
                        label = if (isConnected) "Disconnect" else "Connect",
                        onClick = { if (isConnected) viewModel.disconnect() else viewModel.connect() },
                        modifier = Modifier.fillMaxWidth(),
                        accent = if (isConnected) WaySubtext1 else WayBlue,
                        solid = !isConnected,
                        enabled = dev.status !is DeviceStatus.Connecting
                    )
                    Spacer(Modifier.height(12.dp))
                    GlassButton(
                        label = "Unpair",
                        onClick = { confirmUnpair = true },
                        modifier = Modifier.fillMaxWidth(),
                        accent = WayPink
                    )
                }
            }
        } ?: Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = WayBlue, strokeWidth = 2.dp)
        }
    }
}

private class Action(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/**
 * Workspaces split into one column per desktop (Hyprland monitor). Each
 * column is headed by the monitor name and stacks its workspaces vertically;
 * columns sit side by side and the page scrolls vertically when a column is
 * tall. Within a column, workspaces can be reordered by long-pressing and
 * dragging up/down. A short tap switches to a workspace.
 *
 * Grouping preserves the monitor order in which workspaces first appear.
 */
@Composable
private fun WorkspacesByDesktop(
    workspaces: List<Workspace>,
    onSwitch: (Int) -> Unit,
) {
    val groups = remember(workspaces) {
        // LinkedHashMap semantics via groupBy preserve first-seen monitor order.
        workspaces.groupBy { it.monitor?.takeIf(String::isNotBlank) ?: "unknown" }.toList()
    }

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            groups.forEach { (monitor, wss) ->
                DesktopColumn(
                    monitor = monitor,
                    workspaces = wss,
                    onSwitch = onSwitch,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

/**
 * A single desktop's workspaces as a vertically stacked, reorderable column.
 * Order is session-only: it re-syncs to the incoming order whenever this
 * desktop's set of workspaces changes (e.g. on Refresh). Layout uses absolute
 * vertical offsets over a fixed cell height, so the dragged cell floats above
 * the others and drag hit-testing is exact.
 */
@Composable
private fun DesktopColumn(
    monitor: String,
    workspaces: List<Workspace>,
    onSwitch: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = 8.dp
    // Two lines of text and the padding, at any font size.
    val cellHeight = with(LocalDensity.current) { 38.sp.toDp() } + 22.dp

    val order = remember { mutableStateListOf<Workspace>() }
    // Stable holders so the one-shot pointerInput closures read current values.
    val draggingSlot = remember { mutableStateOf<Int?>(null) }
    val pointerY = remember { mutableStateOf(0f) } // finger Y in local px
    val grabY = remember { mutableStateOf(0f) }    // finger offset within grabbed cell

    LaunchedEffect(workspaces) {
        val incomingIds = workspaces.map { it.id }
        val currentIds = order.map { it.id }
        if (incomingIds.toSet() == currentIds.toSet() && order.isNotEmpty()) {
            val byId = workspaces.associateBy { it.id }
            val refreshed = order.mapNotNull { byId[it.id] }
            order.clear(); order.addAll(refreshed)
        } else {
            order.clear(); order.addAll(workspaces)
        }
    }

    Column(modifier) {
        Text(
            text = monitor,
            style = MaterialTheme.typography.labelMedium,
            color = WaySubtext1,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )

        val n = order.size
        val colHeight = if (n == 0) 0.dp else cellHeight * n + spacing * (n - 1)

        Box(
            Modifier
                .fillMaxWidth()
                .height(colHeight)
                .pointerInput(n) {
                    detectTapGestures(onTap = { p ->
                        val step = (cellHeight + spacing).toPx()
                        val idx = (p.y / step).toInt()
                        val within = p.y - idx * step <= cellHeight.toPx()
                        if (within && idx in 0 until order.size) onSwitch(order[idx].id)
                    })
                }
                .pointerInput(n) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { start ->
                            val step = (cellHeight + spacing).toPx()
                            val slot = (start.y / step).toInt().coerceIn(0, order.size - 1)
                            draggingSlot.value = slot
                            pointerY.value = start.y
                            grabY.value = start.y - slot * step
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            val from = draggingSlot.value
                            if (from != null) {
                                pointerY.value += amount.y
                                val step = (cellHeight + spacing).toPx()
                                val target = (pointerY.value / step).toInt().coerceIn(0, order.size - 1)
                                if (target != from) {
                                    order.add(target, order.removeAt(from))
                                    draggingSlot.value = target
                                }
                            }
                        },
                        onDragEnd = { draggingSlot.value = null },
                        onDragCancel = { draggingSlot.value = null },
                    )
                }
        ) {
            order.forEachIndexed { slot, ws ->
                val dragging = draggingSlot.value == slot
                val baseY = (cellHeight + spacing) * slot

                val cellModifier = if (dragging) {
                    Modifier
                        .zIndex(1f)
                        .offset { IntOffset(0, (pointerY.value - grabY.value).roundToInt()) }
                        .scale(1.03f)
                        .shadow(8.dp, GlassShapeSmall)
                } else {
                    Modifier.offset(y = baseY)
                }

                Box(cellModifier.fillMaxWidth().height(cellHeight)) {
                    WorkspaceGridCell(
                        id = ws.id,
                        name = ws.name,
                        windows = ws.windows,
                        isActive = ws.isActive,
                        lifted = dragging
                    )
                }
            }
        }
    }
}

@Composable
private fun WorkspaceGridCell(
    id: Int,
    name: String,
    windows: Int,
    isActive: Boolean,
    lifted: Boolean,
) {
    GlassCard(
        modifier = Modifier.fillMaxSize(),
        shape = GlassShapeSmall,
        tint = if (isActive || lifted) WayBlue else Color.White
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "$id",
                modifier = Modifier.widthIn(min = 20.dp),
                style = MaterialTheme.typography.titleMedium,
                color = if (isActive) WayBlue else WayText
            )
            Spacer(Modifier.width(8.dp))
            Column {
                // Unnamed workspaces are named after their number.
                if (name != id.toString()) {
                    Text(
                        text = name,
                        style = MaterialTheme.typography.titleSmall,
                        color = WayText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = when (windows) {
                        0 -> "Empty"
                        1 -> "1 window"
                        else -> "$windows windows"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = WaySubtext1,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ActionCard(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(modifier = modifier, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassIcon(icon, size = 38.dp)
            Spacer(Modifier.width(10.dp))
            Text(label, style = MaterialTheme.typography.titleSmall, color = WayText)
        }
    }
}
