package com.sargaverse.hyperbatteryinfo.protection;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.ref.WeakReference;
import java.util.Locale;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Single centralized telemetry controller for Xiaomi Security Center's
 * Battery Protection page. Performs non-blocking background reads at ~1s
 * while ChargeProtectFragment is visible, tracks provenance/validity metadata,
 * enforces proper charging(+)/discharging(-) sign conventions, and dispatches
 * minimal main-thread UI updates with zero polling when paused/destroyed.
 */
public final class LiveTelemetryController {

    private static final String TAG = "[HyperBatteryInfo][Telemetry]";
    private static final String BATT_PATH = "/sys/class/power_supply/battery/";
    private static final String BMS_PATH = "/sys/class/power_supply/bms/";
    private static final long REFRESH_INTERVAL_MS = 1000L;
    private static final long STALE_GRACE_MS = 5000L;

    public interface TelemetryListener {
        void onTelemetryUpdated(Object fragment, TelemetrySnapshot snapshot);
    }

    public static final class Measurement {
        public final double rawValue;
        public final double convertedValue;
        public final String unit;
        public final String source;
        public final long timestampMs;
        public final boolean valid;
        public final boolean available;
        public final boolean stale;

        public Measurement(double rawValue, double convertedValue, String unit, String source,
                           long timestampMs, boolean valid, boolean available, boolean stale) {
            this.rawValue = rawValue;
            this.convertedValue = convertedValue;
            this.unit = unit;
            this.source = source;
            this.timestampMs = timestampMs;
            this.valid = valid;
            this.available = available;
            this.stale = stale;
        }

        public static Measurement unavailable(String unit, String source) {
            return new Measurement(0, 0, unit, source, System.currentTimeMillis(), false, false, false);
        }
    }

    public static final class TelemetrySnapshot {
        public final Measurement designCapacityMah;
        public final Measurement actualCapacityMah;
        public final Measurement currentMa;
        public final Measurement voltageV;
        public final Measurement powerW;
        public final Measurement temperatureC;
        public final boolean isCharging;
        public final String chargingStatus;

        public TelemetrySnapshot(Measurement designCapacityMah, Measurement actualCapacityMah,
                                 Measurement currentMa, Measurement voltageV, Measurement powerW,
                                 Measurement temperatureC, boolean isCharging, String chargingStatus) {
            this.designCapacityMah = designCapacityMah;
            this.actualCapacityMah = actualCapacityMah;
            this.currentMa = currentMa;
            this.voltageV = voltageV;
            this.powerW = powerW;
            this.temperatureC = temperatureC;
            this.isCharging = isCharging;
            this.chargingStatus = chargingStatus;
        }
    }

    private static volatile LiveTelemetryController sInstance;

    private final Handler mMainHandler = new Handler(Looper.getMainLooper());
    private HandlerThread mWorkerThread;
    private Handler mWorkerHandler;

    private WeakReference<Object> mActiveFragmentRef;
    private TelemetryListener mListener;
    private Context mAppContext;
    private BroadcastReceiver mBatteryReceiver;
    private volatile boolean mRunning = false;

    private Measurement mLastValidCurrent;
    private Measurement mLastValidVoltage;
    private Measurement mLastValidPower;
    private Measurement mLastValidDesignCap;
    private Measurement mLastValidActualCap;
    private TelemetrySnapshot mLatestSnapshot;

