using System.Net;
using System.Net.Sockets;

namespace AirMouse.Core;

public static class ProtocolConstants
{
    public const int ProtocolVersion = 1;
    public const int DiscoveryPort = 45800;
    public const int TcpPort = 45801;
    public const int UdpPort = 45802;

    public const string DiscoveryProbe = "AIRMOUSE_DISCOVER_V1";
    public const string PairInfo = "airmouse-pair-v1";
    public const string SessionInfo = "airmouse-session-v1";

    public static readonly TimeSpan PairingCodeTtl = TimeSpan.FromMinutes(2);
    public const int MaxPairingAttempts = 5;
    public static readonly TimeSpan HeartbeatTimeout = TimeSpan.FromSeconds(6);

    public const int MaxFrameBytes = 512 * 1024;
    public const int NonceBytes = 12;
    public const int TagBytes = 16;

    // Nonce 4-byte direction prefixes
    public static readonly byte[] C2STcpPrefix = { 0x43, 0x32, 0x53, 0x54 }; // "C2ST"
    public static readonly byte[] S2CTcpPrefix = { 0x53, 0x32, 0x43, 0x54 }; // "S2CT"
    public static readonly byte[] C2SUdpPrefix = { 0x43, 0x32, 0x53, 0x55 }; // "C2SU"
    public static readonly byte[] PairOkPrefix = { 0x50, 0x41, 0x49, 0x52 }; // "PAIR"
}

public static class LocalNetwork
{
    /// <summary>Returns true only for loopback, link-local, or RFC1918 private IPv4 addresses.</summary>
    public static bool IsLocalAddress(IPAddress? address)
    {
        if (address is null) return false;
        if (address.IsIPv4MappedToIPv6)
            address = address.MapToIPv4();

        if (IPAddress.IsLoopback(address)) return true;

        if (address.AddressFamily == AddressFamily.InterNetwork)
        {
            var b = address.GetAddressBytes();
            // 10.0.0.0/8
            if (b[0] == 10) return true;
            // 172.16.0.0/12
            if (b[0] == 172 && b[1] >= 16 && b[1] <= 31) return true;
            // 192.168.0.0/16
            if (b[0] == 192 && b[1] == 168) return true;
            // 169.254.0.0/16 (link-local)
            if (b[0] == 169 && b[1] == 254) return true;
            return false;
        }

        if (address.AddressFamily == AddressFamily.InterNetworkV6)
        {
            if (address.IsIPv6LinkLocal) return true;
            var b = address.GetAddressBytes();
            // fc00::/7 (unique local address)
            if ((b[0] & 0xFE) == 0xFC) return true;
            return false;
        }

        return false;
    }

    public static List<string> GetLocalIPv4Addresses()
    {
        var preferred = new List<string>();
        var secondary = new List<string>();
        try
        {
            foreach (var ni in System.Net.NetworkInformation.NetworkInterface.GetAllNetworkInterfaces())
            {
                if (ni.OperationalStatus != System.Net.NetworkInformation.OperationalStatus.Up)
                    continue;
                if (ni.NetworkInterfaceType == System.Net.NetworkInformation.NetworkInterfaceType.Loopback)
                    continue;

                var desc = $"{ni.Name} {ni.Description}".ToLowerInvariant();
                var isVirtual = desc.Contains("virtual") || desc.Contains("vmware") ||
                                desc.Contains("vbox") || desc.Contains("hyper-v") ||
                                desc.Contains("vethernet") || desc.Contains("wsl") ||
                                desc.Contains("docker") || desc.Contains("tailscale") ||
                                desc.Contains("zerotier") || desc.Contains("vpn") ||
                                desc.Contains("warp") || desc.Contains("cloudflare") ||
                                desc.Contains("tap-") || desc.Contains("tun");

                var isPhysicalLan = ni.NetworkInterfaceType is
                    System.Net.NetworkInformation.NetworkInterfaceType.Ethernet or
                    System.Net.NetworkInformation.NetworkInterfaceType.GigabitEthernet or
                    System.Net.NetworkInformation.NetworkInterfaceType.FastEthernetFx or
                    System.Net.NetworkInformation.NetworkInterfaceType.FastEthernetT or
                    System.Net.NetworkInformation.NetworkInterfaceType.Wireless80211;

                var props = ni.GetIPProperties();
                foreach (var ua in props.UnicastAddresses)
                {
                    if (ua.Address.AddressFamily != AddressFamily.InterNetwork)
                        continue;
                    if (!IsLocalAddress(ua.Address))
                        continue;

                    var b = ua.Address.GetAddressBytes();
                    // Skip link-local 169.254.x.x unless nothing else exists
                    var isLinkLocal = b[0] == 169 && b[1] == 254;
                    var ip = ua.Address.ToString();

                    if (isPhysicalLan && !isVirtual && !isLinkLocal)
                    {
                        if (!preferred.Contains(ip)) preferred.Add(ip);
                    }
                    else if (!isLinkLocal)
                    {
                        if (!secondary.Contains(ip)) secondary.Add(ip);
                    }
                }
            }
        }
        catch
        {
            // Ignore enumeration errors
        }
        if (preferred.Count > 0) return preferred;
        return secondary;
    }
}
