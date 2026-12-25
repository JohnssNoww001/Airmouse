using System.Diagnostics;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using AirMouse.Core;

namespace AirMouse.Receiver.Services;

/// <summary>
/// Discovers installed desktop apps from the Windows Start Menu folders and safely
/// launches only shortcuts that exist in the scanned catalog.
/// </summary>
public sealed class WindowsAppCatalog
{
    private readonly object _lock = new();
    private Dictionary<string, PcAppInfo> _byId = new(StringComparer.OrdinalIgnoreCase);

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

        // Keep payload well within the 64KB frame limit
        if (list.Count > 240)
            list = list.Take(240).ToList();

        lock (_lock)
        {
            _byId = list.ToDictionary(a => a.Id, StringComparer.OrdinalIgnoreCase);
        }

        return list;
    }

    public bool TryLaunch(string appIdOrName, out string launchedName)
    {
        launchedName = "";
        PcAppInfo? app = null;

        lock (_lock)
        {
            if (_byId.Count == 0)
            {
                // Populate lazily if client sends launch before listing
                _ = ScanUnlocked();
            }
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

    private List<PcAppInfo> ScanUnlocked()
    {
        var roots = new[]
        {
            Environment.GetFolderPath(Environment.SpecialFolder.CommonPrograms),
            Environment.GetFolderPath(Environment.SpecialFolder.Programs)
        };
        var dict = new Dictionary<string, PcAppInfo>(StringComparer.OrdinalIgnoreCase);
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        foreach (var root in roots)
        {
            if (string.IsNullOrWhiteSpace(root) || !Directory.Exists(root)) continue;
            try
            {
                foreach (var file in Directory.EnumerateFiles(root, "*.lnk", SearchOption.AllDirectories))
                {
                    var name = Path.GetFileNameWithoutExtension(file).Trim();
                    if (string.IsNullOrWhiteSpace(name)) continue;
                    var lower = name.ToLowerInvariant();
                    if (SkipTokens.Any(t => lower.Contains(t))) continue;
                    if (!seen.Add(name)) continue;
                    var id = ComputeId(file);
                    dict[id] = new PcAppInfo(id, name, file);
                }
            }
            catch { }
        }
        _byId = dict;
        return dict.Values.OrderBy(a => a.Name, StringComparer.OrdinalIgnoreCase).Take(240).ToList();
    }

    private static string ComputeId(string path)
    {
        var hash = SHA256.HashData(Encoding.UTF8.GetBytes(path.ToLowerInvariant()));
        return Convert.ToHexString(hash.AsSpan(0, 8));
    }
}
