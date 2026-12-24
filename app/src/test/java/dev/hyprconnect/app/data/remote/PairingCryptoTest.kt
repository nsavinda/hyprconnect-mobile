package dev.hyprconnect.app.data.remote

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingCryptoTest {
    private fun fill(value: Byte) = ByteArray(32) { value }

    /** Same vector as TestSharedVector in the daemon. */
    @Test
    fun matchesDaemon() {
        assertEquals(
            "95e0d92b389f965fbdebf241b7b6de99dd4d6fbc4b8aa21c32dd191e6bad2379",
            PairingCrypto.toHex(PairingCrypto.commitment(fill(3)))
        )
        assertEquals("447048", PairingCrypto.verificationCode(fill(1), fill(2), fill(3), fill(4)))
    }

    @Test
    fun parsesOnlyWellFormedNonces() {
        val nonce = PairingCrypto.newNonce()
        assertArrayEquals(nonce, PairingCrypto.parseNonce(PairingCrypto.toHex(nonce)))
        assertNull(PairingCrypto.parseNonce(null))
        assertNull(PairingCrypto.parseNonce("00"))
        assertNull(PairingCrypto.parseNonce("zz".repeat(32)))
        assertNull(PairingCrypto.parseNonce("+1".repeat(32)))
    }
}
