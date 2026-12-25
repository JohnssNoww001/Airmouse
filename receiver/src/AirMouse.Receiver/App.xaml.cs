using System.Windows;
using System.Windows.Media;

namespace AirMouse.Receiver;

public partial class App : System.Windows.Application
{
    public static bool IsDarkTheme { get; private set; }

    public static void ApplyTheme(bool dark)
    {
        IsDarkTheme = dark;
        var r = Current.Resources;
        if (dark)
        {
            r["BgBrush"] = Brush("#131314");
            r["SurfaceBrush"] = Brush("#1E1F20");
            r["SurfaceVariantBrush"] = Brush("#282A2C");
            r["PrimaryBrush"] = Brush("#A8C7FA");
            r["OnPrimaryBrush"] = Brush("#062E6F");
            r["PrimaryContainerBrush"] = Brush("#0842A0");
            r["OnPrimaryContainerBrush"] = Brush("#D3E3FD");
            r["TextPrimaryBrush"] = Brush("#E3E3E3");
            r["TextSecondaryBrush"] = Brush("#C4C7C5");
            r["OutlineBrush"] = Brush("#333537");
            r["SuccessBrush"] = Brush("#6DD58C");
            r["SuccessContainerBrush"] = Brush("#0F5223");
            r["WarningBrush"] = Brush("#FFB74D");
            r["WarningContainerBrush"] = Brush("#4A2C00");
            r["ErrorBrush"] = Brush("#F2B8B5");
        }
        else
        {
            r["BgBrush"] = Brush("#F0F4F9");
            r["SurfaceBrush"] = Brush("#FFFFFF");
            r["SurfaceVariantBrush"] = Brush("#E9EEF6");
            r["PrimaryBrush"] = Brush("#0B57D0");
            r["OnPrimaryBrush"] = Brush("#FFFFFF");
            r["PrimaryContainerBrush"] = Brush("#D3E3FD");
            r["OnPrimaryContainerBrush"] = Brush("#041E49");
            r["TextPrimaryBrush"] = Brush("#1F1F1F");
            r["TextSecondaryBrush"] = Brush("#444746");
            r["OutlineBrush"] = Brush("#E0E2EC");
            r["SuccessBrush"] = Brush("#146C2E");
            r["SuccessContainerBrush"] = Brush("#C4EED0");
            r["WarningBrush"] = Brush("#8A5100");
            r["WarningContainerBrush"] = Brush("#FFE0B2");
            r["ErrorBrush"] = Brush("#B3261E");
        }
    }

    private static SolidColorBrush Brush(string hex) =>
        new((System.Windows.Media.Color)System.Windows.Media.ColorConverter.ConvertFromString(hex));
}
