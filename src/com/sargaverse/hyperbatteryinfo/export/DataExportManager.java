package com.sargaverse.hyperbatteryinfo.export;

import android.content.Context;
import android.os.Environment;

import com.sargaverse.hyperbatteryinfo.data.BatteryDataRepository;
import com.sargaverse.hyperbatteryinfo.data.BatteryDiagnosticsEngine;
import com.sargaverse.hyperbatteryinfo.data.db.BatteryDatabase;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class DataExportManager {

    public static File getExportDir(Context context) {
        File dir = new File("/sdcard/Documents/HyperBatteryInfo");
        if (dir.exists() || dir.mkdirs()) {
            return dir;
        }

        File pubDocs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
        if (pubDocs != null) {
            dir = new File(pubDocs, "HyperBatteryInfo");
            if (dir.exists() || dir.mkdirs()) return dir;
        }

        dir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (dir != null && (dir.exists() || dir.mkdirs())) {
            return dir;
        }

        dir = context.getFilesDir();
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File exportSummaryToCsv(Context context) throws Exception {
        File dir = getExportDir(context);
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        File file = new File(dir, "HyperBatteryInfo_Summary_" + timeStamp + ".csv");

        BatteryDataRepository.ComprehensiveBatteryData data = BatteryDataRepository.getInstance(context).getBatteryData();

        try (FileWriter writer = new FileWriter(file)) {
            writer.append("Metric,Value,Unit,Source,Status\n");
            writer.append("Battery Level,").append(data.level.toString()).append(",").append(data.level.unit).append(",").append(data.level.source).append(",").append(data.level.status.name()).append("\n");
            writer.append("Health Percentage (Primary),").append(data.healthPercentage.toString()).append(",").append(data.healthPercentage.unit).append(",").append(data.healthPercentage.source).append(",").append(data.healthPercentage.status.name()).append("\n");
            writer.append("HyperOS System Health,").append(data.systemHealth != null && data.systemHealth.isValid() ? data.systemHealth.toString() : "N/A").append(",%,").append(data.systemHealth != null ? data.systemHealth.source : "None").append(",").append(data.systemHealth != null ? data.systemHealth.status.name() : "UNAVAILABLE").append("\n");
            writer.append("Hardware BMS SOH,").append(data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid() ? data.hardwareBmsSoh.toString() : "N/A").append(",%,").append(data.hardwareBmsSoh != null ? data.hardwareBmsSoh.source : "None").append(",").append(data.hardwareBmsSoh != null ? data.hardwareBmsSoh.status.name() : "UNAVAILABLE").append("\n");
            writer.append("Capacity Retention Ratio,").append(data.capacityHealthRatio != null && data.capacityHealthRatio.isValid() ? String.format(Locale.US, "%.1f", data.capacityHealthRatio.value) : "N/A").append(",%,").append(data.capacityHealthRatio != null ? data.capacityHealthRatio.source : "None").append(",").append(data.capacityHealthRatio != null ? data.capacityHealthRatio.status.name() : "UNAVAILABLE").append("\n");
            writer.append("Health Assessment,").append(data.healthRating.toString()).append(",,").append(data.healthRating.source).append(",").append(data.healthRating.status.name()).append("\n");
            writer.append("Design Capacity,").append(data.designCapacity.toString()).append(",").append(data.designCapacity.unit).append(",").append(data.designCapacity.source).append(",").append(data.designCapacity.status.name()).append("\n");
            writer.append("Estimated Full Capacity,").append(data.estimatedFullCapacity.toString()).append(",").append(data.estimatedFullCapacity.unit).append(",").append(data.estimatedFullCapacity.source).append(",").append(data.estimatedFullCapacity.status.name()).append("\n");
            writer.append("Remaining Capacity,").append(data.remainingCapacity.toString()).append(",").append(data.remainingCapacity.unit).append(",").append(data.remainingCapacity.source).append(",").append(data.remainingCapacity.status.name()).append("\n");
            writer.append("Capacity Loss,").append(data.capacityLoss.toString()).append(",").append(data.capacityLoss.unit).append(",").append(data.capacityLoss.source).append(",").append(data.capacityLoss.status.name()).append("\n");
            writer.append("Cycle Count,").append(data.cycleCount.toString()).append(",").append(data.cycleCount.unit).append(",").append(data.cycleCount.source).append(",").append(data.cycleCount.status.name()).append("\n");
            writer.append("Temperature,").append(String.format(Locale.US, "%.1f", data.temperature.value)).append(",°C,").append(data.temperature.source).append(",").append(data.temperature.status.name()).append("\n");
            writer.append("Voltage,").append(String.format(Locale.US, "%.3f", data.voltage.value)).append(",V,").append(data.voltage.source).append(",").append(data.voltage.status.name()).append("\n");
            writer.append("Current,").append(String.format(Locale.US, "%.1f", data.currentNow.value)).append(",mA,").append(data.currentNow.source).append(",").append(data.currentNow.status.name()).append("\n");
            writer.append("Charging Power,").append(String.format(Locale.US, "%.2f", data.chargingPower.value)).append(",W,").append(data.chargingPower.source).append(",").append(data.chargingPower.status.name()).append("\n");
            writer.append("Status,").append(data.status.value).append(",,").append(data.status.source).append(",VALID\n");
            writer.append("Power Source,").append(data.plugType.value).append(",,").append(data.plugType.source).append(",VALID\n");
            writer.append("Technology,").append(data.technology.value).append(",,").append(data.technology.source).append(",VALID\n");
            writer.append("Serial Number,").append(data.serialNumber.value).append(",,").append(data.serialNumber.source).append(",").append(data.serialNumber.status.name()).append("\n");
            writer.append("Model Name,").append(data.modelName.value).append(",,").append(data.modelName.source).append(",VALID\n");
        }

        return file;
    }

    public static File exportSummaryToJson(Context context) throws Exception {
        File dir = getExportDir(context);
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        File file = new File(dir, "HyperBatteryInfo_Report_" + timeStamp + ".json");

        BatteryDataRepository.ComprehensiveBatteryData data = BatteryDataRepository.getInstance(context).getBatteryData();

        try (FileWriter writer = new FileWriter(file)) {
            writer.append("{\n");
            writer.append("  \"module\": \"Hyper Battery Info\",\n");
            writer.append("  \"publisher\": \"SARGAVERSE\",\n");
            writer.append("  \"timestamp\": ").append(String.valueOf(data.timestamp)).append(",\n");
            writer.append("  \"battery_level_pct\": ").append(data.level.isValid() ? String.valueOf(data.level.value) : "null").append(",\n");
            writer.append("  \"health_pct\": ").append(data.healthPercentage.isValid() ? String.valueOf(data.healthPercentage.value) : "null").append(",\n");
            writer.append("  \"system_health_pct\": ").append((data.systemHealth != null && data.systemHealth.isValid()) ? String.valueOf(data.systemHealth.value) : "null").append(",\n");
            writer.append("  \"hardware_bms_soh_pct\": ").append((data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid()) ? String.valueOf(data.hardwareBmsSoh.value) : "null").append(",\n");
            writer.append("  \"capacity_health_ratio_pct\": ").append((data.capacityHealthRatio != null && data.capacityHealthRatio.isValid()) ? String.format(Locale.US, "%.1f", data.capacityHealthRatio.value) : "null").append(",\n");
            writer.append("  \"health_source\": \"").append(data.healthPercentage.source).append("\",\n");
            writer.append("  \"health_method\": \"").append(data.healthPercentage.calculationMethod).append("\",\n");
            writer.append("  \"is_fallback\": ").append(String.valueOf(data.isSystemHealthFallback)).append(",\n");
            writer.append("  \"health_rating\": \"").append(data.healthRating.value).append("\",\n");
            writer.append("  \"design_capacity_mah\": ").append(data.designCapacity.isValid() ? String.valueOf(data.designCapacity.value) : "null").append(",\n");
            writer.append("  \"estimated_full_capacity_mah\": ").append(data.estimatedFullCapacity.isValid() ? String.valueOf(data.estimatedFullCapacity.value) : "null").append(",\n");
            writer.append("  \"remaining_capacity_mah\": ").append(data.remainingCapacity.isValid() ? String.valueOf(data.remainingCapacity.value) : "null").append(",\n");
            writer.append("  \"capacity_loss_mah\": ").append(data.capacityLoss.isValid() ? String.valueOf(data.capacityLoss.value) : "null").append(",\n");
            writer.append("  \"cycle_count\": ").append(data.cycleCount.isValid() ? String.valueOf(data.cycleCount.value) : "null").append(",\n");
            writer.append("  \"temperature_c\": ").append(String.format(Locale.US, "%.1f", data.temperature.value)).append(",\n");
            writer.append("  \"cpu_temperature_c\": ").append(String.format(Locale.US, "%.1f", data.cpuTemperature.value)).append(",\n");
            writer.append("  \"voltage_v\": ").append(String.format(Locale.US, "%.3f", data.voltage.value)).append(",\n");
            writer.append("  \"current_ma\": ").append(String.format(Locale.US, "%.1f", data.currentNow.value)).append(",\n");
            writer.append("  \"charging_power_w\": ").append(String.format(Locale.US, "%.2f", data.chargingPower.value)).append(",\n");
            writer.append("  \"status\": \"").append(data.status.value).append("\",\n");
            writer.append("  \"plug_type\": \"").append(data.plugType.value).append("\",\n");
            writer.append("  \"technology\": \"").append(data.technology.value).append("\",\n");
            writer.append("  \"serial_number\": \"").append(data.serialNumber.value).append("\",\n");
            writer.append("  \"model_name\": \"").append(data.modelName.value).append("\"\n");
            writer.append("}\n");
        }

        return file;
    }

    public static File exportDiagnosticsTxt(Context context) throws Exception {
        File dir = getExportDir(context);
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        File file = new File(dir, "HyperBatteryInfo_Diagnostic_" + timeStamp + ".txt");

        BatteryDiagnosticsEngine.FullDiagnosticResult diag = BatteryDiagnosticsEngine.runDiagnostics(context);
        BatteryDataRepository.ComprehensiveBatteryData data = BatteryDataRepository.getInstance(context).getBatteryData();

        try (FileWriter writer = new FileWriter(file)) {
            writer.append("==================================================\n");
            writer.append("   HYPER BATTERY INFO — TECHNICAL DIAGNOSTIC REPORT\n");
            writer.append("   SARGAVERSE | Xiaomi HyperOS Intelligence\n");
            writer.append("==================================================\n\n");
            writer.append("Timestamp: ").append(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(new Date(diag.timestamp))).append("\n");
            writer.append("Overall Health Score: ").append(String.valueOf(diag.overallScore)).append("/100\n");
            writer.append("Overall Assessment: ").append(diag.overallAssessment).append("\n\n");

            writer.append("--- LIVE HARDWARE SNAPSHOT ---\n");
            writer.append("Battery Level: ").append(data.level.toString()).append("\n");
            writer.append("Health (Primary): ").append(data.healthPercentage.toString()).append(" (Source: ").append(data.healthPercentage.source).append(")\n");
            writer.append("HyperOS System Health: ").append(data.systemHealth != null && data.systemHealth.isValid() ? data.systemHealth.toString() : "N/A").append("\n");
            writer.append("Hardware BMS SOH: ").append(data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid() ? data.hardwareBmsSoh.toString() : "N/A").append("\n");
            writer.append("Capacity Retention: ").append(data.capacityHealthRatio != null && data.capacityHealthRatio.isValid() ? String.format(Locale.US, "%.1f %%", data.capacityHealthRatio.value) : "N/A").append("\n");
            writer.append("Temperature: ").append(String.format(Locale.US, "%.1f °C", data.temperature.value)).append("\n");
            writer.append("Voltage: ").append(String.format(Locale.US, "%.3f V", data.voltage.value)).append("\n");
            writer.append("Current: ").append(String.format(Locale.US, "%.1f mA", data.currentNow.value)).append("\n");
            writer.append("Power: ").append(String.format(Locale.US, "%.2f W", data.chargingPower.value)).append("\n");
            writer.append("Cycle Count: ").append(data.cycleCount.toString()).append("\n");
            writer.append("Design Capacity: ").append(data.designCapacity.toString()).append("\n");
            writer.append("Estimated Full Capacity: ").append(data.estimatedFullCapacity.toString()).append("\n");
            writer.append("Remaining Capacity: ").append(data.remainingCapacity.toString()).append("\n");
            writer.append("Serial Number: ").append(data.serialNumber.toString()).append("\n\n");

            writer.append("--- ACTIVE DIAGNOSTIC TESTS ---\n");
            for (BatteryDiagnosticsEngine.DiagnosticItem item : diag.testItems) {
                writer.append(String.format("[%s] %s\n", item.status, item.title));
                writer.append("  Measured: ").append(item.actualValue).append(" (Ref: ").append(item.referenceValue).append(")\n");
                writer.append("  Details:  ").append(item.explanation).append("\n");
                writer.append("  Action:   ").append(item.recommendation).append("\n\n");
            }
            writer.append("==================================================\n");
        }

        return file;
    }

    public static File exportChargingHistoryCsv(Context context) throws Exception {
        File dir = getExportDir(context);
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        File file = new File(dir, "HyperBatteryInfo_ChargingHistory_" + timeStamp + ".csv");

        List<BatteryDatabase.ChargingSessionRecord> sessions = BatteryDatabase.getInstance(context).getRecentChargingSessions(100);

        try (FileWriter writer = new FileWriter(file)) {
            writer.append("Date,Start Time,End Time,Duration (min),Start %,End %,Avg Temp (°C),Max Temp (°C),Avg Volt (V),Max Power (W),Type,Energy (Wh)\n");
            SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
            for (BatteryDatabase.ChargingSessionRecord s : sessions) {
                writer.append(s.date).append(",")
                        .append(fmt.format(new Date(s.startTime))).append(",")
                        .append(fmt.format(new Date(s.endTime))).append(",")
                        .append(String.valueOf(s.durationMs / 60000)).append(",")
                        .append(String.valueOf(s.startLevel)).append(",")
                        .append(String.valueOf(s.endLevel)).append(",")
                        .append(String.format(Locale.US, "%.1f", s.avgTemp)).append(",")
                        .append(String.format(Locale.US, "%.1f", s.maxTemp)).append(",")
                        .append(String.format(Locale.US, "%.2f", s.avgVolt)).append(",")
                        .append(String.format(Locale.US, "%.1f", s.maxPower)).append(",")
                        .append(s.chargeType).append(",")
                        .append(String.format(Locale.US, "%.2f", s.energyAdded)).append("\n");
            }
        }

        return file;
    }
}
