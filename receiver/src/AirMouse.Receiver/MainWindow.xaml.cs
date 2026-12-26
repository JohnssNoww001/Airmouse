using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Windows;
using System.Windows.Forms;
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
    private readonly NotifyIcon _trayIcon;

    private bool _realExit;
    private bool _updatingVolumeUi;
    private string _lastQrPayload = "";

    public MainWindow()
    {
        InitializeComponent();

        _pairingStore = new PairingStore(PairingStore.GetDefaultPath());
        _injector = new WindowsInputInjector();
        _gamepad = new VirtualGamepadService();
        _server = new AirMouseServer(_pairingStore, _injector, _gamepad);

        _server.StateChanged += () => Dispatcher.InvokeAsync(RefreshUi);
        _server.LogMessage += msg => Dispatcher.InvokeAsync(() => LastLogText.Text = msg);
        _server.FileTransfers.HistoryChanged += () => Dispatcher.InvokeAsync(RefreshTransfers);
        _pairingStore.DevicesChanged += () => Dispatcher.InvokeAsync(RefreshUi);
        _gamepad.StatusChanged += () => Dispatcher.InvokeAsync(RefreshUi);

        _timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _timer.Tick += (_, _) => UpdatePairingTimer();

        // Windows System Tray integration
        _trayIcon = new NotifyIcon
        {
            Text = "AirMouse Receiver",
            Visible = true
        };
        try
        {
            var exePath = Environment.ProcessPath;
            if (!string.IsNullOrEmpty(exePath))
                _trayIcon.Icon = System.Drawing.Icon.ExtractAssociatedIcon(exePath);
        }
        catch { }

        var trayMenu = new ContextMenuStrip();
        trayMenu.Items.Add("Open AirMouse", null, (_, _) => Dispatcher.Invoke(ShowFromTray));
        trayMenu.Items.Add("Send File to Phone…", null, (_, _) => Dispatcher.Invoke(() => { ShowFromTray(); SendFileButton_Click(this, new RoutedEventArgs()); }));
        trayMenu.Items.Add(new ToolStripSeparator());
        trayMenu.Items.Add("Exit AirMouse", null, (_, _) => Dispatcher.Invoke(() => { _realExit = true; Close(); }));
        _trayIcon.ContextMenuStrip = trayMenu;
        _trayIcon.DoubleClick += (_, _) => Dispatcher.Invoke(ShowFromTray);

        Loaded += (_, _) =>
        {
            AutoStartCheck.IsChecked = WindowsSystemService.IsAutoStartEnabled();
            SyncVolumeUi();
            _server.Start();
            _timer.Start();
            SelectPage(PageConnect, NavConnect);
            RefreshUi();
            RefreshTransfers();

            if (Environment.GetCommandLineArgs().Contains("--minimized", StringComparer.OrdinalIgnoreCase))
            {
                Hide();
            }
        };

        Closing += (_, e) =>
        {
            if (!_realExit && MinimizeToTrayCheck.IsChecked == true)
            {
                e.Cancel = true;
                Hide();
                _trayIcon.ShowBalloonTip(1500, "AirMouse", "Running in the system tray.", ToolTipIcon.Info);
            }
        };

        Closed += (_, _) =>
        {
            _timer.Stop();
            _trayIcon.Visible = false;
            _trayIcon.Dispose();
            _server.Dispose();
            _gamepad.Dispose();
        };
    }

    private void ShowFromTray()
    {
        Show();
        WindowState = WindowState.Normal;
        Activate();
    }

    private void SelectPage(UIElement activePage, System.Windows.Controls.Button activeNav)
    {
        PageConnect.Visibility = Visibility.Collapsed;
        PageShare.Visibility = Visibility.Collapsed;
        PageControls.Visibility = Visibility.Collapsed;
        PageDevices.Visibility = Visibility.Collapsed;
        PageSettings.Visibility = Visibility.Collapsed;
        activePage.Visibility = Visibility.Visible;

        var defaultFg = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["TextSecondaryBrush"];
        var activeBg = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["PrimaryContainerBrush"];
        var activeFg = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["OnPrimaryContainerBrush"];

        foreach (var btn in new[] { NavConnect, NavShare, NavControls, NavDevices, NavSettings })
        {
            btn.Background = System.Windows.Media.Brushes.Transparent;
            btn.Foreground = defaultFg;
        }
        activeNav.Background = activeBg;
        activeNav.Foreground = activeFg;

        if (activePage == PageControls) SyncVolumeUi();
    }

    private void NavConnect_Click(object sender, RoutedEventArgs e) => SelectPage(PageConnect, NavConnect);
    private void NavShare_Click(object sender, RoutedEventArgs e) => SelectPage(PageShare, NavShare);
    private void NavControls_Click(object sender, RoutedEventArgs e) => SelectPage(PageControls, NavControls);
    private void NavDevices_Click(object sender, RoutedEventArgs e) => SelectPage(PageDevices, NavDevices);
    private void NavSettings_Click(object sender, RoutedEventArgs e) => SelectPage(PageSettings, NavSettings);

    private void RefreshUi()
    {
        var ips = LocalNetwork.GetLocalIPv4Addresses();
        IpAddressesText.Text = ips.Count > 0 ? string.Join("\n", ips) : "No active LAN/Wi-Fi IP";

        var code = _server.PairingCode;
        PairingCodeText.Text = code.Length == 6 ? $"{code[..3]} {code[3..]}" : code;
        UpdatePairingTimer();
        UpdateQrCode(ips.FirstOrDefault(), code);

        var connected = _server.ConnectedCount;
        SubtitleText.Text = connected == 0 ? "Waiting for phone…" : $"{connected} device connected";
        if (connected > 0)
        {
            StatusPillText.Text = "Connected";
            SidebarStatusDot.Fill = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["SuccessBrush"];
        }
        else
        {
            StatusPillText.Text = "Listening on LAN";
            SidebarStatusDot.Fill = (System.Windows.Media.Brush)System.Windows.Application.Current.Resources["PrimaryBrush"];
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

    private void RefreshTransfers()
    {
        var list = _server.FileTransfers.GetHistory();
        TransfersList.ItemsSource = list;
        NoTransfersText.Visibility = list.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    private void SyncVolumeUi()
    {
        _updatingVolumeUi = true;
        try
        {
            var (vol, muted) = WindowsSystemService.GetMasterVolume();
            MasterVolumeSlider.Value = vol;
            VolumePercentText.Text = muted ? "Muted" : $"{vol}%";
            MuteToggleBtn.Content = muted ? "Unmute" : "Mute";
        }
        finally
        {
            _updatingVolumeUi = false;
        }
    }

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
            Process.Start(new ProcessStartInfo { FileName = "https://github.com/nefarius/ViGEmBus/releases", UseShellExecute = true });
        }
        catch { }
    }

    // --- 2-Way File, Clipboard & URL Sharing ---
    private async void SendFileButton_Click(object sender, RoutedEventArgs e)
    {
        var dlg = new Microsoft.Win32.OpenFileDialog { Title = "Select file to send to phone", Multiselect = true };
        if (dlg.ShowDialog() != true) return;
        foreach (var path in dlg.FileNames)
        {
            var ok = await _server.SendFileToActivePhoneAsync(path);
            if (!ok)
            {
                LastLogText.Text = "No phone connected to receive file.";
                break;
            }
        }
    }

    private void Window_DragOver(object sender, System.Windows.DragEventArgs e)
    {
        e.Effects = e.Data.GetDataPresent(System.Windows.DataFormats.FileDrop)
            ? System.Windows.DragDropEffects.Copy
            : System.Windows.DragDropEffects.None;
        e.Handled = true;
    }

    private async void Window_Drop(object sender, System.Windows.DragEventArgs e)
    {
        if (e.Data.GetData(System.Windows.DataFormats.FileDrop) is not string[] files) return;
        foreach (var f in files)
        {
            if (File.Exists(f))
                await _server.SendFileToActivePhoneAsync(f);
        }
    }

    private void OpenDownloadsButton_Click(object sender, RoutedEventArgs e) =>
        Process.Start(new ProcessStartInfo { FileName = FileTransferService.ReceiveFolder, UseShellExecute = true });

    private async void SendClipboardButton_Click(object sender, RoutedEventArgs e)
    {
        var clip = WindowsSystemService.GetClipboardText();
        if (string.IsNullOrEmpty(clip))
        {
            LastLogText.Text = "PC clipboard is empty.";
            return;
        }
        var ok = await _server.SendClipboardToActivePhoneAsync(clip);
        LastLogText.Text = ok ? "Sent PC clipboard to phone." : "No phone connected.";
    }

    private async void SendUrlButton_Click(object sender, RoutedEventArgs e)
    {
        var url = ShareUrlBox.Text.Trim();
        if (string.IsNullOrWhiteSpace(url)) return;
        var ok = await _server.SendUrlToActivePhoneAsync(url);
        if (ok)
        {
            ShareUrlBox.Clear();
            LastLogText.Text = "Sent link to phone.";
        }
        else
        {
            LastLogText.Text = "No phone connected.";
        }
    }

    // --- Volume & Power ---
    private void MasterVolumeSlider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (_updatingVolumeUi) return;
        var vol = (int)Math.Round(e.NewValue);
        VolumePercentText.Text = $"{vol}%";
        WindowsSystemService.SetMasterVolume(vol);
    }

    private void MuteToggleBtn_Click(object sender, RoutedEventArgs e)
    {
        var (_, muted) = WindowsSystemService.GetMasterVolume();
        WindowsSystemService.SetMasterMute(!muted);
        SyncVolumeUi();
    }

    private void PowerLock_Click(object sender, RoutedEventArgs e) => WindowsSystemService.LockPc();
    private void PowerDisplayOff_Click(object sender, RoutedEventArgs e) => WindowsSystemService.TurnOffDisplay();
    private void PowerSleep_Click(object sender, RoutedEventArgs e)
    {
        if (System.Windows.MessageBox.Show(this, "Put this PC to sleep?", "Sleep PC", MessageBoxButton.YesNo, MessageBoxImage.Question) == MessageBoxResult.Yes)
            WindowsSystemService.SleepPc();
    }
    private void PowerRestart_Click(object sender, RoutedEventArgs e)
    {
        if (System.Windows.MessageBox.Show(this, "Restart this PC now?", "Restart PC", MessageBoxButton.YesNo, MessageBoxImage.Warning) == MessageBoxResult.Yes)
            WindowsSystemService.RestartPc();
    }
    private void PowerShutdown_Click(object sender, RoutedEventArgs e)
    {
        if (System.Windows.MessageBox.Show(this, "Shut down this PC now?", "Shutdown PC", MessageBoxButton.YesNo, MessageBoxImage.Warning) == MessageBoxResult.Yes)
            WindowsSystemService.ShutdownPc();
    }

    // --- Settings ---
    private void AutoStartCheck_Click(object sender, RoutedEventArgs e) =>
        WindowsSystemService.SetAutoStart(AutoStartCheck.IsChecked == true);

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
                    LastLogText.Text = "Update downloaded — close AirMouse and replace AirMouseReceiver.exe.";
                }
            }
            else
            {
                System.Windows.MessageBox.Show(this, info.Message, "AirMouse Updates", MessageBoxButton.OK, MessageBoxImage.Information);
            }
        }
        catch (Exception ex)
        {
            LastLogText.Text = $"Update error: {ex.Message}";
        }
        finally
        {
            UpdateButton.Content = "Check for updates";
            UpdateButton.IsEnabled = true;
        }
    }

    private void ThemeToggleButton_Click(object sender, RoutedEventArgs e)
    {
        var nextDark = !App.IsDarkTheme;
        App.ApplyTheme(nextDark);
        ThemeToggleButton.Content = nextDark ? "Light Mode" : "Dark Mode";
        RefreshUi();
    }
}
