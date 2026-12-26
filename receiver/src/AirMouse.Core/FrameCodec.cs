using System.Buffers.Binary;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace AirMouse.Core;

public static class FrameCodec
{
    private static readonly JsonSerializerOptions JsonOpts = new()
    {
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase,
        DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull
    };

    public static byte[] SerializeJson<T>(T value) =>
        JsonSerializer.SerializeToUtf8Bytes(value, JsonOpts);

    public static T? DeserializeJson<T>(ReadOnlySpan<byte> utf8) =>
        JsonSerializer.Deserialize<T>(utf8, JsonOpts);

    public static async Task WritePlainFrameAsync(Stream stream, byte[] payload, CancellationToken ct)
    {
        if (payload.Length > ProtocolConstants.MaxFrameBytes)
            throw new InvalidOperationException("Frame exceeds maximum allowed size.");
        var header = new byte[4];
        BinaryPrimitives.WriteInt32BigEndian(header, payload.Length);
        await stream.WriteAsync(header, ct);
        await stream.WriteAsync(payload, ct);
        await stream.FlushAsync(ct);
    }

    public static async Task<byte[]?> ReadPlainFrameAsync(Stream stream, CancellationToken ct)
    {
        var header = new byte[4];
        if (!await ReadExactAsync(stream, header, ct))
            return null;
        var length = BinaryPrimitives.ReadInt32BigEndian(header);
        if (length <= 0 || length > ProtocolConstants.MaxFrameBytes)
            throw new InvalidDataException($"Invalid frame length: {length}");
        var payload = new byte[length];
        if (!await ReadExactAsync(stream, payload, ct))
            return null;
        return payload;
    }

    public static async Task WriteEncryptedFrameAsync(
        Stream stream, byte[] key, byte[] prefix4, ulong counter, byte[] plaintext, CancellationToken ct)
    {
        var nonce = CryptoHelper.BuildNonce(prefix4, counter);
        var ctWithTag = CryptoHelper.EncryptGcm(key, nonce, plaintext, nonce);
        var frame = new byte[nonce.Length + ctWithTag.Length];
        Buffer.BlockCopy(nonce, 0, frame, 0, nonce.Length);
        Buffer.BlockCopy(ctWithTag, 0, frame, nonce.Length, ctWithTag.Length);
        await WritePlainFrameAsync(stream, frame, ct);
    }

    public static async Task<(ulong Counter, byte[] Plaintext)?> ReadEncryptedFrameAsync(
        Stream stream, byte[] key, ReadOnlyMemory<byte> expectedPrefix4, ulong lastCounter, CancellationToken ct)
    {
        var frame = await ReadPlainFrameAsync(stream, ct);
        if (frame is null) return null;
        if (frame.Length < ProtocolConstants.NonceBytes + ProtocolConstants.TagBytes)
            throw new InvalidDataException("Encrypted frame too short.");

        var nonce = frame.AsSpan(0, ProtocolConstants.NonceBytes).ToArray();
        if (!nonce.AsSpan(0, 4).SequenceEqual(expectedPrefix4.Span))
            throw new InvalidDataException("Unexpected nonce prefix.");

        var counter = BinaryPrimitives.ReadUInt64BigEndian(nonce.AsSpan(4, 8));
        if (counter <= lastCounter)
            throw new InvalidDataException("Replayed or out-of-order TCP frame.");

        var ctAndTag = frame.AsSpan(ProtocolConstants.NonceBytes);
        var plaintext = CryptoHelper.DecryptGcm(key, nonce, ctAndTag, nonce);
        return (counter, plaintext);
    }

    public static byte[] EncodeUdpPacket(ulong sessionId, ulong sequence, byte[] key, byte[] plaintext)
    {
        var aad = new byte[16];
        BinaryPrimitives.WriteUInt64BigEndian(aad.AsSpan(0, 8), sessionId);
        BinaryPrimitives.WriteUInt64BigEndian(aad.AsSpan(8, 8), sequence);
        var nonce = CryptoHelper.BuildNonce(ProtocolConstants.C2SUdpPrefix, sequence);
        var ctAndTag = CryptoHelper.EncryptGcm(key, nonce, plaintext, aad);
        var packet = new byte[16 + ctAndTag.Length];
        Buffer.BlockCopy(aad, 0, packet, 0, 16);
        Buffer.BlockCopy(ctAndTag, 0, packet, 16, ctAndTag.Length);
        return packet;
    }

