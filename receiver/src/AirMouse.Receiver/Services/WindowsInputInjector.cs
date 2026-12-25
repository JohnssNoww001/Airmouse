using System.Runtime.InteropServices;
using AirMouse.Core;

namespace AirMouse.Receiver.Services;

/// <summary>
/// Performs low-level Windows input injection via SendInput and tracks every pressed
/// key/button so nothing is ever left stuck on disconnect.
/// </summary>
public sealed class WindowsInputInjector
{
    private readonly object _stateLock = new();
    private readonly HashSet<ushort> _heldKeys = new();
    private readonly HashSet<string> _heldMouseButtons = new(StringComparer.OrdinalIgnoreCase);

    private float _subDx;
    private float _subDy;
    private float _subScrollX;
    private float _subScrollY;

    // Media / presenter logical command -> Windows Virtual Key code
    private static readonly Dictionary<string, ushort> CommandKeyMap = new(StringComparer.OrdinalIgnoreCase)
    {
        ["play_pause"] = 0xB3, // VK_MEDIA_PLAY_PAUSE
        ["next_track"] = 0xB0, // VK_MEDIA_NEXT_TRACK
        ["prev_track"] = 0xB1, // VK_MEDIA_PREV_TRACK
        ["stop"]       = 0xB2, // VK_MEDIA_STOP
        ["vol_up"]     = 0xAF, // VK_VOLUME_UP
        ["vol_down"]   = 0xAE, // VK_VOLUME_DOWN
        ["mute"]       = 0xAD, // VK_VOLUME_MUTE
        ["next_slide"] = 0x27, // VK_RIGHT
        ["prev_slide"] = 0x25, // VK_LEFT
        ["start_show"] = 0x74, // VK_F5
        ["end_show"]   = 0x1B, // VK_ESCAPE
        ["black_screen"] = 0x42, // 'B' (PowerPoint/Keynote black screen)
        ["white_screen"] = 0x57, // 'W'
        ["page_up"]    = 0x21,
        ["page_down"]  = 0x22,
        ["home"]       = 0x24,
        ["end"]        = 0x23,
    };

    // Logical key names -> Windows VK code
    private static readonly Dictionary<string, ushort> NamedKeyMap = new(StringComparer.OrdinalIgnoreCase)
    {
        ["backspace"] = 0x08, ["tab"] = 0x09, ["enter"] = 0x0D, ["shift"] = 0x10,
        ["ctrl"] = 0x11, ["alt"] = 0x12, ["pause"] = 0x13, ["capslock"] = 0x14,
        ["esc"] = 0x1B, ["escape"] = 0x1B, ["space"] = 0x20, ["pageup"] = 0x21,
        ["pagedown"] = 0x22, ["end"] = 0x23, ["home"] = 0x24,
        ["left"] = 0x25, ["up"] = 0x26, ["right"] = 0x27, ["down"] = 0x28,
        ["printscreen"] = 0x2C, ["insert"] = 0x2D, ["delete"] = 0x2E,
        ["meta"] = 0x5B, ["lwin"] = 0x5B, ["rwin"] = 0x5C, ["apps"] = 0x5D,
        ["lshift"] = 0xA0, ["rshift"] = 0xA1, ["lctrl"] = 0xA2, ["rctrl"] = 0xA3,
        ["lalt"] = 0xA4, ["ralt"] = 0xA5,
        ["f1"] = 0x70, ["f2"] = 0x71, ["f3"] = 0x72, ["f4"] = 0x73,
        ["f5"] = 0x74, ["f6"] = 0x75, ["f7"] = 0x76, ["f8"] = 0x77,
        ["f9"] = 0x78, ["f10"] = 0x79, ["f11"] = 0x7A, ["f12"] = 0x7B,
        ["semicolon"] = 0xBA, ["equals"] = 0xBB, ["comma"] = 0xBC, ["minus"] = 0xBD,
        ["period"] = 0xBE, ["slash"] = 0xBF, ["backtick"] = 0xC0,
        ["lbracket"] = 0xDB, ["backslash"] = 0xDC, ["rbracket"] = 0xDD, ["quote"] = 0xDE,
        [";"] = 0xBA, ["="] = 0xBB, [","] = 0xBC, ["-"] = 0xBD,
        ["."] = 0xBE, ["/"] = 0xBF, ["`"] = 0xC0,
        ["["] = 0xDB, ["\\"] = 0xDC, ["]"] = 0xDD, ["'"] = 0xDE,
    };

    public void MoveMouse(float dx, float dy)
    {
        int ix, iy;
        lock (_stateLock)
        {
            _subDx += dx;
            _subDy += dy;
            ix = (int)_subDx;
            iy = (int)_subDy;
            _subDx -= ix;
            _subDy -= iy;
        }
        if (ix == 0 && iy == 0) return;

        var input = new INPUT
        {
            type = INPUT_MOUSE,
            u = new InputUnion
            {
                mi = new MOUSEINPUT { dx = ix, dy = iy, dwFlags = MOUSEEVENTF_MOVE }
            }
        };
        SendInput(1, new[] { input }, Marshal.SizeOf<INPUT>());
    }

