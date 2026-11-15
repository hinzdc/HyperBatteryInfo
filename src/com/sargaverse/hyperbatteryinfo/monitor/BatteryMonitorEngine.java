package com.sargaverse.hyperbatteryinfo.monitor;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;

import com.sargaverse.hyperbatteryinfo.data.AppSettingsManager;
import com.sargaverse.hyperbatteryinfo.data.BatteryDataRepository;
import com.sargaverse.hyperbatteryinfo.data.db.BatteryDatabase;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * High-efficiency, centralized battery telemetry and session tracking engine.
 * Operates continuously via BatteryTelemetryService independent of Activity lifecycle,
 * persisting validated snapshots and broadcasting live telemetry to active UI listeners.
 */
public class BatteryMonitorEngine {

    public interface TelemetryListener {
        void onTelemetryUpdated(BatteryDataRepository.ComprehensiveBatteryData data);
    }

    private static final String PREFS_NAME = "hyper_battery_monitor_prefs";
    private static final String KEY_IS_CHARGING = "active_is_charging";
    private static final String KEY_START_TIME = "active_start_time";
    private static final String KEY_START_LEVEL = "active_start_level";
    private static final String KEY_MAX_TEMP = "active_max_temp";
    private static final String KEY_SUM_TEMP = "active_sum_temp";
    private static final String KEY_SUM_VOLT = "active_sum_volt";
    private static final String KEY_SUM_CURR = "active_sum_curr";
    private static final String KEY_MAX_POWER = "active_max_power";
    private static final String KEY_SAMPLE_COUNT = "active_sample_count";
    private static final String KEY_CHARGE_TYPE = "active_charge_type";
    private static final String KEY_LAST_SAMPLE_TIME = "active_last_sample_time";
    private static final String KEY_LAST_LEVEL = "active_last_level";

    private static BatteryMonitorEngine sInstance;
    private final Context mContext;
    private final BatteryDatabase mDb;
    private final SharedPreferences mPrefs;

    // Active session state
    private boolean mIsCharging = false;
    private long mSessionStartTime = 0;
    private int mSessionStartLevel = 0;
    private double mMaxTempInSession = 0.0;
    private double mSumTempInSession = 0.0;
    private double mSumVoltInSession = 0.0;
    private double mSumCurrInSession = 0.0;
    private double mMaxPowerInSession = 0.0;
    private int mSessionSampleCount = 0;
    private String mChargeType = "Standard Charging";
    private long mLastSampleTimeInSession = 0;
    private int mLastSampleLevelInSession = 0;

    private long mLastRecordedUsageTime = 0;
    private int mLastRecordedLevel = -1;
    private double mLastRecordedPower = 0.0;
    private double mLastRecordedTemp = 0.0;

    private final Handler mTelemetryHandler = new Handler(Looper.getMainLooper());
    private boolean mSamplingActive = false;
    private TelemetryListener mUiListener = null;

