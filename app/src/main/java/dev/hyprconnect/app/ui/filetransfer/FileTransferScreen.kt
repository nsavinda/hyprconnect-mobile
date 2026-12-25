package dev.hyprconnect.app.ui.filetransfer

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilePresent
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.hyprconnect.app.domain.model.FileTransfer
import dev.hyprconnect.app.domain.model.FolderBatch
import dev.hyprconnect.app.ui.components.*
import dev.hyprconnect.app.ui.theme.*
import dev.hyprconnect.app.util.toHumanReadableSize
import java.util.Locale

@Composable
fun FileTransferScreen(
    viewModel: FileTransferViewModel = hiltViewModel(),
    onNavigateBack: () -> Unit,
    sharedUris: List<Uri> = emptyList()
) {
    val transfers by viewModel.transfers.collectAsState()
    val batches by viewModel.batches.collectAsState()
    val overallElapsedMs by viewModel.overallElapsedMs.collectAsState()
    val activeCount by viewModel.activeCount.collectAsState()
    val nowMs = System.currentTimeMillis()
    val context = LocalContext.current

    LaunchedEffect(sharedUris) { viewModel.sendShared(sharedUris) }

    val pickFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        uris.forEach { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) { /* not all providers support persisting */ }
            viewModel.sendFile(uri)
        }
    }

    val pickFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) { }
            viewModel.sendFolder(uri)
        }
    }

    GlassScaffold(
        title = "File transfer",
        subtitle = when {
            transfers.isEmpty() -> null
            activeCount == 0 -> "${transfers.size} finished · took ${formatElapsed(overallElapsedMs)}"
            else -> "$activeCount active · ${formatElapsed(overallElapsedMs)}"
        },
        onNavigateBack = onNavigateBack,
        actions = {
            if (activeCount < transfers.size) {
                TextButton(
                    onClick = { viewModel.clearFinished() },
                    colors = ButtonDefaults.textButtonColors(contentColor = HyprBlue)
                ) { Text("Clear finished") }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = padding.listPadding()
        ) {
            item {
                PickerBar(
                    onPickFiles = { pickFilesLauncher.launch(arrayOf("*/*")) },
                    onPickFolder = { pickFolderLauncher.launch(null) }
                )
            }
            if (transfers.isEmpty()) {
                item {
                    GlassEmptyState(
                        icon = Icons.Default.FilePresent,
                        title = "No transfers yet",
                        hint = "Files you send to your desktop show up here.",
                        modifier = Modifier.fillParentMaxWidth().fillParentMaxHeight(0.6f)
                    )
                }
            }
            items(batches, key = { it.id }) { batch ->
                BatchCard(
                    batch = batch,
                    nowMs = nowMs,
                    onCancel = { viewModel.cancelBatch(batch.id) }
                )
            }
            items(transfers, key = { it.id }) { transfer ->
                TransferCard(
                    transfer = transfer,
                    nowMs = nowMs,
                    onCancel = { viewModel.cancel(transfer.id) }
                )
            }
        }
    }
}

private fun formatElapsed(elapsedMs: Long): String {
    val totalSeconds = (elapsedMs / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

@Composable
private fun BatchCard(batch: FolderBatch, nowMs: Long, onCancel: () -> Unit) {
    val progress = if (batch.totalSize > 0)
        (batch.transferredBytes.toFloat() / batch.totalSize).coerceIn(0f, 1f)
    else if (batch.totalFiles > 0)
        batch.completedFiles.toFloat() / batch.totalFiles
    else 0f

    val accent = when {
        !batch.active && batch.completedFiles >= batch.totalFiles -> HyprGreen
        batch.active -> HyprBlue
        else -> HyprPink
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    GlassIcon(Icons.Default.Folder, accent, size = 40.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = batch.rootName,
                            style = MaterialTheme.typography.titleSmall,
                            color = HyprText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${batch.completedFiles}/${batch.totalFiles} files · " +
                                "${batch.transferredBytes.toHumanReadableSize()} / ${batch.totalSize.toHumanReadableSize()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyprSubtext1
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.titleSmall,
                        color = accent
                    )
                    if (batch.active) CancelButton(batch.rootName, onCancel)
                }
            }

            Spacer(Modifier.height(10.dp))

            GlassProgressBar(progress, accent)

            if (batch.startMs != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (batch.activeSpeed > 0) {
                        Text(
                            text = "${batch.activeSpeed.toHumanReadableSize()}/s",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyprBlue
                        )
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Text(
                        text = "${formatElapsed(elapsedFrom(batch.startMs, batch.endMs, nowMs))}",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyprSubtext1
                    )
                }
            }
        }
    }
}

