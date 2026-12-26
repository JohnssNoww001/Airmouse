using System.Collections.Concurrent;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using AirMouse.Core;

namespace AirMouse.Receiver.Services;

public sealed class ActiveSession : IDisposable
{
    public required string DeviceId { get; init; }
    public required string DeviceName { get; init; }
    public required IPAddress RemoteAddress { get; init; }
    public required ulong SessionId { get; init; }
    public required SessionKeys Keys { get; init; }
    public required TcpClient Client { get; init; }
    public required NetworkStream Stream { get; init; }
    public ReplayWindow UdpReplay { get; } = new();
    public CancellationTokenSource Cts { get; } = new();
    public CancellationTokenSource? PeekCts { get; set; }
    public DateTimeOffset LastSeenUtc { get; set; } = DateTimeOffset.UtcNow;
    public ulong S2CTcpCounter;
    public ulong C2STcpCounter;

    private readonly SemaphoreSlim _sendLock = new(1, 1);

    public async Task SendAsync(ControlMessage msg)
    {
        var json = FrameCodec.SerializeJson(msg);
        await _sendLock.WaitAsync(Cts.Token);
        try
        {
            var counter = ++S2CTcpCounter;
            await FrameCodec.WriteEncryptedFrameAsync(
                Stream, Keys.S2CTcpKey, ProtocolConstants.S2CTcpPrefix, counter, json, Cts.Token);
        }
        finally
        {
            _sendLock.Release();
        }
    }

    public void Dispose()
    {
        try { Cts.Cancel(); } catch { }
        try { Stream.Dispose(); } catch { }
        try { Client.Dispose(); } catch { }
        _sendLock.Dispose();
        Cts.Dispose();
    }
}

public sealed class AirMouseServer : IDisposable
{
    private readonly PairingStore _pairingStore;
    private readonly WindowsInputInjector _injector;
    private readonly VirtualGamepadService _gamepad;
    private readonly WindowsAppCatalog _appCatalog = new();
    private readonly WindowsScreenCapture _capture = new();
    public FileTransferService FileTransfers { get; } = new();
    private readonly string _serverId;
    private readonly string _serverName;

    private readonly ConcurrentDictionary<ulong, ActiveSession> _sessionsById = new();
    private readonly object _pairLock = new();

    private string _pairingCode = "";
    private DateTimeOffset _pairingExpiresAt = DateTimeOffset.MinValue;
    private int _pairingAttempts;

    private CancellationTokenSource? _cts;
    private TcpListener? _tcpListener;
    private UdpClient? _discoveryUdp;
    private UdpClient? _inputUdp;

    public string ServerName => _serverName;
    public bool IsRunning { get; private set; }
    public string PairingCode { get { lock (_pairLock) return _pairingCode; } }
    public DateTimeOffset PairingExpiresAt { get { lock (_pairLock) return _pairingExpiresAt; } }
    public int ConnectedCount => _sessionsById.Count;

    public event Action? StateChanged;
    public event Action<string>? LogMessage;

    public AirMouseServer(
        PairingStore pairingStore,
        WindowsInputInjector injector,
        VirtualGamepadService gamepad)
    {
        _pairingStore = pairingStore;
        _injector = injector;
        _gamepad = gamepad;
        _serverName = Environment.MachineName;
        _serverId = LoadOrCreateServerId();
        RotatePairingCode();
    }

    public void Start()
    {
        if (IsRunning) return;
        _cts = new CancellationTokenSource();
        var ct = _cts.Token;

        _tcpListener = new TcpListener(IPAddress.Any, ProtocolConstants.TcpPort);
        _tcpListener.Start();

        _discoveryUdp = new UdpClient(new IPEndPoint(IPAddress.Any, ProtocolConstants.DiscoveryPort))
        {
            EnableBroadcast = true
        };

        _inputUdp = new UdpClient(new IPEndPoint(IPAddress.Any, ProtocolConstants.UdpPort));

        IsRunning = true;
        Log($"Listening on TCP {ProtocolConstants.TcpPort}, UDP {ProtocolConstants.UdpPort}, Discovery {ProtocolConstants.DiscoveryPort}");

        _ = Task.Run(() => RunTcpAcceptLoopAsync(ct), ct);
        _ = Task.Run(() => RunDiscoveryLoopAsync(ct), ct);
        _ = Task.Run(() => RunUdpInputLoopAsync(ct), ct);
        _ = Task.Run(() => RunHeartbeatLoopAsync(ct), ct);

        StateChanged?.Invoke();
    }

