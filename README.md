<div align="center">

# Hyper Battery Info

**Advanced Battery Telemetry, Dual Health Analytics, Thermal Profiling & Charging Intelligence for Xiaomi HyperOS**

[![Publisher](https://img.shields.io/badge/Publisher-SARGAVERSE-111827?style=for-the-badge)](https://github.com/hinzdc/HyperBatteryInfo)
[![Version](https://img.shields.io/badge/Version-v2.1.0-0A84FF?style=for-the-badge)](https://github.com/hinzdc/HyperBatteryInfo/releases/tag/v2.1.0)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(Tested%20on%20Android%2017)-30D158?style=for-the-badge)](https://developer.android.com)
[![Xposed](https://img.shields.io/badge/Xposed%20%2F%20LSPosed%20%2F%20Vector-Optional%20Integration-7C3AED?style=for-the-badge)](https://github.com/LSPosed/LSPosed)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge)](LICENSE)

🌐 **Language / Bahasa:** [**English**](README.md) | [**Bahasa Indonesia**](README-ID.md)

<br />

<p align="center">
  <a href="Preview/com.sargaverse.hyperbatteryinfo.mainui.jpg"><img src="Preview/com.sargaverse.hyperbatteryinfo.mainui.jpg" alt="Hyper Battery Info Main Dashboard Preview" width="220" /></a>
  &nbsp;&nbsp;&nbsp;
  <a href="Preview/com.sargaverse.hyperbatteryinfo.batteryprotection.jpg"><img src="Preview/com.sargaverse.hyperbatteryinfo.batteryprotection.jpg" alt="Hyper Battery Info Battery Protection Preview" width="220" /></a>
</p>
<p align="center">
  <sub><b>Main Dashboard</b> &nbsp;•&nbsp; <b>Security Center — Battery Protection</b></sub>
</p>

</div>

---

## Overview

**Hyper Battery Info** (`com.sargaverse.hyperbatteryinfo`, published by **SARGAVERSE**) is a native-styled battery telemetry application and optional Xposed module built for **Xiaomi HyperOS**.

It separates calibrated HyperOS System Health from raw kernel fuel-gauge / Battery Management System (`bms`) telemetry and SoC thermal sensors, providing real-time metrics, continuous SQLite WAL historical charts, diagnostics, and optional native **HyperOS Security Center Battery Protection** integration.

---

## Supported Platform & Tested Device

- **Target Platform:** Xiaomi, Redmi, and POCO devices running Xiaomi HyperOS (`minSdk 26` / Android 8.0+, `targetSdk 35`).
- **Tested Hardware & ROM (`v2.1.0`):**
  - **Device:** POCO X8 Pro (`klee_global`)
  - **OS:** Android 17 (SDK 37) / HyperOS 4 Global (`OS4.0.3.0.XPJMIXM`)
  - **Root / Xposed Tested With:** KernelSU (`ksud`) and Vector (`zygisk_vector`)

> **Important Compatibility Scope:** The Option A Security Center hook and Battery Protection integration have been validated specifically on **POCO X8 Pro / Android 17 / HyperOS 4 Global**. Universal compatibility across every Xiaomi/HyperOS device or Security Center APK revision is **not** guaranteed without device-specific verification, as HyperOS Security Center uses R8/ProGuard-obfuscated class names that can vary across ROM builds.

---

## Features & Dashboard Modules

### 1. Seven Analytical Dashboard Submenus
1. **Battery Overview:** Real-time telemetry, Dual Telemetry health breakdown (HyperOS System Health, Hardware BMS SOH, Capacity Retention Ratio `FCC / Design Capacity`), cycle count, cell technology, manufacture date, and first-use date.
2. **Charging History:** Dual-series Charging Power (`W`) and Battery Temperature (`°C`) curves, charging speed classification (*Standard / Fast / Turbo Charging*), and charging session records.
3. **Consumption Analysis:** Battery level history, 3-hour drain projection, daily average drain rate (`% / day`), screen-on drain rate (`% / hour`), and estimated remaining SOT.
4. **Health & Degradation:** Long-term health retention trend (`24H`, `7D`, `30D`, `90D`), cycle wear tracking, and warranty target comparison.
5. **Thermal Analysis:** Battery vs. CPU temperature curves, live GPU temperature, min/max/average thermal stats, and throttling risk evaluation.
6. **Battery Diagnostics:** 6-point hardware health check covering capacity retention, internal resistance, voltage stability, thermal safety, cycle wear, and charging efficiency.
7. **Data Export:** Background export of summary, diagnostics, and charging history to **CSV**, **JSON**, or **TXT**.

### 2. Background Telemetry & Performance (`Phase 7.5`)
- **Single-Flight Repository (`BatteryDataRepository`):** Non-blocking Main Thread snapshots (`getQuickNonBlockingBatteryData()`), coalesced background acquisition (`InFlightAcquisition`), and bounded root sysfs execution with timeout isolation.
- **Coordinated Sampling (`BatteryMonitorEngine` & `BatteryTelemetryService`):** Eliminates Main Thread root/database calls, serializes atomic WAL database transactions (`recordTelemetrySampleAtomically`), prevents notification resurrection races (`sNotificationGeneration`), and preserves idempotent charging session tracking across `BatteryEventReceiver` (`goAsync()` watchdog) and 15-minute persisted `TelemetryJobService`.
- **Smooth UI Scrolling:** Fixed-width live values and scroll-aware chart updates prevent list/page stutter.

### 3. First-Run Setup Wizard
- Automatically guides new users through:
  1. **Root Access:** Harmless `su -c id` (`uid=0`) authorization check without assuming a specific root manager.
  2. **Notification Permission:** Android 13+ `POST_NOTIFICATIONS` runtime prompt and settings recovery.
  3. **Optional Xposed Integration:** Live 5-state detection (`NOT_INSTALLED`, `INSTALLED_NOT_ENABLED`, `ENABLED_NO_SCOPE`, `ENABLED_NOT_LOADED`, `ACTIVE_IN_SECURITY_CENTER`) via Security Center runtime heartbeat (`BatteryStatsProvider`), skippable at any time, with safe silent Security Center process stop (does not force-open Security Center UI).
- Accessible anytime from **Settings → Setup & Permissions Wizard**.

---

## Native HyperOS Battery Protection Integration (Option A)

When the optional Xposed module is enabled and scoped to `com.miui.securitycenter`, HBI enhances the native **Security Center → Battery Protection** screen:

- **Live UI Enhancements (`HookEntry` & `protection/*`):**
  - 4-segment Battery Health bar (`HealthSegmentedBarView`) and local UI SOH history chart (`HealthHistoryChartView`).
  - Real-time current (`mA`), voltage (`V`), power (`W`), temperature (`°C`), FCC/Design capacity, and synchronized `charges_today` via `BatteryStatsProvider`.
- **Custom Stop Charging At (`50% – 95%`):**
  - **80% Native Fallback:** Selecting `80%` releases any HBI navigation slot and routes cleanly through Xiaomi's native `ChargeProtectionUtils.p(80)` (`smart_chg[4]` / `0x10`).
  - **Custom Thresholds (`50%–95%`, non-`80%`):** Clears `smart_chg[4]` (`0x10`), writes HBI's `.hbi_nav_slot_owner` marker atomically, programs `smart_chg[1]` (`(limit << 16) | 3`) via `IMiCharge` HAL, and verifies HAL read-back.
  - **Protection Modes (`Mode 0`, `Mode 1`, `Mode 2`):**
    - `Mode 0` (*Charge Fully*): Releases HBI-owned `smart_chg[1]`.
    - `Mode 1` (*Intelligent Charging*): Persists user preference and applies custom cutoff when Xiaomi's controller activates protection; if a HAL write or read-back validation fails in Mode 1, HBI rolls back `smart_chg[1]`, removes its ownership marker, restores `0x10` only when endurance was previously active (without forcing Mode 2), and triggers `SmartChargeProtectManager` re-evaluation.
    - `Mode 2` (*Battery Protection*): Applies and verifies the custom cutoff immediately and recovers across reboots via `SmartChargeProtectManager.o()` + `Settings.System` (`hbi_charge_limit`) / backup preferences.
- **Native Safety Overrides & Conflict Prevention:**
  - `HighTempProtectManager` (`f`), `CameraHandleProtectManager` (`c`), and `LongTimeChargeProtectManager` (`h`) are treated as **native Xiaomi safety overrides** (direct method-execution `ThreadLocal` depth guard + exact class/nested-class matching): HBI releases its custom slot and preserves Xiaomi's native `80%` safety clamp untouched.
  - `NavigationChargeProtectManager` (direct and nested `$a` / `$1` callers) is respected via conflict detection (`hasNativeNavigationConflict`) and `e.q()` / `e.r("navigation")` yield hooks so HBI never hijacks Xiaomi's navigation slot.
  - `NightChargeProtectManager` runs natively without interception by HBI's `e.p(80)` hook.

---

## Requirements

- **Root Access (Recommended):** Any standard `su`-compatible root solution (e.g., KernelSU, Magisk, APatch) for read-only `/sys/class/power_supply/bms/` hardware telemetry and silent Security Center process control in the setup wizard.
- **Xposed Framework (Optional):** LSPosed / Vector (`zygisk_vector`) scoped **only** to `com.miui.securitycenter` if you want native Security Center Battery Protection enhancements. The main HBI dashboard works independently without Xposed.

---

## Installation & Upgrade Notice

> **IMPORTANT — Signing Certificate Migration (`v2.0.0` → `v2.1.0`):**  
> Starting with **`v2.1.0`**, release APKs are signed with a dedicated **SARGAVERSE production release keystore** instead of `debug.keystore`.  
> - Existing `v2.0.0` installations signed with `debug.keystore` **cannot** be updated in place (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`).  
> - **You must uninstall `v2.0.0` before installing `v2.1.0`.** Uninstalling may delete existing local database history and app preferences unless backed up first (e.g. via Data Export).

### Steps
1. Download `HyperBatteryInfo-v2.1.0.apk` and `HyperBatteryInfo-v2.1.0.apk.sha256` from the [GitHub Release](https://github.com/hinzdc/HyperBatteryInfo/releases/tag/v2.1.0).
2. Verify checksum: `sha256sum -c HyperBatteryInfo-v2.1.0.apk.sha256`.
3. If upgrading from `v2.0.0` (debug-signed), uninstall the old app first, then install `HyperBatteryInfo-v2.1.0.apk`.
4. Launch **Hyper Battery Info**, complete the First-Run Setup Wizard (Root / Notifications / Optional Xposed), and if using Xposed:
   - Enable **Hyper Battery Info** in your Xposed/LSPosed/Vector manager.
   - Ensure **`com.miui.securitycenter`** is checked in Scope.
   - Stop/restart Security Center when prompted and reopen Security Center to activate hooks.

---

## Known Limitations & Unverified Triggers

- **Unverified Natural Physical Triggers:** While live `IMiCharge` HAL writes/read-backs, Mode 0/1/2 transitions, rollback fault-injection, hook registration, and direct/nested class guards passed deterministic on-device testing, **natural real-world physical triggers** for `HighTempProtectManager` (overheating trip), `CameraHandleProtectManager` (physical camera-handle accessory), `LongTimeChargeProtectManager` (multi-hour continuous charging timer), `NavigationChargeProtectManager` (active turn-by-turn navigation session), and `NightChargeProtectManager` (overnight schedule) have **not** been physically induced end-to-end on the charger.
- **ROM Obfuscation Coupling:** Security Center hooks target R8-obfuscated classes verified on POCO X8 Pro (`OS4.0.3.0.XPJMIXM`). Future Security Center OTA updates may require updating class mappings.

---

## Building from Source

Prerequisites: Android SDK Platform (`android-35/android.jar`), Build-Tools (`d8`, `apksigner`), `aapt2`, JDK 17+, and `python3`.

```bash
# On-device Termux
bash build-termux.sh

# Linux / macOS
bash build.sh

# Windows
build.bat
```

- Release signing reads `~/.android/sargaverse-release.properties` (never committed to Git). Pass `--debug` to build with `debug.keystore` for local development.
- Output artifacts are generated in `build/HyperBatteryInfo-v2.1.0.apk` and `build/HyperBatteryInfo-v2.1.0.apk.sha256`.

---

## Version History / Changelog

### `v2.1.0` (`versionCode 3`)
- **Custom Stop Charging At (`50%–95%`)** in native Security Center Battery Protection with Option A `IMiCharge` HAL verification, `.hbi_nav_slot_owner` ownership tracking, native `80%` fallback, and Mode 0/1/2 support.
- **Phase 8 Safety Hardening:** `HighTempProtectManager`, `CameraHandleProtectManager`, and `LongTimeChargeProtectManager` native 80% safety overrides (`ThreadLocal` depth + class guards), Mode 1 HAL failure rollback without forcing Mode 2, and `NavigationChargeProtectManager` direct + nested (`$a`/`$1`) conflict protection.
- **Phase 7.5 Background Telemetry Migration:** Single-flight repository coalescing, bounded root I/O timeout isolation, atomic WAL writes, idempotent broadcast/session handling, and notification generation lock.
- **First-Run Setup Wizard:** Generic root authorization (`su -c id`), Android 13+ notification permission flow, 5-state Xposed detection with live Security Center heartbeat, responsive button wrapping, `90%` safe-height inset dialog bounds, and silent Security Center stop without opening its UI.
- **Production Release Signing:** Dedicated SARGAVERSE release keystore integration across build scripts.

### `v2.0.0` (`versionCode 2`)
- Initial public release with Dual Telemetry dashboard, 7 analytical subpages, `BatteryTelemetryService`, `TelemetryJobService`, `BatteryChartView`, and basic Security Center Battery Information hooks.

---

## Data Privacy & License

- **100% Offline & Local:** All telemetry snapshots, charging sessions, and diagnostic logs stay locally on-device (`hyper_battery_info.db`). No network permissions are requested or used.
- **License:** Licensed under the **GNU General Public License v3.0**. See [LICENSE](LICENSE) for full terms.

---

## Acknowledgements & Adaptation

Certain parts of the Battery Protection interface and functionality in Hyper Battery Info are adapted from the **HyperOS Security Center Mod** project. The original upstream GitHub account is currently unavailable, so its original repository URL and license information could not be independently verified. HBI-specific integration, telemetry, application architecture, and additional functionality are maintained by **SARGAVERSE**.
