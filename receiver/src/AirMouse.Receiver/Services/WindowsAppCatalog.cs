using System.Collections.Concurrent;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using System.Security.Cryptography;
using System.Text;
using AirMouse.Core;

namespace AirMouse.Receiver.Services;

/// <summary>
/// Discovers installed desktop apps from the Windows Start Menu folders, extracts
/// their real PNG icons, and safely launches only shortcuts in the scanned catalog.
/// </summary>
public sealed class WindowsAppCatalog
{
    private readonly object _lock = new();
    private Dictionary<string, PcAppInfo> _byId = new(StringComparer.OrdinalIgnoreCase);
    private readonly ConcurrentDictionary<string, string> _iconCache = new(StringComparer.OrdinalIgnoreCase);

    private static readonly string[] SkipTokens =
    {
        "uninstall", "readme", "help", "manual", "documentation",
        "license", "changelog", "website", "visit ", "reset settings",
        "command line", "release notes"
    };

    public List<PcAppInfo> ScanInstalledApps()
    {
        var roots = new[]
        {
            Environment.GetFolderPath(Environment.SpecialFolder.CommonPrograms),
            Environment.GetFolderPath(Environment.SpecialFolder.Programs)
        };

        var seenNames = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var list = new List<PcAppInfo>();

        foreach (var root in roots)
        {
            if (string.IsNullOrWhiteSpace(root) || !Directory.Exists(root))
                continue;

            IEnumerable<string> files;
            try
            {
                files = Directory.EnumerateFiles(root, "*.lnk", SearchOption.AllDirectories);
            }
            catch
            {
                continue;
            }

            foreach (var file in files)
            {
                try
                {
                    var name = Path.GetFileNameWithoutExtension(file).Trim();
                    if (string.IsNullOrWhiteSpace(name)) continue;

                    var lower = name.ToLowerInvariant();
                    if (SkipTokens.Any(t => lower.Contains(t))) continue;

                    if (!seenNames.Add(name)) continue;

                    var id = ComputeId(file);
                    list.Add(new PcAppInfo(id, name, file));
                }
                catch
                {
                    // Skip unreadable shortcut
                }
            }
        }

        list.Sort((a, b) => string.Compare(a.Name, b.Name, StringComparison.OrdinalIgnoreCase));

        if (list.Count > 240)
            list = list.Take(240).ToList();

        lock (_lock)
        {
            _byId = list.ToDictionary(a => a.Id, StringComparer.OrdinalIgnoreCase);
        }

        return list;
    }

    public List<PcAppIcon> ExtractIcons(IEnumerable<string> appIds)
    {
        EnsureScanned();
        var results = new List<PcAppIcon>();

        foreach (var id in appIds)
        {
            if (string.IsNullOrWhiteSpace(id)) continue;

            if (_iconCache.TryGetValue(id, out var cached) && cached.Length > 0)
            {
                results.Add(new PcAppIcon(id, cached));
                continue;
            }

            PcAppInfo? app;
            lock (_lock)
            {
                _byId.TryGetValue(id, out app);
            }

            if (app is null || !File.Exists(app.Path))
                continue;

            var b64 = ExtractShortcutIconBase64(app.Path);
            if (!string.IsNullOrEmpty(b64))
            {
                _iconCache[id] = b64;
                results.Add(new PcAppIcon(id, b64));
            }
        }

        return results;
    }

    public bool TryLaunch(string appIdOrName, out string launchedName)
    {
        launchedName = "";
        PcAppInfo? app = null;

        EnsureScanned();
        lock (_lock)
        {
            if (!_byId.TryGetValue(appIdOrName, out app))
            {
                app = _byId.Values.FirstOrDefault(a =>
                    string.Equals(a.Name, appIdOrName, StringComparison.OrdinalIgnoreCase));
            }
        }

        if (app is null || !File.Exists(app.Path))
            return false;

        try
        {
            Process.Start(new ProcessStartInfo
            {
                FileName = app.Path,
                UseShellExecute = true
            });
            launchedName = app.Name;
            return true;
        }
        catch
        {
            return false;
        }
    }

    private void EnsureScanned()
    {
        lock (_lock)
        {
            if (_byId.Count > 0) return;
        }
        ScanInstalledApps();
    }

    private static string? ExtractShortcutIconBase64(string lnkPath)
    {
        try
        {
            using Icon? extracted = TryExtractWithShell(lnkPath) ?? TryExtractAssociated(lnkPath);
            if (extracted is null) return null;

            using var rawBmp = extracted.ToBitmap();
            using var resized = new Bitmap(64, 64, PixelFormat.Format32bppArgb);
            using (var g = Graphics.FromImage(resized))
            {
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.SmoothingMode = SmoothingMode.HighQuality;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                g.Clear(Color.Transparent);
                g.DrawImage(rawBmp, 0, 0, 64, 64);
            }
            using var ms = new MemoryStream();
            resized.Save(ms, ImageFormat.Png);
            return Convert.ToBase64String(ms.ToArray());
        }
        catch
        {
            return null;
        }
    }

    private static Icon? TryExtractAssociated(string lnkPath)
    {
        try
        {
            return Icon.ExtractAssociatedIcon(lnkPath);
        }
        catch
        {
            return null;
        }
    }

    private static Icon? TryExtractWithShell(string lnkPath)
    {
        try
        {
            var shinfo = new SHFILEINFO();
            var res = SHGetFileInfo(
                lnkPath,
                0,
                ref shinfo,
                (uint)Marshal.SizeOf<SHFILEINFO>(),
                SHGFI_ICON | SHGFI_LARGEICON);
            if (res == 0 || shinfo.hIcon == 0) return null;
            try
            {
                using var temp = Icon.FromHandle(shinfo.hIcon);
                return (Icon)temp.Clone();
            }
            finally
            {
                DestroyIcon(shinfo.hIcon);
            }
        }
        catch
        {
            return null;
        }
    }

    private static string ComputeId(string path)
    {
        var hash = SHA256.HashData(Encoding.UTF8.GetBytes(path.ToLowerInvariant()));
        return Convert.ToHexString(hash.AsSpan(0, 8));
    }

    private const uint SHGFI_ICON = 0x000000100;
    private const uint SHGFI_LARGEICON = 0x000000000;

    [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Auto)]
    private struct SHFILEINFO
    {
        public nint hIcon;
        public int iIcon;
        public uint dwAttributes;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 260)]
        public string szDisplayName;
        [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 80)]
        public string szTypeName;
    }

    [DllImport("shell32.dll", CharSet = CharSet.Auto)]
    private static extern nint SHGetFileInfo(
        string pszPath,
        uint dwFileAttributes,
        ref SHFILEINFO psfi,
        uint cbFileInfo,
        uint uFlags);

    [DllImport("user32.dll", SetLastError = true)]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool DestroyIcon(nint hIcon);
}
