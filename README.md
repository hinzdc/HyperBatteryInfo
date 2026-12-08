<div align="center">

# Hyper Battery Info

**Advanced Battery Telemetry, Dual Health Analytics, Thermal Profiling & Charging Intelligence for Xiaomi HyperOS**

[![Platform](https://img.shields.io/badge/Platform-Xiaomi%20HyperOS%201%20%7C%202%20%7C%203%20%7C%204-0A84FF?style=for-the-badge)](https://github.com/hinzdc)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(Up%20to%20Android%2017)-30D158?style=for-the-badge)](https://developer.android.com)
[![Xposed](https://img.shields.io/badge/Xposed%20%2F%20LSPosed-Supported-7C3AED?style=for-the-badge)](https://github.com/LSPosed/LSPosed)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge)](LICENSE)

🌐 **Language / Bahasa:** [**English**](README.md) | [**Bahasa Indonesia**](README-ID.md)

<br />

<img src="Preview/com.sargaverse.hyperbatteryinfo.preview.jpg" alt="Hyper Battery Info Preview" width="320" />

</div>

---

## Overview

**Hyper Battery Info** is a native-styled battery analytics application and Xposed/LSPosed module engineered specifically for **Xiaomi HyperOS (HyperOS 1, 2, 3, and 4)**.

It bridges the gap between Xiaomi's calibrated system battery health and raw hardware telemetry from the kernel (`sysfs`), fuel gauge IC / Battery Management System (`bms`), and SoC thermal zones—presenting real-time metrics, continuous historical charts, and hardware diagnostics in a clean, minimal HyperOS interface.

---

## Key Features

### 1. Dual Telemetry Battery Health Architecture
Unlike conventional battery apps that rely on a single estimation formula, **Hyper Battery Info** provides full transparency by separating three distinct hardware and system health sources:
- **Primary Battery Health (HyperOS System Health):** Reads Xiaomi's official anti-aging calibrated battery health percentage (`soh_new` / `ui_soh` via `mi_bms` and Xiaomi's `BatteryHealthService`), matching **100%** with *Settings → Battery → Battery Protection → Battery Information*.
- **Hardware BMS SOH:** Displays the raw State of Health directly from the fuel gauge chip (`/sys/class/power_supply/bms/soh`, e.g., TI BQ28Z610 / NFG1000A).
- **Capacity Retention Ratio (`FCC / Design Capacity`):** Computes the physical full charge capacity (`charge_full`) against the factory design capacity (`charge_full_design`) in `mAh`.
- **Transparent Fallback:** Automatically falls back to *Hardware BMS SOH* with an explicit source badge if the proprietary HyperOS System Health node is unavailable on a specific device.

### 2. Native HyperOS Security Center Integration (Xposed / LSPosed)
- Hooks directly into `com.miui.securitycenter` and `com.miui.powerkeeper` to enhance the native **Battery Protection / Battery Information** page.
- Injects live **Battery Capacity (`FCC / Design Capacity`)** details right below the first-use date row and synchronizes **Number of Charges Today** via `BatteryStatsProvider` (`content://com.sargaverse.hyperbatteryinfo.provider`) so Security Center always matches `Sessions Today` in Charging History.

### 3. Centralized `BatteryTelemetryService` & `TelemetryJobService`
- Operates independently of `Activity` lifecycle transitions via a low-overhead, Android 14–16 compliant Foreground Service (`specialUse` with silent `IMPORTANCE_MIN` notification and automatic fallback) paired with a persisted 15-minute `TelemetryJobService` (`JobScheduler`) that keeps recording snapshots even when the app is closed or after a reboot.
- **Adaptive Sampling Engine:**
  - **Active UI Mode (1000 ms):** Offloads sysfs/BMS reads to a background executor (`sBgExecutor`) for smooth scrolling while delivering real-time 1-second updates for Battery/CPU/GPU Temperatures, Charging Power (`W`), Voltage (`V`), and Current (`mA`).
  - **Background Mode (Event-Driven + 15s/30s):** Persists charging sessions (with negative-delta & unplug-debounce filtering), discharge curves, and thermal history continuously with minimal battery impact.

### 4. High-Precision Continuous Chart Engine (`BatteryChartView`)
- **Proportional Time-Scaled X-Axis:** Plots every sample at its true 64-bit timestamp with an adaptive tick generator (5–7 non-overlapping labels formatted as `HH:mm` for $\le 24\text{h}$ and `dd/MM` for $\ge 7\text{d}$, including `30D` and `90D`).
- **Seamless Continuity & Series Separation:**
  - Cleanly separates **Discharging**, **Charging**, and **Projection** series while preserving user-configurable **Chart Line Thickness** (`1.8 dp`, `2.0 dp`, `2.2 dp`, `2.5 dp`) and centered capsule/dashed legends.
  - Uses SQLite `MAX(timestamp)` bucket alignment and left-boundary intersection anchoring so switching between `6H`, `12H`, `20H`, `24H`, `7D`, `30D`, and `90D` never breaks or drops curve segments.
- **Smooth Scroll & Interactive Touch Scrubbing:** Touch-slop gesture arbitration passes vertical swipes directly to the parent `ScrollView`, while horizontal drags scrub across exact timestamped values via a floating pill badge.

### 5. Seven Comprehensive Analytical Submenus
1. **Battery Overview (*Ringkasan Baterai*):** Complete real-time telemetry, Dual Telemetry health breakdown, design vs. estimated full capacity, capacity loss, cycle count, cell technology, and serial number.
2. **Charging History (*Riwayat Pengisian Daya*):** Dual-series Charging Power (`W`) & Battery Temperature (`°C`) curves, charging speed classification (*Standard / Fast / Turbo Charging*), and recorded session logs.
3. **Consumption Analysis (*Analisis Konsumsi*):** Battery level history & 3-hour future drain projection, daily average drain rate (`% / day`), screen-on drain rate (`% / hour`), and estimated remaining SOT.
4. **Health & Degradation (*Kesehatan & Degradasi*):** Long-term health retention trend (`24H`, `7D`, `30D`, `90D`), cycle aging metrics, and warranty target comparison.
5. **Thermal Analysis (*Analisis Termal*):** Real-time Battery vs. CPU temperature curves, live GPU temperature, daily min/max/average thermal statistics, and thermal throttling risk evaluation.
6. **Battery Diagnostics (*Diagnostik Baterai*):** Automated 6-point hardware health check evaluating capacity retention, internal resistance, voltage stability, thermal safety, cycle wear, and charging efficiency.
7. **Data Export (*Ekspor Data*):** One-tap export of complete historical telemetry and diagnostic reports to **CSV** or **JSON** with native Android *Share Sheet* support.

### 6. Native HyperOS Aesthetics & Adaptive Theme
- **Automatic Light & Dark Mode:** Dynamically adapts all backgrounds, cards, typography, status bar icons, and chart palettes to the system theme without restarting the activity.
- **Precision Geometric Vector Icons:** All 12 dashboard and submenu icons are crafted on a unified `24x24` coordinate grid with symmetric geometry and consistent `2.0dp` rounded strokes.
- **Edge-to-Edge Safe Area Insets:** Custom `SafeAreaLayout` ensures clean spacing around display cutouts (punch-holes) and gesture navigation bars.

---

## Project Structure

```text
BatteryInfoX/
├── AndroidManifest.xml                  # App manifest, permissions, Xposed metadata & ForegroundService
├── assets/
│   └── xposed_init                      # Xposed module entry point (com.sargaverse.hyperbatteryinfo.HookEntry)
├── build.sh                             # Standalone build script (AAPT2 + javac + D8 + Zipalign + Apksigner)
├── README.md                            # Documentation (English)
├── README-ID.md                         # Dokumentasi (Bahasa Indonesia)
├── res/
│   ├── drawable/                        # 16 precision VectorDrawable XMLs (metric badges, menu icons, UI)
│   ├── values/                          # Localized strings, color tokens, styles & xposed_scope array
│   └── xml/                             # FileProvider paths for CSV/JSON report sharing
├── riwayat/                             # Action/change logs & timestamped APK build backups
├── stubs/                               # Lightweight Xposed API stubs (de.robv.android.xposed.*)
└── src/com/sargaverse/hyperbatteryinfo/
    ├── HookEntry.java                   # Xposed hooks for Xiaomi Security Center & PowerKeeper
    ├── compat/
    │   └── HyperOSCompat.java           # HyperOS 1/2/3/4 version detection & system property reader
    ├── data/
    │   ├── BatteryDataRepository.java   # Kernel sysfs, BMS, BatteryManager, SoC thermal & Dual Telemetry
    │   ├── BatteryDataEngine.java       # Battery data compatibility engine
    │   ├── BatteryDiagnosticsEngine.java# 6-point automated hardware diagnostics engine
    │   ├── BatteryStatsProvider.java    # Exported ContentProvider syncing charges_today to Security Center
    │   └── db/
    │       └── BatteryDatabase.java     # SQLite persistence & peak-preserving bucket aggregation
    ├── export/
    │   └── DataExportManager.java       # CSV & JSON report generator and FileProvider integration
    ├── monitor/
    │   ├── BatteryTelemetryService.java # Centralized persistent telemetry ForegroundService
    │   ├── TelemetryJobService.java     # Persisted 15-minute JobService for background snapshot continuity
    │   ├── BatteryMonitorEngine.java    # Adaptive sampling loop & charging session tracker
    │   └── BatteryEventReceiver.java    # Boot & power connection BroadcastReceiver
    └── ui/
        ├── DashboardActivity.java       # Main dashboard & 7 analytical subpages controller
        ├── SafeAreaLayout.java          # Edge-to-edge cutout & navigation bar inset container
        ├── WindowInsetsManager.java     # Window insets helper
        ├── theme/
        │   └── ThemeManager.java        # Dynamic Light/Dark mode design tokens
        └── view/
            ├── BatteryChartView.java    # Custom time-proportional analytical chart view
            └── RoundedProgressBar.java  # Pill-shaped battery health progress indicator
```

---

## Requirements

- **Device:** Xiaomi, Redmi, or POCO device running **Xiaomi HyperOS 1, 2, 3, or 4** (Android 8.0 – Android 17).
- **Root Access (Recommended):** KernelSU, Magisk, or APatch for direct kernel `/sys/class/power_supply/bms/` and `/sys/class/thermal/` access.
- **Xposed Framework (Optional):** LSPosed (Zygisk / Riru) to enable native UI injection inside Xiaomi Security Center.

---

## Building from Source

This project includes fast, self-contained build scripts that compile resources, Java sources, and DEX bytecode without requiring a heavy Gradle daemon.

### Prerequisites
- Android SDK Platform (`android-35/android.jar`)
- Android SDK Build-Tools (`d8`, `apksigner`)
- `aapt2`, `javac` (JDK 17+), and `python3` (used for APK packaging and 4-byte `resources.arsc` alignment)

### macOS / Linux

```bash
# 1. Clone the repository
git clone https://github.com/hinzdc/HyperBatteryInfo.git
cd HyperBatteryInfo

# 2. Run the build script
bash build.sh

# 3. Install via ADB
adb install -r build/HyperBatteryInfo-v*.apk
```

### Termux (Android, on-device)

```bash
# Run the Termux-specific build script
bash build-termux.sh

# Install directly with root
su -c "pm install -r build/HyperBatteryInfo-v*.apk"
```

### Windows (Command Prompt)

```bat
REM Run the Windows build script
build.bat

REM Install via ADB
adb install -r build\HyperBatteryInfo-v*.apk
```

---

## Xposed / LSPosed Setup

1. Install `HyperBatteryInfo.apk` on your device.
2. Open **LSPosed Manager** and enable the **Hyper Battery Info** module.
3. Ensure the following target scopes are selected:
   - **System Framework** (`android`)
   - **Security** (`com.miui.securitycenter`)
   - **Battery and performance** (`com.miui.powerkeeper`)
   - **Settings** (`com.android.settings`)
4. Reboot your device (or force-stop the target apps) to activate the native Battery Protection hooks.

---

## Data Privacy & Integrity

- **100% Offline & Local:** All telemetry snapshots, charging sessions, and diagnostic logs are stored locally in the app's private SQLite database (`hyper_battery_info.db`). No network permissions are requested or used.
- **Zero Fabricated Metrics:** Every displayed metric is backed by real hardware/system sensors with explicit source attribution and validation status.

---

## License

This project is licensed under the **GNU General Public License v3.0**. See the [LICENSE](LICENSE) file for details.
