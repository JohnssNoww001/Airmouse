using System.Buffers.Binary;
using System.Security.Cryptography;
using System.Text;

namespace AirMouse.Core;

public static class CryptoHelper
{
    public static ECDiffieHellman CreateEphemeralKeyPair() =>
        ECDiffieHellman.Create(ECCurve.NamedCurves.nistP256);

    public static string ExportPublicKeyBase64(ECDiffieHellman key) =>
        Convert.ToBase64String(key.ExportSubjectPublicKeyInfo());

    public static byte[] DeriveSharedSecret(ECDiffieHellman ownKey, string peerPublicKeyBase64)
    {
        var peerSpki = Convert.FromBase64String(peerPublicKeyBase64);
        using var peer = ECDiffieHellman.Create();
        peer.ImportSubjectPublicKeyInfo(peerSpki, out _);
        return ownKey.DeriveRawSecretAgreement(peer.PublicKey);
    }

    public static byte[] HkdfSha256(byte[] ikm, byte[] salt, string info, int outputLength) =>
        HKDF.DeriveKey(HashAlgorithmName.SHA256, ikm, outputLength, salt, Encoding.UTF8.GetBytes(info));

    public static byte[] HmacSha256(byte[] key, params byte[][] parts)
    {
        using var hmac = new HMACSHA256(key);
        var total = 0;
        foreach (var p in parts) total += p.Length;
        var buf = new byte[total];
        var offset = 0;
        foreach (var p in parts)
        {
            Buffer.BlockCopy(p, 0, buf, offset, p.Length);
            offset += p.Length;
        }
        return hmac.ComputeHash(buf);
    }

    public static byte[] RandomBytes(int count) => RandomNumberGenerator.GetBytes(count);

    public static ulong RandomUInt64()
    {
        Span<byte> buf = stackalloc byte[8];
        RandomNumberGenerator.Fill(buf);
        return BinaryPrimitives.ReadUInt64BigEndian(buf);
    }

    public static string GeneratePairingCode() =>
        RandomNumberGenerator.GetInt32(0, 1_000_000).ToString("D6");

    public static bool FixedTimeEquals(ReadOnlySpan<byte> a, ReadOnlySpan<byte> b) =>
        CryptographicOperations.FixedTimeEquals(a, b);

    public static byte[] BuildNonce(ReadOnlySpan<byte> prefix4, ulong counter)
    {
        if (prefix4.Length != 4)
            throw new ArgumentException("Prefix must be exactly 4 bytes.", nameof(prefix4));
        var nonce = new byte[ProtocolConstants.NonceBytes];
        prefix4.CopyTo(nonce);
        BinaryPrimitives.WriteUInt64BigEndian(nonce.AsSpan(4, 8), counter);
        return nonce;
    }

    public static byte[] EncryptGcm(byte[] key, byte[] nonce, byte[] plaintext, byte[]? aad = null)
    {
        var ciphertext = new byte[plaintext.Length];
        var tag = new byte[ProtocolConstants.TagBytes];
        using var aes = new AesGcm(key, ProtocolConstants.TagBytes);
        aes.Encrypt(nonce, plaintext, ciphertext, tag, aad);
        var combined = new byte[ciphertext.Length + tag.Length];
        Buffer.BlockCopy(ciphertext, 0, combined, 0, ciphertext.Length);
        Buffer.BlockCopy(tag, 0, combined, ciphertext.Length, tag.Length);
        return combined;
    }

    public static byte[] DecryptGcm(byte[] key, byte[] nonce, ReadOnlySpan<byte> ciphertextAndTag, byte[]? aad = null)
    {
        if (ciphertextAndTag.Length < ProtocolConstants.TagBytes)
            throw new CryptographicException("Ciphertext too short.");
        var ctLen = ciphertextAndTag.Length - ProtocolConstants.TagBytes;
        var ct = ciphertextAndTag[..ctLen];
        var tag = ciphertextAndTag[ctLen..];
        var plaintext = new byte[ctLen];
        using var aes = new AesGcm(key, ProtocolConstants.TagBytes);
        aes.Decrypt(nonce, ct, tag, plaintext, aad);
        return plaintext;
    }

    public static SessionKeys DeriveSessionKeys(byte[] ecdhSecret, byte[] authSecret, byte[] clientNonce, byte[] serverNonce)
    {
        var ikm = new byte[ecdhSecret.Length + authSecret.Length];
        Buffer.BlockCopy(ecdhSecret, 0, ikm, 0, ecdhSecret.Length);
        Buffer.BlockCopy(authSecret, 0, ikm, ecdhSecret.Length, authSecret.Length);

        var salt = new byte[clientNonce.Length + serverNonce.Length];
        Buffer.BlockCopy(clientNonce, 0, salt, 0, clientNonce.Length);
        Buffer.BlockCopy(serverNonce, 0, salt, clientNonce.Length, serverNonce.Length);

        var master = HkdfSha256(ikm, salt, ProtocolConstants.SessionInfo, 32);
        return new SessionKeys(
            MasterKey: master,
            C2STcpKey: HkdfSha256(master, salt, "c2s-tcp", 32),
            S2CTcpKey: HkdfSha256(master, salt, "s2c-tcp", 32),
            C2SUdpKey: HkdfSha256(master, salt, "c2s-udp", 32),
            S2CUdpKey: HkdfSha256(master, salt, "s2c-udp", 32)
        );
    }

    public static byte[] DerivePairKey(byte[] ecdhSecret, byte[] clientNonce, byte[] serverNonce)
    {
        var salt = new byte[clientNonce.Length + serverNonce.Length];
        Buffer.BlockCopy(clientNonce, 0, salt, 0, clientNonce.Length);
        Buffer.BlockCopy(serverNonce, 0, salt, clientNonce.Length, serverNonce.Length);
        return HkdfSha256(ecdhSecret, salt, ProtocolConstants.PairInfo, 32);
    }

    public static byte[] ComputePairClientProof(byte[] pairKey, string code, string deviceId, byte[] clientNonce, byte[] serverNonce) =>
        HmacSha256(pairKey,
            Encoding.UTF8.GetBytes("client"),
            Encoding.UTF8.GetBytes(code),
            Encoding.UTF8.GetBytes(deviceId),
            clientNonce,
            serverNonce);

    public static byte[] ComputeAuthProof(byte[] sessionMaster, string label, byte[] clientNonce, byte[] serverNonce) =>
        HmacSha256(sessionMaster, Encoding.UTF8.GetBytes(label), clientNonce, serverNonce);
}

public sealed record SessionKeys(
    byte[] MasterKey,
    byte[] C2STcpKey,
    byte[] S2CTcpKey,
    byte[] C2SUdpKey,
    byte[] S2CUdpKey
);
