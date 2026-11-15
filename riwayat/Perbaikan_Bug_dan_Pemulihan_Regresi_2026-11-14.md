# Perbaikan Bug dan Pemulihan Regresi — Hyper Battery Info

- **Tanggal:** 2026-11-14
- **Module:** Hyper Battery Info (`com.sargaverse.hyperbatteryinfo`)
- **Publisher:** SARGAVERSE
- **Target Pengujian:** POCO X8 Pro, HyperOS 3, Android 16

---

## Ringkasan Tindakan & Perubahan

### 1. Layout Health & Degradation & Sumbu X Grafik
- **File:** `src/com/sargaverse/hyperbatteryinfo/ui/DashboardActivity.java`
  - Memperbaiki baris *Xiaomi Anti-Aging* pada `buildHealthDegradationPage()` agar menggunakan nilai singkat (`status_active`) dan meletakkan `tvRecalNote` selebar penuh di bawahnya, sehingga menghilangkan ruang kosong ~350 dp pada kartu *Aging Metrics & Dual Telemetry*.
  - Menambahkan padding, `Gravity.END`, dan `maxWidth` pada `addLiveDetailRow()` dan `addDetailRow()`.
- **File:** `src/com/sargaverse/hyperbatteryinfo/ui/view/BatteryChartView.java`
  - Mengubah `fraction` di `drawCentralizedTimeAxis` dari `float` menjadi `double` agar `Math.round(double)` mengembalikan `long` 64-bit dan tidak mengalami overflow 32-bit pada rentang `>= 30 Days` (`30 Days` & `90 Days`).

### 2. Grafik Charging History, Consumption Analysis, Legend, & Ketebalan Garis
- **File:** `src/com/sargaverse/hyperbatteryinfo/ui/view/BatteryChartView.java`
  - Memulihkan `maxGapMs` (`Long.MAX_VALUE` untuk `HEALTH_TREND`, `12 jam` untuk durasi `<= 28 jam`, dan `24 jam` untuk durasi `> 28 jam`) serta menghapus pemutus transisi 5 menit pada `CONSUMPTION_DRAIN` agar kurva tersambung dengan benar tanpa menggabungkan *Discharging*, *Charging*, dan *Projection* secara keliru.
- **File:** `src/com/sargaverse/hyperbatteryinfo/ui/DashboardActivity.java`
  - Mempertahankan `createChartLegend()` terpusat dengan indikator 2-dash (`2 x dp(6) x dp(3)`) untuk *Projection* dan pengaturan ketebalan garis (`1.8 dp`, `2.0 dp`, `2.2 dp`, `2.5 dp`) di **Settings → Chart Display & Analysis Settings**.

### 3. Ikon Arus pada Dashboard Utama
- `ic_metric_current.xml` dipertahankan menggunakan ikon gelombang pulsa arus listrik yang telah dipulihkan tanpa mengubah ikon metrik atau tata letak dashboard lainnya.

### 4. Sinkronisasi Jumlah Isi Daya Hari Ini (`Sessions Today` vs Security Center)
- **File:** `src/com/sargaverse/hyperbatteryinfo/monitor/BatteryMonitorEngine.java`
  - Menambahkan validasi `EXTRA_PLUGGED != 0`, debounce `5000 ms`, dan penolakan `levelDelta` negatif pada `onPowerDisconnected()` agar sesi palsu saat cabut charger/reboot tidak tercatat.
- **File:** `src/com/sargaverse/hyperbatteryinfo/data/db/BatteryDatabase.java`
  - Menaikkan `DATABASE_VERSION` ke `5` dengan pembersihan data sesi tidak valid (`end_level < start_level`) serta filter konsisten pada `getSessionsCountToday` dan `getRecentChargingSessions`.
- **File:** `src/com/sargaverse/hyperbatteryinfo/data/BatteryStatsProvider.java` *(baru)*
  - Menyediakan `ContentProvider` (`content://com.sargaverse.hyperbatteryinfo.provider`, method `get_stats`) yang mengekspos `charges_today` dan `is_charging`.
- **File:** `src/com/sargaverse/hyperbatteryinfo/HookEntry.java`
  - Memperbarui `getChargesToday()` dan `updateValuesIfEmpty()` agar Perlindungan Baterai HyperOS membaca `charges_today` dari `BatteryStatsProvider` dan selalu menyinkronkan `reference_toady_charge_time`.
- **File:** `src/com/sargaverse/hyperbatteryinfo/monitor/TelemetryJobService.java` *(baru)*, `BatteryTelemetryService.java`, `AndroidManifest.xml`
  - Menambahkan `JobService` persisten tiap 15 menit agar pengambilan sampel tetap berjalan meskipun aplikasi ditutup atau perangkat reboot.

### 5. Performa Scroll & Interaksi Sentuh Grafik
- **File:** `src/com/sargaverse/hyperbatteryinfo/ui/view/BatteryChartView.java`
  - Menambahkan deteksi *touch slop* (`ViewConfiguration`) pada `onTouchEvent` agar gestur scroll vertikal diteruskan langsung ke parent `ScrollView`, sedangkan geser horizontal dipakai untuk scrubbing.
- **File:** `src/com/sargaverse/hyperbatteryinfo/ui/DashboardActivity.java`
  - Memindahkan pemanggilan `BatteryDataRepository.getBatteryData()` di `refreshData()` ke `sBgExecutor` agar tidak memblokir main thread.

### 6. Otomasi Backup APK di `build.sh`
- **File:** `build.sh`
  - Menambahkan penyalinan otomatis `build/HyperBatteryInfo.apk` ke `riwayat/<YYYY-MM-DD>/HyperBatteryInfo.apk` setiap kali proses build selesai.

---

## Hasil Verifikasi
- Build APK berhasil (`build/HyperBatteryInfo.apk`) dan seluruh uji regresi (Layout Health & Degradation, Sumbu X `24H/30D/90D`, Charging History, Consumption Analysis, Legend, Line Thickness, Current Icon, Sinkronisasi Charges Today = `2`, Scroll, Data Persistence) dinyatakan **Lulus**.
