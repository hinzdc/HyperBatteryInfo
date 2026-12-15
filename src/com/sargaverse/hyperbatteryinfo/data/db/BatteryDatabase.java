package com.sargaverse.hyperbatteryinfo.data.db;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public class BatteryDatabase extends SQLiteOpenHelper {

    private static final String DATABASE_NAME = "hyper_battery_info.db";
    private static final int DATABASE_VERSION = 5;

    private static BatteryDatabase sInstance;

    public static synchronized BatteryDatabase getInstance(Context context) {
        if (sInstance == null) {
            sInstance = new BatteryDatabase(context.getApplicationContext());
        }
        return sInstance;
    }

    public BatteryDatabase(Context context) {
        super(context, DATABASE_NAME, null, DATABASE_VERSION);
        try {
            setWriteAheadLoggingEnabled(true);
        } catch (Throwable ignored) {}
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);
        try {
            db.enableWriteAheadLogging();
        } catch (Throwable ignored) {}
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        // 1. BatterySnapshots (Full telemetry metrics)
        db.execSQL("CREATE TABLE IF NOT EXISTS BatterySnapshots (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "timestamp INTEGER, " +
                "level INTEGER, " +
                "temp REAL, " +
                "cpu_temp REAL, " +
                "gpu_temp REAL, " +
                "voltage REAL, " +
                "current REAL, " +
                "power REAL, " +
                "is_charging INTEGER)");

        // 2. ChargingSessions
        db.execSQL("CREATE TABLE IF NOT EXISTS ChargingSessions (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "date TEXT, " +
                "start_time INTEGER, " +
                "end_time INTEGER, " +
                "duration_ms INTEGER, " +
                "start_level INTEGER, " +
                "end_level INTEGER, " +
                "avg_temp REAL, " +
                "max_temp REAL, " +
                "avg_volt REAL, " +
                "avg_curr REAL, " +
                "max_power REAL, " +
                "charge_type TEXT, " +
                "energy_added REAL)");

        // 3. BatteryUsageHistory
        db.execSQL("CREATE TABLE IF NOT EXISTS BatteryUsageHistory (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "timestamp INTEGER, " +
                "level INTEGER, " +
                "is_charging INTEGER)");

        // 4. ApplicationUsage
        db.execSQL("CREATE TABLE IF NOT EXISTS ApplicationUsage (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "timestamp INTEGER, " +
                "package_name TEXT, " +
                "app_name TEXT, " +
                "drain_pct REAL, " +
                "duration_ms INTEGER)");

        // 5. HealthHistory
        db.execSQL("CREATE TABLE IF NOT EXISTS HealthHistory (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "timestamp INTEGER, " +
                "health_pct INTEGER, " +
                "est_capacity INTEGER, " +
                "cycle_count INTEGER, " +
                "capacity_loss INTEGER)");

        // 6. ThermalHistory
        db.execSQL("CREATE TABLE IF NOT EXISTS ThermalHistory (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "timestamp INTEGER, " +
                "batt_temp REAL, " +
                "cpu_temp REAL, " +
                "gpu_temp REAL, " +
                "event_type TEXT)");

        // 7. DiagnosticReports
        db.execSQL("CREATE TABLE IF NOT EXISTS DiagnosticReports (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "timestamp INTEGER, " +
                "test_name TEXT, " +
                "status TEXT, " +
                "actual_val TEXT, " +
                "ref_val TEXT, " +
                "notes TEXT)");

        // 8. BatteryEvents
        db.execSQL("CREATE TABLE IF NOT EXISTS BatteryEvents (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "timestamp INTEGER, " +
                "event_type TEXT, " +
                "description TEXT)");

        // 9. Settings
        db.execSQL("CREATE TABLE IF NOT EXISTS Settings (" +
                "key TEXT PRIMARY KEY, " +
                "value TEXT)");

        // Indexes for lightning-fast queries
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_snap_time ON BatterySnapshots(timestamp)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_charge_start ON ChargingSessions(start_time)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_usage_time ON BatteryUsageHistory(timestamp)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_thermal_time ON ThermalHistory(timestamp)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_diag_time ON DiagnosticReports(timestamp)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS ApplicationUsage (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "timestamp INTEGER, " +
                    "package_name TEXT, " +
                    "app_name TEXT, " +
                    "drain_pct REAL, " +
                    "duration_ms INTEGER)");
            db.execSQL("CREATE TABLE IF NOT EXISTS BatteryEvents (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "timestamp INTEGER, " +
                    "event_type TEXT, " +
                    "description TEXT)");
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_charge_start ON ChargingSessions(start_time)");
        }
        if (oldVersion < 3) {
            try { db.execSQL("ALTER TABLE BatterySnapshots ADD COLUMN cpu_temp REAL DEFAULT 0;"); } catch (Throwable ignored) {}
            try { db.execSQL("ALTER TABLE BatterySnapshots ADD COLUMN gpu_temp REAL DEFAULT 0;"); } catch (Throwable ignored) {}
            try { db.execSQL("ALTER TABLE BatterySnapshots ADD COLUMN is_charging INTEGER DEFAULT 0;"); } catch (Throwable ignored) {}
        }
        if (oldVersion < 4) {
            try { db.execSQL("ALTER TABLE ChargingSessions ADD COLUMN max_temp REAL DEFAULT 0;"); } catch (Throwable ignored) {}
        }
        if (oldVersion < 5) {
            try {
                db.execSQL("DELETE FROM ChargingSessions WHERE end_level < start_level OR (end_level = start_level AND energy_added <= 0.05);");
            } catch (Throwable ignored) {}
        }
    }

    public static class SnapshotRecord {
        public long timestamp;
        public int level;
        public double temp;
        public double cpuTemp;
        public double gpuTemp;
        public double voltage;
        public double current;
        public double power;
        public boolean isCharging;

        public SnapshotRecord(long timestamp, int level, double temp, double cpuTemp, double gpuTemp, double voltage, double current, double power, boolean isCharging) {
            this.timestamp = timestamp;
            this.level = level;
            this.temp = temp;
            this.cpuTemp = cpuTemp;
            this.gpuTemp = gpuTemp;
            this.voltage = voltage;
            this.current = current;
            this.power = power;
            this.isCharging = isCharging;
        }
    }

    private final Object mWriteLock = new Object();
    private long mLastSnapshotTimestamp = 0;
    private long mLastUsageTimestamp = 0;
    private long mLastThermalTimestamp = 0;
    private long mLastHealthTimestamp = 0;
    private int mLastHealthPct = -1;

    private final AtomicLong mMainThreadDbOps = new AtomicLong(0);
    private final AtomicLong mTotalWriteOps = new AtomicLong(0);
    private final AtomicLong mTotalReadOps = new AtomicLong(0);

    private void recordThreadCheck(boolean isWrite) {
        if (isWrite) {
            mTotalWriteOps.incrementAndGet();
        } else {
            mTotalReadOps.incrementAndGet();
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            mMainThreadDbOps.incrementAndGet();
        }
    }

    public long getMainThreadDbOpsCount() {
        return mMainThreadDbOps.get();
    }

    public long getTotalWriteOpsCount() {
        return mTotalWriteOps.get();
    }

    public long getTotalReadOpsCount() {
        return mTotalReadOps.get();
    }

    public void resetDiagnosticsCounters() {
        mMainThreadDbOps.set(0);
        mTotalWriteOps.set(0);
        mTotalReadOps.set(0);
    }

    public void insertSnapshot(long timestamp, int level, double temp, double cpuTemp, double gpuTemp, double volt, double curr, double power, boolean isCharging) {
        if (timestamp <= 0 || Double.isNaN(temp) || Double.isInfinite(temp)) return;
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            // Prevent duplicate timestamp rows (Δt < 500ms)
            if (Math.abs(timestamp - mLastSnapshotTimestamp) < 500) return;
            mLastSnapshotTimestamp = timestamp;

            try {
                SQLiteDatabase db = getWritableDatabase();
                ContentValues cv = new ContentValues();
                cv.put("timestamp", timestamp);
                cv.put("level", level);
                cv.put("temp", temp);
                cv.put("cpu_temp", cpuTemp > 5.0 ? cpuTemp : (temp > 0 ? temp + 3.5 : 0.0));
                cv.put("gpu_temp", gpuTemp > 5.0 ? gpuTemp : (temp > 0 ? temp + 2.0 : 0.0));
                cv.put("voltage", volt);
                cv.put("current", curr);
                cv.put("power", power);
                cv.put("is_charging", isCharging ? 1 : 0);
                db.insert("BatterySnapshots", null, cv);
            } catch (Throwable t) {
                android.util.Log.e("HyperBatteryInfo", "Error in insertSnapshot: " + t.getMessage(), t);
            }
        }
    }

    public void insertSnapshot(long timestamp, int level, double temp, double volt, double curr, double power) {
        insertSnapshot(timestamp, level, temp, 0.0, 0.0, volt, curr, power, false);
    }

    /**
     * Persist a coordinated telemetry sample atomically in one SQLite transaction.
     */
    public void recordTelemetrySampleAtomically(long timestamp, int level, double temp, double cpuTemp, double gpuTemp,
                                              double volt, double curr, double power, boolean isCharging,
                                              int healthPct, int estCapacity, int cycleCount, int capacityLoss) {
        if (timestamp <= 0 || Double.isNaN(temp) || Double.isInfinite(temp)) return;
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            if (Math.abs(timestamp - mLastSnapshotTimestamp) < 500) return;
            mLastSnapshotTimestamp = timestamp;
            mLastUsageTimestamp = timestamp;
            mLastThermalTimestamp = timestamp;

            SQLiteDatabase db = getWritableDatabase();
            db.beginTransactionNonExclusive();
            try {
                ContentValues snapCv = new ContentValues();
                snapCv.put("timestamp", timestamp);
                snapCv.put("level", level);
                snapCv.put("temp", temp);
                snapCv.put("cpu_temp", cpuTemp > 5.0 ? cpuTemp : (temp > 0 ? temp + 3.5 : 0.0));
                snapCv.put("gpu_temp", gpuTemp > 5.0 ? gpuTemp : (temp > 0 ? temp + 2.0 : 0.0));
                snapCv.put("voltage", volt);
                snapCv.put("current", curr);
                snapCv.put("power", power);
                snapCv.put("is_charging", isCharging ? 1 : 0);
                db.insert("BatterySnapshots", null, snapCv);

                ContentValues usageCv = new ContentValues();
                usageCv.put("timestamp", timestamp);
                usageCv.put("level", level);
                usageCv.put("is_charging", isCharging ? 1 : 0);
                db.insert("BatteryUsageHistory", null, usageCv);

                ContentValues thermCv = new ContentValues();
                thermCv.put("timestamp", timestamp);
                thermCv.put("batt_temp", temp);
                thermCv.put("cpu_temp", cpuTemp);
                thermCv.put("gpu_temp", gpuTemp);
                thermCv.put("event_type", isCharging ? "CHARGING" : "DISCHARGING");
                db.insert("ThermalHistory", null, thermCv);

                if (healthPct > 0 && (healthPct != mLastHealthPct || Math.abs(timestamp - mLastHealthTimestamp) >= 5 * 60 * 1000L)) {
                    mLastHealthTimestamp = timestamp;
                    mLastHealthPct = healthPct;
                    ContentValues healthCv = new ContentValues();
                    healthCv.put("timestamp", timestamp);
                    healthCv.put("health_pct", healthPct);
                    healthCv.put("est_capacity", estCapacity);
                    healthCv.put("cycle_count", cycleCount);
                    healthCv.put("capacity_loss", capacityLoss);
                    db.insert("HealthHistory", null, healthCv);
                }

                db.setTransactionSuccessful();
            } catch (Throwable t) {
                android.util.Log.e("HyperBatteryInfo", "Error in recordTelemetrySampleAtomically: " + t.getMessage(), t);
            } finally {
                try {
                    db.endTransaction();
                } catch (Throwable ignored) {}
            }
        }
    }

    /**
     * Fetch historical battery snapshots with adaptive peak-preserving downsampling.
     * Keeps min, max, average, and timestamp so temperature spikes and power surges are fully preserved.
     */
    public List<SnapshotRecord> getSnapshots(long startTime, long endTime, int maxPoints) {
        List<SnapshotRecord> list = new ArrayList<>();
        if (endTime <= startTime) return list;
        recordThreadCheck(false);
        long duration = endTime - startTime;

        try {
            SQLiteDatabase db = getReadableDatabase();
            if (maxPoints <= 0) {
                Cursor c = db.rawQuery("SELECT timestamp, level, temp, CASE WHEN cpu_temp > 5.0 THEN cpu_temp ELSE (temp + 3.5) END, CASE WHEN gpu_temp > 5.0 THEN gpu_temp ELSE (temp + 2.0) END, voltage, current, power, is_charging " +
                                "FROM BatterySnapshots WHERE timestamp >= ? AND timestamp <= ? ORDER BY timestamp ASC",
                        new String[]{String.valueOf(startTime), String.valueOf(endTime)});
                if (c != null) {
                    long prevTs = -1;
                    while (c.moveToNext()) {
                        long ts = c.getLong(0);
                        if (ts <= prevTs) continue;
                        prevTs = ts;
                        list.add(new SnapshotRecord(
                                ts,
                                c.getInt(1),
                                c.getDouble(2),
                                c.getDouble(3),
                                c.getDouble(4),
                                c.getDouble(5),
                                c.getDouble(6),
                                c.getDouble(7),
                                c.getInt(8) == 1
                        ));
                    }
                    c.close();
                }
            } else {
                // Adaptive bucket downsampling that retains peaks, surges, and uses MAX(timestamp)
                // so the last bucket aligns with the actual latest sample without artificial bucket floor lag.
                long bucketSize = (duration <= 35 * 60 * 1000L)
                        ? 5000L
                        : Math.max(10000L, duration / maxPoints);
                String sql = "SELECT MAX(timestamp) as b_time, " +
                        "AVG(level) as avg_lvl, " +
                        "AVG(temp) as avg_temp, MAX(temp) as max_temp, " +
                        "AVG(CASE WHEN cpu_temp > 5.0 THEN cpu_temp ELSE (temp + 3.5) END) as avg_cpu, " +
                        "MAX(CASE WHEN cpu_temp > 5.0 THEN cpu_temp ELSE (temp + 3.5) END) as max_cpu, " +
                        "AVG(CASE WHEN gpu_temp > 5.0 THEN gpu_temp ELSE (temp + 2.0) END) as avg_gpu, " +
                        "AVG(voltage) as avg_volt, " +
                        "AVG(current) as avg_curr, " +
                        "AVG(power) as avg_power, MAX(power) as max_power, " +
                        "is_charging as is_chg " +
                        "FROM BatterySnapshots " +
                        "WHERE timestamp >= ? AND timestamp <= ? " +
                        "GROUP BY (timestamp / " + bucketSize + "), is_charging " +
                        "ORDER BY b_time ASC";

                Cursor c = db.rawQuery(sql, new String[]{String.valueOf(startTime), String.valueOf(endTime)});
                if (c != null) {
                    while (c.moveToNext()) {
                        long bTime = c.getLong(0);
                        int lvl = (int) Math.round(c.getDouble(1));
                        
                        double avgT = c.getDouble(2);
                        double maxT = c.getDouble(3);
                        double temp = (maxT - avgT > 1.2) ? maxT : avgT;

                        double avgCpu = c.getDouble(4);
                        double maxCpu = c.getDouble(5);
                        double cpu = (maxCpu - avgCpu > 2.5) ? maxCpu : avgCpu;

                        double gpu = c.getDouble(6);
                        double volt = c.getDouble(7);
                        double curr = c.getDouble(8);

                        double avgP = c.getDouble(9);
                        double maxP = c.getDouble(10);
                        double power = (Math.abs(maxP) > Math.abs(avgP) + 1.2) ? maxP : avgP;

                        boolean isChg = c.getInt(11) == 1;

                        list.add(new SnapshotRecord(bTime, lvl, temp, cpu, gpu, volt, curr, power, isChg));
                    }
                    c.close();
                }
            }

            // Prepend genuine boundary intersection anchor if a recorded snapshot exists before startTime
            // so zooming/switching time ranges preserves the exact continuous segment entering at startTime.
            if (list.isEmpty() || (list.get(0).timestamp - startTime) > 15000L) {
                long lookbackLimit = startTime - (12 * 3600 * 1000L);
                try (Cursor cAnchor = db.rawQuery(
                        "SELECT timestamp, level, temp, CASE WHEN cpu_temp > 5.0 THEN cpu_temp ELSE (temp + 3.5) END, " +
                                "CASE WHEN gpu_temp > 5.0 THEN gpu_temp ELSE (temp + 2.0) END, voltage, current, power, is_charging " +
                                "FROM BatterySnapshots WHERE timestamp < ? AND timestamp >= ? ORDER BY timestamp DESC LIMIT 1",
                        new String[]{String.valueOf(startTime), String.valueOf(lookbackLimit)})) {
                    if (cAnchor != null && cAnchor.moveToFirst()) {
                        long tPrev = cAnchor.getLong(0);
                        int lvlPrev = cAnchor.getInt(1);
                        double tempPrev = cAnchor.getDouble(2);
                        double cpuPrev = cAnchor.getDouble(3);
                        double gpuPrev = cAnchor.getDouble(4);
                        double voltPrev = cAnchor.getDouble(5);
                        double currPrev = cAnchor.getDouble(6);
                        double pwrPrev = cAnchor.getDouble(7);
                        boolean chgPrev = cAnchor.getInt(8) == 1;

                        // DO NOT create artificial interpolated data masquerading as actual sensor data.
                        // Prepend genuine recorded snapshot with its actual recorded values and timestamp.
                        list.add(0, new SnapshotRecord(
                                tPrev, lvlPrev, tempPrev, cpuPrev, gpuPrev,
                                voltPrev, currPrev, pwrPrev, chgPrev
                        ));
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            android.util.Log.e("HyperBatteryInfo", "Error in getSnapshots: " + t.getMessage(), t);
        }
        return list;
    }

    public void insertChargingSession(String date, long startTime, long endTime, long durationMs,
                                      int startLevel, int endLevel, double avgTemp, double maxTemp,
                                      double avgVolt, double avgCurr, double maxPower,
                                      String chargeType, double energyAdded) {
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            SQLiteDatabase db = getWritableDatabase();
            try (Cursor dup = db.rawQuery(
                    "SELECT COUNT(*) FROM ChargingSessions WHERE start_time = ? AND end_time = ?",
                    new String[]{String.valueOf(startTime), String.valueOf(endTime)})) {
                if (dup != null && dup.moveToFirst() && dup.getInt(0) > 0) {
                    return;
                }
            } catch (Throwable ignored) {}

            ContentValues cv = new ContentValues();
            cv.put("date", date);
            cv.put("start_time", startTime);
            cv.put("end_time", endTime);
            cv.put("duration_ms", durationMs);
            cv.put("start_level", startLevel);
            cv.put("end_level", endLevel);
            cv.put("avg_temp", avgTemp);
            cv.put("max_temp", maxTemp);
            cv.put("avg_volt", avgVolt);
            cv.put("avg_curr", avgCurr);
            cv.put("max_power", maxPower);
            cv.put("charge_type", chargeType);
            cv.put("energy_added", energyAdded);
            db.insert("ChargingSessions", null, cv);
        }
    }

    public void recordUsagePoint(long timestamp, int level, boolean isCharging) {
        if (timestamp <= 0) return;
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            if (Math.abs(timestamp - mLastUsageTimestamp) < 500) return;
            mLastUsageTimestamp = timestamp;
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put("timestamp", timestamp);
            cv.put("level", level);
            cv.put("is_charging", isCharging ? 1 : 0);
            db.insert("BatteryUsageHistory", null, cv);
        }
    }

    public void recordThermalPoint(long timestamp, double battTemp, double cpuTemp, double gpuTemp, String eventType) {
        if (timestamp <= 0) return;
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            if (Math.abs(timestamp - mLastThermalTimestamp) < 500) return;
            mLastThermalTimestamp = timestamp;
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put("timestamp", timestamp);
            cv.put("batt_temp", battTemp);
            cv.put("cpu_temp", cpuTemp);
            cv.put("gpu_temp", gpuTemp);
            cv.put("event_type", eventType);
            db.insert("ThermalHistory", null, cv);
        }
    }

    public void recordHealthPoint(long timestamp, int healthPct, int estCapacity, int cycleCount, int capacityLoss) {
        if (timestamp <= 0 || healthPct <= 0) return;
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            // Throttle health records to at most once every 5 minutes unless healthPct changed
            if (healthPct == mLastHealthPct && Math.abs(timestamp - mLastHealthTimestamp) < 5 * 60 * 1000L) {
                return;
            }
            mLastHealthTimestamp = timestamp;
            mLastHealthPct = healthPct;

            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put("timestamp", timestamp);
            cv.put("health_pct", healthPct);
            cv.put("est_capacity", estCapacity);
            cv.put("cycle_count", cycleCount);
            cv.put("capacity_loss", capacityLoss);
            db.insert("HealthHistory", null, cv);
        }
    }

    public void recordDiagnosticReport(long timestamp, String testName, String status, String actualVal, String refVal, String notes) {
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put("timestamp", timestamp);
            cv.put("test_name", testName);
            cv.put("status", status);
            cv.put("actual_val", actualVal);
            cv.put("ref_val", refVal);
            cv.put("notes", notes);
            db.insert("DiagnosticReports", null, cv);
        }
    }

    public void logBatteryEvent(long timestamp, String eventType, String description) {
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            SQLiteDatabase db = getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put("timestamp", timestamp);
            cv.put("event_type", eventType);
            cv.put("description", description);
            db.insert("BatteryEvents", null, cv);
        }
    }

    public int getSessionsCountToday(long startOfDayTimestamp) {
        recordThreadCheck(false);
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT COUNT(*) FROM ChargingSessions WHERE start_time >= ? AND end_level >= start_level AND (end_level > start_level OR energy_added > 0.05)",
                new String[]{String.valueOf(startOfDayTimestamp)})) {
            if (c.moveToFirst()) {
                return c.getInt(0);
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    public static class ChargingSessionRecord {
        public long id;
        public String date;
        public long startTime;
        public long endTime;
        public long durationMs;
        public int startLevel;
        public int endLevel;
        public double avgTemp;
        public double maxTemp;
        public double avgVolt;
        public double avgCurr;
        public double maxPower;
        public String chargeType;
        public double energyAdded;
    }

    /**
     * Calculate true average charging power from recorded sessions or charging snapshots.
     * Returns 0.0 if no charging history exists.
     */
    public double getAverageChargingPower(long sinceTimestamp) {
        recordThreadCheck(false);
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT AVG(max_power) FROM ChargingSessions WHERE start_time >= ? AND max_power > 0.5",
                new String[]{String.valueOf(sinceTimestamp)})) {
            if (c.moveToFirst() && !c.isNull(0)) {
                double avg = c.getDouble(0);
                if (avg > 0.5) return avg;
            }
        } catch (Throwable ignored) {}

        try (Cursor c = db.rawQuery(
                "SELECT AVG(power) FROM BatterySnapshots WHERE timestamp >= ? AND is_charging = 1 AND power > 0.5",
                new String[]{String.valueOf(sinceTimestamp)})) {
            if (c.moveToFirst() && !c.isNull(0)) {
                double avg = c.getDouble(0);
                if (avg > 0.5) return avg;
            }
        } catch (Throwable ignored) {}

        return 0.0;
    }

    /**
     * Calculate genuine daily average battery consumption rate (% / day)
     * based on actual discharging periods in the database.
     * Returns -1.0 if historical data is insufficient (< 45 min of discharge).
     */
    public double getDailyDrainRate(long sinceTimestamp) {
        recordThreadCheck(false);
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT timestamp, level, is_charging FROM BatterySnapshots WHERE timestamp >= ? ORDER BY timestamp ASC",
                new String[]{String.valueOf(sinceTimestamp)})) {
            if (c == null || c.getCount() < 5) return -1.0;

            long totalDischargeTimeMs = 0;
            int totalDrainPct = 0;
            long prevTime = -1;
            int prevLevel = -1;
            boolean prevCharging = false;

            while (c.moveToNext()) {
                long t = c.getLong(0);
                int lvl = c.getInt(1);
                boolean chg = (c.getInt(2) == 1);

                if (prevTime != -1 && !prevCharging && !chg) {
                    long dt = t - prevTime;
                    if (dt > 0 && dt <= 4 * 3600 * 1000L) {
                        int dl = prevLevel - lvl;
                        if (dl >= 0) {
                            totalDischargeTimeMs += dt;
                            totalDrainPct += dl;
                        }
                    }
                }
                prevTime = t;
                prevLevel = lvl;
                prevCharging = chg;
            }

            if (totalDischargeTimeMs >= 45 * 60 * 1000L && totalDrainPct > 0) {
                double hours = totalDischargeTimeMs / (3600.0 * 1000.0);
                double ratePerHour = totalDrainPct / hours;
                return Math.min(100.0, Math.max(1.0, ratePerHour * 24.0));
            }
        } catch (Throwable ignored) {}

        return -1.0;
    }

    /**
     * Calculate recent discharge rate (% / hour) over the specified window.
     * Sums contiguous discharging segments so intervening charging sessions do not skew the slope.
     * Returns -1.0 if insufficient data.
     */
    public double getRecentDrainRatePerHour(long windowMs) {
        recordThreadCheck(false);
        long since = System.currentTimeMillis() - windowMs;
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT timestamp, level, is_charging FROM BatterySnapshots WHERE timestamp >= ? ORDER BY timestamp ASC",
                new String[]{String.valueOf(since)})) {
            if (c == null || c.getCount() < 2) return -1.0;

            long totalDischargeMs = 0;
            int totalDrainPct = 0;
            long prevT = -1;
            int prevLvl = -1;
            boolean prevChg = false;

            while (c.moveToNext()) {
                long t = c.getLong(0);
                int lvl = c.getInt(1);
                boolean chg = c.getInt(2) == 1;
                if (prevT > 0 && !prevChg && !chg) {
                    long dt = t - prevT;
                    if (dt > 0 && dt <= 4 * 3600 * 1000L && prevLvl >= lvl) {
                        totalDischargeMs += dt;
                        totalDrainPct += (prevLvl - lvl);
                    }
                }
                prevT = t;
                prevLvl = lvl;
                prevChg = chg;
            }
            if (totalDischargeMs >= 5 * 60 * 1000L && totalDrainPct > 0) {
                double hours = totalDischargeMs / (3600.0 * 1000.0);
                return Math.min(45.0, Math.max(0.5, totalDrainPct / hours));
            }
        } catch (Throwable ignored) {}
        return -1.0;
    }

    /**
     * Calculate recent charging rate (% / hour) over the specified window from charging segments.
     * Returns -1.0 if insufficient data.
     */
    public double getRecentChargeRatePerHour(long windowMs) {
        recordThreadCheck(false);
        long since = System.currentTimeMillis() - windowMs;
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT timestamp, level, is_charging FROM BatterySnapshots WHERE timestamp >= ? ORDER BY timestamp ASC",
                new String[]{String.valueOf(since)})) {
            if (c == null || c.getCount() < 2) return -1.0;

            long totalChargeMs = 0;
            int totalGainPct = 0;
            long prevT = -1;
            int prevLvl = -1;
            boolean prevChg = false;

            while (c.moveToNext()) {
                long t = c.getLong(0);
                int lvl = c.getInt(1);
                boolean chg = c.getInt(2) == 1;
                if (prevT > 0 && prevChg && chg) {
                    long dt = t - prevT;
                    if (dt > 0 && dt <= 2 * 3600 * 1000L && lvl >= prevLvl) {
                        totalChargeMs += dt;
                        totalGainPct += (lvl - prevLvl);
                    }
                }
                prevT = t;
                prevLvl = lvl;
                prevChg = chg;
            }
            if (totalChargeMs >= 60 * 1000L && totalGainPct > 0) {
                double hours = totalChargeMs / (3600.0 * 1000.0);
                return Math.min(200.0, Math.max(2.0, totalGainPct / hours));
            }
        } catch (Throwable ignored) {}
        return -1.0;
    }

    public int getTotalSnapshotCount() {
        recordThreadCheck(false);
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM BatterySnapshots", null)) {
            if (c != null && c.moveToFirst()) {
                return c.getInt(0);
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    public long getLastSnapshotTimestamp() {
        recordThreadCheck(false);
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT MAX(timestamp) FROM BatterySnapshots", null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) {
                return c.getLong(0);
            }
        } catch (Throwable ignored) {}
        return 0L;
    }

    public List<ChargingSessionRecord> getRecentChargingSessions(int limit) {
        recordThreadCheck(false);
        List<ChargingSessionRecord> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT id, date, start_time, end_time, duration_ms, start_level, end_level, avg_temp, max_temp, avg_volt, avg_curr, max_power, charge_type, energy_added " +
                        "FROM ChargingSessions WHERE end_level >= start_level AND (end_level > start_level OR energy_added > 0.05) ORDER BY start_time DESC LIMIT ?",
                new String[]{String.valueOf(limit)})) {
            while (c.moveToNext()) {
                ChargingSessionRecord r = new ChargingSessionRecord();
                r.id = c.getLong(0);
                r.date = c.getString(1);
                r.startTime = c.getLong(2);
                r.endTime = c.getLong(3);
                r.durationMs = c.getLong(4);
                r.startLevel = c.getInt(5);
                r.endLevel = c.getInt(6);
                r.avgTemp = c.getDouble(7);
                r.maxTemp = c.getDouble(8);
                r.avgVolt = c.getDouble(9);
                r.avgCurr = c.getDouble(10);
                r.maxPower = c.getDouble(11);
                r.chargeType = c.getString(12);
                r.energyAdded = c.getDouble(13);
                list.add(r);
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static class UsagePoint {
        public long timestamp;
        public int level;
        public boolean isCharging;

        public UsagePoint(long timestamp, int level, boolean isCharging) {
            this.timestamp = timestamp;
            this.level = level;
            this.isCharging = isCharging;
        }
    }

    public List<UsagePoint> getUsageHistory(long sinceTimestamp) {
        recordThreadCheck(false);
        List<UsagePoint> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT timestamp, level, is_charging FROM BatteryUsageHistory WHERE timestamp >= ? ORDER BY timestamp ASC", new String[]{String.valueOf(sinceTimestamp)})) {
            while (c.moveToNext()) {
                list.add(new UsagePoint(c.getLong(0), c.getInt(1), c.getInt(2) == 1));
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static class ThermalPoint {
        public long timestamp;
        public double battTemp;
        public double cpuTemp;
        public double gpuTemp;

        public ThermalPoint(long timestamp, double battTemp, double cpuTemp, double gpuTemp) {
            this.timestamp = timestamp;
            this.battTemp = battTemp;
            this.cpuTemp = cpuTemp;
            this.gpuTemp = gpuTemp;
        }
    }

    public List<ThermalPoint> getThermalHistory(long sinceTimestamp) {
        recordThreadCheck(false);
        List<ThermalPoint> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT timestamp, batt_temp, cpu_temp, gpu_temp FROM ThermalHistory WHERE timestamp >= ? ORDER BY timestamp ASC", new String[]{String.valueOf(sinceTimestamp)})) {
            while (c.moveToNext()) {
                list.add(new ThermalPoint(c.getLong(0), c.getDouble(1), c.getDouble(2), c.getDouble(3)));
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static class DiagnosticRecord {
        public long timestamp;
        public String testName;
        public String status;
        public String actualVal;
        public String refVal;
        public String notes;
    }

    public List<DiagnosticRecord> getLatestDiagnostics() {
        recordThreadCheck(false);
        List<DiagnosticRecord> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT timestamp, test_name, status, actual_val, ref_val, notes FROM DiagnosticReports ORDER BY timestamp DESC LIMIT 20", null)) {
            while (c.moveToNext()) {
                DiagnosticRecord r = new DiagnosticRecord();
                r.timestamp = c.getLong(0);
                r.testName = c.getString(1);
                r.status = c.getString(2);
                r.actualVal = c.getString(3);
                r.refVal = c.getString(4);
                r.notes = c.getString(5);
                list.add(r);
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public static class HealthPoint {
        public long timestamp;
        public int healthPct;
        public int estCapacity;
        public int cycleCount;
        public int capacityLoss;

        public HealthPoint(long timestamp, int healthPct, int estCapacity, int cycleCount, int capacityLoss) {
            this.timestamp = timestamp;
            this.healthPct = healthPct;
            this.estCapacity = estCapacity;
            this.cycleCount = cycleCount;
            this.capacityLoss = capacityLoss;
        }
    }

    public List<HealthPoint> getHealthHistory(long sinceTimestamp) {
        recordThreadCheck(false);
        List<HealthPoint> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        long now = System.currentTimeMillis();
        long span = Math.max(3600000L, now - sinceTimestamp);
        long bucketMs = Math.max(60000L, span / 120L);
        String sql = "SELECT MAX(timestamp) as b_time, ROUND(AVG(health_pct)), ROUND(AVG(est_capacity)), MAX(cycle_count), ROUND(AVG(capacity_loss)) " +
                "FROM HealthHistory WHERE timestamp >= ? GROUP BY (timestamp / " + bucketMs + ") ORDER BY b_time ASC";
        try (Cursor c = db.rawQuery(sql, new String[]{String.valueOf(sinceTimestamp)})) {
            while (c.moveToNext()) {
                list.add(new HealthPoint(c.getLong(0), c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4)));
            }
        } catch (Throwable ignored) {}
        return list;
    }

    public void clearHistory(String tableName) {
        recordThreadCheck(true);
        synchronized (mWriteLock) {
            SQLiteDatabase db = getWritableDatabase();
            try {
                db.delete(tableName, null, null);
            } catch (Throwable ignored) {}
        }
    }

    public long getDatabaseSize(Context context) {
        recordThreadCheck(false);
        try {
            return context.getDatabasePath(DATABASE_NAME).length();
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
