# Pembaruan README dan .gitignore — Hyper Battery Info

- **Tanggal:** 2026-11-14
- **Module:** Hyper Battery Info (`com.sargaverse.hyperbatteryinfo`)
- **Publisher:** SARGAVERSE

---

## Tindakan & Perubahan

- **File:** `.gitignore` *(baru)*
  - Menambahkan aturan ignore untuk `build/`, `*.apk`, `*.idsig`, `*.ap_`, `*.dex`, `*.class`, `R.java` hasil generate `aapt2`, `debug.keystore`, `*.keystore`, `test.db`, `*.db*`, serta file sementara editor/OS.
- **File:** `README.md` & `README-ID.md`
  - Memperbarui dokumentasi fitur (sinkronisasi *Charges Today* via `BatteryStatsProvider`, `TelemetryJobService` 15 menit, background polling `sBgExecutor`, sumbu X 64-bit `30D`/`90D`, pengaturan ketebalan garis, arbitrasi scroll pada grafik).
  - Memperbarui struktur proyek (`BatteryStatsProvider.java`, `TelemetryJobService.java`, `riwayat/`) dan catatan backup otomatis APK pada `build.sh`.
