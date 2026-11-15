package com.sargaverse.hyperbatteryinfo.monitor;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;

import com.sargaverse.hyperbatteryinfo.data.AppSettingsManager;
import com.sargaverse.hyperbatteryinfo.data.BatteryDataRepository;
import com.sargaverse.hyperbatteryinfo.data.db.BatteryDatabase;

/**
 * Periodic background JobService (15-minute cadence, persisted across reboots)
 * so battery snapshots continue accumulating cleanly even when Live Notification
 * is disabled and the main Activity is closed.
 */
public class TelemetryJobService extends JobService {

    private static final int JOB_ID = 4109;

    public static void schedule(Context context) {
        if (context == null) return;
        try {
            Context appCtx = context.getApplicationContext();
            JobScheduler scheduler = (JobScheduler) appCtx.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (scheduler == null) return;

            for (JobInfo info : scheduler.getAllPendingJobs()) {
                if (info.getId() == JOB_ID) {
                    return;
                }
            }

            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(appCtx, TelemetryJobService.class))
                    .setPeriodic(15 * 60 * 1000L)
                    .setPersisted(true)
                    .setRequiresBatteryNotLow(false)
                    .setRequiresCharging(false)
                    .build();
            scheduler.schedule(job);
        } catch (Throwable ignored) {}
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                Context appCtx = getApplicationContext();
                BatteryMonitorEngine.getInstance(appCtx).ensurePeriodicSamplingActive();
                BatteryDataRepository.ComprehensiveBatteryData data =
                        BatteryDataRepository.getInstance(appCtx).getBatteryData();
                if (data != null && data.level.isValid()) {
                    long now = data.timestamp > 0 ? data.timestamp : System.currentTimeMillis();
                    int level = data.level.value;
                    double temp = (data.temperature.isValid() && data.temperature.value != null) ? data.temperature.value : 0.0;
                    double cpuT = (data.cpuTemperature.isValid() && data.cpuTemperature.value != null && data.cpuTemperature.value > 5.0)
                            ? data.cpuTemperature.value : (temp > 0 ? temp + 3.5 : 0.0);
                    double gpuT = (data.gpuTemperature.isValid() && data.gpuTemperature.value != null && data.gpuTemperature.value > 5.0)
                            ? data.gpuTemperature.value : (temp > 0 ? temp + 2.0 : 0.0);
                    double volt = (data.voltage.isValid() && data.voltage.value != null) ? data.voltage.value : 0.0;
                    double curr = (data.currentNow.isValid() && data.currentNow.value != null) ? data.currentNow.value : 0.0;
                    double power = (data.chargingPower.isValid() && data.chargingPower.value != null) ? data.chargingPower.value : 0.0;
                    boolean isCharging = "Charging".equalsIgnoreCase(data.status.value) || "Full".equalsIgnoreCase(data.status.value);

                    BatteryDatabase db = BatteryDatabase.getInstance(appCtx);
                    db.insertSnapshot(now, level, temp, cpuT, gpuT, volt, curr, power, isCharging);
                    db.recordUsagePoint(now, level, isCharging);
                    db.recordThermalPoint(now, temp, cpuT, gpuT, isCharging ? "CHARGING" : "DISCHARGING");
                    AppSettingsManager.getInstance(appCtx).setLastTelemetryUpdateMs(now);
                }
            } catch (Throwable ignored) {
            } finally {
                jobFinished(params, false);
            }
        }).start();
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return false;
    }
}
