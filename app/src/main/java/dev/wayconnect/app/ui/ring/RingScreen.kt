package dev.wayconnect.app.ui.ring

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.wayconnect.app.ui.components.GlassButton
import dev.wayconnect.app.ui.components.GlassIcon
import dev.wayconnect.app.ui.theme.*

@Composable
fun RingScreen(onStop: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .glassBackdrop()
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val iconSize = minOf(maxHeight, 240.dp)
            if (maxWidth > maxHeight) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RingingIcon(iconSize)
                    Spacer(Modifier.width(24.dp))
                    Message(Modifier.weight(1f, fill = false), Alignment.Start)
                }
            } else {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    RingingIcon(240.dp)
                    Message(Modifier, Alignment.CenterHorizontally)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        GlassButton("Stop ringing", onStop, Modifier.fillMaxWidth().heightIn(min = 72.dp), solid = true)
        Spacer(Modifier.height(12.dp))
        Text(
            "A volume button stops it too.",
            style = MaterialTheme.typography.bodyMedium,
            color = WaySubtext1,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun Message(modifier: Modifier, alignment: Alignment.Horizontal) {
    val textAlign = if (alignment == Alignment.Start) TextAlign.Start else TextAlign.Center
    Column(modifier, horizontalAlignment = alignment) {
        Text(
            "Here I am",
            style = MaterialTheme.typography.headlineMedium,
            color = WayText,
            textAlign = textAlign
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Your desktop is looking for this phone.",
            style = MaterialTheme.typography.bodyLarge,
            color = WaySubtext1,
            textAlign = textAlign
        )
    }
}

/** A bell sending out rings. */
@Composable
private fun RingingIcon(size: Dp) {
    val bell = size * 0.42f
    val transition = rememberInfiniteTransition(label = "ringing")
    val wave by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2000, easing = LinearOutSlowInEasing)),
        label = "wave"
    )
    Box(
        Modifier.size(size).drawBehind {
            val inner = bell.toPx() * 0.62f // just outside the bell's corners
            for (offset in listOf(0f, 0.5f)) {
                val progress = (wave + offset) % 1f
                drawCircle(
                    WayBlue.copy(alpha = 0.55f * (1f - progress)),
                    radius = inner + (this.size.minDimension / 2 - inner) * progress,
                    style = Stroke(2.dp.toPx())
                )
            }
        },
        contentAlignment = Alignment.Center
    ) {
        GlassIcon(Icons.Default.NotificationsActive, size = bell)
    }
}
