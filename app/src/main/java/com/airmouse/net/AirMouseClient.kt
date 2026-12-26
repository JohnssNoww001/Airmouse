package com.airmouse.net

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.widget.Toast
import com.airmouse.data.AppPrefs
import com.airmouse.data.SavedHost
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.*
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

sealed interface ConnectionState {
    data object Disconnected : ConnectionState
    data class Connecting(val host: String) : ConnectionState
    data class Connected(
        val host: SavedHost,
        val hasGamepadDriver: Boolean,
        val latencyMs: Long? = null
    ) : ConnectionState
    data class Error(val message: String) : ConnectionState
}

data class DiscoveredHost(
    val serverId: String,
    val name: String,
    val ip: String,
    val tcpPort: Int,
    val udpPort: Int
)

class AirMouseClient(context: Context, private val prefs: AppPrefs) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _discovered = MutableStateFlow<List<DiscoveredHost>>(emptyList())
    val discovered: StateFlow<List<DiscoveredHost>> = _discovered.asStateFlow()

    private val _savedHosts = MutableStateFlow(prefs.loadHosts())
    val savedHosts: StateFlow<List<SavedHost>> = _savedHosts.asStateFlow()

    private val _isDiscovering = MutableStateFlow(false)
    val isDiscovering: StateFlow<Boolean> = _isDiscovering.asStateFlow()

    private val _pairingError = MutableStateFlow<String?>(null)
    val pairingError: StateFlow<String?> = _pairingError.asStateFlow()

    private val _isPairing = MutableStateFlow(false)
    val isPairing: StateFlow<Boolean> = _isPairing.asStateFlow()

    private val _pcApps = MutableStateFlow<List<PcAppInfo>>(emptyList())
    val pcApps: StateFlow<List<PcAppInfo>> = _pcApps.asStateFlow()

    private val _isLoadingApps = MutableStateFlow(false)
    val isLoadingApps: StateFlow<Boolean> = _isLoadingApps.asStateFlow()

    private val _appIcons = MutableStateFlow<Map<String, String>>(emptyMap())
    val appIcons: StateFlow<Map<String, String>> = _appIcons.asStateFlow()

    private val _captureStatus = MutableStateFlow<String?>(null)
    val captureStatus: StateFlow<String?> = _captureStatus.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _isRecordingPaused = MutableStateFlow(false)
    val isRecordingPaused: StateFlow<Boolean> = _isRecordingPaused.asStateFlow()

    private val _pcVolume = MutableStateFlow(50)
    val pcVolume: StateFlow<Int> = _pcVolume.asStateFlow()

    private val _pcMuted = MutableStateFlow(false)
    val pcMuted: StateFlow<Boolean> = _pcMuted.asStateFlow()

    private val _transferStatus = MutableStateFlow<String?>(null)
    val transferStatus: StateFlow<String?> = _transferStatus.asStateFlow()

    private val _peekFrameBase64 = MutableStateFlow<String?>(null)
    val peekFrameBase64: StateFlow<String?> = _peekFrameBase64.asStateFlow()

    private val incomingTransfers = mutableMapOf<String, Pair<String, java.io.ByteArrayOutputStream>>()
    private val incomingKinds = mutableMapOf<String, String>()

    private val iconCacheDir by lazy {
        java.io.File(appContext.filesDir, "desk_icons").apply { mkdirs() }
    }

    @Volatile private var tcpSocket: Socket? = null
    @Volatile private var tcpOut: DataOutputStream? = null
    @Volatile private var udpSocket: DatagramSocket? = null
    @Volatile private var udpTarget: InetSocketAddress? = null
    @Volatile private var sessionKeys: SessionKeys? = null
    @Volatile private var sessionId: Long = 0L
    @Volatile private var activeHost: SavedHost? = null
    @Volatile private var wantReconnect = false

    private val tcpSendCounter = AtomicLong(0L)
    private val udpSendCounter = AtomicLong(0L)
    private val tcpSendLock = Any()
    private val activeFlag = AtomicBoolean(false)

    private var readerJob: Job? = null
    private var heartbeatJob: Job? = null
    private var reconnectJob: Job? = null

    fun discover(timeoutMs: Long = 2200L) {
        if (_isDiscovering.value) return
        scope.launch {
            _isDiscovering.value = true
            val found = linkedMapOf<String, DiscoveredHost>()
            val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val lock = wifi?.createMulticastLock("airmouse-discover")?.apply {
                setReferenceCounted(false)
                acquire()
            }
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket().apply {
                    broadcast = true
                    soTimeout = 450
                }
                val probe = ProtocolConstants.DISCOVERY_PROBE.toByteArray(Charsets.UTF_8)
                val targets = getBroadcastAddresses()
                for (addr in targets) {
                    runCatching {
                        socket.send(DatagramPacket(probe, probe.size, addr, ProtocolConstants.DISCOVERY_PORT))
                    }
                }

                val deadline = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(2048)
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try {
                        socket.receive(pkt)
                        val senderIp = pkt.address.hostAddress ?: continue
                        if (!CryptoHelper.isLocalIpv4(senderIp)) continue
                        val beacon = FrameIO.fromJsonBytes<DiscoveryBeacon>(pkt.data.copyOf(pkt.length))
                        if (beacon.service != "airmouse" || beacon.version != ProtocolConstants.PROTOCOL_VERSION) continue
                        val preferredIp = if (CryptoHelper.isLocalIpv4(senderIp)) {
                            senderIp
                        } else {
                            beacon.addresses.firstOrNull { CryptoHelper.isLocalIpv4(it) } ?: senderIp
                        }
                        found[beacon.deviceId] = DiscoveredHost(
                            serverId = beacon.deviceId,
                            name = beacon.name.ifBlank { preferredIp },
                            ip = preferredIp,
                            tcpPort = beacon.tcpPort,
                            udpPort = beacon.udpPort
                        )
                        _discovered.value = found.values.toList()
                    } catch (_: SocketTimeoutException) {
                        // Send one more probe halfway through
                        for (addr in targets) {
                            runCatching {
                                socket.send(DatagramPacket(probe, probe.size, addr, ProtocolConstants.DISCOVERY_PORT))
                            }
                        }
                    }
                }
            } catch (_: Exception) {
                // Ignore discovery errors
            } finally {
                runCatching { socket?.close() }
                runCatching { if (lock?.isHeld == true) lock.release() }
                _isDiscovering.value = false
            }
        }
    }

    fun clearPairingError() {
        _pairingError.value = null
    }

    fun pairAndConnect(
        hostIp: String,
        tcpPort: Int = ProtocolConstants.TCP_PORT,
        pairingCode: String,
        onSuccess: () -> Unit = {}
    ) {
        val cleanIp = hostIp.trim()
        val cleanCode = pairingCode.filter { it.isDigit() }
        if (!CryptoHelper.isLocalIpv4(cleanIp)) {
            _pairingError.value = "Enter a valid local Wi-Fi IP address (e.g. 192.168.1.10)"
            return
        }
        if (cleanCode.length != 6) {
            _pairingError.value = "Enter the 6-digit pairing code shown on your PC"
            return
        }

        scope.launch {
            _isPairing.value = true
            _pairingError.value = null
            var sock: Socket? = null
            try {
                sock = Socket()
                sock.tcpNoDelay = true
                sock.connect(InetSocketAddress(cleanIp, tcpPort), 4000)
                sock.soTimeout = 10000

                val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
                val output = DataOutputStream(BufferedOutputStream(sock.getOutputStream()))

                val keyPair = CryptoHelper.createEphemeralKeyPair()
                val clientNonce = CryptoHelper.randomBytes(16)
                val b64 = Base64.getEncoder()
                val b64d = Base64.getDecoder()

                FrameIO.writePlainFrame(
                    output,
                    FrameIO.toJsonBytes(
                        HandshakeMessage(
                            type = "pair_hello",
                            deviceId = prefs.deviceId,
                            deviceName = prefs.deviceName,
                            publicKey = CryptoHelper.exportPublicKeyBase64(keyPair),
                            nonce = b64.encodeToString(clientNonce)
                        )
                    )
                )

                val challengeBytes = FrameIO.readPlainFrame(input)
                    ?: throw IllegalStateException("PC closed connection")
                val challenge = FrameIO.fromJsonBytes<HandshakeMessage>(challengeBytes)
                if (challenge.type == "error") {
                    throw IllegalStateException(challenge.error ?: "Pairing rejected")
                }
                if (challenge.type != "pair_challenge" || challenge.publicKey == null || challenge.nonce == null) {
                    throw IllegalStateException("Unexpected response from PC")
                }

                val serverNonce = b64d.decode(challenge.nonce)
                val sharedSecret = CryptoHelper.deriveSharedSecret(keyPair, challenge.publicKey)
                val pairKey = CryptoHelper.derivePairKey(sharedSecret, clientNonce, serverNonce)
                val proof = CryptoHelper.computePairClientProof(pairKey, cleanCode, prefs.deviceId, clientNonce, serverNonce)

                FrameIO.writePlainFrame(
                    output,
                    FrameIO.toJsonBytes(
                        HandshakeMessage(
                            type = "pair_verify",
                            proof = b64.encodeToString(proof)
                        )
                    )
                )

                val resultBytes = FrameIO.readPlainFrame(input)
                    ?: throw IllegalStateException("PC closed connection")
                val result = FrameIO.fromJsonBytes<HandshakeMessage>(resultBytes)
                if (result.type == "error") {
                    throw IllegalStateException(result.error ?: "Incorrect pairing code")
                }
                if (result.type != "pair_ok" || result.payload == null) {
                    throw IllegalStateException("Pairing failed")
                }

                val nonce = CryptoHelper.buildNonce(ProtocolConstants.PAIR_OK_PREFIX, 1L)
                val encrypted = b64d.decode(result.payload)
                val decrypted = CryptoHelper.decryptGcm(pairKey, nonce, encrypted, nonce)
                val ok = FrameIO.fromJsonBytes<PairOkPayload>(decrypted)

                val saved = SavedHost(
                    serverId = ok.serverId,
                    serverName = ok.serverName,
                    host = cleanIp,
                    tcpPort = tcpPort,
                    udpPort = ok.udpPort,
                    authSecretBase64 = ok.authSecret
                )
                prefs.saveHost(saved)
                _savedHosts.value = prefs.loadHosts()
                sock.close()

                connect(saved)
                withContext(Dispatchers.Main) { onSuccess() }
            } catch (e: Exception) {
                _pairingError.value = e.message ?: "Could not pair with PC"
            } finally {
                runCatching { sock?.close() }
                _isPairing.value = false
            }
        }
    }

    fun connect(host: SavedHost) {
        wantReconnect = true
        activeHost = host
        reconnectJob?.cancel()
        scope.launch {
            connectInternal(host)
        }
    }

    fun disconnect() {
        wantReconnect = false
        reconnectJob?.cancel()
        sendReleaseAll()
        sendTcp(ControlMessage(type = "disconnect"))
        closeSockets()
        _connectionState.value = ConnectionState.Disconnected
    }

    fun removeSavedHost(serverId: String) {
        if (activeHost?.serverId == serverId) disconnect()
        prefs.removeHost(serverId)
        _savedHosts.value = prefs.loadHosts()
    }

    fun autoConnectLastIfNeeded() {
        if (_connectionState.value is ConnectionState.Connected || _connectionState.value is ConnectionState.Connecting) return
        val last = _savedHosts.value.firstOrNull() ?: return
        connect(last)
    }

    private suspend fun connectInternal(host: SavedHost) {
        closeSockets()
        _connectionState.value = ConnectionState.Connecting(host.serverName.ifBlank { host.host })

        var sock: Socket? = null
        try {
            if (!CryptoHelper.isLocalIpv4(host.host)) {
                throw IllegalStateException("Only local Wi-Fi addresses are allowed")
            }

            sock = Socket()
            sock.tcpNoDelay = true
            sock.connect(InetSocketAddress(host.host, host.tcpPort), 3500)
            sock.soTimeout = 10000

            val input = DataInputStream(BufferedInputStream(sock.getInputStream()))
            val output = DataOutputStream(BufferedOutputStream(sock.getOutputStream()))

            val keyPair = CryptoHelper.createEphemeralKeyPair()
            val clientNonce = CryptoHelper.randomBytes(16)
            val b64 = Base64.getEncoder()
            val b64d = Base64.getDecoder()

            FrameIO.writePlainFrame(
                output,
                FrameIO.toJsonBytes(
                    HandshakeMessage(
                        type = "auth_hello",
                        deviceId = prefs.deviceId,
                        deviceName = prefs.deviceName,
                        publicKey = CryptoHelper.exportPublicKeyBase64(keyPair),
                        nonce = b64.encodeToString(clientNonce)
                    )
                )
            )

            val challengeBytes = FrameIO.readPlainFrame(input)
                ?: throw IllegalStateException("PC closed connection")
            val challenge = FrameIO.fromJsonBytes<HandshakeMessage>(challengeBytes)
            if (challenge.type == "error") {
                if (challenge.error?.contains("not paired", ignoreCase = true) == true) {
                    wantReconnect = false
                }
                throw IllegalStateException(challenge.error ?: "Connection rejected")
            }
            if (challenge.type != "auth_challenge" || challenge.publicKey == null || challenge.nonce == null) {
                throw IllegalStateException("Invalid handshake response")
            }

            val serverNonce = b64d.decode(challenge.nonce)
            val ecdhSecret = CryptoHelper.deriveSharedSecret(keyPair, challenge.publicKey)
            val authSecret = b64d.decode(host.authSecretBase64)
            val keys = CryptoHelper.deriveSessionKeys(ecdhSecret, authSecret, clientNonce, serverNonce)

            val proof = CryptoHelper.computeAuthProof(keys.masterKey, "c2s-auth", clientNonce, serverNonce)
            FrameIO.writePlainFrame(
                output,
                FrameIO.toJsonBytes(HandshakeMessage(type = "auth_verify", proof = b64.encodeToString(proof)))
            )

            val okBytes = FrameIO.readPlainFrame(input) ?: throw IllegalStateException("PC closed connection")
            val ok = FrameIO.fromJsonBytes<HandshakeMessage>(okBytes)
            if (ok.type == "error") {
                throw IllegalStateException(ok.error ?: "Authentication failed")
            }
            if (ok.type != "auth_ok" || ok.sessionId == null || ok.proof == null) {
                throw IllegalStateException("Auth failed")
            }

            val expectedServerProof = CryptoHelper.computeAuthProof(keys.masterKey, "s2c-auth", clientNonce, serverNonce)
            if (!CryptoHelper.fixedTimeEquals(expectedServerProof, b64d.decode(ok.proof))) {
                throw IllegalStateException("Server verification failed")
            }

            sock.soTimeout = 0 // switch to blocking stream read with heartbeat timeout
            val udp = DatagramSocket()
            val sid = ok.sessionId.toULong().toLong()

            tcpSocket = sock
            tcpOut = output
            udpSocket = udp
            udpTarget = InetSocketAddress(host.host, ok.udpPort ?: host.udpPort)
            sessionKeys = keys
            sessionId = sid
            tcpSendCounter.set(0L)
            udpSendCounter.set(0L)
            activeFlag.set(true)

            val updatedHost = host.copy(
                serverName = ok.serverName ?: host.serverName,
                udpPort = ok.udpPort ?: host.udpPort
            )
            prefs.saveHost(updatedHost)
            _savedHosts.value = prefs.loadHosts()
            activeHost = updatedHost

            _connectionState.value = ConnectionState.Connected(
                host = updatedHost,
                hasGamepadDriver = ok.hasGamepadDriver ?: false
            )

            startSessionLoops(input, keys)
        } catch (e: Exception) {
            runCatching { sock?.close() }
            closeSockets()
            _connectionState.value = ConnectionState.Error(e.message ?: "Unable to connect")
            if (wantReconnect) scheduleReconnect(host)
        }
    }

    private fun startSessionLoops(input: DataInputStream, keys: SessionKeys) {
        readerJob = scope.launch {
            var lastServerCounter = 0L
            try {
                while (isActive && activeFlag.get()) {
                    val frame = FrameIO.readEncryptedFrame(
                        input,
                        keys.s2cTcpKey,
                        ProtocolConstants.S2C_TCP_PREFIX,
                        lastServerCounter
                    ) ?: break
                    lastServerCounter = frame.first
                    val msg = FrameIO.fromJsonBytes<ControlMessage>(frame.second)
                    when (msg.type) {
                        "pong" -> if (msg.ts != null) {
                            val rtt = (System.currentTimeMillis() - msg.ts).coerceAtLeast(0L)
                            val cur = _connectionState.value
                            if (cur is ConnectionState.Connected) {
                                _connectionState.value = cur.copy(latencyMs = rtt)
                            }
                        }
                        "app_list" -> {
                            val list = msg.apps.orEmpty()
                            _pcApps.value = list
                            _isLoadingApps.value = false
                            // Immediately request real Windows icons for apps not yet cached
                            if (list.isNotEmpty()) {
                                requestAppIcons(list.map { it.id })
                            }
                        }
                        "app_icons" -> {
                            val incoming = msg.appIcons.orEmpty()
                            if (incoming.isNotEmpty()) {
                                val next = _appIcons.value.toMutableMap()
                                for (icon in incoming) {
                                    if (icon.iconBase64.isNotBlank()) {
                                        next[icon.id] = icon.iconBase64
                                        runCatching {
                                            java.io.File(iconCacheDir, "${icon.id}.b64").writeText(icon.iconBase64)
                                        }
                                    }
                                }
                                _appIcons.value = next
                            }
                        }
                        "capture_status" -> {
                            _captureStatus.value = msg.text
                            when (msg.command) {
                                "recording_on" -> {
                                    _isRecording.value = true
                                    _isRecordingPaused.value = false
                                }
                                "recording_paused" -> {
                                    _isRecording.value = true
                                    _isRecordingPaused.value = true
                                }
                                "recording_off" -> {
                                    _isRecording.value = false
                                    _isRecordingPaused.value = false
                                }
                            }
                        }
                        "volume_state" -> {
                            msg.volume?.let { _pcVolume.value = it }
                            msg.muted?.let { _pcMuted.value = it }
                        }
                        "clipboard_value" -> {
                            val text = msg.text.orEmpty()
                            if (text.isNotEmpty()) {
                                withContext(Dispatchers.Main) {
                                    val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("AirMouse PC", text))
                                    Toast.makeText(appContext, "PC clipboard copied to phone", Toast.LENGTH_SHORT).show()
                                }
                                _transferStatus.value = "Copied PC clipboard (${text.length} chars)"
                            } else {
                                _transferStatus.value = "PC clipboard is empty"
                            }
                        }
                        "open_url" -> {
                            val url = msg.text.orEmpty().trim()
                            if (url.startsWith("http://", true) || url.startsWith("https://", true)) {
                                withContext(Dispatchers.Main) {
                                    runCatching {
                                        appContext.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                }
                                _transferStatus.value = "Opened link from PC"
                            }
                        }
                        "file_received" -> {
                            _transferStatus.value = msg.text ?: "Sent file to PC"
                        }
                        "file_start" -> {
                            val tid = msg.transferId ?: return@launch
                            val name = msg.fileName ?: "file.bin"
                            incomingTransfers[tid] = name to java.io.ByteArrayOutputStream()
                            incomingKinds[tid] = msg.command ?: "file"
                            _transferStatus.value = "Receiving $name…"
                        }
                        "file_chunk" -> {
                            val tid = msg.transferId ?: return@launch
                            val b64 = msg.dataBase64 ?: return@launch
                            val pair = incomingTransfers[tid] ?: return@launch
                            runCatching {
                                pair.second.write(Base64.getDecoder().decode(b64))
                            }
                        }
                        "file_end" -> {
                            val tid = msg.transferId ?: return@launch
                            val pair = incomingTransfers.remove(tid) ?: return@launch
                            val kind = incomingKinds.remove(tid) ?: "file"
                            val bytes = pair.second.toByteArray()
                            saveIncomingFile(pair.first, bytes, isScreenshot = kind == "screenshot")
                        }
                        "screen_peek_frame" -> {
                            _peekFrameBase64.value = msg.dataBase64
                        }
                    }
                }
            } catch (_: Exception) {
                // Connection dropped
            } finally {
                if (activeFlag.compareAndSet(true, false)) {
                    closeSockets()
                    _connectionState.value = ConnectionState.Disconnected
                    val host = activeHost
                    if (wantReconnect && host != null) scheduleReconnect(host)
                }
            }
        }

        heartbeatJob = scope.launch {
            while (isActive && activeFlag.get()) {
                sendTcp(ControlMessage(type = "ping", ts = System.currentTimeMillis()))
                delay(2000L)
            }
        }
    }

    private fun scheduleReconnect(host: SavedHost) {
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(2500L)
            if (wantReconnect && !activeFlag.get()) {
                connectInternal(host)
            }
        }
    }

    private fun closeSockets() {
        activeFlag.set(false)
        readerJob?.cancel()
        heartbeatJob?.cancel()
        runCatching { tcpSocket?.close() }
        runCatching { udpSocket?.close() }
        tcpSocket = null
        tcpOut = null
        udpSocket = null
        udpTarget = null
        sessionKeys = null
    }

    fun sendTcp(message: ControlMessage) {
        if (!activeFlag.get()) return
        scope.launch {
            val out = tcpOut ?: return@launch
            val keys = sessionKeys ?: return@launch
            try {
                val bytes = FrameIO.toJsonBytes(message)
                synchronized(tcpSendLock) {
                    val counter = tcpSendCounter.incrementAndGet()
                    FrameIO.writeEncryptedFrame(
                        out,
                        keys.c2sTcpKey,
                        ProtocolConstants.C2S_TCP_PREFIX,
                        counter,
                        bytes
                    )
                }
            } catch (_: Exception) {
                // Reader loop handles disconnect/reconnect
            }
        }
    }

    fun sendUdp(message: ControlMessage) {
        if (!activeFlag.get()) return
        scope.launch {
            val sock = udpSocket ?: return@launch
            val target = udpTarget ?: return@launch
            val keys = sessionKeys ?: return@launch
            val sid = sessionId
            try {
                val seq = udpSendCounter.incrementAndGet()
                val plaintext = FrameIO.toJsonBytes(message)
                val packet = CryptoHelper.encodeUdpPacket(sid, seq, keys.c2sUdpKey, plaintext)
                sock.send(DatagramPacket(packet, packet.size, target))
            } catch (_: Exception) {
                // Drop unreliable frame silently
            }
        }
    }

    // Convenience input helpers
    fun moveMouse(dx: Float, dy: Float) =
        sendUdp(ControlMessage(type = "move", dx = dx, dy = dy))

    fun scroll(scrollX: Float, scrollY: Float) =
        sendUdp(ControlMessage(type = "scroll", scrollX = scrollX, scrollY = scrollY))

    fun mouseButton(button: String, action: String) =
        sendTcp(ControlMessage(type = "mouse_btn", button = button, action = action))

    fun keyTap(keyName: String? = null, keyCode: Int? = null, modifiers: List<Int>? = null) =
        sendTcp(ControlMessage(type = "key", key = keyName, keyCode = keyCode, modifiers = modifiers))

    fun keyState(keyName: String? = null, keyCode: Int? = null, down: Boolean) =
        sendTcp(ControlMessage(type = "key", key = keyName, keyCode = keyCode, down = down))

    fun typeText(text: String) {
        if (text.isNotEmpty()) sendTcp(ControlMessage(type = "text", text = text))
    }

    fun command(name: String) =
        sendTcp(ControlMessage(type = "command", command = name))

    fun gamepadState(buttons: Int, lx: Short, ly: Short, rx: Short, ry: Short, lt: Int, rt: Int) =
        sendUdp(
            ControlMessage(
                type = "gamepad",
                buttons = buttons,
                lx = lx, ly = ly,
                rx = rx, ry = ry,
                lt = lt.coerceIn(0, 255),
                rt = rt.coerceIn(0, 255)
            )
        )

    fun sendReleaseAll() = sendTcp(ControlMessage(type = "release_all"))

    fun requestAppList() {
        if (!activeFlag.get()) return
        _isLoadingApps.value = true
        sendTcp(ControlMessage(type = "list_apps"))
        scope.launch {
            delay(5000L)
            _isLoadingApps.value = false
        }
    }

    fun launchPcApp(appIdOrName: String) {
        sendTcp(ControlMessage(type = "launch_app", command = appIdOrName))
    }

    // --- 2-Way Clipboard, URLs, Volume, File Transfer & Screen Peek ---
    fun sendClipboardToPc(text: String) {
        if (text.isEmpty()) return
        sendTcp(ControlMessage(type = "clipboard_set", text = text))
        _transferStatus.value = "Sent clipboard to PC (${text.length} chars)"
    }

    fun requestClipboardFromPc() {
        sendTcp(ControlMessage(type = "clipboard_get"))
    }

    fun openUrlOnPc(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        sendTcp(ControlMessage(type = "open_url", text = trimmed))
        _transferStatus.value = "Opened link on PC"
    }

    fun requestVolume() = sendTcp(ControlMessage(type = "volume_get"))

    fun setVolume(volume: Int, muted: Boolean? = null) {
        _pcVolume.value = volume.coerceIn(0, 100)
        if (muted != null) _pcMuted.value = muted
        sendTcp(ControlMessage(type = "volume_set", volume = volume.coerceIn(0, 100), muted = muted))
    }

    fun startScreenPeek() = sendTcp(ControlMessage(type = "screen_peek_start"))

    fun stopScreenPeek() {
        _peekFrameBase64.value = null
        sendTcp(ControlMessage(type = "screen_peek_stop"))
    }

    fun clearTransferStatus() {
        _transferStatus.value = null
    }

    fun sendFileToPc(uri: Uri) {
        if (!activeFlag.get()) {
            _transferStatus.value = "Not connected to PC"
            return
        }
        scope.launch {
            try {
                val cr = appContext.contentResolver
                var fileName = "shared_file"
                var fileSize = 0L
                cr.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                        if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                    }
                }
                val bytes = cr.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("Could not read selected file")
                val transferId = java.util.UUID.randomUUID().toString()
                val chunkSize = 48 * 1024
                val totalChunks = maxOf(1, (bytes.size + chunkSize - 1) / chunkSize)
                _transferStatus.value = "Sending $fileName…"

                sendTcp(
                    ControlMessage(
                        type = "file_start",
                        transferId = transferId,
                        fileName = fileName,
                        fileSize = bytes.size.toLong(),
                        totalChunks = totalChunks
                    )
                )
                val enc = Base64.getEncoder()
                var offset = 0
                var idx = 0
                while (offset < bytes.size) {
                    val end = minOf(bytes.size, offset + chunkSize)
                    val chunk = bytes.copyOfRange(offset, end)
                    sendTcp(
                        ControlMessage(
                            type = "file_chunk",
                            transferId = transferId,
                            chunkIndex = idx++,
                            dataBase64 = enc.encodeToString(chunk)
                        )
                    )
                    offset = end
                    delay(8L)
                }
                sendTcp(
                    ControlMessage(
                        type = "file_end",
                        transferId = transferId,
                        fileName = fileName
                    )
                )
                _transferStatus.value = "Sent $fileName to PC"
            } catch (e: Exception) {
                _transferStatus.value = "File send failed: ${e.message}"
            }
        }
    }

    private suspend fun saveIncomingFile(fileName: String, bytes: ByteArray, isScreenshot: Boolean) {
        try {
            val cr = appContext.contentResolver
            val isImage = isScreenshot ||
                fileName.endsWith(".png", true) ||
                fileName.endsWith(".jpg", true) ||
                fileName.endsWith(".jpeg", true) ||
                fileName.endsWith(".webp", true)

            val mime = when {
                fileName.endsWith(".png", true) -> "image/png"
                fileName.endsWith(".jpg", true) || fileName.endsWith(".jpeg", true) -> "image/jpeg"
                fileName.endsWith(".webp", true) -> "image/webp"
                fileName.endsWith(".pdf", true) -> "application/pdf"
                else -> "application/octet-stream"
            }

            if (isImage) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                    put(MediaStore.Images.Media.MIME_TYPE, mime)
                    put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/AirMouse")
                }
                val uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    cr.openOutputStream(uri)?.use { it.write(bytes) }
                }
                _transferStatus.value = "Saved $fileName to Pictures/AirMouse"
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/AirMouse")
                }
                val uri = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                } else null
                if (uri != null) {
                    cr.openOutputStream(uri)?.use { it.write(bytes) }
                }
                _transferStatus.value = "Saved $fileName to Downloads/AirMouse"
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(appContext, "Received $fileName from PC", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            _transferStatus.value = "Failed to save $fileName"
        }
    }

    fun loadCachedIcons(ids: List<String>) {
        if (ids.isEmpty()) return
        scope.launch {
            val cur = _appIcons.value.toMutableMap()
            var changed = false
            for (id in ids) {
                if (cur.containsKey(id)) continue
                val f = java.io.File(iconCacheDir, "$id.b64")
                if (f.exists()) {
                    val b64 = runCatching { f.readText() }.getOrNull()
                    if (!b64.isNullOrBlank()) {
                        cur[id] = b64
                        changed = true
                    }
                }
            }
            if (changed) _appIcons.value = cur
        }
    }

    fun requestAppIcons(ids: List<String>) {
        if (!activeFlag.get() || ids.isEmpty()) return
        scope.launch {
            // Load any cached icons from disk first, then ask PC only for missing ones
            val cur = _appIcons.value.toMutableMap()
            val missing = mutableListOf<String>()
            var changed = false
            for (id in ids.distinct()) {
                if (cur.containsKey(id)) continue
                val f = java.io.File(iconCacheDir, "$id.b64")
                if (f.exists()) {
                    val b64 = runCatching { f.readText() }.getOrNull()
                    if (!b64.isNullOrBlank()) {
                        cur[id] = b64
                        changed = true
                        continue
                    }
                }
                missing.add(id)
            }
            if (changed) _appIcons.value = cur
            if (missing.isNotEmpty()) {
                sendTcp(ControlMessage(type = "get_app_icons", appIds = missing))
            }
        }
    }

    fun destroy() {
        wantReconnect = false
        closeSockets()
        scope.cancel()
    }

    private fun getBroadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        runCatching { result.add(InetAddress.getByName("255.255.255.255")) }
        runCatching {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ia in iface.interfaceAddresses) {
                    val bcast = ia.broadcast ?: continue
                    result.add(bcast)
                }
            }
        }
        return result.toList()
    }
}
