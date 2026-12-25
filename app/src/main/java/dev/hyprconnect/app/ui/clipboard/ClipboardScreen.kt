package dev.hyprconnect.app.ui.clipboard

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.hyprconnect.app.domain.model.ClipboardEntry
import dev.hyprconnect.app.ui.components.*
import dev.hyprconnect.app.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ClipboardScreen(
    onNavigateBack: () -> Unit,
    viewModel: ClipboardViewModel = hiltViewModel()
) {
    val history by viewModel.history.collectAsState()

    GlassScaffold(
        title = "Clipboard",
        onNavigateBack = onNavigateBack
    ) { padding ->
        if (history.isEmpty()) {
            GlassEmptyState(
                icon = Icons.Default.ContentPaste,
                title = "Nothing copied yet",
                hint = "Text you copy on your phone or PC shows up here.",
                modifier = Modifier.fillMaxSize().padding(padding)
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = padding.listPadding()
            ) {
                items(history, key = { "${it.timestamp}_${it.source}" }) { entry ->
                    ClipboardEntryCard(
                        entry = entry,
                        onResend = { viewModel.resend(entry) }
                    )
                }
            }
        }
    }
}

@Composable
private fun ClipboardEntryCard(
    entry: ClipboardEntry,
    onResend: () -> Unit
) {
    val isLocal = entry.source == ClipboardEntry.Source.LOCAL
    val accentColor = if (isLocal) HyprSubtext1 else HyprBlue

    GlassCard(Modifier.fillMaxWidth(), onClick = onResend) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Source icon
            GlassIcon(if (isLocal) Icons.Default.PhoneAndroid else Icons.Default.Computer, accentColor, size = 40.dp)

            Spacer(Modifier.width(12.dp))

            // Content + meta
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = HyprText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (isLocal) "Phone" else "PC",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyprSubtext1
                    )
                    Text(
                        "  ·  ",
                        style = MaterialTheme.typography.bodySmall,
                        color = HyprSubtext1
                    )
                    Text(
                        text = formatRelativeTime(entry.timestamp),
                        style = MaterialTheme.typography.bodySmall,
                        color = HyprSubtext1
                    )
                }
            }

            // Re-send button
            IconButton(onClick = onResend) {
                Icon(
                    Icons.Default.Refresh,
                    contentDescription = "Send again",
                    modifier = Modifier.size(18.dp),
                    tint = HyprSubtext1
                )
            }
        }
    }
}

private fun formatRelativeTime(timestamp: Long): String {
    val diff = System.currentTimeMillis() - timestamp
    val seconds = diff / 1000
    return when {
        seconds < 5    -> "Just now"
        seconds < 60   -> "${seconds}s ago"
        seconds < 3600 -> "${seconds / 60}m ago"
        seconds < 86400 -> "${seconds / 3600}h ago"
        else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(timestamp))
    }
}