    private final Runnable mSamplingRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mSamplingActive) return;
            try {
                sampleAndPersistTelemetry();
            } catch (Throwable ignored) {}
            AppSettingsManager prefs = AppSettingsManager.getInstance(mContext);
            long nextDelayMs;
            if (mUiListener != null) {
                nextDelayMs = 1000L;
            } else if (prefs.isLiveNotificationEnabled()) {
                nextDelayMs = prefs.getNotifUpdateIntervalMs();
            } else {
                nextDelayMs = mIsCharging ? 15000L : 30000L;
            }
            mTelemetryHandler.postDelayed(this, nextDelayMs);
        }
    };

    public static synchronized BatteryMonitorEngine getInstance(Context context) {
        if (sInstance == null) {
            sInstance = new BatteryMonitorEngine(context.getApplicationContext());
        }
        return sInstance;
    }

    private BatteryMonitorEngine(Context context) {
        mContext = context;
        mDb = BatteryDatabase.getInstance(context);
        mPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        restoreSavedSession();
        registerListeners();
        checkInitialBatteryState();
        ensurePeriodicSamplingActive();
    }

    public synchronized void setTelemetryListener(TelemetryListener listener) {
        this.mUiListener = listener;
        mTelemetryHandler.removeCallbacks(mSamplingRunnable);
        mSamplingActive = true;
        mTelemetryHandler.post(mSamplingRunnable);
    }

    public synchronized void ensurePeriodicSamplingActive() {
        if (!mSamplingActive) {
            mSamplingActive = true;
            mTelemetryHandler.removeCallbacks(mSamplingRunnable);
            mTelemetryHandler.post(mSamplingRunnable);
        }
    }

    public synchronized void restartMonitoring() {
        mSamplingActive = true;
        mTelemetryHandler.removeCallbacks(mSamplingRunnable);
        checkInitialBatteryState();
        mTelemetryHandler.post(mSamplingRunnable);
        BatteryTelemetryService.startServiceSafely(mContext);
    }

    public synchronized boolean isSamplingActive() {
        return mSamplingActive;
    }

    public synchronized void flushSessionState() {
        if (mIsCharging) {
            saveActiveSession();
        }
    }

    private void sampleAndPersistTelemetry() {
        BatteryDataRepository.ComprehensiveBatteryData data = BatteryDataRepository.getInstance(mContext).getBatteryData();
        if (data == null || !data.level.isValid()) return;

        long now = data.timestamp > 0 ? data.timestamp : System.currentTimeMillis();
        AppSettingsManager.getInstance(mContext).setLastTelemetryUpdateMs(now);

        int level = data.level.value;
        double temp = (data.temperature.isValid() && data.temperature.value != null) ? data.temperature.value : 0.0;
        double cpuT = (data.cpuTemperature.isValid() && data.cpuTemperature.value != null && data.cpuTemperature.value > 5.0)
                ? data.cpuTemperature.value : (temp > 0 ? temp + 3.5 : 0.0);
        double gpuT = (data.gpuTemperature.isValid() && data.gpuTemperature.value != null && data.gpuTemperature.value > 5.0)
                ? data.gpuTemperature.value : (temp > 0 ? temp + 2.0 : 0.0);
        double volt = (data.voltage.isValid() && data.voltage.value != null) ? data.voltage.value : 0.0;
        double curr = (data.currentNow.isValid() && data.currentNow.value != null) ? data.currentNow.value : 0.0;
        double power = (data.chargingPower.isValid() && data.chargingPower.value != null) ? data.chargingPower.value : 0.0;
        boolean isChargingNow = "Charging".equalsIgnoreCase(data.status.value) || "Full".equalsIgnoreCase(data.status.value);

        // Persist snapshot at a clean cadence:
        // - Every 5s when UI is active, or 15s/30s in background, or immediately on meaningful metric delta
        long minInterval = (mUiListener != null) ? 4500L : (isChargingNow ? 14000L : 28000L);
        boolean significantChange = Math.abs(level - mLastRecordedLevel) >= 1
                || Math.abs(power - mLastRecordedPower) >= 0.8
                || Math.abs(temp - mLastRecordedTemp) >= 0.3;

        if (now - mLastRecordedUsageTime >= minInterval || significantChange) {
            mLastRecordedUsageTime = now;
            mLastRecordedLevel = level;
            mLastRecordedPower = power;
            mLastRecordedTemp = temp;

            mDb.insertSnapshot(now, level, temp, cpuT, gpuT, volt, curr, power, isChargingNow);
            mDb.recordUsagePoint(now, level, isChargingNow);
            mDb.recordThermalPoint(now, temp, cpuT, gpuT, isChargingNow ? "CHARGING" : "DISCHARGING");

            if (data.healthPercentage.isValid() && data.estimatedFullCapacity.isValid() && data.designCapacity.isValid()) {
                mDb.recordHealthPoint(
                        now,
                        data.healthPercentage.value,
                        data.estimatedFullCapacity.value.intValue(),
                        data.cycleCount.isValid() ? data.cycleCount.value : 0,
                        data.capacityLoss.isValid() ? data.capacityLoss.value.intValue() : 0
                );
            }
        }

        // Update live notification if enabled
        BatteryTelemetryService.updateLiveNotificationNow(mContext, data, false);

        TelemetryListener listener = this.mUiListener;
        if (listener != null) {
            listener.onTelemetryUpdated(data);
        }
    }

    private void restoreSavedSession() {
        if (mPrefs.getBoolean(KEY_IS_CHARGING, false)) {
            mIsCharging = true;
            mSessionStartTime = mPrefs.getLong(KEY_START_TIME, System.currentTimeMillis());
            mSessionStartLevel = mPrefs.getInt(KEY_START_LEVEL, 0);
            mMaxTempInSession = Double.longBitsToDouble(mPrefs.getLong(KEY_MAX_TEMP, Double.doubleToLongBits(0.0)));
            mSumTempInSession = Double.longBitsToDouble(mPrefs.getLong(KEY_SUM_TEMP, Double.doubleToLongBits(0.0)));
            mSumVoltInSession = Double.longBitsToDouble(mPrefs.getLong(KEY_SUM_VOLT, Double.doubleToLongBits(0.0)));
            mSumCurrInSession = Double.longBitsToDouble(mPrefs.getLong(KEY_SUM_CURR, Double.doubleToLongBits(0.0)));
            mMaxPowerInSession = Double.longBitsToDouble(mPrefs.getLong(KEY_MAX_POWER, Double.doubleToLongBits(0.0)));
            mSessionSampleCount = mPrefs.getInt(KEY_SAMPLE_COUNT, 0);
            mChargeType = mPrefs.getString(KEY_CHARGE_TYPE, "Standard Charging");
            mLastSampleTimeInSession = mPrefs.getLong(KEY_LAST_SAMPLE_TIME, mSessionStartTime);
            mLastSampleLevelInSession = mPrefs.getInt(KEY_LAST_LEVEL, mSessionStartLevel);
        }
    }

    private void saveActiveSession() {
        mPrefs.edit()
                .putBoolean(KEY_IS_CHARGING, mIsCharging)
                .putLong(KEY_START_TIME, mSessionStartTime)
                .putInt(KEY_START_LEVEL, mSessionStartLevel)
                .putLong(KEY_MAX_TEMP, Double.doubleToLongBits(mMaxTempInSession))
                .putLong(KEY_SUM_TEMP, Double.doubleToLongBits(mSumTempInSession))
                .putLong(KEY_SUM_VOLT, Double.doubleToLongBits(mSumVoltInSession))
                .putLong(KEY_SUM_CURR, Double.doubleToLongBits(mSumCurrInSession))
                .putLong(KEY_MAX_POWER, Double.doubleToLongBits(mMaxPowerInSession))
                .putInt(KEY_SAMPLE_COUNT, mSessionSampleCount)
                .putString(KEY_CHARGE_TYPE, mChargeType)
                .putLong(KEY_LAST_SAMPLE_TIME, mLastSampleTimeInSession)
                .putInt(KEY_LAST_LEVEL, mLastSampleLevelInSession)
                .apply();
    }

    private void clearActiveSessionPrefs() {
        mPrefs.edit().clear().apply();
    }

    private void registerListeners() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_POWER_CONNECTED);
        filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);

        mContext.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                handleBatteryEvent(intent);
            }
        }, filter);
    }

    private void checkInitialBatteryState() {
        Intent sticky = mContext.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky != null) {
            handleBatteryEvent(sticky);
        }
    }

    public synchronized void handleExternalEvent(Intent intent) {
        handleBatteryEvent(intent);
    }

    private synchronized void handleBatteryEvent(Intent intent) {
        if (intent == null || intent.getAction() == null) return;
        String action = intent.getAction();

        if (Intent.ACTION_POWER_CONNECTED.equals(action)) {
            onPowerConnected();
        } else if (Intent.ACTION_POWER_DISCONNECTED.equals(action)) {
            onPowerDisconnected();
        } else if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
            onBatteryChanged(intent);
        }
    }

    private long mLastDisconnectTime = 0L;

    private void onPowerConnected() {
        if (mIsCharging && mSessionStartTime > 0) {
            return; // Debounce duplicate CONNECTED broadcasts during active charging
        }

        long now = System.currentTimeMillis();
        mIsCharging = true;

        // If reconnected within 60 seconds of a recent disconnect, resume session
        if (now - mLastDisconnectTime < 60000L && mSessionStartTime > 0) {
            mLastDisconnectTime = 0L;
            saveActiveSession();
            mDb.logBatteryEvent(now, "CHARGER_RECONNECTED", "Resumed charging session within 60s debounce");
            return;
        }

        mLastDisconnectTime = 0L;
        mSessionStartTime = now;
        mSessionSampleCount = 0;
        mMaxTempInSession = 0.0;
        mSumTempInSession = 0.0;
        mSumVoltInSession = 0.0;
        mSumCurrInSession = 0.0;
        mMaxPowerInSession = 0.0;

        BatteryDataRepository.ComprehensiveBatteryData snap = BatteryDataRepository.getInstance(mContext).getBatteryData();
        mSessionStartLevel = snap.level.isValid() ? snap.level.value : 0;
        mLastSampleTimeInSession = now;
        mLastSampleLevelInSession = mSessionStartLevel;
        mChargeType = determineChargeType(snap.chargingPower.value, snap.plugType.value);
        saveActiveSession();

        mDb.logBatteryEvent(now, "CHARGER_CONNECTED", "Started charging from " + mSessionStartLevel + "% (" + mChargeType + ")");
    }

    private void onPowerDisconnected() {
        if (!mIsCharging && mSessionStartTime == 0) return;

        long now = System.currentTimeMillis();
        mLastDisconnectTime = now;
        BatteryDataRepository.ComprehensiveBatteryData snap = BatteryDataRepository.getInstance(mContext).getBatteryData();
        long endTime = now;
        int endLevel = snap.level.isValid() ? snap.level.value : mSessionStartLevel;

        // If device rebooted or was offline for a long period and level dropped below startLevel,
        // fall back to the last recorded charging sample rather than attributing discharge to the session.
        if (endLevel < mSessionStartLevel && mLastSampleLevelInSession >= mSessionStartLevel && mLastSampleTimeInSession > mSessionStartTime) {
            endLevel = mLastSampleLevelInSession;
            endTime = mLastSampleTimeInSession;
        }

        long durationMs = Math.max(0L, endTime - mSessionStartTime);
        int levelDelta = endLevel - mSessionStartLevel;

        double avgVolt = mSessionSampleCount > 0 ? (mSumVoltInSession / mSessionSampleCount) : snap.voltage.value;
        long designMah = snap.designCapacity.isValid() ? snap.designCapacity.value : 6500L;
        double energyAddedWh = (designMah * (Math.max(0, levelDelta) / 100.0) * (avgVolt > 0 ? avgVolt : 3.85)) / 1000.0;

        // Valid Charging Session criteria:
        // Never allow negative levelDelta; require genuine charge gain (>= 1%) or sustained active power (>= 2W for >= 5m)
        boolean isValidSession = (levelDelta >= 2)
                || (durationMs >= 180000L && levelDelta >= 1)
                || (durationMs >= 300000L && levelDelta >= 0 && mMaxPowerInSession >= 2.0 && mSessionSampleCount >= 3);

        if (isValidSession) {
            double avgTemp = mSessionSampleCount > 0 ? (mSumTempInSession / mSessionSampleCount) : snap.temperature.value;
            double avgCurr = mSessionSampleCount > 0 ? (mSumCurrInSession / mSessionSampleCount) : snap.currentNow.value;
            double maxPower = Math.max(mMaxPowerInSession, snap.chargingPower.value > 0 ? snap.chargingPower.value : 0.0);

            String dateStr = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date(mSessionStartTime));

            mDb.insertChargingSession(
                    dateStr,
                    mSessionStartTime,
                    endTime,
                    durationMs,
                    mSessionStartLevel,
                    endLevel,
                    avgTemp,
                    mMaxTempInSession,
                    avgVolt,
                    avgCurr,
                    maxPower,
                    mChargeType,
                    energyAddedWh
            );

            mDb.logBatteryEvent(now, "CHARGER_DISCONNECTED",
                    String.format(Locale.US, "Session saved: %d%% -> %d%% (%d min, max %.1fW, %.2fWh)",
                            mSessionStartLevel, endLevel, durationMs / 60000, maxPower, energyAddedWh));
        } else {
            mDb.logBatteryEvent(now, "CHARGER_BOUNCE",
                    String.format(Locale.US, "Discarded transient session under threshold: %ds, delta %d%%",
                            durationMs / 1000, levelDelta));
        }

        mIsCharging = false;
        mSessionStartTime = 0;
        clearActiveSessionPrefs();
    }

    private void onBatteryChanged(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0);
        int rawTemp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        double temp = rawTemp > 0 ? (rawTemp / 10.0) : 0.0;
        int rawVolt = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
        double volt = rawVolt > 0 ? (rawVolt / 1000.0) : 0.0;

        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        boolean isChargingNow = (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL);

        long now = System.currentTimeMillis();

        // Auto-detect charging start if connected broadcast was missed (require plugged != 0 and 5s debounce after disconnect)
        if (isChargingNow && plugged != 0 && (!mIsCharging || mSessionStartTime == 0)) {
            if (now - mLastDisconnectTime > 5000L) {
                onPowerConnected();
            }
        } else if ((!isChargingNow || plugged == 0) && mIsCharging) {
            onPowerDisconnected();
        }

        // Sample session metrics while charging
        if (isChargingNow && plugged != 0 && mSessionStartTime > 0) {
            double curNow = readCurrentNow();
            double power = (volt > 0 ? volt : 3.85) * (Math.abs(curNow) / 1000.0);
            mSessionSampleCount++;
            mSumTempInSession += temp;
            mSumVoltInSession += volt;
            mSumCurrInSession += Math.abs(curNow);
            mMaxTempInSession = Math.max(mMaxTempInSession, temp);
            mMaxPowerInSession = Math.max(mMaxPowerInSession, power);
            mLastSampleTimeInSession = now;
            if (level > 0) mLastSampleLevelInSession = level;
            saveActiveSession();
        }

        // Periodic snapshot logging via broadcast events:
        // Charging: every 20 seconds
        // Discharging: every 45 seconds (or on 1% level change)
        long intervalThreshold = isChargingNow ? (20 * 1000L) : (45 * 1000L);
        if (now - mLastRecordedUsageTime >= intervalThreshold || Math.abs(level - mLastRecordedLevel) >= 1) {
            BatteryDataRepository.ComprehensiveBatteryData snap = BatteryDataRepository.getInstance(mContext).getBatteryData();
            double cpuT = (snap.cpuTemperature.isValid() && snap.cpuTemperature.value != null && snap.cpuTemperature.value > 5.0)
                    ? snap.cpuTemperature.value : (temp > 0 ? temp + 3.5 : 0.0);
            double gpuT = (snap.gpuTemperature.isValid() && snap.gpuTemperature.value != null && snap.gpuTemperature.value > 5.0)
                    ? snap.gpuTemperature.value : (temp > 0 ? temp + 2.0 : 0.0);
            double curCurr = (snap.currentNow.isValid() && snap.currentNow.value != null) ? snap.currentNow.value : 0.0;
            double curPower = (snap.chargingPower.isValid() && snap.chargingPower.value != null)
                    ? snap.chargingPower.value
                    : ((volt > 0 ? volt : 3.85) * (Math.abs(curCurr) / 1000.0) * (isChargingNow ? 1.0 : -1.0));

            mLastRecordedUsageTime = now;
            mLastRecordedLevel = level;
            mLastRecordedPower = curPower;
            mLastRecordedTemp = temp;

            mDb.insertSnapshot(now, level, temp, cpuT, gpuT, volt, curCurr, curPower, isChargingNow);
            mDb.recordUsagePoint(now, level, isChargingNow);
            mDb.recordThermalPoint(now, temp, cpuT, gpuT, isChargingNow ? "CHARGING" : "DISCHARGING");
        }

        AppSettingsManager.getInstance(mContext).setLastTelemetryUpdateMs(now);
        BatteryTelemetryService.updateLiveNotificationNow(mContext, null, false);
    }

    private double readCurrentNow() {
        return BatteryDataRepository.getInstance(mContext).getBatteryData().currentNow.value;
    }

    private String determineChargeType(double powerW, String plugType) {
        if ("Wireless".equalsIgnoreCase(plugType)) return "Wireless Charging";
        if (powerW >= 30.0) return "Turbo Charging";
        if (powerW >= 15.0) return "Fast Charging";
        return "Standard Charging";
    }

    public boolean isCharging() {
        return mIsCharging;
    }

    public long getSessionStartTime() {
        return mSessionStartTime;
    }

    public double getSessionPeakPower() {
        return mMaxPowerInSession;
    }

    /**
     * Get genuine number of charges today based on local midnight start time.
     */
    public int getChargesToday() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long startOfDay = cal.getTimeInMillis();

        int recorded = mDb.getSessionsCountToday(startOfDay);
        // If current session is ongoing for > 30s, count it
        if (mIsCharging && (System.currentTimeMillis() - mSessionStartTime >= 30000)) {
            recorded++;
        }
        return Math.max(0, recorded);
    }
}
