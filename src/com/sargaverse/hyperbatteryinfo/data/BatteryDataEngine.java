package com.sargaverse.hyperbatteryinfo.data;

import android.content.Context;

/**
 * Backward-compatible adapter delegating to BatteryDataRepository.
 */
public class BatteryDataEngine {

    public static class BatterySnapshot {
        public int level; // %
        public double temperature; // °C
        public double voltage; // V
        public double currentNow; // mA
        public double chargingPower; // W
        public int cycleCount;
        public long chargeCounter; // mAh
        public long chargeFull; // mAh
        public long chargeFullDesign; // mAh
        public int healthPercentage; // % (Primary)
        public int systemHealth; // % (HyperOS Official System Health)
        public int hardwareBmsSoh; // % (TI BQ28Z610 BMS Hardware SOH)
        public float capacityHealthRatio; // % (FCC / Design Capacity Ratio)
        public boolean isSystemHealthFallback;
        public String healthSource;
        public String healthCalculationMethod;
        public String healthStatus;
        public String status;
        public String plugType;
        public String technology;
        public String serialNumber;
        public String manufactureDate;
        public String firstUseDate;
        public int chargesToday;
        public double cpuTemp;
        public double gpuTemp;
        public long timestamp;
    }

    public static BatterySnapshot captureSnapshot(Context context) {
        BatteryDataRepository.ComprehensiveBatteryData repo = BatteryDataRepository.getInstance(context).getBatteryData();
        BatterySnapshot snap = new BatterySnapshot();
        snap.timestamp = repo.timestamp;
        snap.level = repo.level.isValid() ? repo.level.value : 0;
        snap.temperature = repo.temperature.value;
        snap.voltage = repo.voltage.value;
        snap.currentNow = repo.currentNow.value;
        snap.chargingPower = repo.chargingPower.value;
        snap.cycleCount = repo.cycleCount.isValid() ? repo.cycleCount.value : 0;
        snap.chargeFull = repo.estimatedFullCapacity.isValid() ? repo.estimatedFullCapacity.value : 0;
        snap.chargeFullDesign = repo.designCapacity.isValid() ? repo.designCapacity.value : 6500;
        snap.chargeCounter = repo.remainingCapacity.isValid() ? repo.remainingCapacity.value : 0;
        snap.healthPercentage = repo.healthPercentage.isValid() ? repo.healthPercentage.value : 90;
        snap.systemHealth = (repo.systemHealth != null && repo.systemHealth.isValid()) ? repo.systemHealth.value : 0;
        snap.hardwareBmsSoh = (repo.hardwareBmsSoh != null && repo.hardwareBmsSoh.isValid()) ? repo.hardwareBmsSoh.value : 0;
        snap.capacityHealthRatio = (repo.capacityHealthRatio != null && repo.capacityHealthRatio.isValid()) ? repo.capacityHealthRatio.value : 0f;
        snap.isSystemHealthFallback = repo.isSystemHealthFallback;
        snap.healthSource = repo.healthPercentage.source;
        snap.healthCalculationMethod = repo.healthPercentage.calculationMethod;
        snap.healthStatus = repo.healthRating.value;
        snap.status = repo.status.value;
        snap.plugType = repo.plugType.value;
        snap.technology = repo.technology.value;
        snap.serialNumber = repo.serialNumber.value;
        snap.cpuTemp = repo.cpuTemperature.value;
        snap.gpuTemp = repo.gpuTemperature.value;
        return snap;
    }
}
