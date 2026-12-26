using System.Collections.Concurrent;
using System.IO;
using AirMouse.Core;

namespace AirMouse.Receiver.Services;

public sealed record TransferHistoryItem(
    string Direction, // "From phone" or "To phone"
    string FileName,
    string SizeText,
    string Timestamp,
    string? FullPath
);

/// <summary>
/// Manages safe 2-way chunked file transfers over encrypted TCP.
/// Incoming files are saved to Downloads\AirMouse\ with sanitized names.
/// </summary>
public sealed class FileTransferService
{
    private readonly ConcurrentDictionary<string, IncomingTransfer> _incoming = new();
    private readonly List<TransferHistoryItem> _history = new();
    private readonly object _historyLock = new();

    public event Action? HistoryChanged;

    public static string ReceiveFolder
    {
        get
        {
            var userProfile = Environment.GetFolderPath(Environment.SpecialFolder.UserProfile);
            var dir = Path.Combine(userProfile, "Downloads", "AirMouse");
            Directory.CreateDirectory(dir);
            return dir;
        }
    }

    public IReadOnlyList<TransferHistoryItem> GetHistory()
    {
        lock (_historyLock) return _history.ToList();
    }

    public void StartIncoming(string transferId, string rawName, long size)
    {
        var safeName = SanitizeFileName(rawName);
        var path = GetUniquePath(ReceiveFolder, safeName);
        var tmpPath = path + ".part";
        var stream = new FileStream(tmpPath, FileMode.Create, FileAccess.Write, FileShare.None);
        _incoming[transferId] = new IncomingTransfer(transferId, safeName, path, tmpPath, size, stream);
    }

    public void WriteChunk(string transferId, string dataBase64)
    {
        if (!_incoming.TryGetValue(transferId, out var t)) return;
        var bytes = Convert.FromBase64String(dataBase64);
        lock (t.Lock)
        {
            t.Stream.Write(bytes, 0, bytes.Length);
        }
    }

    public string? FinishIncoming(string transferId)
    {
        if (!_incoming.TryRemove(transferId, out var t)) return null;
        try
        {
            lock (t.Lock)
            {
                t.Stream.Flush();
                t.Stream.Dispose();
            }
            File.Move(t.TempPath, t.FinalPath, overwrite: true);
            var len = new FileInfo(t.FinalPath).Length;
            AddHistory("From phone", Path.GetFileName(t.FinalPath), FormatSize(len), t.FinalPath);
            return t.FinalPath;
        }
        catch
        {
            try { t.Stream.Dispose(); } catch { }
            try { if (File.Exists(t.TempPath)) File.Delete(t.TempPath); } catch { }
            return null;
        }
    }

    public async Task SendFileAsync(ActiveSession session, string filePath, bool isScreenshot = false)
    {
        if (!File.Exists(filePath)) return;
        var info = new FileInfo(filePath);
        var transferId = Guid.NewGuid().ToString("N");
        var chunkSize = 48 * 1024;
        var totalChunks = (int)Math.Max(1, Math.Ceiling((double)info.Length / chunkSize));

        await session.SendAsync(new ControlMessage
        {
            Type = "file_start",
            TransferId = transferId,
            FileName = info.Name,
            FileSize = info.Length,
            TotalChunks = totalChunks,
            Command = isScreenshot ? "screenshot" : "file"
        });

        await using (var fs = new FileStream(filePath, FileMode.Open, FileAccess.Read, FileShare.Read))
        {
            var buf = new byte[chunkSize];
            var idx = 0;
            while (true)
            {
                var read = await fs.ReadAsync(buf);
                if (read <= 0) break;
                var b64 = Convert.ToBase64String(buf.AsSpan(0, read));
                await session.SendAsync(new ControlMessage
                {
                    Type = "file_chunk",
                    TransferId = transferId,
                    ChunkIndex = idx++,
                    DataBase64 = b64
                });
            }
        }

        await session.SendAsync(new ControlMessage
        {
            Type = "file_end",
            TransferId = transferId,
            FileName = info.Name
        });

        AddHistory(isScreenshot ? "Screenshot → phone" : "To phone", info.Name, FormatSize(info.Length), filePath);
    }

    private void AddHistory(string direction, string name, string size, string? path)
    {
        lock (_historyLock)
        {
            _history.Insert(0, new TransferHistoryItem(direction, name, size, DateTime.Now.ToString("HH:mm"), path));
            if (_history.Count > 25) _history.RemoveAt(_history.Count - 1);
        }
        HistoryChanged?.Invoke();
    }

    private static string SanitizeFileName(string raw)
    {
        var name = Path.GetFileName(raw.Trim());
        if (string.IsNullOrWhiteSpace(name)) name = "file.bin";
        foreach (var c in Path.GetInvalidFileNameChars())
            name = name.Replace(c, '_');
        return name;
    }

    private static string GetUniquePath(string folder, string fileName)
    {
        var candidate = Path.Combine(folder, fileName);
        if (!File.Exists(candidate)) return candidate;
        var stem = Path.GetFileNameWithoutExtension(fileName);
        var ext = Path.GetExtension(fileName);
        for (var i = 1; i < 1000; i++)
        {
            candidate = Path.Combine(folder, $"{stem} ({i}){ext}");
            if (!File.Exists(candidate)) return candidate;
        }
        return Path.Combine(folder, $"{stem}_{Guid.NewGuid():N}{ext}");
    }

    private static string FormatSize(long bytes) => bytes switch
    {
        >= 1024 * 1024 => $"{bytes / (1024.0 * 1024.0):F1} MB",
        >= 1024 => $"{bytes / 1024.0:F0} KB",
        _ => $"{bytes} B"
    };

    private sealed class IncomingTransfer(
        string id, string name, string finalPath, string tempPath, long expectedSize, FileStream stream)
    {
        public string Id { get; } = id;
        public string Name { get; } = name;
        public string FinalPath { get; } = finalPath;
        public string TempPath { get; } = tempPath;
        public long ExpectedSize { get; } = expectedSize;
        public FileStream Stream { get; } = stream;
        public object Lock { get; } = new();
    }
}
