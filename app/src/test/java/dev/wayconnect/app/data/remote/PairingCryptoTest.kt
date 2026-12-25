package dev.wayconnect.app.data.remote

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
            "0bfac9ea7db10dc5c1b52fedd213118774a4fcd9c5236f7e846920f29389cf00",
            PairingCrypto.toHex(PairingCrypto.commitment(fill(3)))
        )
        assertEquals("861982", PairingCrypto.verificationCode(fill(1), fill(2), fill(3), fill(4)))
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