    public void Stop()
    {
        if (!IsRunning) return;
        IsRunning = false;
        try { _cts?.Cancel(); } catch { }
        try { _tcpListener?.Stop(); } catch { }
        try { _discoveryUdp?.Dispose(); } catch { }
        try { _inputUdp?.Dispose(); } catch { }

        foreach (var kv in _sessionsById)
            DisconnectSession(kv.Value, "Server stopped");

        _injector.ReleaseAll();
        _gamepad.ResetNeutral();
        StateChanged?.Invoke();
    }

    public string RotatePairingCode()
    {
        lock (_pairLock)
        {
            _pairingCode = CryptoHelper.GeneratePairingCode();
            _pairingExpiresAt = DateTimeOffset.UtcNow.Add(ProtocolConstants.PairingCodeTtl);
            _pairingAttempts = 0;
        }
        StateChanged?.Invoke();
        return PairingCode;
    }

    public IReadOnlyList<string> GetConnectedDeviceNames() =>
        _sessionsById.Values.Select(s => $"{s.DeviceName} ({s.RemoteAddress})").ToList();

    public bool IsDeviceConnected(string deviceId) =>
        _sessionsById.Values.Any(s => string.Equals(s.DeviceId, deviceId, StringComparison.Ordinal));

    public async Task<bool> SendFileToActivePhoneAsync(string filePath)
    {
        var session = _sessionsById.Values.FirstOrDefault();
        if (session is null) return false;
        await FileTransfers.SendFileAsync(session, filePath, isScreenshot: false);
        Log($"Sent file to {session.DeviceName}: {Path.GetFileName(filePath)}");
        return true;
    }

    public async Task<bool> SendClipboardToActivePhoneAsync(string text)
    {
        var session = _sessionsById.Values.FirstOrDefault();
        if (session is null || string.IsNullOrEmpty(text)) return false;
        await session.SendAsync(new ControlMessage { Type = "clipboard_value", Text = text });
        Log($"Sent clipboard to {session.DeviceName}");
        return true;
    }

    public async Task<bool> SendUrlToActivePhoneAsync(string url)
    {
        var session = _sessionsById.Values.FirstOrDefault();
        if (session is null || string.IsNullOrWhiteSpace(url)) return false;
        await session.SendAsync(new ControlMessage { Type = "open_url", Text = url.Trim() });
        Log($"Sent link to {session.DeviceName}");
        return true;
    }

    public void RevokeDevice(string deviceId)
    {
        _pairingStore.Remove(deviceId);
        foreach (var s in _sessionsById.Values.Where(x => x.DeviceId == deviceId).ToList())
            DisconnectSession(s, "Device unpaired");
        Log($"Revoked pairing for device {deviceId}");
        StateChanged?.Invoke();
    }

    private async Task RunDiscoveryLoopAsync(CancellationToken ct)
    {
        var udp = _discoveryUdp!;
        while (!ct.IsCancellationRequested)
        {
            try
            {
                var result = await udp.ReceiveAsync(ct);
                if (!LocalNetwork.IsLocalAddress(result.RemoteEndPoint.Address))
                    continue;

                var text = Encoding.UTF8.GetString(result.Buffer);
                if (!text.StartsWith(ProtocolConstants.DiscoveryProbe, StringComparison.Ordinal))
                    continue;

                var beacon = new DiscoveryBeacon(
                    Service: "airmouse",
                    Version: ProtocolConstants.ProtocolVersion,
                    DeviceId: _serverId,
                    Name: _serverName,
                    TcpPort: ProtocolConstants.TcpPort,
                    UdpPort: ProtocolConstants.UdpPort,
                    Addresses: LocalNetwork.GetLocalIPv4Addresses().ToArray()
                );
                var payload = FrameCodec.SerializeJson(beacon);
                await udp.SendAsync(payload, payload.Length, result.RemoteEndPoint);
            }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch { }
        }
    }