    private final Runnable mTickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!mRunning) return;
            sampleAndDispatch();
            Handler wh = mWorkerHandler;
            if (mRunning && wh != null) {
                wh.removeCallbacks(this);
                wh.postDelayed(this, REFRESH_INTERVAL_MS);
            }
        }
    };

    private LiveTelemetryController() {}

    public static LiveTelemetryController getInstance() {
        if (sInstance == null) {
            synchronized (LiveTelemetryController.class) {
                if (sInstance == null) {
                    sInstance = new LiveTelemetryController();
                }
            }
        }
        return sInstance;
    }

    private synchronized void ensureWorker() {
        if (mWorkerThread == null || !mWorkerThread.isAlive()) {
            mWorkerThread = new HandlerThread("HbiScTelemetry");
            mWorkerThread.start();
            mWorkerHandler = new Handler(mWorkerThread.getLooper());
        }
    }

    public synchronized void start(Context context, Object fragment, TelemetryListener listener) {
        if (context == null || fragment == null || listener == null) return;
        Context app = context.getApplicationContext();
        mAppContext = (app != null) ? app : context;
        mActiveFragmentRef = new WeakReference<>(fragment);
        mListener = listener;
        ensureWorker();

        registerReceiverIfNeeded();

        if (!mRunning) {
            mRunning = true;
            mWorkerHandler.removeCallbacks(mTickRunnable);
            mWorkerHandler.post(mTickRunnable);
            XposedBridge.log(TAG + " Started 1s live telemetry for ChargeProtectFragment");
        } else {
            // Immediate refresh on resume if already active
            mWorkerHandler.removeCallbacks(mTickRunnable);
            mWorkerHandler.post(mTickRunnable);
        }
    }

    public synchronized void stop(Object fragment) {
        Object active = mActiveFragmentRef != null ? mActiveFragmentRef.get() : null;
        if (fragment != null && active != null && fragment != active) {
            return;
        }
        mRunning = false;
        if (mWorkerHandler != null) {
            mWorkerHandler.removeCallbacks(mTickRunnable);
        }
        mMainHandler.removeCallbacksAndMessages(null);
        unregisterReceiver();
        mActiveFragmentRef = null;
        mListener = null;
        XposedBridge.log(TAG + " Stopped live telemetry");
    }

    public TelemetrySnapshot readSnapshotSync(Context context) {
        if (context != null && mAppContext == null) {
            Context app = context.getApplicationContext();
            mAppContext = (app != null) ? app : context;
        }
        TelemetrySnapshot snap = readTelemetryInternal(mAppContext != null ? mAppContext : context);
        mLatestSnapshot = snap;
        return snap;
    }

    public TelemetrySnapshot getLatestSnapshot() {
        return mLatestSnapshot;
    }

    private void registerReceiverIfNeeded() {
        if (mBatteryReceiver != null || mAppContext == null) return;
        try {
            mBatteryReceiver = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    if (!mRunning || mWorkerHandler == null) return;
                    mWorkerHandler.post(() -> sampleAndDispatch());
                }
            };
            mAppContext.registerReceiver(mBatteryReceiver, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (Throwable t) {
            mBatteryReceiver = null;
        }
    }

    private void unregisterReceiver() {
        if (mBatteryReceiver != null && mAppContext != null) {
            try {
                mAppContext.unregisterReceiver(mBatteryReceiver);
            } catch (Throwable ignored) {}
        }
        mBatteryReceiver = null;
    }

    private void sampleAndDispatch() {
        if (!mRunning || mAppContext == null) return;
        TelemetrySnapshot snap = readTelemetryInternal(mAppContext);
        mLatestSnapshot = snap;

        mMainHandler.post(() -> {
            if (!mRunning) return;
            Object frag = mActiveFragmentRef != null ? mActiveFragmentRef.get() : null;
            TelemetryListener l = mListener;
            if (frag != null && l != null) {
                try {
                    Boolean resumed = (Boolean) XposedHelpers.callMethod(frag, "isResumed");
                    if (Boolean.TRUE.equals(resumed)) {
                        l.onTelemetryUpdated(frag, snap);
                    }
                } catch (Throwable t) {
                    // Fallback if isResumed check unavailable
                    l.onTelemetryUpdated(frag, snap);
                }
            }
        });
    }

    private TelemetrySnapshot readTelemetryInternal(Context context) {
        long now = System.currentTimeMillis();

        Intent sticky = null;
        if (context != null) {
            try {
                sticky = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            } catch (Throwable ignored) {}
        }
        BatteryManager bm = null;
        if (context != null) {
            try {
                bm = (BatteryManager) context.getSystemService(Context.BATTERY_SERVICE);
            } catch (Throwable ignored) {}
        }

        // 1. Resolve true hardware charging/discharging direction
        String statusStr = readSysfsString(BATT_PATH + "status");
        if (statusStr == null || statusStr.isEmpty()) {
            statusStr = readSysfsString(BMS_PATH + "status");
        }
        if ((statusStr == null || statusStr.isEmpty()) && sticky != null) {
            int st = sticky.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
            switch (st) {
                case BatteryManager.BATTERY_STATUS_CHARGING: statusStr = "Charging"; break;
                case BatteryManager.BATTERY_STATUS_DISCHARGING: statusStr = "Discharging"; break;
                case BatteryManager.BATTERY_STATUS_FULL: statusStr = "Full"; break;
                case BatteryManager.BATTERY_STATUS_NOT_CHARGING: statusStr = "Not charging"; break;
                default: statusStr = "Unknown"; break;
            }
        }
        if (statusStr == null) statusStr = "Unknown";

        boolean isCharging = "Charging".equalsIgnoreCase(statusStr);
        boolean isDischarging = "Discharging".equalsIgnoreCase(statusStr) || "Not charging".equalsIgnoreCase(statusStr);
        if (!isCharging && !isDischarging && sticky != null) {
            int plug = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
            if ("Full".equalsIgnoreCase(statusStr)) {
                isCharging = false;
            } else {
                isCharging = plug != 0;
                isDischarging = !isCharging;
            }
        }

        // 2. Design Capacity (never substitute remaining capacity, never fabricate)
        Measurement designCap = readDesignCapacity(now);
        if (designCap.valid) {
            mLastValidDesignCap = designCap;
        } else if (mLastValidDesignCap != null && (now - mLastValidDesignCap.timestampMs) <= STALE_GRACE_MS) {
            designCap = markStale(mLastValidDesignCap);
        }

        // 3. Actual Full Charge Capacity (never use charge_counter remaining capacity)
        Measurement actualCap = readActualCapacity(now);
        if (actualCap.valid) {
            mLastValidActualCap = actualCap;
        } else if (mLastValidActualCap != null && (now - mLastValidActualCap.timestampMs) <= STALE_GRACE_MS) {
            actualCap = markStale(mLastValidActualCap);
        }

        // 4. Voltage (strictly positive, V)
        Measurement voltage = readVoltage(now, sticky);
        if (voltage.valid) {
            mLastValidVoltage = voltage;
        } else if (mLastValidVoltage != null && (now - mLastValidVoltage.timestampMs) <= STALE_GRACE_MS) {
            voltage = markStale(mLastValidVoltage);
        }

        // 5. Current (mA: + when charging, - when discharging; raw sensor magnitude is normalized by status)
        Measurement current = readCurrent(now, bm, isCharging, statusStr);
        if (current.valid) {
            mLastValidCurrent = current;
        } else if (mLastValidCurrent != null && (now - mLastValidCurrent.timestampMs) <= STALE_GRACE_MS) {
            current = markStale(mLastValidCurrent);
        }

        // 6. Power (W = V * I, + when charging, - when discharging)
        Measurement power;
        if (current.valid && voltage.valid) {
            double v = voltage.convertedValue;
            double ma = current.convertedValue;
            double w = v * (ma / 1000.0);
            if (Math.abs(ma) < 0.5) w = 0.0;
            String src = current.stale || voltage.stale ? "Calculated (V × I, cached)" : "Calculated (V × I)";
            power = new Measurement(w, w, "W", src, Math.min(current.timestampMs, voltage.timestampMs),
                    true, true, current.stale || voltage.stale);
            if (!power.stale) {
                mLastValidPower = power;
            }
        } else if (mLastValidPower != null && (now - mLastValidPower.timestampMs) <= STALE_GRACE_MS) {
            power = markStale(mLastValidPower);
        } else {
            power = Measurement.unavailable("W", "Calculated (V × I)");
        }

        // 7. Temperature (°C)
        Measurement temp = readTemperature(now, sticky);

        return new TelemetrySnapshot(designCap, actualCap, current, voltage, power, temp, isCharging, statusStr);
    }

    private static Measurement markStale(Measurement m) {
        return new Measurement(m.rawValue, m.convertedValue, m.unit, m.source,
                m.timestampMs, m.valid, m.available, true);
    }

    private static Measurement readDesignCapacity(long now) {
        long val = readSysfsPositiveLong(BMS_PATH + "design_capacity");
        String src = BMS_PATH + "design_capacity";
        if (val > 1000 && val < 30000) {
            return new Measurement(val, val, "mAh", src, now, true, true, false);
        }
        val = readSysfsPositiveLong(BATT_PATH + "design_capacity");
        src = BATT_PATH + "design_capacity";
        if (val > 1000 && val < 30000) {
            return new Measurement(val, val, "mAh", src, now, true, true, false);
        }
        val = readSysfsPositiveLong(BMS_PATH + "charge_full_design");
        src = BMS_PATH + "charge_full_design";
        if (val > 100000) {
            return new Measurement(val, val / 1000.0, "mAh", src, now, true, true, false);
        } else if (val > 1000 && val < 30000) {
            return new Measurement(val, val, "mAh", src, now, true, true, false);
        }
        val = readSysfsPositiveLong(BATT_PATH + "charge_full_design");
        src = BATT_PATH + "charge_full_design";
        if (val > 100000) {
            return new Measurement(val, val / 1000.0, "mAh", src, now, true, true, false);
        } else if (val > 1000 && val < 30000) {
            return new Measurement(val, val, "mAh", src, now, true, true, false);
        }
        return Measurement.unavailable("mAh", "sysfs:design_capacity");
    }

    private static Measurement readActualCapacity(long now) {
        long val = readSysfsPositiveLong(BMS_PATH + "fcc");
        String src = BMS_PATH + "fcc";
        if (val > 1000 && val < 30000) {
            return new Measurement(val, val, "mAh", src, now, true, true, false);
        } else if (val > 100000) {
            return new Measurement(val, val / 1000.0, "mAh", src, now, true, true, false);
        }
        val = readSysfsPositiveLong(BATT_PATH + "fcc");
        src = BATT_PATH + "fcc";
        if (val > 1000 && val < 30000) {
            return new Measurement(val, val, "mAh", src, now, true, true, false);
        } else if (val > 100000) {
            return new Measurement(val, val / 1000.0, "mAh", src, now, true, true, false);
        }
        val = readSysfsPositiveLong(BMS_PATH + "charge_full");
        src = BMS_PATH + "charge_full";
        if (val > 100000) {
            return new Measurement(val, val / 1000.0, "mAh", src, now, true, true, false);
        } else if (val > 1000 && val < 30000) {
            return new Measurement(val, val, "mAh", src, now, true, true, false);
        }
        val = readSysfsPositiveLong(BATT_PATH + "charge_full");
        src = BATT_PATH + "charge_full";
        if (val > 100000) {
            return new Measurement(val, val / 1000.0, "mAh", src, now, true, true, false);
        } else if (val > 1000 && val < 30000) {
            return new Measurement(val, val, "mAh", src, now, true, true, false);
        }
        return Measurement.unavailable("mAh", "sysfs:charge_full");
    }

    private static Measurement readVoltage(long now, Intent sticky) {
        // Real-time kernel ADC first; sticky Intent is slower / throttled
        long raw = readSysfsPositiveLong(BATT_PATH + "voltage_now");
        String src = BATT_PATH + "voltage_now";
        if (raw <= 0) {
            raw = readSysfsPositiveLong(BMS_PATH + "voltage_now");
            src = BMS_PATH + "voltage_now";
        }
        if (raw > 100000) {
            double v = Math.abs(raw / 1_000_000.0);
            if (v >= 2.5 && v <= 12.0) {
                return new Measurement(raw, v, "V", src, now, true, true, false);
            }
        } else if (raw > 2000 && raw < 20000) {
            double v = Math.abs(raw / 1000.0);
            return new Measurement(raw, v, "V", src, now, true, true, false);
        }
        if (sticky != null) {
            int mv = sticky.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            if (mv > 2000) {
                double v = Math.abs(mv / 1000.0);
                return new Measurement(mv, v, "V", "BatteryManager.EXTRA_VOLTAGE", now, true, true, false);
            }
        }
        return Measurement.unavailable("V", "voltage_now");
    }

    private static Measurement readCurrent(long now, BatteryManager bm, boolean isCharging, String statusStr) {
        Long rawUa = readSysfsSignedNullable(BATT_PATH + "current_now");
        String src = BATT_PATH + "current_now";
        if (rawUa == null) {
            rawUa = readSysfsSignedNullable(BMS_PATH + "current_now");
            src = BMS_PATH + "current_now";
        }
        if (rawUa == null && bm != null) {
            try {
                int bmVal = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
                if (bmVal != Integer.MIN_VALUE) {
                    rawUa = (long) bmVal;
                    src = "BatteryManager.BATTERY_PROPERTY_CURRENT_NOW";
                }
            } catch (Throwable ignored) {}
        }
        if (rawUa == null) {
            return Measurement.unavailable("mA", "current_now");
        }

        // Linux power_supply & Android BatteryManager report current_now in microamperes (µA)
        double absMa = Math.abs(rawUa) / 1000.0;
        if (absMa > 30000.0) {
            // Guard against corrupted sensor spike
            return Measurement.unavailable("mA", src);
        }

        double signedMa;
        if ("Full".equalsIgnoreCase(statusStr) && absMa < 5.0) {
            signedMa = 0.0;
        } else if (absMa < 0.5) {
            signedMa = 0.0;
        } else {
            signedMa = isCharging ? absMa : -absMa;
        }
        return new Measurement(rawUa, signedMa, "mA", src, now, true, true, false);
    }

    private static Measurement readTemperature(long now, Intent sticky) {
        long rawT = readSysfsPositiveLong(BATT_PATH + "temp");
        String src = BATT_PATH + "temp";
        if (rawT <= 0) {
            rawT = readSysfsPositiveLong(BMS_PATH + "temp");
            src = BMS_PATH + "temp";
        }
        if (rawT > 0) {
            double c = (rawT > 1000) ? (rawT / 1000.0) : (rawT / 10.0);
            if (c >= -20.0 && c <= 90.0) {
                return new Measurement(rawT, c, "°C", src, now, true, true, false);
            }
        }
        if (sticky != null) {
            int rawSticky = sticky.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Integer.MIN_VALUE);
            if (rawSticky != Integer.MIN_VALUE && rawSticky > -200 && rawSticky < 900) {
                return new Measurement(rawSticky, rawSticky / 10.0, "°C", "BatteryManager.EXTRA_TEMPERATURE", now, true, true, false);
            }
        }
        return Measurement.unavailable("°C", "temp");
    }

    public static String formatCapacity(Measurement m) {
        if (m == null || !m.valid || !m.available || m.convertedValue <= 0) {
            return "N/A";
        }
        return Math.round(m.convertedValue) + " mAh";
    }

    public static String formatCurrent(Measurement m) {
        if (m == null || !m.valid || !m.available) {
            return "N/A";
        }
        long rounded = Math.round(m.convertedValue);
        if (rounded > 0) return "+" + rounded + " mA";
        if (rounded < 0) return rounded + " mA";
        return "0 mA";
    }

    public static String formatVoltage(Measurement m) {
        if (m == null || !m.valid || !m.available || m.convertedValue <= 0) {
            return "N/A";
        }
        return String.format(Locale.US, "%.2f V", Math.abs(m.convertedValue));
    }

    public static String formatPower(Measurement m) {
        if (m == null || !m.valid || !m.available) {
            return "N/A";
        }
        double w = m.convertedValue;
        if (Math.abs(w) < 0.05) {
            return "0.0 W";
        }
        if (w > 0) {
            return String.format(Locale.US, "+%.1f W", w);
        }
        return String.format(Locale.US, "-%.1f W", Math.abs(w));
    }

    private static long readSysfsPositiveLong(String path) {
        Long val = readSysfsSignedNullable(path);
        return (val != null && val > 0) ? val : -1L;
    }

    private static Long readSysfsSignedNullable(String path) {
        try {
            File file = new File(path);
            if (file.exists() && file.canRead()) {
                try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                    String line = br.readLine();
                    if (line != null) {
                        return Long.parseLong(line.trim());
                    }
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static String readSysfsString(String path) {
        try {
            File file = new File(path);
            if (file.exists() && file.canRead()) {
                try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                    String line = br.readLine();
                    if (line != null) return line.trim();
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }
}
