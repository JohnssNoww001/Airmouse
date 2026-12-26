using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows.Forms;
using Microsoft.Win32;

namespace AirMouse.Receiver.Services;

/// <summary>
/// Provides Windows clipboard sync, master audio volume via CoreAudio COM,
/// power controls, low-FPS Screen Peek thumbnails, and Start-with-Windows toggle.
/// </summary>
public static class WindowsSystemService
{
    private const string RunKeyPath = @"SOFTWARE\Microsoft\Windows\CurrentVersion\Run";
    private const string RunValueName = "AirMouseReceiver";

    // ---------- Clipboard (STA thread-safe) ----------
    public static void SetClipboardText(string text)
    {
        var t = new Thread(() =>
        {
            try { Clipboard.SetText(text); } catch { }
        });
        t.SetApartmentState(ApartmentState.STA);
        t.Start();
        t.Join(1200);
    }

    public static string GetClipboardText()
    {
        var result = "";
        var t = new Thread(() =>
        {
            try
            {
                if (Clipboard.ContainsText())
                    result = Clipboard.GetText();
            }
            catch { }
        });
        t.SetApartmentState(ApartmentState.STA);
        t.Start();
        t.Join(1200);
        return result;
    }

    // ---------- Open URL safely ----------
    public static bool TryOpenUrl(string url)
    {
        if (string.IsNullOrWhiteSpace(url)) return false;
        var trimmed = url.Trim();
        if (!trimmed.StartsWith("http://", StringComparison.OrdinalIgnoreCase) &&
            !trimmed.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
        {
            return false;
        }
        try
        {
            Process.Start(new ProcessStartInfo { FileName = trimmed, UseShellExecute = true });
            return true;
        }
        catch { return false; }
    }

    // ---------- Power controls ----------
    public static void LockPc() => LockWorkStation();

    public static void SleepPc() =>
        Application.SetSuspendState(PowerState.Suspend, force: false, disableWakeEvent: false);

    public static void TurnOffDisplay() =>
        SendMessage(new nint(0xFFFF), 0x0112 /* WM_SYSCOMMAND */, new nint(0xF170 /* SC_MONITORPOWER */), new nint(2));

    public static void RestartPc() =>
        Process.Start(new ProcessStartInfo("shutdown", "/r /t 2") { CreateNoWindow = true, UseShellExecute = false });

    public static void ShutdownPc() =>
        Process.Start(new ProcessStartInfo("shutdown", "/s /t 2") { CreateNoWindow = true, UseShellExecute = false });

    // ---------- Screen Peek JPEG thumbnail ----------
    public static string? CapturePeekJpegBase64(int maxWidth = 640, long quality = 55L)
    {
        try
        {
            var bounds = Screen.PrimaryScreen?.Bounds ?? new Rectangle(0, 0, 1920, 1080);
            var scale = Math.Min(1.0, (double)maxWidth / bounds.Width);
            var tw = Math.Max(160, (int)(bounds.Width * scale));
            var th = Math.Max(90, (int)(bounds.Height * scale));

            using var full = new Bitmap(bounds.Width, bounds.Height, PixelFormat.Format24bppRgb);
            using (var g = Graphics.FromImage(full))
                g.CopyFromScreen(bounds.Location, Point.Empty, bounds.Size);

            using var thumb = new Bitmap(tw, th, PixelFormat.Format24bppRgb);
            using (var g = Graphics.FromImage(thumb))
            {
                g.InterpolationMode = InterpolationMode.Bilinear;
                g.DrawImage(full, 0, 0, tw, th);
            }

            var codec = ImageCodecInfo.GetImageEncoders().FirstOrDefault(c => c.FormatID == ImageFormat.Jpeg.Guid);
            using var ms = new MemoryStream();
            if (codec is not null)
            {
                using var ep = new EncoderParameters(1);
                ep.Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, quality);
                thumb.Save(ms, codec, ep);
            }
            else
            {
                thumb.Save(ms, ImageFormat.Jpeg);
            }
            return Convert.ToBase64String(ms.ToArray());
        }
        catch
        {
            return null;
        }
    }

