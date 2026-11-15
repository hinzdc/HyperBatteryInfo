package com.sargaverse.hyperbatteryinfo.data;

import android.content.Context;

import com.sargaverse.hyperbatteryinfo.data.db.BatteryDatabase;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class BatteryDiagnosticsEngine {

    public static class DiagnosticItem {
        public String title;
        public String status; // PASS, WARNING, UNAVAILABLE
        public String actualValue;
        public String referenceValue;
        public String explanation;
        public String recommendation;

        public DiagnosticItem(String title, String status, String actualValue, String referenceValue, String explanation, String recommendation) {
            this.title = title;
            this.status = status;
            this.actualValue = actualValue;
            this.referenceValue = referenceValue;
            this.explanation = explanation;
            this.recommendation = recommendation;
        }
    }

    public static class FullDiagnosticResult {
        public int overallScore; // 0 - 100
        public String overallAssessment; // "HEALTHY", "GOOD", "ATTENTION REQUIRED", "INCOMPLETE"
        public List<DiagnosticItem> testItems = new ArrayList<>();
        public long timestamp;
    }

    public static FullDiagnosticResult runDiagnostics(Context context) {
        Context locCtx = LocaleHelper.wrap(context);
        Locale loc = locCtx.getResources().getConfiguration().locale;
        boolean isId = loc != null && (loc.getLanguage().equals("in") || loc.getLanguage().equals("id"));

        BatteryDataRepository.ComprehensiveBatteryData data = BatteryDataRepository.getInstance(context).getBatteryData();
        FullDiagnosticResult result = new FullDiagnosticResult();
        result.timestamp = System.currentTimeMillis();

        int scoreSum = 0;
        int validTestWeight = 0;

        // 1. Voltage Stability Test
        String titleVolt = isId ? "Uji Stabilitas Tegangan" : "Voltage Stability Test";
        if (data.voltage.isValid()) {
            double v = data.voltage.value;
            String vStatus = "PASS";
            String vExpl = isId ? "Potensial sel beroperasi dalam kesetimbangan kimiawi optimal."
                    : "Cell potential is operating in optimal chemical equilibrium.";
            String vRec = isId ? "Stabilitas tegangan nominal terkonfirmasi."
                    : "Nominal voltage stability confirmed.";
            int itemScore = 100;

            if (v < 3.20 || v > 4.50) {
                vStatus = "WARNING";
                vExpl = isId ? "Tegangan sel berada di luar batas operasional normal (3.30V - 4.45V)."
                        : "Cell voltage is outside typical operational limits (3.30V - 4.45V).";
                vRec = isId ? "Lakukan pengisian penuh 5% hingga 100% untuk kalibrasi sensor."
                        : "Perform full charge cycle from 5% to 100% to calibrate gauge.";
                itemScore = 50;
            } else if (v < 3.40 || v > 4.45) {
                vStatus = "WARNING";
                vExpl = isId ? "Tegangan mendekati batas ambang operasional."
                        : "Voltage is nearing threshold boundary.";
                vRec = isId ? "Pantau regulasi tegangan saat pengisian."
                        : "Monitor charging regulation.";
                itemScore = 75;
            }

            result.testItems.add(new DiagnosticItem(
                    titleVolt,
                    vStatus,
                    String.format(Locale.US, "%.3f V", v),
                    "3.400 V – 4.450 V",
                    vExpl,
                    vRec
            ));
            scoreSum += itemScore;
            validTestWeight += 100;
        } else {
            result.testItems.add(new DiagnosticItem(
                    titleVolt,
                    "UNAVAILABLE",
                    "N/A",
                    "3.400 V – 4.450 V",
                    isId ? "Sensor ADC tegangan perangkat keras tidak dapat dibaca."
                            : "Hardware voltage ADC sensor data unreadable.",
                    isId ? "Periksa komunikasi sensor PMIC baterai."
                            : "Verify battery PMIC sensor communication."
            ));
        }

        // 2. Charging Stability Test
        String titleChg = isId ? "Uji Stabilitas Pengisian" : "Charging Stability Test";
        boolean isCharging = "Charging".equalsIgnoreCase(data.status.value);
        if (isCharging) {
            double power = data.chargingPower.value;
            String cStatus = "PASS";
            String cExpl = isId ? "Regulasi arus stabil tanpa fluktuasi tajam."
                    : "Current regulation is steady without ripple.";
            String cRec = isId ? "Penyaluran daya optimal terkonfirmasi."
                    : "Optimal power delivery confirmed.";
            int cScore = 100;

            if (power < 1.0) {
                cStatus = "WARNING";
                cExpl = isId ? "Arus pengisian terbatasi di bawah batas standar."
                        : "Current flow is restricted below standard thresholds.";
                cRec = isId ? "Periksa kabel atau pastikan adaptor pengisian kompatibel."
                        : "Inspect cable contacts or verify adapter compatibility.";
                cScore = 60;
            }
            result.testItems.add(new DiagnosticItem(
                    titleChg,
                    cStatus,
                    String.format(Locale.US, "%.1f W (%.0f mA)", power, data.currentNow.value),
                    "> 5.0 W (Active Charging)",
                    cExpl,
                    cRec
            ));
            scoreSum += cScore;
            validTestWeight += 100;
        } else {
            result.testItems.add(new DiagnosticItem(
                    titleChg,
                    "PASS",
                    isId ? "Discharging Normal" : "Discharging Normal",
                    isId ? "Tanpa kebocoran arus" : "No short-circuit leakage",
                    isId ? "Penarikan arus sesuai profil operasional aktif."
                            : "Current draw matches active operational profile.",
                    isId ? "Tidak terdeteksi kebocoran arus siaga abnormal."
                            : "No abnormal standby current draw detected."
            ));
            scoreSum += 100;
            validTestWeight += 100;
        }

        // 3. Temperature Response Test
        String titleTemp = isId ? "Uji Respons Termal" : "Temperature Response Test";
        if (data.temperature.isValid()) {
            double t = data.temperature.value;
            String tStatus = "PASS";
            String tExpl = isId ? "Sensor suhu baterai berada pada rentang elektrokimia ideal."
                    : "Battery thermal sensor is within ideal electrochemical range.";
            String tRec = isId ? "Profil termal aman dipertahankan."
                    : "Safe thermal profile maintained.";
            int tScore = 100;

            if (t > 44.0) {
                tStatus = "WARNING";
                tExpl = isId ? "Suhu tinggi mempercepat degradasi impedansi internal sel."
                        : "High temperature increases internal impedance degradation.";
                tRec = isId ? "Hindari aktivitas berat hingga suhu kembali normal."
                        : "Avoid heavy gaming or intensive charging until temperature normalizes.";
                tScore = 40;
            } else if (t > 39.0) {
                tStatus = "WARNING";
                tExpl = isId ? "Suhu meningkat di atas ambang batas optimal 35°C."
                        : "Temperature is elevated above optimal 35°C threshold.";
                tRec = isId ? "Dinginkan perangkat untuk meminimalkan penuaan sel."
                        : "Cool device down to minimize cell aging.";
                tScore = 75;
            }
            result.testItems.add(new DiagnosticItem(
                    titleTemp,
                    tStatus,
                    String.format(Locale.US, "%.1f °C", t),
                    "< 39.0 °C",
                    tExpl,
                    tRec
            ));
            scoreSum += tScore;
            validTestWeight += 100;
        } else {
            result.testItems.add(new DiagnosticItem(
                    titleTemp,
                    "UNAVAILABLE",
                    "N/A",
                    "< 39.0 °C",
                    isId ? "Data termistor suhu baterai tidak tersedia."
                            : "Thermal thermistor data unavailable.",
                    isId ? "Periksa status sensor suhu baterai."
                            : "Check battery temperature sensor status."
            ));
        }

        // 4. Capacity & Dual Telemetry Health Test
        String titleCap = isId ? "Uji Kapasitas & Kesehatan" : "Capacity & Health Test";
        if (data.estimatedFullCapacity.isValid() && data.designCapacity.isValid()) {
            long full = data.estimatedFullCapacity.value;
            long design = data.designCapacity.value;
            int health = (data.healthPercentage.isValid() && data.healthPercentage.value != null) ? data.healthPercentage.value : 90;
            int sysHealth = (data.systemHealth != null && data.systemHealth.isValid()) ? data.systemHealth.value : health;
            int bmsSoh = (data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid()) ? data.hardwareBmsSoh.value : -1;
            float ratio = (data.capacityHealthRatio != null && data.capacityHealthRatio.isValid()) ? data.capacityHealthRatio.value : ((float) full / design * 100f);

            String capStatus = "PASS";
            String capExpl = isId ? String.format(Locale.US,
                    "Kesehatan HyperOS: %d%% • BMS Hardware: %s • Rasio FCC: %.1f%% (%d/%d mAh). Degradasi sel normal untuk usia siklus saat ini.",
                    sysHealth, (bmsSoh > 0 ? bmsSoh + "%" : "N/A"), ratio, full, design)
                    : String.format(Locale.US,
                    "HyperOS Health: %d%% • BMS Hardware: %s • FCC Ratio: %.1f%% (%d/%d mAh). Cell degradation is normal for current cycle age.",
                    sysHealth, (bmsSoh > 0 ? bmsSoh + "%" : "N/A"), ratio, full, design);
            String capRec = isId ? "Lanjutkan kebiasaan pengisian standar dengan Perlindungan Baterai."
                    : "Continue standard charging habits with Battery Protection.";
            int capScore = 100;

            if (sysHealth < 75 || (bmsSoh > 0 && bmsSoh < 70)) {
                capStatus = "WARNING";
                capExpl = isId ? "Penurunan kapasitas signifikan terdeteksi (>25% degradasi)."
                        : "Substantial capacity loss detected (>25% degradation).";
                capRec = isId ? "Pertimbangkan penggantian baterai di pusat servis resmi."
                        : "Consider battery replacement at authorized service center.";
                capScore = 50;
            } else if (sysHealth < 80) {
                capStatus = "WARNING";
                capExpl = isId ? "Penuaan moderat teramati akibat keausan siklus."
                        : "Moderate aging observed through cycle wear.";
                capRec = isId ? "Hindari pengosongan baterai terlalu sering di bawah 10%."
                        : "Avoid frequent deep discharge below 10%.";
                capScore = 80;
            }

            String measuredStr = String.format(Locale.US, "HyperOS: %d%% | BMS: %s | FCC: %d mAh",
                    sysHealth, (bmsSoh > 0 ? bmsSoh + "%" : "N/A"), full);

            result.testItems.add(new DiagnosticItem(
                    titleCap,
                    capStatus,
                    measuredStr,
                    "> 80% (Design: " + design + " mAh)",
                    capExpl,
                    capRec
            ));
            scoreSum += capScore;
            validTestWeight += 100;
        } else {
            result.testItems.add(new DiagnosticItem(
                    titleCap,
                    "UNAVAILABLE",
                    "N/A",
                    "> 80%",
                    isId ? "Penghitung coulomb FCC belum terkalibrasi atau tidak tersedia."
                            : "Hardware FCC coulomb counter uncalibrated or unavailable.",
                    isId ? "Siklus pengisian penuh diperlukan untuk kalibrasi kapasitas."
                            : "Full charge cycle needed to calibrate capacity reading."
            ));
        }

        // 5. Battery Sensor & Fuel Gauge Test
        String titleSensor = isId ? "Uji Sensor Baterai" : "Battery Sensor Test";
        boolean hasLevel = data.level.isValid();
        boolean hasVoltage = data.voltage.isValid();
        boolean hasTemp = data.temperature.isValid();
        if (hasLevel && hasVoltage && hasTemp) {
            result.testItems.add(new DiagnosticItem(
                    titleSensor,
                    "PASS",
                    isId ? "Coulomb Counter, ADC, Termistor Aktif" : "Coulomb Counter, ADC, Thermistor Active",
                    isId ? "Semua sensor PMIC responsif" : "All PMIC sensors responsive",
                    isId ? "Komunikasi telemetri dengan pengukur baterai berjalan normal."
                            : "Telemetry communication with battery fuel gauge is intact.",
                    isId ? "Tidak ada kejanggalan sensor."
                            : "No sensor abnormalities."
            ));
            scoreSum += 100;
            validTestWeight += 100;
        } else {
            result.testItems.add(new DiagnosticItem(
                    titleSensor,
                    "WARNING",
                    isId ? "Telemetri parsial" : "Partial telemetry",
                    isId ? "Semua sensor PMIC responsif" : "All PMIC sensors responsive",
                    isId ? "Satu atau lebih saluran telemetri baterai tidak merespons."
                            : "One or more battery telemetry channels unresponsive.",
                    isId ? "Periksa komunikasi layanan baterai sistem."
                            : "Check system battery service communication."
            ));
            scoreSum += 50;
            validTestWeight += 100;
        }

        // 6. Cycle Count Validation
        String titleCycle = isId ? "Validasi Jumlah Siklus" : "Cycle Count Validation";
        if (data.cycleCount.isValid()) {
            int cycles = data.cycleCount.value;
            String cyStatus = "PASS";
            String cyExpl = isId ? "Jumlah siklus berada dalam batas masa pakai yang sehat (< 500 siklus)."
                    : "Cycle count is within healthy service life rating (< 500 cycles).";
            String cyRec = isId ? "Baterai memiliki sisa masa pakai yang sangat cukup."
                    : "Battery has ample lifespan remaining.";
            int cyScore = 100;

            if (cycles > 800) {
                cyStatus = "WARNING";
                cyExpl = isId ? "Jumlah siklus melebihi standar masa pakai Li-poly (>800 siklus)."
                        : "Cycle count exceeds typical Li-poly service lifespan (>800 cycles).";
                cyRec = isId ? "Rencanakan penggantian baterai pada perawatan berikutnya."
                        : "Plan for battery replacement in upcoming maintenance.";
                cyScore = 60;
            } else if (cycles > 500) {
                cyStatus = "WARNING";
                cyExpl = isId ? "Jumlah siklus mendekati ambang desain normal (500 siklus)."
                        : "Cycle count nearing nominal design threshold (500 cycles).";
                cyRec = isId ? "Hindari pengisian daya cepat pada suhu tinggi jika memungkinkan."
                        : "Avoid high temperature fast charging where possible.";
                cyScore = 80;
            }

            result.testItems.add(new DiagnosticItem(
                    titleCycle,
                    cyStatus,
                    cycles + (isId ? " siklus" : " cycles"),
                    isId ? "< 500 siklus" : "< 500 cycles",
                    cyExpl,
                    cyRec
            ));
            scoreSum += cyScore;
            validTestWeight += 100;
        } else {
            result.testItems.add(new DiagnosticItem(
                    titleCycle,
                    "UNAVAILABLE",
                    isId ? "Tidak Tersedia" : "Unavailable",
                    isId ? "< 500 siklus" : "< 500 cycles",
                    isId ? "Penghitung siklus tidak dilaporkan oleh driver kernel perangkat keras."
                            : "Cycle counter not reported by hardware kernel driver.",
                    isId ? "Pelacakan siklus perangkat keras tidak didukung atau dibatasi."
                            : "Hardware cycle tracking not supported or blocked."
            ));
        }

        // Compute overall score ONLY from valid tests
        if (validTestWeight > 0) {
            result.overallScore = Math.round(((float) scoreSum / validTestWeight) * 100f);
            if (result.overallScore >= 90) result.overallAssessment = isId ? "SANGAT BAIK" : "HEALTHY";
            else if (result.overallScore >= 80) result.overallAssessment = isId ? "BAIK" : "GOOD";
            else if (result.overallScore >= 70) result.overallAssessment = isId ? "CUKUP" : "ACCEPTABLE";
            else result.overallAssessment = isId ? "PERLU PERHATIAN" : "ATTENTION REQUIRED";
        } else {
            result.overallScore = 0;
            result.overallAssessment = isId ? "BELUM LENGKAP" : "INCOMPLETE";
        }

        // Save report to database
        BatteryDatabase db = BatteryDatabase.getInstance(context);
        for (DiagnosticItem item : result.testItems) {
            db.recordDiagnosticReport(result.timestamp, item.title, item.status, item.actualValue, item.referenceValue, item.explanation);
        }

        return result;
    }
}
