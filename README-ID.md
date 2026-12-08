<div align="center">

# Hyper Battery Info

**Analitik Telemetri Baterai Tingkat Lanjut, Dual Health Telemetry, Profil Termal & Kecerdasan Pengisian Daya untuk Xiaomi HyperOS**

[![Platform](https://img.shields.io/badge/Platform-Xiaomi%20HyperOS%201%20%7C%202%20%7C%203%20%7C%204-0A84FF?style=for-the-badge)](https://github.com/hinzdc)
[![Android](https://img.shields.io/badge/Android-8.0%2B%20(Hingga%20Android%2017)-30D158?style=for-the-badge)](https://developer.android.com)
[![Xposed](https://img.shields.io/badge/Xposed%20%2F%20LSPosed-Didukung-7C3AED?style=for-the-badge)](https://github.com/LSPosed/LSPosed)
[![License](https://img.shields.io/badge/License-GPL--3.0-blue?style=for-the-badge)](LICENSE)

🌐 **Bahasa / Language:** [**English**](README.md) | [**Bahasa Indonesia**](README-ID.md)

<br />

<img src="Preview/com.sargaverse.hyperbatteryinfo.preview.jpg" alt="Pratinjau Hyper Battery Info" width="320" />

</div>

---

## Ringkasan

**Hyper Battery Info** adalah aplikasi analitik telemetri baterai dan modul Xposed/LSPosed bergaya native yang dirancang khusus untuk **Xiaomi HyperOS (HyperOS 1, 2, 3, dan 4)**.

Aplikasi ini menjembatani perbedaan antara persentase kesehatan baterai sistem HyperOS yang telah dikalibrasi dengan data perangkat keras mentah (*raw hardware telemetry*) dari kernel (`sysfs`), chip *fuel gauge* / *Battery Management System* (`bms`), serta sensor termal SoC—menampilkan metrik *real-time*, grafik historis kontinu, dan diagnostik perangkat keras dalam antarmuka minimalis khas HyperOS.

---

## Fitur Utama

### 1. Arsitektur Kesehatan Baterai *Dual Telemetry*
Berbeda dari aplikasi baterai biasa yang mencampurkan berbagai angka ke dalam satu rumus estimasi, **Hyper Battery Info** memberikan transparansi penuh dengan memisahkan tiga sumber telemetri kesehatan baterai secara akurat:
- **Primary Battery Health (HyperOS System Health):** Membaca nilai kesehatan baterai resmi Xiaomi yang telah melalui kalibrasi *anti-aging* (`soh_new` / `ui_soh` melalui `mi_bms` dan `BatteryHealthService`), **100% identik** dengan angka pada menu *Setelan → Baterai → Perlindungan Baterai → Informasi Baterai*.
- **Hardware BMS SOH:** Menampilkan nilai *State of Health* mentah langsung dari IC *fuel gauge* perangkat keras (`/sys/class/power_supply/bms/soh`, misalnya TI BQ28Z610 / NFG1000A).
- **Capacity Retention Ratio (`FCC / Design Capacity`):** Menghitung rasio kapasitas penuh terukur (`charge_full`) terhadap kapasitas desain pabrik (`charge_full_design`) dalam satuan `mAh`.
- **Fallback Transparan:** Jika node *System Health* tidak tersedia pada perangkat tertentu, aplikasi otomatis menggunakan *Hardware BMS SOH* sebagai nilai utama dengan penanda sumber data yang jelas.

### 2. Integrasi Native pada HyperOS Security Center (Xposed / LSPosed)
- Melakukan *hook* langsung ke `com.miui.securitycenter` dan `com.miui.powerkeeper` untuk memperkaya halaman **Perlindungan Baterai / Informasi Baterai** bawaan sistem.
- Menambahkan baris informasi **"Kapasitas Baterai (FCC / Design Capacity)"** tepat di bawah baris penggunaan pertama, serta menyinkronkan **Jumlah isi daya hari ini** secara langsung melalui `BatteryStatsProvider` (`content://com.sargaverse.hyperbatteryinfo.provider`) agar selalu sama dengan `Sessions Today` di Riwayat Pengisian Daya.

### 3. `BatteryTelemetryService` Terpusat & `TelemetryJobService`
- Berjalan secara independen dari siklus hidup `Activity` melalui *Foreground Service* ringan (`specialUse` dengan notifikasi senyap `IMPORTANCE_MIN` dan *fallback* otomatis) serta didukung `TelemetryJobService` (*JobScheduler* persisten tiap 15 menit) agar pencatatan tetap berjalan meskipun aplikasi ditutup atau setelah perangkat reboot.
- **Mesin Sampling Adaptif:**
  - **Mode UI Aktif (1000 ms):** Memindahkan pembacaan sysfs/BMS ke *background executor* (`sBgExecutor`) agar scroll tetap halus sambil memperbarui metrik langsung (Suhu Baterai/CPU/GPU, Daya Pengisian `W`, Tegangan `V`, dan Arus `mA`) setiap 1 detik.
  - **Mode Latar Belakang (Event-Driven + 15d/30d):** Mencatat sesi pengisian daya (dengan validasi delta positif & debounce cabut charger), kurva konsumsi, dan histori termal secara kontinu dengan konsumsi daya minimal.

### 4. Mesin Grafik Kontinu Presisi Tinggi (`BatteryChartView`)
- **Sumbu X Proporsional terhadap Waktu Nyata:** Menggambar setiap sampel berdasarkan timestamp aktual 64-bit dengan generator label adaptif (5–7 label anti-tumpuk berformat `HH:mm` untuk rentang $\le 24\text{ jam}$ dan `dd/MM` untuk rentang $\ge 7\text{ hari}$, termasuk `30 Hari` dan `90 Hari`).
- **Kontinuitas & Pemisahan Seri yang Akurat:**
  - Memisahkan seri **Discharging**, **Charging**, dan **Projection** secara bersih sambil mempertahankan pengaturan **Ketebalan Garis Grafik** (`1.8 dp`, `2.0 dp`, `2.2 dp`, `2.5 dp`) dan legend kapsul/putus-putus di tengah.
  - Menggunakan pengelompokan SQLite `MAX(timestamp)` dan *left-boundary intersection anchoring* sehingga pergantian rentang waktu (`6J`, `12J`, `20J`, `24J`, `7H`, `30H`, `90H`) tidak pernah memutus atau menghilangkan segmen garis.
- **Scroll Halus & Interactive Touch Scrubbing:** Arbitrasi gestur berbasis *touch slop* langsung meneruskan geseran vertikal ke parent `ScrollView`, sementara geseran horizontal digunakan untuk melihat detail titik melalui *floating badge*.

### 5. Tujuh Submenu Analitik Lengkap
1. **Ringkasan Baterai (*Battery Overview*):** Telemetri *real-time* menyeluruh, rincian *Dual Telemetry*, kapasitas desain vs. kapasitas penuh terukur (FCC), penurunan kapasitas, jumlah siklus, teknologi sel, dan nomor seri.
2. **Riwayat Pengisian Daya (*Charging History*):** Grafik kurva ganda Daya Pengisian (`W`) & Suhu Baterai (`°C`), klasifikasi kecepatan pengisian (*Standard / Fast / Turbo Charging*), serta log sesi pengisian daya harian.
3. **Analisis Konsumsi (*Consumption Analysis*):** Grafik histori level baterai & proyeksi 3 jam ke depan, rata-rata konsumsi harian (`% / hari`), konsumsi layar nyala (`% / jam`), dan estimasi sisa SOT.
4. **Kesehatan & Degradasi (*Health & Degradation*):** Grafik tren retensi kesehatan baterai jangka panjang (`24 Jam`, `7 Hari`, `30 Hari`, `90 Hari`), metrik penuaan siklus, dan perbandingan target garansi.
5. **Analisis Termal (*Thermal Analysis*):** Kurva perbandingan suhu Baterai vs. CPU secara *real-time*, suhu GPU langsung, statistik suhu minimum/maksimum/rata-rata harian, dan evaluasi risiko *thermal throttling*.
6. **Diagnostik Baterai (*Battery Diagnostics*):** Pengujian otomatis 6 titik kesehatan perangkat keras meliputi retensi kapasitas, resistansi internal, stabilitas tegangan, keamanan termal, keausan siklus, dan efisiensi pengisian daya.
7. **Ekspor Data (*Data Export*):** Ekspor laporan telemetri historis dan hasil diagnostik ke format **CSV** atau **JSON** lengkap dengan dukungan *Share Sheet* bawaan Android.

### 6. Desain Visual Native HyperOS & Tema Otomatis
- **Mode Terang & Gelap Otomatis:** Menyesuaikan warna latar, kartu, tipografi, ikon status bar, dan palet grafik secara dinamis mengikuti tema sistem HyperOS tanpa perlu memuat ulang halaman.
- **Ikon Vektor Geometris Presisi:** Seluruh 12 ikon dashboard dan submenu dirancang di atas kanvas `24x24` yang seragam dengan simetri matematis dan ketebalan garis `2.0dp` (*rounded caps & joins*).
- **Edge-to-Edge Safe Area Insets:** Komponen `SafeAreaLayout` memastikan tata letak tetap aman dari *camera cutout* (*punch-hole*) maupun *gesture navigation bar*.

---

## Struktur Proyek

```text
BatteryInfoX/
├── AndroidManifest.xml                  # Konfigurasi aplikasi, izin, metadata Xposed & ForegroundService
├── assets/
│   └── xposed_init                      # Titik masuk modul Xposed (com.sargaverse.hyperbatteryinfo.HookEntry)
├── build.sh                             # Skrip build mandiri (AAPT2 + javac + D8 + Zipalign + Apksigner)
├── README.md                            # Dokumentasi (Bahasa Inggris)
├── README-ID.md                         # Dokumentasi (Bahasa Indonesia)
├── res/
│   ├── drawable/                        # 16 file VectorDrawable presisi (ikon metrik, submenu, dan elemen UI)
│   ├── values/                          # String lokalisasi, token warna, style & array xposed_scope
│   └── xml/                             # Konfigurasi FileProvider untuk berbagi laporan CSV/JSON
├── riwayat/                             # Catatan riwayat perubahan & backup APK bertanggal/jam
├── stubs/                               # Stub API Xposed ringan (de.robv.android.xposed.*)
└── src/com/sargaverse/hyperbatteryinfo/
    ├── HookEntry.java                   # Implementasi hook Xposed untuk Xiaomi Security Center & PowerKeeper
    ├── compat/
    │   └── HyperOSCompat.java           # Deteksi versi HyperOS 1/2/3/4 & pembaca properti sistem
    ├── data/
    │   ├── BatteryDataRepository.java   # Akuisisi sysfs, BMS, BatteryManager, termal SoC & Dual Telemetry
    │   ├── BatteryDataEngine.java       # Wrapper kompatibilitas data baterai
    │   ├── BatteryDiagnosticsEngine.java# Mesin diagnostik perangkat keras 6 titik otomatis
    │   ├── BatteryStatsProvider.java    # ContentProvider untuk sinkronisasi charges_today ke Security Center
    │   └── db/
    │       └── BatteryDatabase.java     # Penyimpanan SQLite & agregasi bucket penahan puncak (peak-preserving)
    ├── export/
    │   └── DataExportManager.java       # Generator laporan CSV & JSON beserta integrasi FileProvider
    ├── monitor/
    │   ├── BatteryTelemetryService.java # ForegroundService telemetri terpusat
    │   ├── TelemetryJobService.java     # JobService persisten tiap 15 menit untuk kontinuitas latar belakang
    │   ├── BatteryMonitorEngine.java    # Loop sampling adaptif & pelacak sesi pengisian daya
    │   └── BatteryEventReceiver.java    # BroadcastReceiver untuk boot & koneksi daya
    └── ui/
        ├── DashboardActivity.java       # Activity utama & pengelola ke-7 halaman submenu analitik
        ├── SafeAreaLayout.java          # Container layout adaptif terhadap cutout & navigation bar
        ├── WindowInsetsManager.java     # Utilitas pengelolaan inset layar
        ├── theme/
        │   └── ThemeManager.java        # Token desain dinamis untuk Mode Terang & Gelap
        └── view/
            ├── BatteryChartView.java    # Komponen grafik analitik proporsional waktu
            └── RoundedProgressBar.java  # Indikator progress bar kesehatan baterai berbentuk kapsul
```

---

## Persyaratan Sistem

- **Perangkat:** Xiaomi, Redmi, atau POCO yang menjalankan **Xiaomi HyperOS 1, 2, 3, atau 4** (Android 8.0 – Android 17).
- **Akses Root (Disarankan):** KernelSU, Magisk, atau APatch untuk akses langsung ke node kernel `/sys/class/power_supply/bms/` dan `/sys/class/thermal/`.
- **Framework Xposed (Opsional):** LSPosed (Zygisk / Riru) untuk mengaktifkan integrasi UI langsung di dalam aplikasi Keamanan (*Security Center*) HyperOS.

---

## Cara Kompilasi dari Kode Sumber (Build from Source)

Proyek ini dilengkapi skrip kompilasi mandiri yang cepat untuk mengompilasi resource, kode Java, dan bytecode DEX tanpa memerlukan Gradle daemon yang berat.

### Prasyarat Lingkungan Build
- Android SDK Platform (`android-35/android.jar`)
- Android SDK Build-Tools (`d8`, `apksigner`)
- `aapt2`, `javac` (JDK 17+), dan `python3` (untuk pemaketan APK dan *4-byte zipalign* pada `resources.arsc`)

### macOS / Linux

```bash
# 1. Clone repositori
git clone https://github.com/hinzdc/HyperBatteryInfo.git
cd HyperBatteryInfo

# 2. Jalankan skrip kompilasi
bash build.sh

# 3. Instal via ADB
adb install -r build/HyperBatteryInfo-v*.apk
```

### Termux (Android, langsung di perangkat)

```bash
# Jalankan skrip khusus Termux
bash build-termux.sh

# Instal langsung dengan akses root
su -c "pm install -r build/HyperBatteryInfo-v*.apk"
```

### Windows (Command Prompt)

```bat
REM Jalankan skrip Windows
build.bat

REM Instal via ADB
adb install -r build\HyperBatteryInfo-v*.apk
```

---

## Konfigurasi Modul Xposed / LSPosed

1. Instal `HyperBatteryInfo.apk` pada perangkat Anda.
2. Buka **LSPosed Manager** dan aktifkan modul **Hyper Battery Info**.
3. Pastikan cakupan (*scope*) aplikasi berikut dicentang:
   - **System Framework** (`android`)
   - **Security / Keamanan** (`com.miui.securitycenter`)
   - **Battery and performance / Baterai dan performa** (`com.miui.powerkeeper`)
   - **Settings / Setelan** (`com.android.settings`)
4. Mulai ulang (*reboot*) perangkat atau hentikan paksa aplikasi target untuk mengaktifkan fitur tambahan pada halaman Perlindungan Baterai HyperOS.

---

## Privasi & Integritas Data

- **100% Offline & Lokal:** Seluruh snapshot telemetri, sesi pengisian daya, dan log diagnostik disimpan secara lokal di dalam database SQLite internal aplikasi (`hyper_battery_info.db`). Aplikasi tidak meminta maupun menggunakan izin jaringan internet.
- **Tanpa Rekayasa Data:** Setiap angka yang ditampilkan berasal dari sensor perangkat keras/sistem nyata lengkap dengan informasi sumber data dan status validasinya.

---

## Lisensi

Proyek ini dilisensikan di bawah **GNU General Public License v3.0**. Lihat file [LICENSE](LICENSE) untuk detail lengkap.
