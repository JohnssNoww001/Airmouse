using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.IO;
using System.Windows.Forms;

namespace AirMouse.Receiver.Services;

/// <summary>
/// Handles full-screen PNG screenshots (saved to Pictures\Screenshots and copied to clipboard),
/// Snipping Tool trigger, and screen recording controls (start/stop, pause/resume, mic mute).
/// </summary>
public sealed class WindowsScreenCapture
{
    public bool IsRecording { get; private set; }
    public bool IsPaused { get; private set; }

    public string CaptureFullScreenshot() => Path.GetFileName(CaptureFullScreenshotPath());

    public string CaptureFullScreenshotPath()
    {
        var bounds = Screen.PrimaryScreen?.Bounds ?? new Rectangle(0, 0, 1920, 1080);
        var dir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.MyPictures),
            "Screenshots");
        Directory.CreateDirectory(dir);

        var fileName = $"AirMouse_{DateTime.Now:yyyy-MM-dd_HH-mm-ss}.png";
        var fullPath = Path.Combine(dir, fileName);

        using var bmp = new Bitmap(bounds.Width, bounds.Height, PixelFormat.Format32bppArgb);
        using (var g = Graphics.FromImage(bmp))
        {
            g.CopyFromScreen(bounds.Location, Point.Empty, bounds.Size);
        }
        bmp.Save(fullPath, ImageFormat.Png);

        // Copy to clipboard on an STA thread so Ctrl+V works immediately
        try
        {
            var copy = (Bitmap)bmp.Clone();
            var t = new Thread(() =>
            {
                try
                {
                    Clipboard.SetImage(copy);
                }
                catch { }
                finally
                {
                    copy.Dispose();
                }
            });
            t.SetApartmentState(ApartmentState.STA);
            t.Start();
            t.Join(1500);
        }
        catch { }

        return fullPath;
    }

    public void ToggleRecording(WindowsInputInjector injector)
    {
        // Win + Alt + R starts/stops Windows 10/11 built-in Xbox Game Bar recording
        injector.KeyEvent(0x52 /* 'R' */, null, null, new[] { 0x5B /* LWin */, 0x12 /* Alt */ });
        IsRecording = !IsRecording;
        if (!IsRecording) IsPaused = false;
    }

    public void TogglePauseRecording(WindowsInputInjector injector)
    {
        // Sends Ctrl + Shift + P (standard pause/resume hotkey for OBS/ShareX/recorders)
        injector.KeyEvent(0x50 /* 'P' */, null, null, new[] { 0x11 /* Ctrl */, 0x10 /* Shift */ });
        if (IsRecording)
            IsPaused = !IsPaused;
    }

    public void ToggleMicMute(WindowsInputInjector injector)
    {
        // Win + Alt + M toggles microphone mute in Windows Game Bar recording
        injector.KeyEvent(0x4D /* 'M' */, null, null, new[] { 0x5B /* LWin */, 0x12 /* Alt */ });
    }

    public void TriggerSnippingTool(WindowsInputInjector injector)
    {
        // Win + Shift + S opens Windows Snipping Tool overlay
        injector.KeyEvent(0x53 /* 'S' */, null, null, new[] { 0x5B /* LWin */, 0x10 /* Shift */ });
    }

    public void OpenScreenshotsFolder()
    {
        var dir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.MyPictures),
            "Screenshots");
        Directory.CreateDirectory(dir);
        Process.Start(new ProcessStartInfo { FileName = dir, UseShellExecute = true });
    }

    public void OpenCapturesFolder()
    {
        var dir = Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.MyVideos),
            "Captures");
        Directory.CreateDirectory(dir);
        Process.Start(new ProcessStartInfo { FileName = dir, UseShellExecute = true });
    }
}
