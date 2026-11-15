# Pembaruan Penamaan Backup APK dengan Tanggal & Jam — Hyper Battery Info

- **Tanggal:** 2026-11-14
- **Module:** Hyper Battery Info (`com.sargaverse.hyperbatteryinfo`)
- **Publisher:** SARGAVERSE

---

## Tindakan & Perubahan

- **File:** `build.sh`
  - Memperbarui format nama file backup APK di dalam `riwayat/<YYYY-MM-DD>/` menjadi `HyperBatteryInfo_<YYYY-MM-DD_HH-MM-SS>.apk` agar beberapa kali compile di tanggal yang sama tidak menimpa APK sebelumnya.
