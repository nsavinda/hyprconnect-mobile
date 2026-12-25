package dev.hyprconnect.app.domain.model

data class NowPlaying(
    val title: String,
    val artist: String,
    val album: String,
    val status: String, // "Playing", "Paused", "Stopped"
    // The rest is missing when the desktop runs an older version.
    val player: String? = null,
    val durationMs: Long = 0, // 0 if unknown, e.g. a live stream
    val positionMs: Long = 0,
    val artId: String? = null
) {
    val isPlaying: Boolean get() = status.equals("playing", ignoreCase = true)
}
