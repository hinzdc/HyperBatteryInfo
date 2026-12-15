<div align="center">

# Hyper Battery Info

**Analitik Telemetri Baterai Tingkat Lanjut, Dual Health Telemetry, Profil Termal & Kecerdasan Pengisian Daya untuk Xiaomi HyperOS**

[![Publisher](https://img.shields.io/badge/Publisher-SARGAVERSE-111827?style=for-the-badge)](https://github.com/hinzdc/HyperBatteryInfo)
[![Version](https://img.shields.io/badge/Versi-v2.1.0-0A84FF?style=for-the-badge)](https://github.com/hinzdc/HyperBatteryInfo/releases/tag/v2.1.0)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(Diuji%20di%20Android%2017)-30D158?style=for-the-badge)](https://developer.android.com)
[![Xposed](https://img.shields.io/badge/Xposed%20%2F%20LSPosed%20%2F%20Vector-Integrasi%20Opsional-7C3AED?style=for-the-badge)](https://github.com/LSPosed/LSPosed)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge)](LICENSE)

🌐 **Bahasa / Language:** [**English**](README.md) | [**Bahasa Indonesia**](README-ID.md)

<br />

<p align="center">
  <a href="Preview/com.sargaverse.hyperbatteryinfo.mainui.jpg"><img src="Preview/com.sargaverse.hyperbatteryinfo.mainui.jpg" alt="Pratinjau Dashboard Utama Hyper Battery Info" width="220" /></a>
  &nbsp;&nbsp;&nbsp;
  <a href="Preview/com.sargaverse.hyperbatteryinfo.batteryprotection.jpg"><img src="Preview/com.sargaverse.hyperbatteryinfo.batteryprotection.jpg" alt="Pratinjau Perlindungan Baterai Hyper Battery Info" width="220" /></a>
</p>
<p align="center">
  <sub><b>Dashboard Utama</b> &nbsp;•&nbsp; <b>Pusat Keamanan — Perlindungan Baterai</b></sub>
</p>

</div>

---

## Ringkasan

**Hyper Battery Info** (`com.sargaverse.hyperbatteryinfo`, penerbit **SARGAVERSE**) adalah aplikasi analitik telemetri baterai dan modul Xposed opsional bergaya native untuk **Xiaomi HyperOS**.

Aplikasi ini memisahkan kesehatan baterai sistem HyperOS yang telah dikalibrasi dari telemetri mentah *fuel gauge* / *Battery Management System* (`bms`) dan sensor termal SoC—menyajikan metrik *real-time*, grafik histori SQLite WAL, diagnostik perangkat keras, serta integrasi opsional ke menu **Perlindungan Baterai Pusat Keamanan HyperOS**.

---

## Platform Didukung & Perangkat Teruji

- **Target Platform:** Perangkat Xiaomi, Redmi, dan POCO dengan Xiaomi HyperOS (`minSdk 26` / Android 8.0+, `targetSdk 35`).
- **Perangkat & ROM Teruji (`v2.1.0`):**
  - **Perangkat:** POCO X8 Pro (`klee_global`)
  - **OS:** Android 17 (SDK 37) / HyperOS 4 Global (`OS4.0.3.0.XPJMIXM`)
  - **Root / Xposed Teruji:** KernelSU (`ksud`) dan Vector (`zygisk_vector`)

> **Batasan Kompatibilitas Penting:** Integrasi hook Pusat Keamanan (Option A) telah divalidasi secara khusus pada **POCO X8 Pro / Android 17 / HyperOS 4 Global**. Kompatibilitas universal di semua perangkat atau versi APK Pusat Keamanan HyperOS **tidak** dijamin tanpa pengujian ulang, karena nama kelas terobfuskasi R8/ProGuard dapat berubah pada pembaruan OTA ROM.

---

## Fitur & Modul Dashboard

### 1. Tujuh Submenu Analitik
1. **Ringkasan Baterai:** Telemetri *real-time*, rincian *Dual Telemetry* (HyperOS System Health, Hardware BMS SOH, Rasio Retensi Kapasitas `FCC / Design Capacity`), jumlah siklus, teknologi sel, tanggal produksi, dan tanggal penggunaan pertama.
2. **Riwayat Pengisian Daya:** Kurva Daya Pengisian (`W`) & Suhu Baterai (`°C`), klasifikasi kecepatan (*Standard / Fast / Turbo Charging*), dan log sesi pengisian.
3. **Analisis Konsumsi:** Histori level baterai, proyeksi pengurasan 3 jam, rata-rata harian (`% / hari`), konsumsi layar nyala (`% / jam`), dan estimasi sisa SOT.
4. **Kesehatan & Degradasi:** Tren retensi kesehatan jangka panjang (`24 Jam`, `7 Hari`, `30 Hari`, `90 Hari`), metrik penuaan siklus, dan perbandingan target garansi.
5. **Analisis Termal:** Kurva suhu Baterai vs. CPU, suhu GPU langsung, statistik min/maks/rata-rata, dan evaluasi risiko *thermal throttling*.
6. **Diagnostik Baterai:** Pemeriksaan otomatis 6 titik (retensi kapasitas, resistansi internal, stabilitas tegangan, keamanan termal, keausan siklus, dan efisiensi pengisian).
7. **Ekspor Data:** Ekspor laporan ringkasan, diagnostik, dan histori pengisian ke **CSV**, **JSON**, atau **TXT** di thread latar belakang.

### 2. Telemetri Latar Belakang & Performa (`Phase 7.5`)
- **Single-Flight Repository (`BatteryDataRepository`):** Snapshot non-blocking di Main Thread (`getQuickNonBlockingBatteryData()`), coalescing akuisisi paralel (`InFlightAcquisition`), dan isolasi timeout eksekusi root sysfs.
- **Sampling Terkoordinasi (`BatteryMonitorEngine` & `BatteryTelemetryService`):** Meniadakan panggilan root/database di Main Thread, transaksi SQLite WAL atomik (`recordTelemetrySampleAtomically`), sinkronisasi pembatalan notifikasi (`sNotificationGeneration`), serta idempotensi broadcast pengisian (`BatteryEventReceiver` + `TelemetryJobService` 15 menit).
- **Scroll Halus:** Nilai lebar tetap dan pembaruan grafik sadar-scroll mencegah *stutter* saat menggulir.

### 3. Wizard Setup Pertama Kali
- Memandu pengguna baru secara otomatis untuk:
  1. **Akses Root:** Verifikasi `su -c id` (`uid=0`) tanpa mengasumsikan manajer root tertentu.
  2. **Izin Notifikasi:** Permintaan runtime `POST_NOTIFICATIONS` Android 13+ dan pemulihan pengaturan.
  3. **Integrasi Xposed Opsional:** Deteksi 5 status langsung melalui heartbeat runtime Pusat Keamanan (`BatteryStatsProvider`), dapat dilewati kapan saja, dan menghentikan proses Pusat Keamanan secara senyap tanpa membuka antarmukanya.
- Dapat dibuka kembali kapan saja dari **Pengaturan → Wizard Setup & Izin**.

---

## Integrasi Perlindungan Baterai Pusat Keamanan HyperOS (Option A)

Saat modul Xposed opsional aktif dengan scope `com.miui.securitycenter`:

- **Peningkatan UI Native (`HookEntry` & `protection/*`):** Bar Kesehatan Baterai 4 segmen (`HealthSegmentedBarView`), grafik histori SOH lokal (`HealthHistoryChartView`), arus/tegangan/daya/suhu langsung, kapasitas FCC/Desain, dan sinkronisasi jumlah isi daya hari ini.
- **Custom Stop Charging At (`50% – 95%`):**
  - **Fallback Native 80%:** Batas `80%` melepas slot navigasi HBI dan memakai `ChargeProtectionUtils.p(80)` (`smart_chg[4]` / `0x10`) bawaan Xiaomi.
  - **Batas Kustom (`50%–95%`, non-`80%`):** Melepas `0x10`, menulis marker kepemilikan `.hbi_nav_slot_owner` secara atomik, memprogram `smart_chg[1]` (`(limit << 16) | 3`) via HAL `IMiCharge`, dan memverifikasi *read-back* HAL.
  - **Mode 0 / Mode 1 / Mode 2:**
    - `Mode 0` (*Isi Penuh*): Melepas slot HBI `smart_chg[1]`.
    - `Mode 1` (*Pengisian Cerdas*): Menyimpan preferensi dan menerapkan batas kustom saat kontroler Xiaomi mengaktifkan proteksi; bila penulisan/verifikasi HAL gagal, rollback melepas `0x02`, menghapus marker, memulihkan `0x10` hanya jika sebelumnya aktif (tanpa memaksa Mode 2), dan memicu evaluasi ulang `SmartChargeProtectManager`.
    - `Mode 2` (*Perlindungan Baterai*): Menerapkan batas segera dan memulihkannya pasca-reboot melalui `SmartChargeProtectManager.o()`.
- **Prioritas Keselamatan Native & Anti-Konflik:**
  - `HighTempProtectManager` (`f`), `CameraHandleProtectManager` (`c`), dan `LongTimeChargeProtectManager` (`h`) tetap menggunakan batas keselamatan native `80%` Xiaomi (dijaga oleh depth guard `ThreadLocal` + pencocokan kelas langsung & nested).
  - `NavigationChargeProtectManager` (pemanggil langsung maupun nested `$a` / `$1`) dilindungi oleh deteksi konflik dan mekanisme *yield* agar HBI tidak mengambil alih slot navigasi milik Xiaomi.
  - `NightChargeProtectManager` berjalan secara native tanpa dialihkan oleh hook `e.p(80)`.

---

## Persyaratan

- **Akses Root (Disarankan):** Solusi root `su` standar (KernelSU, Magisk, APatch) untuk pembacaan sysfs `/sys/class/power_supply/bms/` secara read-only.
- **Framework Xposed (Opsional):** LSPosed / Vector (`zygisk_vector`) dengan scope `com.miui.securitycenter` jika ingin menggunakan modifikasi Perlindungan Baterai Pusat Keamanan. Dashboard utama HBI tetap berfungsi penuh tanpa Xposed.

---

## Panduan Instalasi & Peringatan Migrasi Sertifikat

> **PENTING — Perubahan Sertifikat Penandatanganan (`v2.0.0` → `v2.1.0`):**  
> Mulai versi **`v2.1.0`**, APK rilis ditandatangani menggunakan **keystore produksi SARGAVERSE** yang terpisah, bukan lagi `debug.keystore`.  
> - Instalasi `v2.0.0` yang sebelumnya ditandatangani dengan `debug.keystore` **tidak dapat** diperbarui langsung (*in-place update* akan ditolak sistem).  
> - **Pengguna wajib menghapus (uninstall) `v2.0.0` terlebih dahulu sebelum memasang `v2.1.0`.** Proses uninstall dapat menghapus data aplikasi/histori lokal kecuali dicadangkan terlebih dahulu (misalnya melalui Ekspor Data).

---

## Keterbatasan & Kondisi yang Belum Diuji Secara Fisik

- **Pemicu Perangkat Keras Alami Belum Diinduksi Fisik:** Meskipun penulisan/read-back HAL `IMiCharge` langsung, Mode 0/1/2, simulasi rollback kegagalan HAL, registrasi hook, serta guard kelas langsung/nested telah lulus pengujian deterministik di perangkat, **pemicuan fisik alami di dunia nyata** untuk `HighTempProtectManager` (overheat fisik), `CameraHandleProtectManager` (aksesori camera-handle fisik), `LongTimeChargeProtectManager` (timer pengisian berjam-jam), `NavigationChargeProtectManager` (sesi navigasi aktif), dan `NightChargeProtectManager` (jadwal pengisian malam) **belum** diuji secara fisik langsung pada pengisi daya.

---

## Lisensi & Privasi

- **100% Offline & Lokal:** Seluruh data histori tersimpan lokal di perangkat (`hyper_battery_info.db`) tanpa izin jaringan.
- **Lisensi:** Dililisensikan di bawah **GNU General Public License v3.0**. Lihat [LICENSE](LICENSE).

---

## Acknowledgements & Adaptation

Certain parts of the Battery Protection interface and functionality in Hyper Battery Info are adapted from the **HyperOS Security Center Mod** project. The original upstream GitHub account is currently unavailable, so its original repository URL and license information could not be independently verified. HBI-specific integration, telemetry, application architecture, and additional functionality are maintained by **SARGAVERSE**.
