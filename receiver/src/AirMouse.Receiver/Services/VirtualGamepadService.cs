using Nefarius.ViGEm.Client;
using Nefarius.ViGEm.Client.Exceptions;
using Nefarius.ViGEm.Client.Targets;
using Nefarius.ViGEm.Client.Targets.Xbox360;

namespace AirMouse.Receiver.Services;

/// <summary>
/// Wraps Nefarius ViGEmClient to expose a virtual Xbox 360 controller on Windows.
/// Requires the free ViGEmBus driver to be installed once. Degrades gracefully if absent.
/// </summary>
public sealed class VirtualGamepadService : IDisposable
{
    private readonly object _lock = new();
    private ViGEmClient? _client;
    private IXbox360Controller? _controller;
    private bool _disposed;

    public bool IsDriverAvailable { get; private set; }
    public string StatusText { get; private set; } = "Checking ViGEmBus driver...";

    public event Action? StatusChanged;

    public VirtualGamepadService()
    {
        TryInitialize();
    }

    public bool TryInitialize()
    {
        lock (_lock)
        {
            if (_disposed) return false;
            if (_controller is not null && IsDriverAvailable) return true;

            try
            {
                _client?.Dispose();
                _client = new ViGEmClient();
                _controller = _client.CreateXbox360Controller();
                _controller.AutoSubmitReport = false;
                _controller.Connect();
                IsDriverAvailable = true;
                StatusText = "Virtual Xbox 360 controller ready (ViGEmBus)";
            }
            catch (VigemBusNotFoundException)
            {
                _controller = null;
                _client?.Dispose();
                _client = null;
                IsDriverAvailable = false;
                StatusText = "ViGEmBus driver not installed — gamepad disabled";
            }
            catch (Exception ex)
            {
                _controller = null;
                _client?.Dispose();
                _client = null;
                IsDriverAvailable = false;
                StatusText = $"Virtual gamepad unavailable: {ex.Message}";
            }
        }
        StatusChanged?.Invoke();
        return IsDriverAvailable;
    }

    /// <summary>
    /// Updates virtual Xbox 360 state.
    /// Button bitmask matches Android client:
    /// 0:A, 1:B, 2:X, 3:Y, 4:LB, 5:RB, 6:Back, 7:Start, 8:Guide, 9:LS, 10:RS, 11:Up, 12:Down, 13:Left, 14:Right
    /// </summary>
    public void UpdateState(int buttons, short lx, short ly, short rx, short ry, byte lt, byte rt)
    {
        lock (_lock)
        {
            if (_controller is null || !IsDriverAvailable) return;
            try
            {
                _controller.SetButtonState(Xbox360Button.A, (buttons & (1 << 0)) != 0);
                _controller.SetButtonState(Xbox360Button.B, (buttons & (1 << 1)) != 0);
                _controller.SetButtonState(Xbox360Button.X, (buttons & (1 << 2)) != 0);
                _controller.SetButtonState(Xbox360Button.Y, (buttons & (1 << 3)) != 0);
                _controller.SetButtonState(Xbox360Button.LeftShoulder, (buttons & (1 << 4)) != 0);
                _controller.SetButtonState(Xbox360Button.RightShoulder, (buttons & (1 << 5)) != 0);
                _controller.SetButtonState(Xbox360Button.Back, (buttons & (1 << 6)) != 0);
                _controller.SetButtonState(Xbox360Button.Start, (buttons & (1 << 7)) != 0);
                _controller.SetButtonState(Xbox360Button.Guide, (buttons & (1 << 8)) != 0);
                _controller.SetButtonState(Xbox360Button.LeftThumb, (buttons & (1 << 9)) != 0);
                _controller.SetButtonState(Xbox360Button.RightThumb, (buttons & (1 << 10)) != 0);
                _controller.SetButtonState(Xbox360Button.Up, (buttons & (1 << 11)) != 0);
                _controller.SetButtonState(Xbox360Button.Down, (buttons & (1 << 12)) != 0);
                _controller.SetButtonState(Xbox360Button.Left, (buttons & (1 << 13)) != 0);
                _controller.SetButtonState(Xbox360Button.Right, (buttons & (1 << 14)) != 0);

                _controller.SetAxisValue(Xbox360Axis.LeftThumbX, lx);
                _controller.SetAxisValue(Xbox360Axis.LeftThumbY, ly);
                _controller.SetAxisValue(Xbox360Axis.RightThumbX, rx);
                _controller.SetAxisValue(Xbox360Axis.RightThumbY, ry);

                _controller.SetSliderValue(Xbox360Slider.LeftTrigger, lt);
                _controller.SetSliderValue(Xbox360Slider.RightTrigger, rt);

                _controller.SubmitReport();
            }
            catch
            {
                // Ignore transient submit failure
            }
        }
    }

    public void ResetNeutral() => UpdateState(0, 0, 0, 0, 0, 0, 0);

    public void Dispose()
    {
        lock (_lock)
        {
            if (_disposed) return;
            _disposed = true;
            try
            {
                _controller?.ResetReport();
                _controller?.Disconnect();
            }
            catch { }
            _controller = null;
            _client?.Dispose();
            _client = null;
        }
    }
}