    public void Scroll(float scrollX, float scrollY)
    {
        int sx, sy;
        lock (_stateLock)
        {
            _subScrollX += scrollX * 120f;
            _subScrollY += scrollY * 120f;
            sx = (int)_subScrollX;
            sy = (int)_subScrollY;
            _subScrollX -= sx;
            _subScrollY -= sy;
        }

        var inputs = new List<INPUT>(2);
        if (sy != 0)
        {
            inputs.Add(new INPUT
            {
                type = INPUT_MOUSE,
                u = new InputUnion
                {
                    mi = new MOUSEINPUT { mouseData = unchecked((uint)sy), dwFlags = MOUSEEVENTF_WHEEL }
                }
            });
        }
        if (sx != 0)
        {
            inputs.Add(new INPUT
            {
                type = INPUT_MOUSE,
                u = new InputUnion
                {
                    mi = new MOUSEINPUT { mouseData = unchecked((uint)sx), dwFlags = MOUSEEVENTF_HWHEEL }
                }
            });
        }
        if (inputs.Count > 0)
            SendInput((uint)inputs.Count, inputs.ToArray(), Marshal.SizeOf<INPUT>());
    }

    public void MouseButton(string button, string action)
    {
        var (downFlag, upFlag) = button.ToLowerInvariant() switch
        {
            "right" => (MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP),
            "middle" => (MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP),
            _ => (MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP)
        };
        var normalized = button.ToLowerInvariant();

        switch (action.ToLowerInvariant())
        {
            case "down":
                lock (_stateLock) _heldMouseButtons.Add(normalized);
                SendMouseFlag(downFlag);
                break;
            case "up":
                lock (_stateLock) _heldMouseButtons.Remove(normalized);
                SendMouseFlag(upFlag);
                break;
            case "double_click":
                SendMouseFlag(downFlag, upFlag, downFlag, upFlag);
                break;
            default: // click
                SendMouseFlag(downFlag, upFlag);
                break;
        }
    }

    public void KeyEvent(int? keyCode, string? keyName, bool? down, int[]? modifiers)
    {
        var vk = ResolveVk(keyCode, keyName);
        if (vk == 0) return;

        // Combo tap (modifiers + key)
        if (modifiers is { Length: > 0 } && down is null)
        {
            var inputs = new List<INPUT>();
            foreach (var mod in modifiers)
                inputs.Add(CreateKeyInput((ushort)mod, isUp: false));
            inputs.Add(CreateKeyInput(vk, isUp: false));
            inputs.Add(CreateKeyInput(vk, isUp: true));
            for (var i = modifiers.Length - 1; i >= 0; i--)
                inputs.Add(CreateKeyInput((ushort)modifiers[i], isUp: true));
            SendInput((uint)inputs.Count, inputs.ToArray(), Marshal.SizeOf<INPUT>());
            return;
        }

        if (down is true)
        {
            lock (_stateLock) _heldKeys.Add(vk);
            SendInput(1, new[] { CreateKeyInput(vk, isUp: false) }, Marshal.SizeOf<INPUT>());
        }
        else if (down is false)
        {
            lock (_stateLock) _heldKeys.Remove(vk);
            SendInput(1, new[] { CreateKeyInput(vk, isUp: true) }, Marshal.SizeOf<INPUT>());
        }
        else
        {
            SendInput(2, new[] { CreateKeyInput(vk, isUp: false), CreateKeyInput(vk, isUp: true) }, Marshal.SizeOf<INPUT>());
        }
    }

    public void TypeUnicode(string text)
    {
        if (string.IsNullOrEmpty(text)) return;
        var inputs = new List<INPUT>(text.Length * 2);
        foreach (var ch in text)
        {
            if (ch == '\r') continue;
            if (ch == '\n')
            {
                inputs.Add(CreateKeyInput(0x0D, isUp: false));
                inputs.Add(CreateKeyInput(0x0D, isUp: true));
                continue;
            }
            if (ch == '\t')
            {
                inputs.Add(CreateKeyInput(0x09, isUp: false));
                inputs.Add(CreateKeyInput(0x09, isUp: true));
                continue;
            }
            inputs.Add(new INPUT
            {
                type = INPUT_KEYBOARD,
                u = new InputUnion
                {
                    ki = new KEYBDINPUT { wVk = 0, wScan = ch, dwFlags = KEYEVENTF_UNICODE }
                }
            });
            inputs.Add(new INPUT
            {
                type = INPUT_KEYBOARD,
                u = new InputUnion
                {
                    ki = new KEYBDINPUT { wVk = 0, wScan = ch, dwFlags = KEYEVENTF_UNICODE | KEYEVENTF_KEYUP }
                }
            });
        }
        if (inputs.Count > 0)
            SendInput((uint)inputs.Count, inputs.ToArray(), Marshal.SizeOf<INPUT>());
    }

    public void ExecuteCommand(string command)
    {
        if (string.Equals(command, "start_from_current", StringComparison.OrdinalIgnoreCase))
        {
            // Shift + F5
            KeyEvent(0x74, null, null, new[] { 0x10 });
            return;
        }
        if (CommandKeyMap.TryGetValue(command, out var vk))
            SendInput(2, new[] { CreateKeyInput(vk, isUp: false), CreateKeyInput(vk, isUp: true) }, Marshal.SizeOf<INPUT>());
    }

