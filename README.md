# BluePaper

[![CI](https://github.com/Avicennasis/BluePaper/actions/workflows/test.yml/badge.svg)](https://github.com/Avicennasis/BluePaper/actions/workflows/test.yml)
[![OpenSSF Scorecard](https://api.securityscorecards.dev/projects/github.com/Avicennasis/BluePaper/badge)](https://scorecard.dev/viewer/?uri=github.com/Avicennasis/BluePaper)
[![Release](https://img.shields.io/github/v/release/Avicennasis/BluePaper?display_name=tag)](https://github.com/Avicennasis/BluePaper/releases)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](https://opensource.org/licenses/MIT)
[![PRs welcome](https://img.shields.io/badge/PRs-welcome-brightgreen.svg)](CONTRIBUTING.md)

Cross-platform Bluetooth label printer app built with Kotlin Multiplatform and Compose Multiplatform.

**Quick start (Linux)**:
```bash
sudo apt install openjdk-17-jdk
git clone https://github.com/avicennasis/BluePaper.git && cd BluePaper
./gradlew :desktopApp:run
```

## Features

- **8 Niimbot printer models** — D11, D11-H, D101, D110, D110-M, B1, B18, B21
- **Three-panel editor** — Pro-tool layout: toolbox, interactive canvas, properties panel
- **Element-based design** — Text, image, and barcode elements with click-to-select, drag-to-move, resize handles
- **16 barcode formats** — QR Code, PDF417, Data Matrix, Aztec, MaxiCode, Code 128/39/93, EAN-13/8, UPC-A/E, Codabar, ITF, RSS
- **13 data standards** — vCard, URL, WiFi, MeCard, SMS, Email, Phone, Geo, AAMVA, GS1-128, GS1 DataMatrix, HIBC
- **Structured barcode data** — Categorized format picker, structured field entry, auto-encoding per standard
- **QR error correction** — L/M/Q/H levels with auto-fix validation for EAN/UPC check digits
- **9 bundled fonts** — Sans-serif, serif, monospace, and display families with preview-in-picker
- **6 label templates** — Simple Text, Two-Line, Image+Caption, Centered Image, Price Tag, Inventory
- **Undo/redo** — Snapshot-based with Ctrl+Z / Ctrl+Shift+Z keyboard shortcuts
- **Dark/Light/System theme** — Material3 with expanded color schemes, persisted preference
- **Image import** — Load PNG/JPG/BMP, auto-fitted to the label, with position, scale, rotate, flip controls
- **Live preview** — Tabbed Design preview + monochrome Print Preview showing exact printer output
- **Device rotation** — Automatic per-model rotation (D-series: -90, B-series: 0)
- **Save/load** — Label designs saved as `.bpl` JSON files (v2 format with v1 migration)
- **Print settings** — Density (1-5), copies (1-10), label size selection
- **Snap-to-grid** — 8px grid with optional overlay, Alt to temporarily disable
- **Keyboard shortcuts** — Arrow keys nudge 1px (Shift+Arrow = 10px), Delete removes element

## Supported Platforms

| Platform | UI | BLE Printing | Notes |
|----------|-----|--------------|-------|
| Android | Full | Full | Kable BLE, requires Android 8.0+ |
| macOS | Full | Full | Kable BLE (CoreBluetooth) |
| Linux | Full | Full | BlueZ D-Bus (requires BlueZ 5.x) |
| Windows | Full | Not yet | Kable lacks WinRT support |
| iOS | Full | Planned | Kable ready, needs UI integration |

**Workaround for Windows**: Design labels on desktop, then transfer the `.bpl` file to an Android device for printing.

## Supported Printers

| Model | DPI | Protocol | Max Width |
|-------|-----|----------|-----------|
| D11 | 203 | V1 | 240px |
| D11-H | 300 | V1 | 240px |
| D101 | 203 | V1 | 240px |
| D110 | 203 | V1 | 240px |
| D110-M | 203 | V4 (auto-detected, V1 fallback) | 96-dot head |
| B1 | 203 | V2 | 384px |
| B18 | 203 | V2 | 384px |
| B21 | 203 | V2 | 384px |
| YXWL Y813BT (4x6 in shipping labels) | 203 | TSPL (desktop only) | 788 x 1202 dots |

## Architecture

```
Label Elements → Compose Canvas → ImageBitmap.readPixels() → MonochromeEncoder
→ packed 1-bit rows → PrinterClient.print() → CommandBuilder → NiimbotPackets
→ BleTransport.sendCommand() / writeRaw() → Kable → BLE GATT → Printer
```

## Installation (Linux)

### Prerequisites

```bash
# Ubuntu/Debian
sudo apt install openjdk-17-jdk

# Fedora
sudo dnf install java-17-openjdk-devel

# Arch
sudo pacman -S jdk17-openjdk

# Verify
java -version  # Should show 17.x
```

### Run the Desktop App (UI only)

```bash
git clone https://github.com/avicennasis/BluePaper.git
cd BluePaper
./gradlew :desktopApp:run
```

First run downloads Gradle and dependencies (~500MB). Subsequent runs are fast.

**Linux BLE requirements:**
- BlueZ 5.x (pre-installed on most distros)
- D-Bus system bus access
- User must be in `bluetooth` group: `sudo usermod -aG bluetooth $USER` (then re-login)
- Python 3 with [Bleak](https://github.com/hbldh/bleak): `pip install bleak` — the desktop app talks to the printer through a small Python bridge
- Printers already paired in your system Bluetooth settings are listed as soon as the scanner opens

**USB:** plug the printer in with USB-C. It appears as a serial port (e.g. `/dev/ttyACM0`) and is
listed as "D110_M (USB)". On Linux your user needs the `dialout` group. Only printers with a known
USB chip id are probed (currently the D110_M's `3513:0001`).

**Y813BT (TSPL):** listed over Bluetooth LE as "Y813BT-…_LE" (no pairing needed) and, when plugged
in, as "Y813BT (USB)". USB printing writes straight to `/dev/usb/lpN`, not through CUPS, so your
user needs the `lp` group: `sudo usermod -aG lp $USER`, then log in again. Desktop only: Android
and iOS list Niimbot printers only. The printer can't report paper-out or an open lid, so the app
can only say a job was *sent*. A 4x6 label takes well under a second over USB and about 30 s over
Bluetooth. Notes: [docs/hardware/yxwl-y813bt.md](docs/hardware/yxwl-y813bt.md).

Hardware notes, including the D110_M's protocol and RFID behaviour: [docs/hardware/niimbot-d110m.md](docs/hardware/niimbot-d110m.md).

### Print via Android

For Bluetooth printing, build and install the Android APK:

```bash
# Build debug APK
./gradlew :androidApp:assembleDebug

# APK location
ls -la androidApp/build/outputs/apk/debug/androidApp-debug.apk

# Install via ADB (if device connected)
adb install androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

**Android requirements**:
- Android 8.0+ (API 26)
- Bluetooth LE support
- Location permission (required for BLE scanning on Android 8-11)
- Bluetooth permissions (Android 12+)

The app requests permissions on first launch with rationale dialogs.

### Development Setup

```bash
# Run all tests
./gradlew :shared:desktopTest

# Bluetooth bridge tests (no Bleak needed)
python3 -B -m unittest discover -s shared/src/desktopTest/python -v

# Run with debug output
./gradlew :desktopApp:run --info

# Clean build
./gradlew clean :desktopApp:run

# Check compilation without running
./gradlew :shared:compileKotlinDesktop
```

### Troubleshooting

| Issue | Fix |
|-------|-----|
| `JAVA_HOME not set` | `export JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64` |
| Gradle download fails | Check internet, retry — Gradle wrapper handles versioning |
| App won't start | Ensure X11/Wayland display is available |
| Fonts look wrong | Install `fonts-noto` for full Unicode coverage |
| BLE scan finds nothing | Ensure BlueZ is running: `systemctl status bluetooth` |
| Printer not listed | Pair it in system Bluetooth settings (it then appears on open), or tap Scan |
| "Printer couldn't update the label roll's RFID tag" | The roll's RFID tag says all its labels are used; load another roll |
| "The printer can't read the label roll's RFID tag" | The printer won't print without a readable NIIMBOT roll tag (it would feed a blank label) |
| D-Bus permission denied | Add user to bluetooth group, re-login |

## Building

```bash
# Run tests
./gradlew :shared:desktopTest

# Run desktop app
./gradlew :desktopApp:run

# Build Android APK
./gradlew :androidApp:assembleDebug

# Compile Android (no device needed)
./gradlew :shared:compileDebugKotlinAndroid
```

## Project Structure

```
shared/src/commonMain/     — Protocol, BLE interfaces, image processing, UI (all platforms)
shared/src/androidMain/    — Kable BLE scanner + transport
shared/src/desktopMain/    — JFileChooser image/file pickers, theme persistence
shared/src/iosMain/        — Stubs (planned)
androidApp/                — Android entry point
desktopApp/                — Desktop entry point
```

## License

MIT