    public static bool TryDecodeUdpPacket(
        ReadOnlySpan<byte> packet, out ulong sessionId, out ulong sequence, out ReadOnlySpan<byte> ctAndTag)
    {
        sessionId = 0;
        sequence = 0;
        ctAndTag = default;
        if (packet.Length < 16 + ProtocolConstants.TagBytes)
            return false;
        sessionId = BinaryPrimitives.ReadUInt64BigEndian(packet[..8]);
        sequence = BinaryPrimitives.ReadUInt64BigEndian(packet.Slice(8, 8));
        ctAndTag = packet[16..];
        return true;
    }

    public static byte[] DecryptUdpPayload(ulong sessionId, ulong sequence, byte[] key, ReadOnlySpan<byte> ctAndTag)
    {
        var aad = new byte[16];
        BinaryPrimitives.WriteUInt64BigEndian(aad.AsSpan(0, 8), sessionId);
        BinaryPrimitives.WriteUInt64BigEndian(aad.AsSpan(8, 8), sequence);
        var nonce = CryptoHelper.BuildNonce(ProtocolConstants.C2SUdpPrefix, sequence);
        return CryptoHelper.DecryptGcm(key, nonce, ctAndTag, aad);
    }

    private static async Task<bool> ReadExactAsync(Stream stream, byte[] buffer, CancellationToken ct)
    {
        var offset = 0;
        while (offset < buffer.Length)
        {
            var read = await stream.ReadAsync(buffer.AsMemory(offset, buffer.Length - offset), ct);
            if (read == 0)
            {
                if (offset == 0) return false;
                throw new EndOfStreamException("Connection closed mid-frame.");
            }
            offset += read;
        }
        return true;
    }
}

public sealed record DiscoveryBeacon(
    string Service,
    int Version,
    string DeviceId,
    string Name,
    int TcpPort,
    int UdpPort,
    string[] Addresses
);

public sealed record HandshakeMessage
{
    public string Type { get; set; } = "";
    public int Version { get; set; } = ProtocolConstants.ProtocolVersion;
    public string? DeviceId { get; set; }
    public string? DeviceName { get; set; }
    public string? PublicKey { get; set; }
    public string? Nonce { get; set; }
    public string? Proof { get; set; }
    public string? Payload { get; set; } // base64 AES-GCM payload for pair_ok
    public string? ServerId { get; set; }
    public string? ServerName { get; set; }
    public string? SessionId { get; set; }
    public int? UdpPort { get; set; }
    public bool? HasGamepadDriver { get; set; }
    public string? Error { get; set; }
}

public sealed record PairOkPayload(
    string AuthSecret,
    string ServerId,
    string ServerName,
    int UdpPort
);

public sealed record ControlMessage
{
    public string Type { get; set; } = "";
    // Mouse
    public float? Dx { get; set; }
    public float? Dy { get; set; }
    public float? ScrollX { get; set; }
    public float? ScrollY { get; set; }
    public string? Button { get; set; } // left, right, middle
    public string? Action { get; set; } // down, up, click, double_click
    // Keyboard
    public int? KeyCode { get; set; }   // Windows VK code
    public string? Key { get; set; }    // Logical key name (e.g., "a", "enter", "ctrl")
    public bool? Down { get; set; }
    public int[]? Modifiers { get; set; }
    public string? Text { get; set; }   // Unicode text
    // Media / Presenter
    public string? Command { get; set; }
    // Gamepad
    public int? Buttons { get; set; }   // Xbox 360 bitmask
    public short? Lx { get; set; }
    public short? Ly { get; set; }
    public short? Rx { get; set; }
    public short? Ry { get; set; }
    public byte? Lt { get; set; }
    public byte? Rt { get; set; }
    // Keepalive
    public long? Ts { get; set; }
    // Desk / installed PC apps
    public List<PcAppInfo>? Apps { get; set; }
    public List<string>? AppIds { get; set; }
    public List<PcAppIcon>? AppIcons { get; set; }
    // Volume / File transfer / Screen peek
    public int? Volume { get; set; }          // 0..100
    public bool? Muted { get; set; }
    public string? TransferId { get; set; }
    public string? FileName { get; set; }
    public long? FileSize { get; set; }
    public string? DataBase64 { get; set; }
    public int? ChunkIndex { get; set; }
    public int? TotalChunks { get; set; }
}

public sealed record PcAppInfo(
    string Id,
    string Name,
    string Path
);

public sealed record PcAppIcon(
    string Id,
    string IconBase64
);
