package com.airmouse.net

import android.content.Context
import android.net.wifi.WifiManager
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
