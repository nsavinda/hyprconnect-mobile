package dev.hyprconnect.app.ui.media

import dev.hyprconnect.app.domain.model.NowPlaying
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackTest {
    private fun at(status: String, now: Long) =
        Playback(NowPlaying("T", "", "", status, durationMs = 60_000, positionMs = 10_000), receivedAt = 1_000).positionMs(now)

    @Test
    fun positionAdvancesOnlyWhilePlayingAndStopsAtTheEnd() {
        assertEquals(12_500, at("Playing", now = 3_500))
        assertEquals(10_000, at("Paused", now = 3_500))
        assertEquals(60_000, at("playing", now = 900_000))
    }

    @Test
    fun formatsTimes() {
        assertEquals("0:00", formatTime(-5))
        assertEquals("3:05", formatTime(185_999))
        assertEquals("1:02:03", formatTime(3_723_000))
    }
}
