package com.sargaverse.hyperbatteryinfo.data;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * AppSettingsManager - Centralized, persistent configuration manager for Hyper Battery Info.
 * Manages Live Battery Notification preferences, Chart UI preferences, Theme Mode,
 * and Telemetry status metadata via SharedPreferences.
 */
public class AppSettingsManager {

    public static final String PREFS_NAME = "hyper_battery_user_settings";

    // Theme Mode Constants
    public static final int THEME_FOLLOW_SYSTEM = 0;
    public static final int THEME_DARK = 1;
    public static final int THEME_LIGHT = 2;

    // 1. Notification Settings Keys
    private static final String KEY_LIVE_NOTIF_ENABLED = "live_notif_enabled";
    private static final String KEY_NOTIF_SHOW_PERCENT = "notif_show_percent";
    private static final String KEY_NOTIF_SHOW_MAH = "notif_show_mah";
    private static final String KEY_NOTIF_SHOW_CURRENT = "notif_show_current";
    private static final String KEY_NOTIF_SHOW_POWER = "notif_show_power";
    private static final String KEY_NOTIF_SHOW_VOLTAGE = "notif_show_voltage";
    private static final String KEY_NOTIF_SHOW_TEMP = "notif_show_temp";
    private static final String KEY_NOTIF_SHOW_STATUS = "notif_show_status";
    private static final String KEY_NOTIF_SHOW_STATUSBAR_ICON = "notif_show_statusbar_icon";
    private static final String KEY_NOTIF_UPDATE_INTERVAL_MS = "notif_update_interval_ms";

    // 2. Chart Settings Keys
    private static final String KEY_CHART_LINE_THICKNESS_DP = "chart_line_thickness_dp";
    private static final String KEY_CHART_SHOW_LEGEND = "chart_show_legend";
    private static final String KEY_CHART_SHOW_AREA_FILL = "chart_show_area_fill";
    private static final String KEY_CHART_SHOW_PROJECTION = "chart_show_projection";
    private static final String KEY_CHART_TIME_MARKERS = "chart_time_markers";
    private static final String KEY_CHART_DEFAULT_RANGE_MS = "chart_default_range_ms";

    // 3. Appearance Settings Keys
    private static final String KEY_THEME_MODE = "app_theme_mode";

    // 4. Telemetry Status Metadata
    private static final String KEY_LAST_TELEMETRY_UPDATE_MS = "last_telemetry_update_ms";

    // 5. First-Run Setup Wizard & Runtime Detection Metadata
    private static final String KEY_SETUP_WIZARD_COMPLETED = "setup_wizard_completed";
    private static final String KEY_ROOT_EVER_GRANTED = "setup_root_ever_granted";
    private static final String KEY_ROOT_DENIED_BY_USER = "setup_root_denied_by_user";
    private static final String KEY_NOTIF_PERM_ASKED = "setup_notif_perm_asked";
    private static final String KEY_XPOSED_SKIPPED = "setup_xposed_skipped";
    private static final String KEY_LAST_SC_RESTART_MS = "setup_last_sc_restart_ms";
    private static final String KEY_XPOSED_HB_PID = "xposed_hb_pid";
    private static final String KEY_XPOSED_HB_PROCESS = "xposed_hb_process";
    private static final String KEY_XPOSED_HB_BOOT_COUNT = "xposed_hb_boot_count";
    private static final String KEY_XPOSED_HB_TIME_MS = "xposed_hb_time_ms";

    private static AppSettingsManager sInstance;
    private final SharedPreferences mPrefs;

    public static synchronized AppSettingsManager getInstance(Context context) {
        if (sInstance == null) {
            sInstance = new AppSettingsManager(context.getApplicationContext());
        }
        return sInstance;
    }

    private AppSettingsManager(Context context) {
        mPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    // --- Section 1: Live Notification Settings ---

    public boolean isLiveNotificationEnabled() {
        return mPrefs.getBoolean(KEY_LIVE_NOTIF_ENABLED, true);
    }

    public void setLiveNotificationEnabled(boolean enabled) {
        mPrefs.edit().putBoolean(KEY_LIVE_NOTIF_ENABLED, enabled).apply();
    }

    public boolean isNotifShowPercent() {
        return mPrefs.getBoolean(KEY_NOTIF_SHOW_PERCENT, true);
    }

    public void setNotifShowPercent(boolean show) {
        mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_PERCENT, show).apply();
        ensureAtLeastOneNotifFieldEnabled();
    }

    public boolean isNotifShowMah() {
        return mPrefs.getBoolean(KEY_NOTIF_SHOW_MAH, true);
    }