    private async Task RunTcpAcceptLoopAsync(CancellationToken ct)
    {
        var listener = _tcpListener!;
        while (!ct.IsCancellationRequested)
        {
            try
            {
                var client = await listener.AcceptTcpClientAsync(ct);
                client.NoDelay = true;
                var remoteIp = ((IPEndPoint?)client.Client.RemoteEndPoint)?.Address;
                if (!LocalNetwork.IsLocalAddress(remoteIp))
                {
                    Log($"Rejected non-LAN connection from {remoteIp}");
                    client.Dispose();
                    continue;
                }
                _ = Task.Run(() => HandleClientAsync(client, remoteIp!, ct), ct);
            }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch { }
        }
    }

    private async Task HandleClientAsync(TcpClient client, IPAddress remoteIp, CancellationToken serverCt)
    {
        ActiveSession? session = null;
        try
        {
            using var handshakeCts = CancellationTokenSource.CreateLinkedTokenSource(serverCt);
            handshakeCts.CancelAfter(TimeSpan.FromSeconds(15));

            var stream = client.GetStream();
            var firstBytes = await FrameCodec.ReadPlainFrameAsync(stream, handshakeCts.Token);
            if (firstBytes is null) return;

            var hello = FrameCodec.DeserializeJson<HandshakeMessage>(firstBytes);
            if (hello is null || hello.Version != ProtocolConstants.ProtocolVersion)
            {
                await SendErrorAsync(stream, "Unsupported protocol version", handshakeCts.Token);
                return;
            }

            if (hello.Type == "pair_hello")
            {
                await HandlePairingAsync(stream, hello, remoteIp, handshakeCts.Token);
                return;
            }

            if (hello.Type == "auth_hello")
            {
                session = await HandleAuthAsync(client, stream, hello, remoteIp, handshakeCts.Token);
                if (session is null) return;
            }
            else
            {
                await SendErrorAsync(stream, "Expected pair_hello or auth_hello", handshakeCts.Token);
                return;
            }

            // Authenticated session loop
            using var linked = CancellationTokenSource.CreateLinkedTokenSource(serverCt, session.Cts.Token);
            while (!linked.Token.IsCancellationRequested)
            {
                var frame = await FrameCodec.ReadEncryptedFrameAsync(
                    session.Stream,
                    session.Keys.C2STcpKey,
                    ProtocolConstants.C2STcpPrefix,
                    session.C2STcpCounter,
                    linked.Token);
                if (frame is null) break;

                session.C2STcpCounter = frame.Value.Counter;
                session.LastSeenUtc = DateTimeOffset.UtcNow;

                var msg = FrameCodec.DeserializeJson<ControlMessage>(frame.Value.Plaintext);
                if (msg is null) continue;

                await HandleControlMessageAsync(session, msg, reliable: true);
            }
        }
        catch (OperationCanceledException) { }
        catch (IOException) { }
        catch (Exception ex)
        {
            Log($"Client {remoteIp} error: {ex.Message}");
        }
        finally
        {
            if (session is not null)
                DisconnectSession(session, "Disconnected");
            else
                client.Dispose();
        }
    }

    private async Task HandlePairingAsync(NetworkStream stream, HandshakeMessage hello, IPAddress remoteIp, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(hello.DeviceId) ||
            string.IsNullOrWhiteSpace(hello.PublicKey) ||
            string.IsNullOrWhiteSpace(hello.Nonce))
        {
            await SendErrorAsync(stream, "Invalid pairing request", ct);
            return;
        }

        string activeCode;
        lock (_pairLock)
        {
            if (DateTimeOffset.UtcNow > _pairingExpiresAt)
            {
                _pairingCode = CryptoHelper.GeneratePairingCode();
                _pairingExpiresAt = DateTimeOffset.UtcNow.Add(ProtocolConstants.PairingCodeTtl);
                _pairingAttempts = 0;
                StateChanged?.Invoke();
                _ = SendErrorAsync(stream, "Pairing code expired — check the new code on PC", ct);
                return;
            }
            activeCode = _pairingCode;
        }