@Composable
private fun PickerBar(onPickFiles: () -> Unit, onPickFolder: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PickerButton(
            icon = Icons.Default.InsertDriveFile,
            label = "Send files",
            modifier = Modifier.weight(1f),
            onClick = onPickFiles
        )
        PickerButton(
            icon = Icons.Default.Folder,
            label = "Send folder",
            modifier = Modifier.weight(1f),
            onClick = onPickFolder
        )
    }
}

@Composable
private fun PickerButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    GlassCard(modifier, onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp, horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = HyprBlue)
            Spacer(Modifier.width(8.dp))
            Text(
                label,
                style = MaterialTheme.typography.titleSmall,
                color = HyprText
            )
        }
    }
}

@Composable
private fun CancelButton(name: String, onClick: () -> Unit) {
    // Lines the icon up with the card's content; the touch area reaches further.
    IconButton(onClick = onClick, modifier = Modifier.offset(x = 13.dp)) {
        Icon(Icons.Default.Close, "Cancel $name", Modifier.size(22.dp), tint = HyprSubtext1)
    }
}

@Composable
private fun TransferCard(transfer: FileTransfer, nowMs: Long, onCancel: () -> Unit) {
    val progressColor = when (transfer.state) {
        FileTransfer.State.ACTIVE -> HyprBlue
        FileTransfer.State.DONE -> HyprGreen
        FileTransfer.State.FAILED -> HyprPink
        FileTransfer.State.CANCELED -> HyprOverlay
    }

    GlassCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    GlassIcon(Icons.Default.FilePresent, progressColor, size = 40.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = transfer.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = HyprText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = transfer.size.toHumanReadableSize(),
                            style = MaterialTheme.typography.bodySmall,
                            color = HyprSubtext1
                        )
                    }
                }

                // Percentage
                Text(
                    "${(transfer.progress * 100).toInt()}%",
                    style = MaterialTheme.typography.titleSmall,
                    color = progressColor
                )
                // Nothing is left to stop once all bytes are sent.
                if (transfer.isActive && transfer.progress < 1f) CancelButton(transfer.name, onCancel)
            }

            Spacer(Modifier.height(10.dp))

            // Progress bar
            GlassProgressBar(transfer.progress.coerceIn(0f, 1f), progressColor)

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = transfer.status,
                    style = MaterialTheme.typography.bodySmall,
                    color = HyprSubtext1
                )
                val showElapsed = transfer.batchId == null && transfer.startMs != null
                when {
                    transfer.speed > 0L -> {
                        Text(
                            text = "${transfer.speed.toHumanReadableSize()}/s",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyprBlue
                        )
                    }
                    showElapsed -> {
                        Text(
                            text = "${formatElapsed(elapsedFrom(transfer.startMs, transfer.endMs, nowMs))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = HyprSubtext1
                        )
                    }
                }
            }
        }
    }
}

private fun elapsedFrom(startMs: Long?, endMs: Long?, nowMs: Long): Long {
    val start = startMs ?: return 0L
    val end = endMs ?: nowMs
    return (end - start).coerceAtLeast(0L)
}
