package dev.hyprconnect.app.ui.media

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import dev.hyprconnect.app.domain.model.NowPlaying
import dev.hyprconnect.app.ui.components.*
import dev.hyprconnect.app.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale

private val CoverShape = RoundedCornerShape(24.dp)

@Composable
fun MediaControlScreen(
    viewModel: MediaControlViewModel = hiltViewModel(),
    onNavigateBack: () -> Unit
) {
    val playback by viewModel.playback.collectAsState()
    val cover by viewModel.cover.collectAsState()
    val error by viewModel.error.collectAsState()
    // The desktop answers with an empty track when no player is open.
    val track = playback?.track?.takeIf { it.player != null || it.title.isNotEmpty() }

    LaunchedEffect(Unit) { viewModel.startPolling() }
    DisposableEffect(Unit) { onDispose { viewModel.stopPolling() } }

    GlassScaffold(
        title = "Media",
        subtitle = track?.player?.let(::playerName),
        onNavigateBack = onNavigateBack
    ) { padding ->
        CoverGlow(cover)
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // The cover takes what the controls leave, so nothing is cut off.
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                CoverArt(cover, Modifier.widthIn(max = 340.dp).aspectRatio(1f))
            }

            Spacer(Modifier.height(24.dp))
            TrackInfo(track)
            Spacer(Modifier.height(20.dp))

            GlassCard(Modifier.fillMaxWidth()) {
                playback?.takeIf { track != null && it.track.durationMs > 0 }?.let {
                    SeekBar(it, onSeek = viewModel::seekTo)
                }
                Transport(
                    isPlaying = track?.isPlaying == true,
                    onPrevious = { viewModel.previous() },
                    onToggle = { if (track?.isPlaying == true) viewModel.pause() else viewModel.play() },
                    onNext = { viewModel.next() }
                )
            }

            if (error != null) {
                Spacer(Modifier.height(12.dp))
                Text(error!!, style = MaterialTheme.typography.bodySmall, color = HyprPink)
            }
        }
    }
}

/** The colors of the cover, shining softly from the top of the screen. */
@Composable
private fun CoverGlow(cover: Cover?) {
    Crossfade(cover, label = "glow") { shown ->
        if (shown != null) {
            Image(
                shown.glow,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.75f)
                    .graphicsLayer(alpha = 0.35f, compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithCache {
                        val fade = Brush.verticalGradient(0.35f to Color.Black, 1f to Color.Transparent)
                        onDrawWithContent {
                            drawContent()
                            drawRect(fade, blendMode = BlendMode.DstIn)
                        }
                    },
                contentScale = ContentScale.FillBounds
            )
        }
    }
}

@Composable
private fun CoverArt(cover: Cover?, modifier: Modifier) {
    Crossfade(cover, modifier.glass(CoverShape), label = "cover") { shown ->
        if (shown != null) {
            Image(
                shown.image,
                contentDescription = "Cover",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.MusicNote, null, Modifier.size(72.dp), tint = HyprOverlay)
            }
        }
    }
}

@Composable
private fun TrackInfo(track: NowPlaying?) {
    if (track == null) {
        Text("Nothing is playing", style = MaterialTheme.typography.bodyLarge, color = HyprSubtext1)
        return
    }
    Text(
        text = track.title.ifEmpty { "Unknown track" },
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        color = HyprText
    )
    // Singles are often on an album of the same name.
    val details = listOf(track.artist, track.album.takeIf { it != track.title }.orEmpty())
        .filter { it.isNotEmpty() }
    if (details.isNotEmpty()) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = details.joinToString(" · "),
            style = MaterialTheme.typography.bodyLarge,
            color = HyprSubtext1,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SeekBar(playback: Playback, onSeek: (Long) -> Unit) {
    val duration = playback.track.durationMs
    var position by remember { mutableLongStateOf(playback.positionMs()) }
    // Set while the user drags, so that playback does not move the thumb.
    var dragged by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(playback) {
        position = playback.positionMs()
        while (playback.track.isPlaying) {
            delay(500)
            position = playback.positionMs()
        }
    }

    val shown = dragged?.let { (it * duration).toLong() } ?: position
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
        ThinSlider(
            description = "Position",
            value = shown.toFloat() / duration,
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let { onSeek((it * duration).toLong()) }
                dragged = null
            }
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            // Digits of equal width, so that the time does not jitter.
            val style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
            Text(formatTime(shown), style = style, color = HyprSubtext1)
            Text(formatTime(duration), style = style, color = HyprSubtext1)
        }
    }
}

@Composable
private fun Transport(isPlaying: Boolean, onPrevious: () -> Unit, onToggle: () -> Unit, onNext: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onPrevious, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Default.SkipPrevious, "Previous", Modifier.size(32.dp), tint = HyprText)
        }
        IconButton(
            onClick = onToggle,
            modifier = Modifier
                .size(64.dp)
                .clip(CircleShape)
                .background(HyprBlue)
                .border(1.dp, HyprGlassBorder, CircleShape)
        ) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (isPlaying) "Pause" else "Play",
                Modifier.size(32.dp),
                tint = HyprCrust
            )
        }
        IconButton(onClick = onNext, modifier = Modifier.size(56.dp)) {
            Icon(Icons.Default.SkipNext, "Next", Modifier.size(32.dp), tint = HyprText)
        }
    }
}

/** "chromium.instance4711" -> "Chromium" */
private fun playerName(id: String): String =
    id.substringBefore('.').replaceFirstChar { it.titlecase(Locale.getDefault()) }

internal fun formatTime(ms: Long): String {
    val total = ms.coerceAtLeast(0) / 1000
    val hours = total / 3600
    return if (hours > 0) {
        String.format(Locale.US, "%d:%02d:%02d", hours, total / 60 % 60, total % 60)
    } else {
        String.format(Locale.US, "%d:%02d", total / 60, total % 60)
    }
}
