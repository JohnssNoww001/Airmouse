package com.airmouse.net

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer

val AirMouseJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
data class DiscoveryBeacon(
    val service: String = "",
    val version: Int = 1,
    val deviceId: String = "",
    val name: String = "",
    val tcpPort: Int = ProtocolConstants.TCP_PORT,
    val udpPort: Int = ProtocolConstants.UDP_PORT,
    val addresses: List<String> = emptyList()
)

@Serializable
data class HandshakeMessage(
    val type: String,
    val version: Int = ProtocolConstants.PROTOCOL_VERSION,
    val deviceId: String? = null,
    val deviceName: String? = null,
    val publicKey: String? = null,
    val nonce: String? = null,
    val proof: String? = null,
    val payload: String? = null,
    val serverId: String? = null,
    val serverName: String? = null,
    val sessionId: String? = null,
    val udpPort: Int? = null,
    val hasGamepadDriver: Boolean? = null,
    val error: String? = null
)

@Serializable
data class PairOkPayload(
    val authSecret: String,
    val serverId: String,
    val serverName: String,
    val udpPort: Int = ProtocolConstants.UDP_PORT
)

@Serializable
data class PcAppInfo(
    val id: String,
    val name: String,
    val path: String = ""
)

@Serializable
data class PcAppIcon(
    val id: String,
    val iconBase64: String
)

@Serializable
data class ControlMessage(
    val type: String,
    val dx: Float? = null,
    val dy: Float? = null,
    val scrollX: Float? = null,
    val scrollY: Float? = null,
    val button: String? = null,
    val action: String? = null,
    val keyCode: Int? = null,
    val key: String? = null,
    val down: Boolean? = null,
    val modifiers: List<Int>? = null,
    val text: String? = null,
    val command: String? = null,
    val buttons: Int? = null,
    val lx: Short? = null,
    val ly: Short? = null,
    val rx: Short? = null,
    val ry: Short? = null,
    val lt: Int? = null,
    val rt: Int? = null,
    val ts: Long? = null,
    val apps: List<PcAppInfo>? = null,
    val appIds: List<String>? = null,
    val appIcons: List<PcAppIcon>? = null,
    // Volume / File transfer / Screen peek
    val volume: Int? = null,
    val muted: Boolean? = null,
    val transferId: String? = null,
    val fileName: String? = null,
    val fileSize: Long? = null,
    val dataBase64: String? = null,
    val chunkIndex: Int? = null,
    val totalChunks: Int? = null
)

object FrameIO {
    fun writePlainFrame(out: DataOutputStream, bytes: ByteArray) {
        if (bytes.size > ProtocolConstants.MAX_FRAME_BYTES)
            throw IOException("Frame too large: ${bytes.size}")
        out.writeInt(bytes.size)
        out.write(bytes)
        out.flush()
    }

    fun readPlainFrame(input: DataInputStream): ByteArray? {
        val len = try {
            input.readInt()
        } catch (_: EOFException) {
            return null
        }
        if (len <= 0 || len > ProtocolConstants.MAX_FRAME_BYTES)
            throw IOException("Invalid frame length: $len")
        val buf = ByteArray(len)
        input.readFully(buf)
        return buf
    }

    fun writeEncryptedFrame(
        out: DataOutputStream,
        key: ByteArray,
        prefix4: ByteArray,
        counter: Long,
        plaintext: ByteArray
    ) {
        val nonce = CryptoHelper.buildNonce(prefix4, counter)
        val ctAndTag = CryptoHelper.encryptGcm(key, nonce, plaintext, nonce)
        writePlainFrame(out, nonce + ctAndTag)
    }

    fun readEncryptedFrame(
        input: DataInputStream,
        key: ByteArray,
        expectedPrefix4: ByteArray,
        lastCounter: Long
    ): Pair<Long, ByteArray>? {
        val frame = readPlainFrame(input) ?: return null
        if (frame.size < ProtocolConstants.NONCE_BYTES + ProtocolConstants.TAG_BYTES)
            throw IOException("Encrypted frame too short")
        val nonce = frame.copyOfRange(0, ProtocolConstants.NONCE_BYTES)
        for (i in 0 until 4) {
            if (nonce[i] != expectedPrefix4[i])
                throw IOException("Unexpected nonce prefix")
        }
        val counter = ByteBuffer.wrap(nonce, 4, 8).long
        if (counter <= lastCounter)
            throw IOException("Replayed TCP frame")
        val ctAndTag = frame.copyOfRange(ProtocolConstants.NONCE_BYTES, frame.size)
        val plaintext = CryptoHelper.decryptGcm(key, nonce, ctAndTag, nonce)
        return counter to plaintext
    }

    inline fun <reified T> toJsonBytes(value: T): ByteArray =
        AirMouseJson.encodeToString(value).toByteArray(Charsets.UTF_8)

    inline fun <reified T> fromJsonBytes(bytes: ByteArray): T =
        AirMouseJson.decodeFromString(bytes.toString(Charsets.UTF_8))
}
