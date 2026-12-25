package dev.wayconnect.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Tablet
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.wayconnect.app.domain.model.Device
import dev.wayconnect.app.domain.model.DeviceStatus
import dev.wayconnect.app.domain.model.DeviceType
import dev.wayconnect.app.ui.theme.*

@Composable
fun DeviceCard(
    device: Device,
    title: String = device.name,
    /** Replaces the connection status, e.g. for desktops not paired yet. */
    statusText: String? = null,
    onClick: (() -> Unit)? = null
) {
    val isConnected = device.status is DeviceStatus.Connected
    val isBusy = device.status is DeviceStatus.Connecting || device.status is DeviceStatus.Pairing

    GlassCard(modifier = Modifier.fillMaxWidth(), onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GlassIcon(
                icon = when (device.type) {
                    DeviceType.PHONE  -> Icons.Default.PhoneAndroid
                    DeviceType.TABLET -> Icons.Default.Tablet
                    else              -> Icons.Default.Computer
                },
                accent = if (isConnected) WayBlue else WaySubtext1,
                size = 48.dp
            )

            Spacer(Modifier.width(14.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = WayText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isConnected -> WayGreen
                                    isBusy      -> WayBlue
                                    device.status is DeviceStatus.Error -> WayPink
                                    else        -> WayOverlay
                                }
                            )
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = statusText ?: when (device.status) {
                            is DeviceStatus.Connected    -> "Connected"
                            is DeviceStatus.Connecting   -> "Connecting…"
                            is DeviceStatus.Pairing      -> "Pairing…"
                            is DeviceStatus.Disconnected -> "Disconnected"
                            is DeviceStatus.Error        -> "Error"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = WaySubtext1
                    )
                }
            }

            if (device.batteryLevel != null) {
                BatteryLevel(level = device.batteryLevel)
            }
        }
    }
}

@Composable
private fun BatteryLevel(level: Int) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            Icons.Default.BatteryFull,
            contentDescription = "Battery",
            modifier = Modifier.size(16.dp),
            tint = when {
                level > 60 -> WayGreen
                level > 25 -> WayYellow
                else       -> WayPink
            }
        )
        Text("$level%", style = MaterialTheme.typography.bodyMedium, color = WaySubtext1)
    }
}
