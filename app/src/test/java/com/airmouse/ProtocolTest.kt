package com.airmouse

import com.airmouse.input.WinVk
import com.airmouse.input.parseKeyCombo
import com.airmouse.net.CryptoHelper
import com.airmouse.net.ProtocolConstants
import org.junit.Assert.*
import org.junit.Test

class ProtocolTest {
    @Test
    fun pairingProof_matchesOnlyForCorrectCode() {
        val clientKp = CryptoHelper.createEphemeralKeyPair()
        val serverKp = CryptoHelper.createEphemeralKeyPair()
        val cNonce = CryptoHelper.randomBytes(16)
        val sNonce = CryptoHelper.randomBytes(16)

        val cSecret = CryptoHelper.deriveSharedSecret(clientKp, CryptoHelper.exportPublicKeyBase64(serverKp))
        val sSecret = CryptoHelper.deriveSharedSecret(serverKp, CryptoHelper.exportPublicKeyBase64(clientKp))
        assertArrayEquals(cSecret, sSecret)

        val cKey = CryptoHelper.derivePairKey(cSecret, cNonce, sNonce)
        val sKey = CryptoHelper.derivePairKey(sSecret, cNonce, sNonce)
        assertArrayEquals(cKey, sKey)

        val good = CryptoHelper.computePairClientProof(cKey, "482910", "phone-1", cNonce, sNonce)
        val expected = CryptoHelper.computePairClientProof(sKey, "482910", "phone-1", cNonce, sNonce)
        val wrong = CryptoHelper.computePairClientProof(sKey, "000000", "phone-1", cNonce, sNonce)

        assertTrue(CryptoHelper.fixedTimeEquals(good, expected))
        assertFalse(CryptoHelper.fixedTimeEquals(good, wrong))
    }

    @Test
    fun aesGcm_roundTrip_andRejectsTampering() {
        val key = CryptoHelper.randomBytes(32)
        val nonce = CryptoHelper.buildNonce(ProtocolConstants.C2S_TCP_PREFIX, 7L)
        val plaintext = """{"type":"text","text":"Hello 🌍"}""".toByteArray(Charsets.UTF_8)

        val ct = CryptoHelper.encryptGcm(key, nonce, plaintext, nonce)
        val dec = CryptoHelper.decryptGcm(key, nonce, ct, nonce)
        assertArrayEquals(plaintext, dec)

        val tampered = ct.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0xFF).toByte()
        assertThrows(Exception::class.java) {
            CryptoHelper.decryptGcm(key, nonce, tampered, nonce)
        }
    }

    @Test
    fun localIpv4_allowsPrivateOnly() {
        assertTrue(CryptoHelper.isLocalIpv4("127.0.0.1"))
        assertTrue(CryptoHelper.isLocalIpv4("192.168.0.42"))
        assertTrue(CryptoHelper.isLocalIpv4("10.1.2.3"))
        assertTrue(CryptoHelper.isLocalIpv4("172.16.5.6"))
        assertFalse(CryptoHelper.isLocalIpv4("8.8.8.8"))
        assertFalse(CryptoHelper.isLocalIpv4("172.32.0.1"))
        assertFalse(CryptoHelper.isLocalIpv4("not-an-ip"))
    }

    @Test
    fun parseKeyCombo_extractsModifiersAndKey() {
        val (mods, key) = parseKeyCombo("Ctrl+Shift+S")
        assertEquals(listOf(WinVk.CTRL, WinVk.SHIFT), mods)
        assertEquals("s", key)
    }

    @Test
    fun versionComparison_detectsNewerReleases() {
        assertTrue(com.airmouse.data.UpdateChecker.isNewerVersion("v1.1.0", "1.0.0"))
        assertTrue(com.airmouse.data.UpdateChecker.isNewerVersion("2.0", "1.9.9"))
        assertFalse(com.airmouse.data.UpdateChecker.isNewerVersion("v1.0.0", "1.0.0"))
        assertFalse(com.airmouse.data.UpdateChecker.isNewerVersion("1.0.0", "1.2.0"))
    }
}
