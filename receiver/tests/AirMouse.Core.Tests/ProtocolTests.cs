using System.Net;
using System.Text;
using AirMouse.Core;
using Xunit;

namespace AirMouse.Core.Tests;

public class ProtocolTests
{
    [Fact]
    public void PairingCrypto_SucceedsWithMatchingCode_FailsWithWrongCode()
    {
        using var clientKey = CryptoHelper.CreateEphemeralKeyPair();
        using var serverKey = CryptoHelper.CreateEphemeralKeyPair();
        var clientNonce = CryptoHelper.RandomBytes(16);
        var serverNonce = CryptoHelper.RandomBytes(16);
        var code = CryptoHelper.GeneratePairingCode();

        var clientSecret = CryptoHelper.DeriveSharedSecret(clientKey, CryptoHelper.ExportPublicKeyBase64(serverKey));
        var serverSecret = CryptoHelper.DeriveSharedSecret(serverKey, CryptoHelper.ExportPublicKeyBase64(clientKey));
        Assert.Equal(clientSecret, serverSecret);

        var clientPairKey = CryptoHelper.DerivePairKey(clientSecret, clientNonce, serverNonce);
        var serverPairKey = CryptoHelper.DerivePairKey(serverSecret, clientNonce, serverNonce);

        var proof = CryptoHelper.ComputePairClientProof(clientPairKey, code, "phone-1", clientNonce, serverNonce);
        var expected = CryptoHelper.ComputePairClientProof(serverPairKey, code, "phone-1", clientNonce, serverNonce);
        var wrong = CryptoHelper.ComputePairClientProof(serverPairKey, "000000", "phone-1", clientNonce, serverNonce);

        Assert.True(CryptoHelper.FixedTimeEquals(proof, expected));
        Assert.False(CryptoHelper.FixedTimeEquals(proof, wrong));
    }

    [Fact]
    public void SessionKeys_And_EncryptedUdp_RoundTrip_AndRejectTampering()
    {
        using var clientKey = CryptoHelper.CreateEphemeralKeyPair();
        using var serverKey = CryptoHelper.CreateEphemeralKeyPair();
        var authSecret = CryptoHelper.RandomBytes(32);
        var cNonce = CryptoHelper.RandomBytes(16);
        var sNonce = CryptoHelper.RandomBytes(16);

        var cEcdh = CryptoHelper.DeriveSharedSecret(clientKey, CryptoHelper.ExportPublicKeyBase64(serverKey));
        var sEcdh = CryptoHelper.DeriveSharedSecret(serverKey, CryptoHelper.ExportPublicKeyBase64(clientKey));

        var cKeys = CryptoHelper.DeriveSessionKeys(cEcdh, authSecret, cNonce, sNonce);
        var sKeys = CryptoHelper.DeriveSessionKeys(sEcdh, authSecret, cNonce, sNonce);

        Assert.Equal(cKeys.C2SUdpKey, sKeys.C2SUdpKey);
        Assert.Equal(cKeys.S2CTcpKey, sKeys.S2CTcpKey);

        var sessionId = CryptoHelper.RandomUInt64();
        var payload = Encoding.UTF8.GetBytes("""{"type":"move","dx":12.5,"dy":-3.25}""");
        var packet = FrameCodec.EncodeUdpPacket(sessionId, 42, cKeys.C2SUdpKey, payload);

        Assert.True(FrameCodec.TryDecodeUdpPacket(packet, out var decodedSid, out var seq, out var ctAndTag));
        Assert.Equal(sessionId, decodedSid);
        Assert.Equal(42UL, seq);

        var decrypted = FrameCodec.DecryptUdpPayload(decodedSid, seq, sKeys.C2SUdpKey, ctAndTag);
        Assert.Equal(payload, decrypted);

        // Tamper with one byte -> must fail authentication
        var tampered = packet.ToArray();
        tampered[^1] ^= 0xFF;
        Assert.True(FrameCodec.TryDecodeUdpPacket(tampered, out var tSid, out var tSeq, out var tCt));
        var tCtBytes = tCt.ToArray();
        Assert.ThrowsAny<Exception>(() => FrameCodec.DecryptUdpPayload(tSid, tSeq, sKeys.C2SUdpKey, tCtBytes));
    }

    [Fact]
    public void ReplayWindow_AllowsMinorOutOfOrder_BlocksDuplicatesAndOld()
    {
        var window = new ReplayWindow();
        Assert.False(window.TryAccept(0));
        Assert.True(window.TryAccept(10));
        Assert.True(window.TryAccept(12));
        Assert.True(window.TryAccept(11));  // out-of-order within window
        Assert.False(window.TryAccept(11)); // duplicate
        Assert.False(window.TryAccept(10)); // duplicate
        Assert.True(window.TryAccept(100));
        Assert.False(window.TryAccept(20)); // older than window (100 - 20 >= 64)
    }

    [Fact]
    public void LocalNetwork_AllowsPrivateOnly_RejectsPublic()
    {
        Assert.True(LocalNetwork.IsLocalAddress(IPAddress.Parse("127.0.0.1")));
        Assert.True(LocalNetwork.IsLocalAddress(IPAddress.Parse("192.168.1.42")));
        Assert.True(LocalNetwork.IsLocalAddress(IPAddress.Parse("10.0.0.5")));
        Assert.True(LocalNetwork.IsLocalAddress(IPAddress.Parse("172.16.4.9")));
        Assert.True(LocalNetwork.IsLocalAddress(IPAddress.Parse("169.254.10.2")));

        Assert.False(LocalNetwork.IsLocalAddress(IPAddress.Parse("8.8.8.8")));
        Assert.False(LocalNetwork.IsLocalAddress(IPAddress.Parse("1.1.1.1")));
        Assert.False(LocalNetwork.IsLocalAddress(IPAddress.Parse("172.32.0.1")));
    }

    [Fact]
    public void PairingStore_PersistsAndRemovesDevices()
    {
        var tempFile = Path.Combine(Path.GetTempPath(), $"airmouse_test_{Guid.NewGuid():N}.json");
        try
        {
            var store = new PairingStore(tempFile);
            var secret = CryptoHelper.RandomBytes(32);
            store.AddOrUpdate("dev-1", "Pixel 9", secret);

            var reloaded = new PairingStore(tempFile);
            var found = reloaded.Find("dev-1");
            Assert.NotNull(found);
            Assert.Equal("Pixel 9", found!.DeviceName);
            Assert.Equal(secret, found.GetAuthSecretBytes());

            Assert.True(reloaded.Remove("dev-1"));
            Assert.Null(reloaded.Find("dev-1"));
        }
        finally
        {
            if (File.Exists(tempFile)) File.Delete(tempFile);
        }
    }
}
