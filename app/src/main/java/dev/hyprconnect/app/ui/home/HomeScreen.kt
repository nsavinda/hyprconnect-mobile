package dev.hyprconnect.app.ui.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DevicesOther
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.hyprconnect.app.domain.model.DeviceStatus
import dev.hyprconnect.app.ui.components.*
import dev.hyprconnect.app.ui.theme.*

@Composable
fun HomeScreen(
    viewModel: HomeViewModel = hiltViewModel(),
    onNavigateToSettings: () -> Unit,
    onNavigateToPairing: (String) -> Unit,
    onNavigateToDeviceDetail: (String) -> Unit
) {
    val discoveredDevices by viewModel.discoveredDevices.collectAsState()
    val pairedDevices by viewModel.pairedDevices.collectAsState()
    val isScanning by viewModel.isDiscovering.collectAsState()
    val newDevices = discoveredDevices.filter { found -> pairedDevices.none { it.id == found.id } }

    LaunchedEffect(Unit) {
        viewModel.startDiscovery()
    }

    GlassScaffold(
        title = "HyprConnect",
        subtitle = pairedDevices.find { it.status is DeviceStatus.Connected }
            ?.let { "Connected to ${it.name}" } ?: "Not connected",
        actions = {
            IconButton(onClick = onNavigateToSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = HyprText)
            }
        },
        floatingButton = { frost ->
            GlassFloatingButton(
                frost = frost,
                icon = Icons.Default.Radar,
                label = if (isScanning) "Stop scan" else "Scan",
                accent = if (isScanning) HyprSubtext1 else HyprBlue,
                onClick = { if (isScanning) viewModel.stopDiscovery() else viewModel.startDiscovery() }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            // Bottom space keeps the last card clear of the Scan button.
            contentPadding = padding.listPadding(extraBottom = 80.dp)
        ) {
            if (pairedDevices.isNotEmpty()) {
                item {
                    SectionLabel("Paired")
                }
                items(pairedDevices, key = { "paired:" + it.id }) { device ->
                    DeviceCard(
                        device = device,
                        onClick = { onNavigateToDeviceDetail(device.id) }
                    )
                }
            }

            if (isScanning || newDevices.isNotEmpty()) {
                item { Spacer(Modifier.height(8.dp)) }
                item {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SectionLabel("Available")
                        if (isScanning) {
                            CircularProgressIndicator(
                                color = HyprSubtext1,
                                strokeWidth = 1.5.dp,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }

                if (newDevices.isEmpty() && isScanning) {
                    item {
                        Text(
                            "Looking for desktops on this network…",
                            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = HyprSubtext1
                        )
                    }
                }

                items(newDevices, key = { "new:" + it.id }) { device ->
                    DeviceCard(
                        device = device,
                        statusText = "Tap to pair",
                        onClick = { onNavigateToPairing(device.id) }
                    )
                }
            }

            if (pairedDevices.isEmpty() && newDevices.isEmpty() && !isScanning) {
                item {
                    GlassEmptyState(
                        icon = Icons.Default.DevicesOther,
                        title = "No devices yet",
                        hint = "Start HyprConnect on your desktop and scan.",
                        modifier = Modifier.fillParentMaxWidth().fillParentMaxHeight(0.7f)
                    )
                }
            }
        }
    }
}