    // ---------- Start with Windows ----------
    public static bool IsAutoStartEnabled()
    {
        try
        {
            using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath, writable: false);
            return key?.GetValue(RunValueName) is string val && !string.IsNullOrWhiteSpace(val);
        }
        catch { return false; }
    }

    public static bool SetAutoStart(bool enable)
    {
        try
        {
            using var key = Registry.CurrentUser.OpenSubKey(RunKeyPath, writable: true)
                ?? Registry.CurrentUser.CreateSubKey(RunKeyPath);
            if (enable)
            {
                var exe = Environment.ProcessPath;
                if (!string.IsNullOrWhiteSpace(exe))
                    key.SetValue(RunValueName, $"\"{exe}\" --minimized");
            }
            else
            {
                key.DeleteValue(RunValueName, throwOnMissingValue: false);
            }
            return true;
        }
        catch { return false; }
    }

    // ---------- Master Volume (CoreAudio COM) ----------
    public static (int Volume, bool Muted) GetMasterVolume()
    {
        try
        {
            var ep = GetAudioEndpointVolume();
            if (ep is null) return (50, false);
            ep.GetMasterVolumeLevelScalar(out var level);
            ep.GetMute(out var muted);
            Marshal.ReleaseComObject(ep);
            return ((int)Math.Round(Math.Clamp(level, 0f, 1f) * 100f), muted);
        }
        catch
        {
            return (50, false);
        }
    }

    public static void SetMasterVolume(int percent)
    {
        try
        {
            var ep = GetAudioEndpointVolume();
            if (ep is null) return;
            var scalar = Math.Clamp(percent, 0, 100) / 100f;
            ep.SetMasterVolumeLevelScalar(scalar, Guid.Empty);
            Marshal.ReleaseComObject(ep);
        }
        catch { }
    }

    public static void SetMasterMute(bool mute)
    {
        try
        {
            var ep = GetAudioEndpointVolume();
            if (ep is null) return;
            ep.SetMute(mute, Guid.Empty);
            Marshal.ReleaseComObject(ep);
        }
        catch { }
    }

    private static IAudioEndpointVolume? GetAudioEndpointVolume()
    {
        var enumeratorType = Type.GetTypeFromCLSID(new Guid("BCDE0395-E52F-467C-8E3D-C4579291692E"));
        if (enumeratorType is null) return null;
        var enumerator = (IMMDeviceEnumerator?)Activator.CreateInstance(enumeratorType);
        if (enumerator is null) return null;
        try
        {
            enumerator.GetDefaultAudioEndpoint(0 /* eRender */, 1 /* eMultimedia */, out var device);
            if (device is null) return null;
            try
            {
                var iid = typeof(IAudioEndpointVolume).GUID;
                device.Activate(ref iid, 23 /* CLSCTX_ALL */, 0, out var obj);
                return obj as IAudioEndpointVolume;
            }
            finally
            {
                Marshal.ReleaseComObject(device);
            }
        }
        finally
        {
            Marshal.ReleaseComObject(enumerator);
        }
    }

    [DllImport("user32.dll")]
    private static extern bool LockWorkStation();

    [DllImport("user32.dll", CharSet = CharSet.Auto)]
    private static extern nint SendMessage(nint hWnd, uint msg, nint wParam, nint lParam);

    [ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDeviceEnumerator
    {
        int EnumAudioEndpoints(int dataFlow, int dwStateMask, out nint ppDevices);
        int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice? ppEndpoint);
    }

    [ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IMMDevice
    {
        int Activate(ref Guid iid, int dwClsCtx, nint pActivationParams, [MarshalAs(UnmanagedType.IUnknown)] out object? ppInterface);
    }

    [ComImport, Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    private interface IAudioEndpointVolume
    {
        int RegisterControlChangeNotify(nint pNotify);
        int UnregisterControlChangeNotify(nint pNotify);
        int GetChannelCount(out int pnChannelCount);
        int SetMasterVolumeLevel(float fLevelDB, Guid pguidEventContext);
        int SetMasterVolumeLevelScalar(float fLevel, Guid pguidEventContext);
        int GetMasterVolumeLevel(out float pfLevelDB);
        int GetMasterVolumeLevelScalar(out float pfLevel);
        int SetChannelVolumeLevel(uint nChannel, float fLevelDB, Guid pguidEventContext);
        int SetChannelVolumeLevelScalar(uint nChannel, float fLevel, Guid pguidEventContext);
        int GetChannelVolumeLevel(uint nChannel, out float pfLevelDB);
        int GetChannelVolumeLevelScalar(uint nChannel, out float pfLevel);
        int SetMute([MarshalAs(UnmanagedType.Bool)] bool bMute, Guid pguidEventContext);
        int GetMute([MarshalAs(UnmanagedType.Bool)] out bool pbMute);
    }
}
