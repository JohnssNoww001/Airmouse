package com.airmouse.net

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object ProtocolConstants {
    const val PROTOCOL_VERSION = 1
    const val DISCOVERY_PORT = 45800
    const val TCP_PORT = 45801
    const val UDP_PORT = 45802
    const val DISCOVERY_PROBE = "AIRMOUSE_DISCOVER_V1"

    const val PAIR_INFO = "airmouse-pair-v1"
    const val SESSION_INFO = "airmouse-session-v1"

    const val MAX_FRAME_BYTES = 512 * 1024
    const val NONCE_BYTES = 12
    const val TAG_BITS = 128
    const val TAG_BYTES = 16

    val C2S_TCP_PREFIX = byteArrayOf(0x43, 0x32, 0x53, 0x54) // "C2ST"
    val S2C_TCP_PREFIX = byteArrayOf(0x53, 0x32, 0x43, 0x54) // "S2CT"
    val C2S_UDP_PREFIX = byteArrayOf(0x43, 0x32, 0x53, 0x55) // "C2SU"
    val PAIR_OK_PREFIX = byteArrayOf(0x50, 0x41, 0x49, 0x52) // "PAIR"
}

data class SessionKeys(
    val masterKey: ByteArray,
    val c2sTcpKey: ByteArray,
    val s2cTcpKey: ByteArray,
    val c2sUdpKey: ByteArray,
    val s2cUdpKey: ByteArray
)

object CryptoHelper {
    private val random = SecureRandom()

    fun createEphemeralKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), random)
        return kpg.generateKeyPair()
    }

    fun exportPublicKeyBase64(keyPair: KeyPair): String =
        Base64.getEncoder().encodeToString(keyPair.public.encoded)

    fun deriveSharedSecret(ownKeyPair: KeyPair, peerPublicKeyBase64: String): ByteArray {
        val spki = Base64.getDecoder().decode(peerPublicKeyBase64)
        val kf = KeyFactory.getInstance("EC")
        val peerPub = kf.generatePublic(X509EncodedKeySpec(spki))
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(ownKeyPair.private)
        ka.doPhase(peerPub, true)
        return ka.generateSecret()
    }

    fun hmacSha256(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        for (p in parts) mac.update(p)
        return mac.doFinal()
    }

    /** RFC 5869 HKDF-SHA256 */
    fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: String, outputLength: Int): ByteArray {
        val actualSalt = if (salt.isEmpty()) ByteArray(32) else salt
        val prk = hmacSha256(actualSalt, ikm)
        val infoBytes = info.toByteArray(Charsets.UTF_8)
        val okm = ByteArray(outputLength)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < outputLength) {
            val cByte = byteArrayOf(counter.toByte())
            t = hmacSha256(prk, t, infoBytes, cByte)
            val copy = minOf(t.size, outputLength - offset)
            System.arraycopy(t, 0, okm, offset, copy)
            offset += copy
            counter++
        }
        return okm
    }

    fun randomBytes(count: Int): ByteArray = ByteArray(count).also { random.nextBytes(it) }

    fun fixedTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun buildNonce(prefix4: ByteArray, counter: Long): ByteArray {
        require(prefix4.size == 4) { "Prefix must be 4 bytes" }
        val buf = ByteBuffer.allocate(ProtocolConstants.NONCE_BYTES)
        buf.put(prefix4)
        buf.putLong(counter)
        return buf.array()
    }

    fun encryptGcm(key: ByteArray, nonce: ByteArray, plaintext: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(ProtocolConstants.TAG_BITS, nonce))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    fun decryptGcm(key: ByteArray, nonce: ByteArray, ctAndTag: ByteArray, aad: ByteArray? = null): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(ProtocolConstants.TAG_BITS, nonce))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(ctAndTag)
    }

    fun derivePairKey(ecdhSecret: ByteArray, clientNonce: ByteArray, serverNonce: ByteArray): ByteArray {
        val salt = clientNonce + serverNonce
        return hkdfSha256(ecdhSecret, salt, ProtocolConstants.PAIR_INFO, 32)
    }

    fun deriveSessionKeys(
        ecdhSecret: ByteArray,
        authSecret: ByteArray,
        clientNonce: ByteArray,
        serverNonce: ByteArray
    ): SessionKeys {
        val ikm = ecdhSecret + authSecret
        val salt = clientNonce + serverNonce
        val master = hkdfSha256(ikm, salt, ProtocolConstants.SESSION_INFO, 32)
        return SessionKeys(
            masterKey = master,
            c2sTcpKey = hkdfSha256(master, salt, "c2s-tcp", 32),
            s2cTcpKey = hkdfSha256(master, salt, "s2c-tcp", 32),
            c2sUdpKey = hkdfSha256(master, salt, "c2s-udp", 32),
            s2cUdpKey = hkdfSha256(master, salt, "s2c-udp", 32)
        )
    }

    fun computePairClientProof(
        pairKey: ByteArray,
        code: String,
        deviceId: String,
        clientNonce: ByteArray,
        serverNonce: ByteArray
    ): ByteArray = hmacSha256(
        pairKey,
        "client".toByteArray(Charsets.UTF_8),
        code.toByteArray(Charsets.UTF_8),
        deviceId.toByteArray(Charsets.UTF_8),
        clientNonce,
        serverNonce
    )

    fun computeAuthProof(
        sessionMaster: ByteArray,
        label: String,
        clientNonce: ByteArray,
        serverNonce: ByteArray
    ): ByteArray = hmacSha256(sessionMaster, label.toByteArray(Charsets.UTF_8), clientNonce, serverNonce)

    fun encodeUdpPacket(sessionId: Long, sequence: Long, key: ByteArray, plaintext: ByteArray): ByteArray {
        val aadBuf = ByteBuffer.allocate(16)
        aadBuf.putLong(sessionId)
        aadBuf.putLong(sequence)
        val aad = aadBuf.array()
        val nonce = buildNonce(ProtocolConstants.C2S_UDP_PREFIX, sequence)
        val ctAndTag = encryptGcm(key, nonce, plaintext, aad)
        return aad + ctAndTag
    }

    fun isLocalIpv4(ip: String): Boolean {
        val parts = ip.split(".")
        if (parts.size != 4) return false
        val nums = parts.map { it.toIntOrNull() ?: return false }
        if (nums.any { it !in 0..255 }) return false
        val a = nums[0]
        val b = nums[1]
        return a == 127 || a == 10 || (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) || (a == 169 && b == 254)
    }
}