    /// <summary>Releases every held mouse button and keyboard key immediately.</summary>
    public void ReleaseAll()
    {
        ushort[] keys;
        string[] buttons;
        lock (_stateLock)
        {
            keys = _heldKeys.ToArray();
            _heldKeys.Clear();
            buttons = _heldMouseButtons.ToArray();
            _heldMouseButtons.Clear();
            _subDx = _subDy = _subScrollX = _subScrollY = 0;
        }

        var inputs = new List<INPUT>(keys.Length + buttons.Length);
        foreach (var k in keys)
            inputs.Add(CreateKeyInput(k, isUp: true));
        foreach (var b in buttons)
        {
            var flag = b switch
            {
                "right" => MOUSEEVENTF_RIGHTUP,
                "middle" => MOUSEEVENTF_MIDDLEUP,
                _ => MOUSEEVENTF_LEFTUP
            };
            inputs.Add(new INPUT
            {
                type = INPUT_MOUSE,
                u = new InputUnion { mi = new MOUSEINPUT { dwFlags = flag } }
            });
        }
        if (inputs.Count > 0)
            SendInput((uint)inputs.Count, inputs.ToArray(), Marshal.SizeOf<INPUT>());
    }

    private static ushort ResolveVk(int? keyCode, string? keyName)
    {
        if (keyCode is > 0 and <= 0xFF)
            return (ushort)keyCode.Value;
        if (string.IsNullOrWhiteSpace(keyName)) return 0;
        if (NamedKeyMap.TryGetValue(keyName, out var vk)) return vk;
        if (keyName.Length == 1)
        {
            var ch = char.ToUpperInvariant(keyName[0]);
            if (ch is >= 'A' and <= 'Z' or >= '0' and <= '9')
                return ch;
        }
        return 0;
    }

    private static bool IsExtendedKey(ushort vk) => vk is
        0x21 or 0x22 or 0x23 or 0x24 or // PageUp, PageDown, End, Home
        0x25 or 0x26 or 0x27 or 0x28 or // Arrows
        0x2D or 0x2E or                 // Insert, Delete
        0x5B or 0x5C or 0x5D or         // LWin, RWin, Apps
        0xA3 or 0xA5 or                 // RCtrl, RAlt
        0xAD or 0xAE or 0xAF or 0xB0 or 0xB1 or 0xB2 or 0xB3; // Media keys

    private static INPUT CreateKeyInput(ushort vk, bool isUp)
    {
        uint flags = isUp ? KEYEVENTF_KEYUP : 0;
        if (IsExtendedKey(vk)) flags |= KEYEVENTF_EXTENDEDKEY;
        return new INPUT
        {
            type = INPUT_KEYBOARD,
            u = new InputUnion { ki = new KEYBDINPUT { wVk = vk, dwFlags = flags } }
        };
    }

    private static void SendMouseFlag(params uint[] flags)
    {
        var inputs = new INPUT[flags.Length];
        for (var i = 0; i < flags.Length; i++)
        {
            inputs[i] = new INPUT
            {
                type = INPUT_MOUSE,
                u = new InputUnion { mi = new MOUSEINPUT { dwFlags = flags[i] } }
            };
        }
        SendInput((uint)inputs.Length, inputs, Marshal.SizeOf<INPUT>());
    }

    private const uint INPUT_MOUSE = 0;
    private const uint INPUT_KEYBOARD = 1;

    private const uint MOUSEEVENTF_MOVE = 0x0001;
    private const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
    private const uint MOUSEEVENTF_LEFTUP = 0x0004;
    private const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
    private const uint MOUSEEVENTF_RIGHTUP = 0x0010;
    private const uint MOUSEEVENTF_MIDDLEDOWN = 0x0020;
    private const uint MOUSEEVENTF_MIDDLEUP = 0x0040;
    private const uint MOUSEEVENTF_WHEEL = 0x0800;
    private const uint MOUSEEVENTF_HWHEEL = 0x1000;

    private const uint KEYEVENTF_EXTENDEDKEY = 0x0001;
    private const uint KEYEVENTF_KEYUP = 0x0002;
    private const uint KEYEVENTF_UNICODE = 0x0004;

    [DllImport("user32.dll", SetLastError = true)]
    private static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

    [StructLayout(LayoutKind.Sequential)]
    private struct INPUT
    {
        public uint type;
        public InputUnion u;
    }

    [StructLayout(LayoutKind.Explicit)]
    private struct InputUnion
    {
        [FieldOffset(0)] public MOUSEINPUT mi;
        [FieldOffset(0)] public KEYBDINPUT ki;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct MOUSEINPUT
    {
        public int dx;
        public int dy;
        public uint mouseData;
        public uint dwFlags;
        public uint time;
        public nint dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct KEYBDINPUT
    {
        public ushort wVk;
        public ushort wScan;
        public uint dwFlags;
        public uint time;
        public nint dwExtraInfo;
    }
}
