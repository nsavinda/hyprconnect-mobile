package dev.hyprconnect.app.service

import org.junit.Assert.assertEquals
import org.junit.Test

class FileReceiverTest {
    @Test
    fun namesCannotLeaveTheFolder() {
        assertEquals("photo 1.jpg", FileReceiver.safeName("photo 1.jpg"))
        assertEquals("passwd", FileReceiver.safeName("../../etc/passwd"))
        assertEquals("evil.exe", FileReceiver.safeName("..\\evil.exe"))
        assertEquals("hidden", FileReceiver.safeName(".hidden"))
        assertEquals("file", FileReceiver.safeName(".."))
        assertEquals("file", FileReceiver.safeName(null))
    }
}
