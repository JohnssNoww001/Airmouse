using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using AirMouse.Core;
using AirMouse.Receiver.Services;
using QRCoder;

namespace AirMouse.Receiver;

public sealed record PairedDeviceRow(string DeviceId, string DeviceName, string Status);

public partial class MainWindow : Window
{
    private readonly PairingStore _pairingStore;
    private readonly WindowsInputInjector _injector;
    private readonly VirtualGamepadService _gamepad;
    private readonly AirMouseServer _server;
    private readonly DispatcherTimer _timer;

    public MainWindow()
    {
        InitializeComponent();

        _pairingStore = new PairingStore(PairingStore.GetDefaultPath());
        _injector = new WindowsInputInjector();
        _gamepad = new VirtualGamepadService();
        _server = new AirMouseServer(_pairingStore, _injector, _gamepad);

        _server.StateChanged += () => Dispatcher.InvokeAsync(RefreshUi);
        _server.LogMessage += msg => Dispatcher.InvokeAsync(() => LastLogText.Text = msg);
        _pairingStore.DevicesChanged += () => Dispatcher.InvokeAsync(RefreshUi);
        _gamepad.StatusChanged += () => Dispatcher.InvokeAsync(RefreshUi);

        _timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _timer.Tick += (_, _) => UpdatePairingTimer();

        Loaded += (_, _) =>
        {
            _server.Start();
            _timer.Start();
            RefreshUi();
        };

        Closed += (_, _) =>
        {
            _timer.Stop();
            _server.Dispose();
            _gamepad.Dispose();
        };
    }

    private void RefreshUi()
    {
        var ips = LocalNetwork.GetLocalIPv4Addresses();
        IpAddressesText.Text = ips.Count > 0 ? string.Join("\n", ips) : "No active Wi-Fi/LAN IP";

        var code = _server.PairingCode;
        PairingCodeText.Text = code.Length == 6 ? $"{code[..3]} {code[3..]}" : code;
        UpdatePairingTimer();
        UpdateQrCode(ips.FirstOrDefault(), code);

        var connected = _server.ConnectedCount;
        SubtitleText.Text = $"{_server.ServerName} · {(connected == 0 ? "Waiting for phone" : $"{connected} connected")}";

        if (connected > 0)
        {
            StatusPillText.Text = $"{connected} connected";
            StatusPill.Background = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["SuccessContainerBrush"];
            StatusPillText.Foreground = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["SuccessBrush"];
        }
        else
        {
            StatusPillText.Text = "Listening on Wi-Fi";
            StatusPill.Background = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["PrimaryContainerBrush"];
            StatusPillText.Foreground = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["OnPrimaryContainerBrush"];
        }

        GamepadStatusText.Text = _gamepad.StatusText;
        InstallDriverButton.Visibility = _gamepad.IsDriverAvailable ? Visibility.Collapsed : Visibility.Visible;

        var rows = _pairingStore.GetAll()
            .Select(d => new PairedDeviceRow(
                d.DeviceId,
                d.DeviceName,
                _server.IsDeviceConnected(d.DeviceId)
                    ? "Connected now"
                    : $"Paired {d.PairedAt.LocalDateTime:MMM d, HH:mm}"))
            .ToList();
        PairedDevicesList.ItemsSource = rows;
        NoDevicesText.Visibility = rows.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private string _lastQrPayload = "";

    private void UpdateQrCode(string? ip, string code)
    {
        if (string.IsNullOrWhiteSpace(ip) || code.Length != 6)
        {
            PairingQrImage.Source = null;
            _lastQrPayload = "";
            return;
        }

        var encodedName = Uri.EscapeDataString(_server.ServerName);
        var payload = $"airmouse://pair?ip={ip}&port={ProtocolConstants.TcpPort}&code={code}&name={encodedName}";
        if (payload == _lastQrPayload) return;
        _lastQrPayload = payload;

        try
        {
            using var gen = new QRCodeGenerator();
            using var data = gen.CreateQrCode(payload, QRCodeGenerator.ECCLevel.M);
            var png = new PngByteQRCode(data);
            var bytes = png.GetGraphic(8);
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.StreamSource = new MemoryStream(bytes);
            bmp.EndInit();
            bmp.Freeze();
            PairingQrImage.Source = bmp;
        }
        catch
        {
            PairingQrImage.Source = null;
        }
    }

    private void UpdatePairingTimer()
    {
        var remaining = _server.PairingExpiresAt - DateTimeOffset.UtcNow;
        if (remaining <= TimeSpan.Zero)
        {
            _server.RotatePairingCode();
            return;
        }
        PairingTimerText.Text = $"Expires in {(int)remaining.TotalMinutes}:{remaining.Seconds:D2}";
    }

    private void NewCodeButton_Click(object sender, RoutedEventArgs e) => _server.RotatePairingCode();

    private void UnpairButton_Click(object sender, RoutedEventArgs e)
    {
        if (sender is System.Windows.Controls.Button btn && btn.Tag is string deviceId)
            _server.RevokeDevice(deviceId);
    }

    private void RecheckDriverButton_Click(object sender, RoutedEventArgs e) => _gamepad.TryInitialize();

    private void InstallDriverButton_Click(object sender, RoutedEventArgs e)
    {
        try
        {
            Process.Start(new ProcessStartInfo
            {
                FileName = "https://github.com/nefarius/ViGEmBus/releases",
                UseShellExecute = true
            });
        }
        catch { }
    }

    private async void UpdateButton_Click(object sender, RoutedEventArgs e)
    {
        UpdateButton.IsEnabled = false;
        UpdateButton.Content = "Checking…";
        try
        {
            var info = await UpdateChecker.CheckAsync();
            LastLogText.Text = info.Message;
            if (info.HasUpdate)
            {
                var answer = System.Windows.MessageBox.Show(
                    this,
                    $"A new version ({info.LatestTag}) is available.\n\nDownload it now?",
                    "AirMouse Update",
                    MessageBoxButton.YesNo,
                    MessageBoxImage.Information);
                if (answer == MessageBoxResult.Yes)
                {
                    LastLogText.Text = $"Downloading {info.LatestTag}…";
                    await UpdateChecker.DownloadAndOpenAsync(info);
                    LastLogText.Text = "Update downloaded — close this window and replace AirMouseReceiver.exe.";
                }
            }
            else
            {
                System.Windows.MessageBox.Show(
                    this,
                    info.Message,
                    "AirMouse Updates",
                    MessageBoxButton.OK,
                    MessageBoxImage.Information);
            }
        }
        catch (Exception ex)
        {
            LastLogText.Text = $"Update error: {ex.Message}";
        }
        finally
        {
            UpdateButton.Content = "Updates";
            UpdateButton.IsEnabled = true;
        }
    }

    private void ThemeToggleButton_Click(object sender, RoutedEventArgs e)
    {
        var nextDark = !App.IsDarkTheme;
        App.ApplyTheme(nextDark);
        ThemeToggleButton.Content = nextDark ? "Light" : "Dark";
        RefreshUi();
    }
}
