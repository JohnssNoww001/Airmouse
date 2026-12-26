<div align="center">

<img src="design/play-store-512.png" alt="AirMouse Logo" width="112" />

# AirMouse

**Turn your Android phone into a secure, low-latency Wi-Fi remote, precision trackpad, air mouse, keyboard, media controller, virtual Xbox gamepad, and Stream-Deck-style app launcher for Windows 10/11.**

*No Bluetooth. No cloud. Local network only.*

[![Latest Release](https://img.shields.io/github/v/release/JohnssNoww001/Airmouse?label=Release&color=0B57D0)](https://github.com/JohnssNoww001/Airmouse/releases/latest)
[![Platform](https://img.shields.io/badge/Android-9%2B%20(API%2028%2B)-3DDC84?logo=android&logoColor=white)](app/)
[![Receiver](https://img.shields.io/badge/Windows-10%2F11%20(.NET%209)-0078D6?logo=windows&logoColor=white)](receiver/)
[![UI](https://img.shields.io/badge/Material%203-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white)](app/)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

**[Download APK & Windows Receiver (v1.1.0)](https://github.com/JohnssNoww001/Airmouse/releases/latest)**

</div>

---

## Highlights

| Feature | What It Does |
| :--- | :--- |
| **Instant QR Pairing** | Scan the QR code shown in the Windows receiver (powered by Google ML Kit Code Scanner) or enter the 6-digit pairing code manually. Works seamlessly with **PC on Ethernet (LAN) + Phone on Wi-Fi** on the same router. |
| **Precision Touchpad** | Laptop-style multi-touch gestures: 1-finger move/tap/double-tap-and-drag, 2-finger tap (right click), 2-finger vertical & horizontal scroll, 2-finger pinch-to-zoom (`Ctrl+Scroll`), 3-finger tap (middle click), 3-finger swipe up/down (Task View / Show Desktop), 3-finger swipe left/right (`Alt+Tab`), and 4-finger swipe (switch virtual desktops). |
| **Gyroscope Air Mouse** | Smooth pointer steering using your phone's gyroscope with adjustable sensitivity, smoothing filter, deadzone, and one-tap recenter. |
| **Full Keyboard** | Sticky `Ctrl`, `Alt`, `Shift`, `Win/Meta` modifiers, local `Fn` layer (`F1–F12`, `PrtSc`, `Ins`, `Home`, `End`, `PgUp`, `PgDn`), quick shortcut chips, full **Unicode text & emoji** input, and hold-to-repeat for `Backspace`, `Delete`, `Space`, and Arrow keys. |
| **Media Remote & Presenter** | Large tactile controls for Play/Pause, Next/Previous track, Stop, Mute, **hold-to-repeat** Volume Up/Down and Seek Back/Forward, plus Presenter mode (`Next/Prev Slide`, `Start F5`, `End Esc`, Black/White screen). |
| **DESK App Launcher** | Steam Deck / Stream Deck-style grid drawer: pull installed Windows Start Menu apps over encrypted TCP, search and pin favorites, and launch them on your PC with one tap. |
| **Multi-Touch Gamepad** | Dual virtual thumbsticks, D-Pad, ABXY, LB/RB, LT/RT, Back/Start/Xbox buttons exposed as a true **virtual Xbox 360 controller** on Windows via ViGEmBus. |
| **Custom Widget Layouts** | Add, drag to move, resize, and delete custom shortcut, media, or text snippet buttons — persisted locally on your phone. |
| **Two-Way Share & Clipboard** | Drag-and-drop or browse files PC ↔ Phone, Android **Share Sheet** integration, 2-way clipboard sync, and send URLs to open on either device. |
| **Capture, Volume & Power** | Full screenshot (saved + copied + **Save to Phone**), Snipping Tool, Screen Record (start/stop/pause/mic mute), live CoreAudio **Master Volume Slider**, **Screen Peek** live PC preview, and Power Controls (*Lock, Display Off, Sleep, Restart, Shutdown*). |
| **System Tray & Auto-Start** | Redesigned Material 3 sidebar Windows receiver with minimize-to-tray and optional Start with Windows. |
| **In-App Updates** | Built-in GitHub Releases updater in both the Android app (**Settings → Updates**) and Windows receiver (**Updates** button) so users never have to hunt for downloads manually. |
| **Material 3 Customization** | Dynamic color (Material You) on Android 12+, 5 curated Google-style palettes (*Blue, Forest, Coral, Iris, Slate*), Light/Dark/Auto + **Pure Black (AMOLED)** mode, and **6 switchable adaptive app icons** (*Classic, Obsidian, Forest, Coral, Iris, Frost*). |

---

## Security & Network Architecture

AirMouse keeps every keystroke, click, and mouse delta strictly on your local network:

```mermaid
flowchart LR
    Phone["Android App (Wi-Fi)"] -- "UDP 45800\nLAN Discovery" --> PC["Windows Receiver (LAN / Wi-Fi)"]
    Phone <-- "TCP 45801\nECDH P-256 + AES-256-GCM\n(Pairing, Keys, Clicks, DESK)" --> PC
    Phone -- "UDP 45802\nAES-256-GCM + Replay Window\n(Mouse, Air Mouse, Gamepad)" --> PC
```

- **One-time pairing:** Ephemeral ECDH P-256 key exchange + HKDF-SHA256 + HMAC-SHA256 proof bound to a rotating 6-digit code (2-minute TTL, brute-force lockout). Unpaired devices are rejected.
- **Encrypted & authenticated:** All post-handshake TCP and UDP traffic uses **AES-256-GCM** with directional nonces and a 64-packet sliding anti-replay window on UDP.
- **Local network only:** Rejects non-RFC1918/non-link-local IP addresses on both client and server. Automatically filters out VPN/virtual adapters (e.g., Cloudflare WARP, WSL, Docker, VMware) when displaying your PC's LAN IP.
- **Zero stuck keys:** Automatically releases every held key, mouse button, and gamepad axis on disconnect, tab switch, or app background.
- **Safe DESK launching:** App list responses strip filesystem paths (`{ id, name }` only), and `launch_app` only launches shortcuts verified inside the scanned Start Menu catalog.

---

## App Icon & Theme Preview

<div align="center">
  <img src="design/preview.png" alt="AirMouse adaptive icons preview" width="520" />
</div>

---

## Quick Start

### 1. Start the Windows Receiver (PC)
Either download the latest `airmouse-receiver-win-x64` artifact from [GitHub Actions](https://github.com/JohnssNoww001/AirMouse/actions), or run from source:

```powershell
dotnet run --project receiver/src/AirMouse.Receiver/AirMouse.Receiver.csproj
```

Or publish a standalone single-file `.exe`:

```powershell
dotnet publish receiver/src/AirMouse.Receiver/AirMouse.Receiver.csproj `
  -c Release -r win-x64 --self-contained false `
  -p:PublishSingleFile=true -o dist/receiver-win-x64
```

### 2. Allow Windows Firewall (Private Network)
Click **Allow** when Windows Defender Firewall prompts on first launch, or run in an elevated PowerShell:

```powershell
New-NetFirewallRule -DisplayName "AirMouse Discovery (UDP 45800)" -Direction Inbound -Protocol UDP -LocalPort 45800 -Action Allow -Profile Private
New-NetFirewallRule -DisplayName "AirMouse Control (TCP 45801)"   -Direction Inbound -Protocol TCP -LocalPort 45801 -Action Allow -Profile Private
New-NetFirewallRule -DisplayName "AirMouse Input (UDP 45802)"     -Direction Inbound -Protocol UDP -LocalPort 45802 -Action Allow -Profile Private
```

> **Tip:** If your PC uses a VPN (such as Cloudflare WARP), pause it or allow LAN access if pairing times out.

### 3. Optional — Enable Virtual Xbox 360 Gamepad
Mouse, air mouse, keyboard, media remote, presenter, DESK, and custom layouts work with zero drivers.
To enable the **Pad** (virtual Xbox 360 controller) tab, install the free **ViGEmBus** driver once from [ViGEmBus Releases](https://github.com/nefarius/ViGEmBus/releases), then click **Recheck** inside AirMouse Receiver.

### 4. Build & Install the Android App
Open this folder in **Android Studio** (JDK 17+), or build via Gradle wrapper:

```powershell
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

### 5. Pair in Seconds
1. Open **AirMouse** on your phone (connected to the same router/network as your PC).
2. Tap the **Wi-Fi icon** in the top right → **Scan QR code on PC** (or select your PC / enter its LAN IP + 6-digit code).
3. Done — future sessions reconnect automatically.

---

## Project Structure

```text
├── app/                                # Android app (Kotlin, Jetpack Compose, Material 3, minSdk 28)
│   └── src/main/java/com/airmouse/
│       ├── data/                       # AppPrefs (settings, saved PCs, custom widgets, DESK pins)
│       ├── input/                      # GyroController, KeyCodes & combo parser
│       ├── net/                        # ECDH/AES-256-GCM crypto, framing, discovery, client
│       └── ui/
│           ├── components/             # Hold-to-repeat surfaces
│           ├── screens/                # Trackpad, Keyboard, Media/Presenter, Gamepad, Desk, Custom
│           └── theme/                  # Material 3 color presets, AMOLED dark, icon switcher
├── receiver/                           # Windows 10/11 receiver (C# .NET 9)
│   ├── src/AirMouse.Core/              # Shared protocol, crypto, framing, pairing store, replay window
│   ├── src/AirMouse.Receiver/          # WPF Material 3 UI, QR generator, SendInput, ViGEm, app catalog
│   └── tests/AirMouse.Core.Tests/      # xUnit protocol, crypto, replay & LAN tests
├── design/                             # Vector icon source & store previews
└── .github/workflows/build.yml         # CI builds & tests for APK and Windows receiver
```

---

## Running Tests

```powershell
# Receiver protocol, crypto, replay-window, LAN & pairing store tests
dotnet test receiver/tests/AirMouse.Core.Tests/AirMouse.Core.Tests.csproj -c Release

# Android unit tests
.\gradlew.bat testDebugUnitTest
```

---

## License

Released under the [MIT License](LICENSE).