    public void setNotifShowMah(boolean show) {
        mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_MAH, show).apply();
        ensureAtLeastOneNotifFieldEnabled();
    }

    public boolean isNotifShowCurrent() {
        return mPrefs.getBoolean(KEY_NOTIF_SHOW_CURRENT, true);
    }

    public void setNotifShowCurrent(boolean show) {
        mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_CURRENT, show).apply();
        ensureAtLeastOneNotifFieldEnabled();
    }

    public boolean isNotifShowPower() {
        return mPrefs.getBoolean(KEY_NOTIF_SHOW_POWER, true);
    }

    public void setNotifShowPower(boolean show) {
        mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_POWER, show).apply();
        ensureAtLeastOneNotifFieldEnabled();
    }

    public boolean isNotifShowVoltage() {
        return mPrefs.getBoolean(KEY_NOTIF_SHOW_VOLTAGE, true);
    }

    public void setNotifShowVoltage(boolean show) {
        mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_VOLTAGE, show).apply();
        ensureAtLeastOneNotifFieldEnabled();
    }

    public boolean isNotifShowTemp() {
        return mPrefs.getBoolean(KEY_NOTIF_SHOW_TEMP, true);
    }

    public void setNotifShowTemp(boolean show) {
        mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_TEMP, show).apply();
        ensureAtLeastOneNotifFieldEnabled();
    }

    public boolean isNotifShowStatus() {
        return mPrefs.getBoolean(KEY_NOTIF_SHOW_STATUS, true);
    }

    public void setNotifShowStatus(boolean show) {
        mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_STATUS, show).apply();
        ensureAtLeastOneNotifFieldEnabled();
    }

    /**
     * Prevents an empty notification by keeping Battery Percentage enabled if all fields are unchecked.
     */
    public boolean ensureAtLeastOneNotifFieldEnabled() {
        if (!isNotifShowPercent() && !isNotifShowMah() && !isNotifShowCurrent()
                && !isNotifShowPower() && !isNotifShowVoltage() && !isNotifShowTemp()
                && !isNotifShowStatus()) {
            mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_PERCENT, true).apply();
            return true;
        }
        return false;
    }

    /** Whether the live notification shows its small icon in the status bar (false = hidden via silent min-priority channel). */
    public boolean isNotifShowStatusBarIcon() {
        return mPrefs.getBoolean(KEY_NOTIF_SHOW_STATUSBAR_ICON, true);
    }

    public void setNotifShowStatusBarIcon(boolean show) {
        mPrefs.edit().putBoolean(KEY_NOTIF_SHOW_STATUSBAR_ICON, show).apply();
    }

    public long getNotifUpdateIntervalMs() {
        long val = mPrefs.getLong(KEY_NOTIF_UPDATE_INTERVAL_MS, 1000L);
        if (val != 1000L && val != 2000L && val != 5000L && val != 10000L) {
            return 1000L;
        }
        return val;
    }

    public void setNotifUpdateIntervalMs(long intervalMs) {
        mPrefs.edit().putLong(KEY_NOTIF_UPDATE_INTERVAL_MS, intervalMs).apply();
    }

    // --- Section 2: Chart Settings ---

    public float getChartLineThicknessDp() {
        float val = mPrefs.getFloat(KEY_CHART_LINE_THICKNESS_DP, 2.0f);
        if (val < 1.5f || val > 3.5f) return 2.0f;
        return val;
    }

    public void setChartLineThicknessDp(float thicknessDp) {
        mPrefs.edit().putFloat(KEY_CHART_LINE_THICKNESS_DP, thicknessDp).apply();
    }

    public boolean isShowChartLegend() {
        return mPrefs.getBoolean(KEY_CHART_SHOW_LEGEND, true);
    }

    public void setShowChartLegend(boolean show) {
        mPrefs.edit().putBoolean(KEY_CHART_SHOW_LEGEND, show).apply();
    }

    public boolean isShowChartAreaFill() {
        return mPrefs.getBoolean(KEY_CHART_SHOW_AREA_FILL, true);
    }

    public void setShowChartAreaFill(boolean show) {
        mPrefs.edit().putBoolean(KEY_CHART_SHOW_AREA_FILL, show).apply();
    }

    public boolean isShowChartProjection() {
        return mPrefs.getBoolean(KEY_CHART_SHOW_PROJECTION, true);
    }

    public void setShowChartProjection(boolean show) {
        mPrefs.edit().putBoolean(KEY_CHART_SHOW_PROJECTION, show).apply();
    }

    public int getChartTimeMarkerCount() {
        int count = mPrefs.getInt(KEY_CHART_TIME_MARKERS, 5);
        if (count != 3 && count != 5 && count != 7) return 5;
        return count;
    }

    public void setChartTimeMarkerCount(int count) {
        mPrefs.edit().putInt(KEY_CHART_TIME_MARKERS, count).apply();
    }

    public long getDefaultChartRangeMs() {
        long val = mPrefs.getLong(KEY_CHART_DEFAULT_RANGE_MS, 24 * 3600 * 1000L);
        if (val <= 0) return 24 * 3600 * 1000L;
        return val;
    }

    public void setDefaultChartRangeMs(long rangeMs) {
        mPrefs.edit().putLong(KEY_CHART_DEFAULT_RANGE_MS, rangeMs).apply();
    }

    // --- Section 3: Appearance Settings ---

    public int getThemeMode() {
        int mode = mPrefs.getInt(KEY_THEME_MODE, THEME_FOLLOW_SYSTEM);
        if (mode != THEME_FOLLOW_SYSTEM && mode != THEME_DARK && mode != THEME_LIGHT) {
            return THEME_FOLLOW_SYSTEM;
        }
        return mode;
    }

    public void setThemeMode(int mode) {
        mPrefs.edit().putInt(KEY_THEME_MODE, mode).apply();
    }

    // --- Language ---

    public String getLanguage() {
        return LocaleHelper.getSavedLanguage(mPrefs);
    }

    public void setLanguage(String languageTag) {
        mPrefs.edit().putString(LocaleHelper.KEY_LANGUAGE, languageTag).commit();
    }

    // --- Section 4: Telemetry Metadata ---

    public long getLastTelemetryUpdateMs() {
        return mPrefs.getLong(KEY_LAST_TELEMETRY_UPDATE_MS, 0L);
    }

    public void setLastTelemetryUpdateMs(long timestampMs) {
        mPrefs.edit().putLong(KEY_LAST_TELEMETRY_UPDATE_MS, timestampMs).apply();
    }

    // --- Section 5: First-Run Setup Wizard & Runtime Metadata ---

    public boolean isSetupWizardCompleted() {
        return mPrefs.getBoolean(KEY_SETUP_WIZARD_COMPLETED, false);
    }

    public void setSetupWizardCompleted(boolean completed) {
        mPrefs.edit().putBoolean(KEY_SETUP_WIZARD_COMPLETED, completed).apply();
    }

    public boolean wasRootEverGranted() {
        return mPrefs.getBoolean(KEY_ROOT_EVER_GRANTED, false);
    }

    public void setRootEverGranted(boolean granted) {
        mPrefs.edit().putBoolean(KEY_ROOT_EVER_GRANTED, granted).apply();
    }

    public boolean isRootDeniedByUser() {
        return mPrefs.getBoolean(KEY_ROOT_DENIED_BY_USER, false);
    }

    public void setRootDeniedByUser(boolean denied) {
        mPrefs.edit().putBoolean(KEY_ROOT_DENIED_BY_USER, denied).apply();
    }

    public boolean wasNotifPermAsked() {
        return mPrefs.getBoolean(KEY_NOTIF_PERM_ASKED, false);
    }

    public void setNotifPermAsked(boolean asked) {
        mPrefs.edit().putBoolean(KEY_NOTIF_PERM_ASKED, asked).apply();
    }

    public boolean isXposedSkipped() {
        return mPrefs.getBoolean(KEY_XPOSED_SKIPPED, false);
    }

    public void setXposedSkipped(boolean skipped) {
        mPrefs.edit().putBoolean(KEY_XPOSED_SKIPPED, skipped).apply();
    }

    public long getLastSecurityCenterRestartMs() {
        return mPrefs.getLong(KEY_LAST_SC_RESTART_MS, 0L);
    }

    public void setLastSecurityCenterRestartMs(long tsMs) {
        mPrefs.edit().putLong(KEY_LAST_SC_RESTART_MS, tsMs).apply();
    }

    public void recordXposedHeartbeat(int pid, String processName, int bootCount, long timeMs) {
        mPrefs.edit()
                .putInt(KEY_XPOSED_HB_PID, pid)
                .putString(KEY_XPOSED_HB_PROCESS, processName != null ? processName : "")
                .putInt(KEY_XPOSED_HB_BOOT_COUNT, bootCount)
                .putLong(KEY_XPOSED_HB_TIME_MS, timeMs)
                .commit();
    }

    public void clearXposedHeartbeat() {
        mPrefs.edit()
                .remove(KEY_XPOSED_HB_PID)
                .remove(KEY_XPOSED_HB_PROCESS)
                .remove(KEY_XPOSED_HB_BOOT_COUNT)
                .remove(KEY_XPOSED_HB_TIME_MS)
                .commit();
    }

    public int getXposedHeartbeatPid() {
        return mPrefs.getInt(KEY_XPOSED_HB_PID, -1);
    }

    public String getXposedHeartbeatProcess() {
        return mPrefs.getString(KEY_XPOSED_HB_PROCESS, "");
    }

    public int getXposedHeartbeatBootCount() {
        return mPrefs.getInt(KEY_XPOSED_HB_BOOT_COUNT, -1);
    }

    public long getXposedHeartbeatTimeMs() {
        return mPrefs.getLong(KEY_XPOSED_HB_TIME_MS, 0L);
    }
}
