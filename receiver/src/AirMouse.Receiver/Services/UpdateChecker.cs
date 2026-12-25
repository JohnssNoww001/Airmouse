using System.Diagnostics;
using System.IO;
using System.Net.Http;
using System.Text.Json;

namespace AirMouse.Receiver.Services;

public sealed record ReceiverUpdateInfo(
    bool HasUpdate,
    bool NoReleasesYet,
    string CurrentVersion,
    string LatestTag,
    string ReleaseUrl,
    string? DownloadUrl,
    string Message
);

public static class UpdateChecker
{
    private const string ReleasesLatestUrl =
        "https://api.github.com/repos/JohnssNoww001/Airmouse/releases/latest";

    private static readonly HttpClient Http = new() { Timeout = TimeSpan.FromSeconds(8) };

    static UpdateChecker()
    {
        Http.DefaultRequestHeaders.UserAgent.ParseAdd("AirMouse-Receiver/1.0.0");
        Http.DefaultRequestHeaders.Accept.ParseAdd("application/vnd.github+json");
    }

    public static string CurrentVersion => "1.0.0";

    public static async Task<ReceiverUpdateInfo> CheckAsync()
    {
        try
        {
            using var resp = await Http.GetAsync(ReleasesLatestUrl);
            if (resp.StatusCode == System.Net.HttpStatusCode.NotFound)
            {
                return new ReceiverUpdateInfo(
                    false, true, CurrentVersion, "",
                    "https://github.com/JohnssNoww001/Airmouse/releases", null,
                    "No releases published on GitHub yet.");
            }
            if (!resp.IsSuccessStatusCode)
            {
                return new ReceiverUpdateInfo(
                    false, false, CurrentVersion, "",
                    "https://github.com/JohnssNoww001/Airmouse/releases", null,
                    $"Update check failed (HTTP {(int)resp.StatusCode}).");
            }

            var json = await resp.Content.ReadAsStringAsync();
            using var doc = JsonDocument.Parse(json);
            var root = doc.RootElement;
            var tag = root.TryGetProperty("tag_name", out var t) ? t.GetString() ?? "" : "";
            var htmlUrl = root.TryGetProperty("html_url", out var u) ? u.GetString() ?? "" : "";

            string? winAssetUrl = null;
            if (root.TryGetProperty("assets", out var assets) && assets.ValueKind == JsonValueKind.Array)
            {
                foreach (var a in assets.EnumerateArray())
                {
                    var name = a.TryGetProperty("name", out var n) ? n.GetString() ?? "" : "";
                    var dl = a.TryGetProperty("browser_download_url", out var d) ? d.GetString() : null;
                    if (dl is not null && (name.EndsWith(".exe", StringComparison.OrdinalIgnoreCase) ||
                        (name.Contains("win", StringComparison.OrdinalIgnoreCase) && name.EndsWith(".zip", StringComparison.OrdinalIgnoreCase))))
                    {
                        winAssetUrl = dl;
                        break;
                    }
                }
            }

            var newer = IsNewer(tag, CurrentVersion);
            return new ReceiverUpdateInfo(
                newer, false, CurrentVersion, tag, htmlUrl, winAssetUrl,
                newer ? $"New version {tag} available!" : $"AirMouse v{CurrentVersion} is up to date.");
        }
        catch
        {
            return new ReceiverUpdateInfo(
                false, false, CurrentVersion, "",
                "https://github.com/JohnssNoww001/Airmouse/releases", null,
                "Couldn't check for updates — check your internet connection.");
        }
    }

    public static async Task DownloadAndOpenAsync(ReceiverUpdateInfo info)
    {
        if (string.IsNullOrWhiteSpace(info.DownloadUrl))
        {
            OpenUrl(info.ReleaseUrl);
            return;
        }

        var dir = Path.Combine(Path.GetTempPath(), "AirMouseUpdate");
        Directory.CreateDirectory(dir);
        var fileName = Path.GetFileName(new Uri(info.DownloadUrl).LocalPath);
        if (string.IsNullOrWhiteSpace(fileName)) fileName = "AirMouseReceiver-update.exe";
        var target = Path.Combine(dir, fileName);

        var bytes = await Http.GetByteArrayAsync(info.DownloadUrl);
        await File.WriteAllBytesAsync(target, bytes);

        Process.Start(new ProcessStartInfo { FileName = dir, UseShellExecute = true });
    }

    public static void OpenUrl(string url)
    {
        if (string.IsNullOrWhiteSpace(url)) return;
        Process.Start(new ProcessStartInfo { FileName = url, UseShellExecute = true });
    }

    private static bool IsNewer(string remote, string local)
    {
        var r = ParseParts(remote);
        var l = ParseParts(local);
        var max = Math.Max(r.Length, l.Length);
        for (var i = 0; i < max; i++)
        {
            var rv = i < r.Length ? r[i] : 0;
            var lv = i < l.Length ? l[i] : 0;
            if (rv != lv) return rv > lv;
        }
        return false;
    }

    private static int[] ParseParts(string tag) =>
        tag.Trim().TrimStart('v', 'V').Split('-')[0]
           .Split('.')
           .Select(p => int.TryParse(p, out var n) ? n : 0)
           .ToArray();
}