        using var serverEcdh = CryptoHelper.CreateEphemeralKeyPair();
        var serverNonce = CryptoHelper.RandomBytes(16);
        var clientNonce = Convert.FromBase64String(hello.Nonce);
        var sharedSecret = CryptoHelper.DeriveSharedSecret(serverEcdh, hello.PublicKey);
        var pairKey = CryptoHelper.DerivePairKey(sharedSecret, clientNonce, serverNonce);

        await FrameCodec.WritePlainFrameAsync(stream, FrameCodec.SerializeJson(new HandshakeMessage
        {
            Type = "pair_challenge",
            PublicKey = CryptoHelper.ExportPublicKeyBase64(serverEcdh),
            Nonce = Convert.ToBase64String(serverNonce),
            ServerId = _serverId,
            ServerName = _serverName
        }), ct);

        var verifyBytes = await FrameCodec.ReadPlainFrameAsync(stream, ct);
        if (verifyBytes is null) return;
        var verify = FrameCodec.DeserializeJson<HandshakeMessage>(verifyBytes);
        if (verify?.Type != "pair_verify" || string.IsNullOrWhiteSpace(verify.Proof))
        {
            await SendErrorAsync(stream, "Invalid pair verification", ct);
            return;
        }

        var expected = CryptoHelper.ComputePairClientProof(pairKey, activeCode, hello.DeviceId, clientNonce, serverNonce);
        var provided = Convert.FromBase64String(verify.Proof);

        if (!CryptoHelper.FixedTimeEquals(expected, provided))
        {
            var rotate = false;
            lock (_pairLock)
            {
                _pairingAttempts++;
                if (_pairingAttempts >= ProtocolConstants.MaxPairingAttempts)
                    rotate = true;
            }
            if (rotate)
            {
                RotatePairingCode();
                Log($"Too many failed pairing attempts from {remoteIp} — rotated code");
            }
            else
            {
                Log($"Wrong pairing code from {remoteIp}");
            }
            await SendErrorAsync(stream, "Incorrect pairing code", ct);
            return;
        }

        var authSecret = CryptoHelper.RandomBytes(32);
        var deviceName = string.IsNullOrWhiteSpace(hello.DeviceName) ? "Android phone" : hello.DeviceName.Trim();
        _pairingStore.AddOrUpdate(hello.DeviceId, deviceName, authSecret);

        var okPayload = FrameCodec.SerializeJson(new PairOkPayload(
            AuthSecret: Convert.ToBase64String(authSecret),
            ServerId: _serverId,
            ServerName: _serverName,
            UdpPort: ProtocolConstants.UdpPort
        ));
        var nonce = CryptoHelper.BuildNonce(ProtocolConstants.PairOkPrefix, 1);
        var encrypted = CryptoHelper.EncryptGcm(pairKey, nonce, okPayload, nonce);

        await FrameCodec.WritePlainFrameAsync(stream, FrameCodec.SerializeJson(new HandshakeMessage
        {
            Type = "pair_ok",
            Payload = Convert.ToBase64String(encrypted)
        }), ct);

