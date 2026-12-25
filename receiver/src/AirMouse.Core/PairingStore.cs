using System.Text.Json;

namespace AirMouse.Core;

public sealed class PairedDevice
{
    public string DeviceId { get; set; } = "";
    public string DeviceName { get; set; } = "";
    public string AuthSecretBase64 { get; set; } = "";
    public DateTimeOffset PairedAt { get; set; } = DateTimeOffset.UtcNow;

    public byte[] GetAuthSecretBytes() => Convert.FromBase64String(AuthSecretBase64);
}

public sealed class PairingStore
{
    private readonly string _filePath;
    private readonly object _lock = new();
    private List<PairedDevice> _devices = new();

    private static readonly JsonSerializerOptions JsonOpts = new()
    {
        WriteIndented = true,
        PropertyNamingPolicy = JsonNamingPolicy.CamelCase
    };

    public event Action? DevicesChanged;

    public PairingStore(string filePath)
    {
        _filePath = filePath;
        Load();
    }

    public static string GetDefaultPath()
    {
        var dir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
            "AirMouse");
        return Path.Combine(dir, "paired_devices.json");
    }

    public IReadOnlyList<PairedDevice> GetAll()
    {
        lock (_lock)
        {
            return _devices.ToList();
        }
    }

    public PairedDevice? Find(string deviceId)
    {
        lock (_lock)
        {
            return _devices.FirstOrDefault(d =>
                string.Equals(d.DeviceId, deviceId, StringComparison.Ordinal));
        }
    }

    public PairedDevice AddOrUpdate(string deviceId, string deviceName, byte[] authSecret)
    {
        PairedDevice entry;
        lock (_lock)
        {
            _devices.RemoveAll(d => string.Equals(d.DeviceId, deviceId, StringComparison.Ordinal));
            entry = new PairedDevice
            {
                DeviceId = deviceId,
                DeviceName = string.IsNullOrWhiteSpace(deviceName) ? "Android device" : deviceName.Trim(),
                AuthSecretBase64 = Convert.ToBase64String(authSecret),
                PairedAt = DateTimeOffset.UtcNow
            };
            _devices.Add(entry);
            SaveLocked();
        }
        DevicesChanged?.Invoke();
        return entry;
    }

    public bool Remove(string deviceId)
    {
        bool removed;
        lock (_lock)
        {
            removed = _devices.RemoveAll(d => string.Equals(d.DeviceId, deviceId, StringComparison.Ordinal)) > 0;
            if (removed) SaveLocked();
        }
        if (removed) DevicesChanged?.Invoke();
        return removed;
    }

    public void Clear()
    {
        lock (_lock)
        {
            _devices.Clear();
            SaveLocked();
        }
        DevicesChanged?.Invoke();
    }

    private void Load()
    {
        lock (_lock)
        {
            try
            {
                if (!File.Exists(_filePath)) return;
                var json = File.ReadAllText(_filePath);
                _devices = JsonSerializer.Deserialize<List<PairedDevice>>(json, JsonOpts) ?? new();
            }
            catch
            {
                _devices = new();
            }
        }
    }

    private void SaveLocked()
    {
        var dir = Path.GetDirectoryName(_filePath);
        if (!string.IsNullOrEmpty(dir))
            Directory.CreateDirectory(dir);
        var json = JsonSerializer.Serialize(_devices, JsonOpts);
        var tmp = _filePath + ".tmp";
        File.WriteAllText(tmp, json);
        File.Move(tmp, _filePath, overwrite: true);
    }
}