        RotatePairingCode();
        Log($"Paired with {deviceName} ({remoteIp})");
    }

    private async Task<ActiveSession?> HandleAuthAsync(
        TcpClient client, NetworkStream stream, HandshakeMessage hello, IPAddress remoteIp, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(hello.DeviceId) ||
            string.IsNullOrWhiteSpace(hello.PublicKey) ||
            string.IsNullOrWhiteSpace(hello.Nonce))
        {
            await SendErrorAsync(stream, "Invalid auth request", ct);
            return null;
        }

        var device = _pairingStore.Find(hello.DeviceId);
        if (device is null)
        {
            Log($"Rejected unpaired device {hello.DeviceId} ({remoteIp})");
            await SendErrorAsync(stream, "Device not paired", ct);
            return null;
        }

        using var serverEcdh = CryptoHelper.CreateEphemeralKeyPair();
        var serverNonce = CryptoHelper.RandomBytes(16);
        var clientNonce = Convert.FromBase64String(hello.Nonce);
        var ecdhSecret = CryptoHelper.DeriveSharedSecret(serverEcdh, hello.PublicKey);
        var keys = CryptoHelper.DeriveSessionKeys(ecdhSecret, device.GetAuthSecretBytes(), clientNonce, serverNonce);

        await FrameCodec.WritePlainFrameAsync(stream, FrameCodec.SerializeJson(new HandshakeMessage
        {
            Type = "auth_challenge",
            PublicKey = CryptoHelper.ExportPublicKeyBase64(serverEcdh),
            Nonce = Convert.ToBase64String(serverNonce),
            ServerId = _serverId,
            ServerName = _serverName
        }), ct);

        var verifyBytes = await FrameCodec.ReadPlainFrameAsync(stream, ct);
        if (verifyBytes is null) return null;
        var verify = FrameCodec.DeserializeJson<HandshakeMessage>(verifyBytes);
        if (verify?.Type != "auth_verify" || string.IsNullOrWhiteSpace(verify.Proof))
        {
            await SendErrorAsync(stream, "Missing auth proof", ct);
            return null;
        }

        var expected = CryptoHelper.ComputeAuthProof(keys.MasterKey, "c2s-auth", clientNonce, serverNonce);
        var provided = Convert.FromBase64String(verify.Proof);
        if (!CryptoHelper.FixedTimeEquals(expected, provided))
        {
            Log($"Auth failed for {device.DeviceName} ({remoteIp})");
            await SendErrorAsync(stream, "Authentication failed", ct);
            return null;
        }

        // Disconnect any stale session for the same deviceId
        foreach (var existing in _sessionsById.Values.Where(s => s.DeviceId == device.DeviceId).ToList())
            DisconnectSession(existing, "Replaced by new connection");

        var sessionId = CryptoHelper.RandomUInt64();
        var serverProof = CryptoHelper.ComputeAuthProof(keys.MasterKey, "s2c-auth", clientNonce, serverNonce);
        await FrameCodec.WritePlainFrameAsync(stream, FrameCodec.SerializeJson(new HandshakeMessage
        {
            Type = "auth_ok",
            SessionId = sessionId.ToString(),
            UdpPort = ProtocolConstants.UdpPort,
            Proof = Convert.ToBase64String(serverProof),
            ServerId = _serverId,
            ServerName = _serverName,
            HasGamepadDriver = _gamepad.IsDriverAvailable
        }), ct);

        var session = new ActiveSession
        {
            DeviceId = device.DeviceId,
            DeviceName = device.DeviceName,
            RemoteAddress = remoteIp,
            SessionId = sessionId,
            Keys = keys,
            Client = client,
            Stream = stream
        };
        _sessionsById[sessionId] = session;
        Log($"Connected: {device.DeviceName} ({remoteIp})");
        StateChanged?.Invoke();
        return session;
    }

    private async Task RunUdpInputLoopAsync(CancellationToken ct)
    {
        var udp = _inputUdp!;
        while (!ct.IsCancellationRequested)
        {
            try
            {
                var result = await udp.ReceiveAsync(ct);
                if (!LocalNetwork.IsLocalAddress(result.RemoteEndPoint.Address))
                    continue;

                if (!FrameCodec.TryDecodeUdpPacket(result.Buffer, out var sessionId, out var seq, out var ctAndTag))
                    continue;

                if (!_sessionsById.TryGetValue(sessionId, out var session))
                    continue;

                if (!Equals(session.RemoteAddress, result.RemoteEndPoint.Address))
                    continue;

                var plaintext = FrameCodec.DecryptUdpPayload(sessionId, seq, session.Keys.C2SUdpKey, ctAndTag);
                if (!session.UdpReplay.TryAccept(seq))
                    continue;

                session.LastSeenUtc = DateTimeOffset.UtcNow;
                var msg = FrameCodec.DeserializeJson<ControlMessage>(plaintext);
                if (msg is null) continue;

                await HandleControlMessageAsync(session, msg, reliable: false);
            }
            catch (OperationCanceledException) { break; }
            catch (ObjectDisposedException) { break; }
            catch { }
        }
    }

    private async Task HandleControlMessageAsync(ActiveSession session, ControlMessage msg, bool reliable)
    {
        switch (msg.Type)
        {
            case "move":
                if (msg.Dx.HasValue || msg.Dy.HasValue)
                    _injector.MoveMouse(msg.Dx ?? 0f, msg.Dy ?? 0f);
                break;

            case "scroll":
                _injector.Scroll(msg.ScrollX ?? 0f, msg.ScrollY ?? 0f);
                break;

            case "mouse_btn":
                if (!string.IsNullOrEmpty(msg.Button))
                    _injector.MouseButton(msg.Button, msg.Action ?? "click");
                break;

            case "key":
                _injector.KeyEvent(msg.KeyCode, msg.Key, msg.Down, msg.Modifiers);
                break;

            case "text":
                if (!string.IsNullOrEmpty(msg.Text))
                    _injector.TypeUnicode(msg.Text);
                break;

            case "command":
                if (!string.IsNullOrEmpty(msg.Command))
                    await HandleCommandAsync(session, msg.Command, reliable);
                break;

            case "gamepad":
                _gamepad.UpdateState(
                    msg.Buttons ?? 0,
                    msg.Lx ?? 0, msg.Ly ?? 0,
                    msg.Rx ?? 0, msg.Ry ?? 0,
                    msg.Lt ?? 0, msg.Rt ?? 0);
                break;

            case "release_all":
                _injector.ReleaseAll();
                _gamepad.ResetNeutral();
                break;

            case "list_apps":
                if (reliable)
                {
                    var apps = _appCatalog.ScanInstalledApps()
                        .Select(a => new PcAppInfo(a.Id, a.Name, ""))
                        .ToList();
                    await session.SendAsync(new ControlMessage
                    {
                        Type = "app_list",
                        Apps = apps
                    });
                    Log($"Sent {apps.Count} installed apps to {session.DeviceName}");
                }
                break;

            case "get_app_icons":
                if (reliable && msg.AppIds is { Count: > 0 })
                {
                    var requested = msg.AppIds.Distinct(StringComparer.OrdinalIgnoreCase).Take(240).ToList();
                    _ = Task.Run(async () =>
                    {
                        try
                        {
                            var totalSent = 0;
                            for (var i = 0; i < requested.Count; i += 10)
                            {
                                if (session.Cts.IsCancellationRequested) break;
                                var chunk = requested.Skip(i).Take(10).ToList();
                                var icons = _appCatalog.ExtractIcons(chunk);
                                if (icons.Count > 0)
                                {
                                    totalSent += icons.Count;
                                    await session.SendAsync(new ControlMessage
                                    {
                                        Type = "app_icons",
                                        AppIcons = icons
                                    });
                                }
                            }
                            Log($"Sent {totalSent}/{requested.Count} app icons to {session.DeviceName}");
                        }
                        catch (Exception ex)
                        {
                            Log($"Icon send error: {ex.Message}");
                        }
                    });
                }
                break;

            case "launch_app":
                if (!string.IsNullOrWhiteSpace(msg.Command))
                {
                    if (_appCatalog.TryLaunch(msg.Command, out var launched))
                        Log($"Launched app: {launched}");
                }
                break;

            // --- 2-Way Clipboard ---
            case "clipboard_set":
                if (msg.Text is not null)
                {
                    WindowsSystemService.SetClipboardText(msg.Text);
                    Log($"Clipboard updated from {session.DeviceName}");
                }
                break;

            case "clipboard_get":
                if (reliable)
                {
                    var clip = WindowsSystemService.GetClipboardText();
                    await session.SendAsync(new ControlMessage { Type = "clipboard_value", Text = clip });
                }
                break;

            // --- Open URL on PC ---
            case "open_url":
                if (!string.IsNullOrWhiteSpace(msg.Text) && WindowsSystemService.TryOpenUrl(msg.Text))
                    Log($"Opened link from {session.DeviceName}");
                break;

            // --- Master Volume ---
            case "volume_get":
                if (reliable)
                {
                    var (vol, muted) = WindowsSystemService.GetMasterVolume();
                    await session.SendAsync(new ControlMessage { Type = "volume_state", Volume = vol, Muted = muted });
                }
                break;

            case "volume_set":
                if (msg.Volume.HasValue)
                    WindowsSystemService.SetMasterVolume(msg.Volume.Value);
                if (msg.Muted.HasValue)
                    WindowsSystemService.SetMasterMute(msg.Muted.Value);
                break;

            // --- Incoming File Transfer from Phone ---
            case "file_start":
                if (!string.IsNullOrWhiteSpace(msg.TransferId) && !string.IsNullOrWhiteSpace(msg.FileName))
                    FileTransfers.StartIncoming(msg.TransferId, msg.FileName, msg.FileSize ?? 0L);
                break;

            case "file_chunk":
                if (!string.IsNullOrWhiteSpace(msg.TransferId) && !string.IsNullOrEmpty(msg.DataBase64))
                    FileTransfers.WriteChunk(msg.TransferId, msg.DataBase64);
                break;

            case "file_end":
                if (!string.IsNullOrWhiteSpace(msg.TransferId))
                {
                    var savedPath = FileTransfers.FinishIncoming(msg.TransferId);
                    if (savedPath is not null)
                    {
                        var name = Path.GetFileName(savedPath);
                        Log($"Received file from {session.DeviceName}: {name}");
                        if (reliable)
                            await session.SendAsync(new ControlMessage
                            {
                                Type = "file_received",
                                FileName = name,
                                Text = $"Saved {name} to Downloads\\AirMouse"
                            });
                    }
                }
                break;

            // --- Screen Peek (low-FPS encrypted JPEG thumbnails) ---
            case "screen_peek_start":
                StartScreenPeek(session);
                break;

            case "screen_peek_stop":
                StopScreenPeek(session);
                break;

            case "ping":
                if (reliable)
                    await session.SendAsync(new ControlMessage { Type = "pong", Ts = msg.Ts });
                break;

            case "disconnect":
                DisconnectSession(session, "Client disconnected");
                break;
        }
    }

    private async Task HandleCommandAsync(ActiveSession session, string command, bool reliable)
    {
        switch (command.ToLowerInvariant())
        {
            case "screenshot_full":
                try
                {
                    var fileName = _capture.CaptureFullScreenshot();
                    Log($"Saved screenshot: {fileName}");
                    if (reliable)
                        await session.SendAsync(new ControlMessage
                        {
                            Type = "capture_status",
                            Command = "screenshot_saved",
                            Text = $"Saved {fileName} (copied)"
                        });
                }
                catch (Exception ex)
                {
                    Log($"Screenshot failed: {ex.Message}");
                    if (reliable)
                        await session.SendAsync(new ControlMessage
                        {
                            Type = "capture_status",
                            Command = "error",
                            Text = "Screenshot failed"
                        });
                }
                break;

            case "screenshot_to_phone":
                try
                {
                    var fullPath = _capture.CaptureFullScreenshotPath();
                    var fileName = Path.GetFileName(fullPath);
                    Log($"Sending screenshot to phone: {fileName}");
                    await FileTransfers.SendFileAsync(session, fullPath, isScreenshot: true);
                    if (reliable)
                        await session.SendAsync(new ControlMessage
                        {
                            Type = "capture_status",
                            Command = "screenshot_sent",
                            Text = $"Sent {fileName} to phone"
                        });
                }
                catch (Exception ex)
                {
                    Log($"Screenshot to phone failed: {ex.Message}");
                }
                break;

            case "power_lock":
                Log("Locking PC");
                WindowsSystemService.LockPc();
                break;

            case "power_sleep":
                Log("Sleeping PC");
                WindowsSystemService.SleepPc();
                break;

            case "power_display_off":
                Log("Turning off display");
                WindowsSystemService.TurnOffDisplay();
                break;

            case "power_restart":
                Log("Restarting PC");
                WindowsSystemService.RestartPc();
                break;

            case "power_shutdown":
                Log("Shutting down PC");
                WindowsSystemService.ShutdownPc();
                break;

            case "screenshot_snip":
                _capture.TriggerSnippingTool(_injector);
                Log("Opened Snipping Tool");
                if (reliable)
                    await session.SendAsync(new ControlMessage
                    {
                        Type = "capture_status",
                        Command = "snip_opened",
                        Text = "Snipping Tool opened"
                    });
                break;

            case "record_toggle":
                _capture.ToggleRecording(_injector);
                var recState = _capture.IsRecording ? "Recording started (Win+Alt+R)" : "Recording stopped";
                Log(recState);
                if (reliable)
                    await session.SendAsync(new ControlMessage
                    {
                        Type = "capture_status",
                        Command = _capture.IsRecording ? "recording_on" : "recording_off",
                        Text = recState
                    });
                break;

            case "record_pause":
                _capture.TogglePauseRecording(_injector);
                var pauseState = _capture.IsPaused
                    ? "Pause sent (Ctrl+Shift+P)"
                    : "Resume sent (Ctrl+Shift+P)";
                Log(pauseState);
                if (reliable)
                    await session.SendAsync(new ControlMessage
                    {
                        Type = "capture_status",
                        Command = _capture.IsPaused ? "recording_paused" : "recording_on",
                        Text = pauseState
                    });
                break;

            case "record_mic":
                _capture.ToggleMicMute(_injector);
                Log("Toggled recording mic (Win+Alt+M)");
                if (reliable)
                    await session.SendAsync(new ControlMessage
                    {
                        Type = "capture_status",
                        Command = "mic_toggled",
                        Text = "Mic toggled (Win+Alt+M)"
                    });
                break;

            case "open_screenshots":
                _capture.OpenScreenshotsFolder();
                break;

            case "open_captures":
                _capture.OpenCapturesFolder();
                break;

            default:
                _injector.ExecuteCommand(command);
                break;
        }
    }

    private static void StartScreenPeek(ActiveSession session)
    {
        StopScreenPeek(session);
        var peekCts = CancellationTokenSource.CreateLinkedTokenSource(session.Cts.Token);
        session.PeekCts = peekCts;
        _ = Task.Run(async () =>
        {
            while (!peekCts.Token.IsCancellationRequested)
            {
                try
                {
                    var b64 = WindowsSystemService.CapturePeekJpegBase64(maxWidth: 640, quality: 55L);
                    if (!string.IsNullOrEmpty(b64))
                    {
                        await session.SendAsync(new ControlMessage
                        {
                            Type = "screen_peek_frame",
                            DataBase64 = b64
                        });
                    }
                    await Task.Delay(650, peekCts.Token);
                }
                catch (OperationCanceledException) { break; }
                catch { break; }
            }
        }, peekCts.Token);
    }

    private static void StopScreenPeek(ActiveSession session)
    {
        try { session.PeekCts?.Cancel(); } catch { }
        try { session.PeekCts?.Dispose(); } catch { }
        session.PeekCts = null;
    }

    private async Task RunHeartbeatLoopAsync(CancellationToken ct)
    {
        while (!ct.IsCancellationRequested)
        {
            try
            {
                await Task.Delay(2000, ct);
                var now = DateTimeOffset.UtcNow;
                foreach (var session in _sessionsById.Values.ToList())
                {
                    if (now - session.LastSeenUtc > ProtocolConstants.HeartbeatTimeout)
                        DisconnectSession(session, "Connection timed out");
                }
            }
            catch (OperationCanceledException) { break; }
        }
    }

    private void DisconnectSession(ActiveSession session, string reason)
    {
        if (_sessionsById.TryRemove(session.SessionId, out _))
        {
            session.Dispose();
            // Always guarantee zero stuck keys/buttons/gamepad axes on any drop
            _injector.ReleaseAll();
            _gamepad.ResetNeutral();
            Log($"Disconnected {session.DeviceName}: {reason}");
            StateChanged?.Invoke();
        }
    }

    private static async Task SendErrorAsync(NetworkStream stream, string message, CancellationToken ct)
    {
        try
        {
            var err = FrameCodec.SerializeJson(new HandshakeMessage { Type = "error", Error = message });
            await FrameCodec.WritePlainFrameAsync(stream, err, ct);
        }
        catch { }
    }

    private static string LoadOrCreateServerId()
    {
        try
        {
            var dir = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                "AirMouse");
            Directory.CreateDirectory(dir);
            var file = Path.Combine(dir, "server_id.txt");
            if (File.Exists(file))
            {
                var id = File.ReadAllText(file).Trim();
                if (!string.IsNullOrEmpty(id)) return id;
            }
            var newId = Guid.NewGuid().ToString("N");
            File.WriteAllText(file, newId);
            return newId;
        }
        catch
        {
            return Guid.NewGuid().ToString("N");
        }
    }

    private void Log(string text) => LogMessage?.Invoke($"[{DateTime.Now:HH:mm:ss}] {text}");

    public void Dispose()
    {
        Stop();
        _cts?.Dispose();
    }
}
