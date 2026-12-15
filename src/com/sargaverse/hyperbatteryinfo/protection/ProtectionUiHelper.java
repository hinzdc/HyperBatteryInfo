package com.sargaverse.hyperbatteryinfo.protection;

import android.app.Dialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/**
 * Helper used inside com.miui.securitycenter by HookEntry to integrate
 * real HyperOS 4 Battery Health, Health History Graph, and Stop Charging At
 * directly into the original Xiaomi Battery Protection page.
 */
public final class ProtectionUiHelper {

    private static final String TAG = "[HyperBatteryInfo][SC]";

    public static final String SYSTEM_KEY_STOP_LIMIT = "hbi_charge_limit";
    public static final String SECURE_KEY_PROTECT_MODE = "security_pc_secure_protect_mode_key";
    public static final String SECURE_KEY_UI_SOH = "pc_sec_user0_ui_soh";

    private static final String PREFS_BACKUP = "hyper_battery_user_settings";
    private static final String PREF_KEY_LIMIT = "stop_charging_limit";
    private static final String HISTORY_JSON_NAME = "hbi_ui_soh_history.json";

    public static final int LIMIT_MIN = 50;
    public static final int LIMIT_MAX = 95;
    public static final int DEFAULT_LIMIT = 80;

    private static final int MODE_CHARGE_FULLY = 0;
    private static final int MODE_INTELLIGENT = 1;
    private static final int MODE_BATTERY_PROTECTION = 2;

    public interface OnLimitSavedListener {
        void onSaved(int verifiedLimit);
    }

    private ProtectionUiHelper() {}

    public static boolean isIndonesianSystemLocale() {
        String lang = Locale.getDefault().getLanguage();
        return "in".equalsIgnoreCase(lang) || "id".equalsIgnoreCase(lang);
    }

    public static boolean isDarkMode(Context context) {
        if (context == null) return false;
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Reads the persisted Stop Charging At limit from HyperOS Settings.System,
     * falling back to SecurityCenter's own SharedPreferences backup across reboots,
     * and finally defaulting to 80% when never configured.
     */
    public static int getConfiguredStopLimit(Context context) {
        if (context == null) return DEFAULT_LIMIT;
        try {
            int sysVal = Settings.System.getInt(context.getContentResolver(), SYSTEM_KEY_STOP_LIMIT, -1);
            if (sysVal >= LIMIT_MIN && sysVal <= LIMIT_MAX) {
                return sysVal;
            }
        } catch (Throwable ignored) {}

        try {
            SharedPreferences sp = context.getSharedPreferences(PREFS_BACKUP, Context.MODE_PRIVATE);
            int spVal = sp.getInt(PREF_KEY_LIMIT, -1);
            if (spVal >= LIMIT_MIN && spVal <= LIMIT_MAX) {
                try {
                    Settings.System.putInt(context.getContentResolver(), SYSTEM_KEY_STOP_LIMIT, spVal);
                } catch (Throwable ignored) {}
                return spVal;
            }
        } catch (Throwable ignored) {}

        return DEFAULT_LIMIT;
    }

    /**
     * Reads actual HyperOS charging protect mode (0=Charge fully, 1=Intelligent, 2=Battery protection).
     */
    public static int getProtectMode(Context context) {
        if (context == null) return MODE_INTELLIGENT;
        try {
            return Settings.Secure.getInt(context.getContentResolver(), SECURE_KEY_PROTECT_MODE, MODE_INTELLIGENT);
        } catch (Throwable ignored) {
            return MODE_INTELLIGENT;
        }
    }

    private static final String OWNER_MARKER_NAME = ".hbi_nav_slot_owner";
    private static final int BIT_NAV_SLOT = 0x02;
    private static final int BIT_ENDURANCE_SLOT = 0x10;
    private static final ThreadLocal<Boolean> sInternalHalCall = new ThreadLocal<>();
    private static final ThreadLocal<Integer> sNativeSafetyOverrideDepth = new ThreadLocal<>();
    private static final ThreadLocal<Integer> sNativeNavigationDepth = new ThreadLocal<>();

    public static boolean isInternalHalCall() {
        return Boolean.TRUE.equals(sInternalHalCall.get());
    }

    public static void enterNativeSafetyOverride() {
        Integer cur = sNativeSafetyOverrideDepth.get();
        sNativeSafetyOverrideDepth.set(cur != null ? cur + 1 : 1);
    }

    public static void exitNativeSafetyOverride() {
        Integer cur = sNativeSafetyOverrideDepth.get();
        if (cur == null || cur <= 1) {
            sNativeSafetyOverrideDepth.remove();
        } else {
            sNativeSafetyOverrideDepth.set(cur - 1);
        }
    }

    public static boolean isNativeSafetyOverrideActive() {
        Integer cur = sNativeSafetyOverrideDepth.get();
        return cur != null && cur > 0;
    }

    public static void enterNativeNavigation() {
        Integer cur = sNativeNavigationDepth.get();
        sNativeNavigationDepth.set(cur != null ? cur + 1 : 1);
    }

    public static void exitNativeNavigation() {
        Integer cur = sNativeNavigationDepth.get();
        if (cur == null || cur <= 1) {
            sNativeNavigationDepth.remove();
        } else {
            sNativeNavigationDepth.set(cur - 1);
        }
    }

    public static boolean isNativeNavigationActive() {
        Integer cur = sNativeNavigationDepth.get();
        return cur != null && cur > 0;
    }

    /**
     * Saves Stop Charging At threshold to real system Settings.System + SecurityCenter prefs,
     * updates the active Xiaomi charging controller (native 80% endurance or Option A verified
     * navigation slot for non-80%) when protection is active, and verifies HAL + Settings read-back.
     */
    public static int saveAndApplyStopLimit(Context context, int requestedLimit, ClassLoader classLoader) {
        if (context == null) return -1;
        int clamped = Math.max(LIMIT_MIN, Math.min(LIMIT_MAX, requestedLimit));
        try {
            ContentResolver cr = context.getContentResolver();
            int mode = getProtectMode(context);
            Integer preMask = readSmartChgMask(classLoader);
            boolean hbiOwned = isNavSlotOwnedByHbi(context);

            // Fail-safe pre-flight: non-80% requires verifiable HAL and no conflicting native navigation slot
            if (clamped != DEFAULT_LIMIT) {
                if (preMask == null) {
                    XposedBridge.log(TAG + " Abort save: IMiCharge smart_chg state unavailable");
                    return -1;
                }
                if (hasNativeNavigationConflict(context, classLoader, preMask)) {
                    XposedBridge.log(TAG + " Abort save: active native navigation protection conflict");
                    return -1;
                }
            }

            boolean bitEndurance = preMask != null && (preMask & BIT_ENDURANCE_SLOT) != 0;
            boolean bitNavOwned = preMask != null && (preMask & BIT_NAV_SLOT) != 0 && hbiOwned;
            boolean shouldApplyNow = (mode == MODE_BATTERY_PROTECTION) || bitEndurance || bitNavOwned;

            if (shouldApplyNow) {
                boolean applied = applyLimitOptionA(context, clamped, classLoader, mode);
                if (!applied) {
                    XposedBridge.log(TAG + " Abort save: Option A HAL application failed/unverified for " + clamped + "%");
                    return -1;
                }
            } else if (hbiOwned) {
                // Protection is not active (e.g., Charge fully or idle Intelligent charging): clear only HBI-owned state
                releaseHbiNavSlot(context, classLoader);
            }

            boolean putOk = Settings.System.putInt(cr, SYSTEM_KEY_STOP_LIMIT, clamped);
            context.getSharedPreferences(PREFS_BACKUP, Context.MODE_PRIVATE)
                    .edit()
                    .putInt(PREF_KEY_LIMIT, clamped)
                    .commit();

            int verified = Settings.System.getInt(cr, SYSTEM_KEY_STOP_LIMIT, -1);
            if (!putOk || verified != clamped) {
                XposedBridge.log(TAG + " Limit verify failed: putOk=" + putOk + ", readBack=" + verified);
                return -1;
            }
            return verified;
        } catch (Throwable t) {
            XposedBridge.log(TAG + " saveAndApplyStopLimit error: " + t);
            return -1;
        }
    }

    /**
     * Reads current smart_chg bitmask via IMiCharge.getMiChargePath("smart_chg").
     * Returns null if HAL is unreachable or value cannot be parsed.
     */
    public static Integer readSmartChgMask(ClassLoader classLoader) {
        try {
            Class<?> iMiChargeCls = XposedHelpers.findClassIfExists("miui.util.IMiCharge", classLoader);
            if (iMiChargeCls == null) {
                iMiChargeCls = Class.forName("miui.util.IMiCharge");
            }
            Object instance = XposedHelpers.callStaticMethod(iMiChargeCls, "getInstance");
            if (instance == null) return null;
            Object raw = XposedHelpers.callMethod(instance, "getMiChargePath", "smart_chg");
            if (raw == null) return null;
            String s = raw.toString().trim();
            if (s.isEmpty()) return null;
            return s.startsWith("0x") || s.startsWith("0X")
                    ? Integer.parseInt(s.substring(2), 16)
                    : Integer.parseInt(s);
        } catch (Throwable t) {
            XposedBridge.log(TAG + " readSmartChgMask error: " + t);
            return null;
        }
    }

    /**
     * Checks whether Xiaomi charging limit protection is currently active
     * (either native smart_chg[4] 0x10 or HBI-owned smart_chg[1] 0x02).
     */
    public static boolean isAlwaysProtectBitActive(ClassLoader classLoader) {
        return isProtectionSlotActive(null, classLoader);
    }

    public static boolean isProtectionSlotActive(Context context, ClassLoader classLoader) {
        Integer mask = readSmartChgMask(classLoader);
        if (mask == null) return false;
        if ((mask & BIT_ENDURANCE_SLOT) != 0) return true;
        return (mask & BIT_NAV_SLOT) != 0 && isNavSlotOwnedByHbi(context);
    }

    /**
     * Detects whether Xiaomi's native navigation charging protection owns smart_chg[1]
     * or is actively enabled when ChargeProtectionUtils.n() is supported.
     */
    public static boolean hasNativeNavigationConflict(Context context, ClassLoader classLoader, Integer smartChgMask) {
        if (smartChgMask == null) return true;
        if (isNativeNavigationActive()) {
            return true;
        }
        boolean hbiOwned = isNavSlotOwnedByHbi(context);
        if ((smartChgMask & BIT_NAV_SLOT) != 0 && !hbiOwned) {
            return true;
        }
        try {
            Class<?> utilsCls = XposedHelpers.findClassIfExists("com.miui.powercenter.charge.protect.e", classLoader);
            if (utilsCls != null) {
                Object navSupported = XposedHelpers.callStaticMethod(utilsCls, "n");
                if (Boolean.TRUE.equals(navSupported)) {
                    Class<?> prefCls = XposedHelpers.findClassIfExists("com.miui.powercenter.l", classLoader);
                    if (prefCls != null) {
                        Object navUiOn = XposedHelpers.callStaticMethod(prefCls, "P0");
                        if (Boolean.TRUE.equals(navUiOn) && !hbiOwned) {
                            return true;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static File getOwnerMarkerFile(Context context) {
        File dir = null;
        if (context != null) {
            Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
            dir = app.getFilesDir();
        }
        if (dir == null) {
            dir = new File("/data/user/0/com.miui.securitycenter/files");
        }
        return new File(dir, OWNER_MARKER_NAME);
    }

    public static boolean isNavSlotOwnedByHbi(Context context) {
        try {
            File f = getOwnerMarkerFile(context);
            return f.exists() && f.length() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static int readNavSlotOwnedLimit(Context context) {
        try {
            File f = getOwnerMarkerFile(context);
            if (!f.exists() || !f.canRead()) return -1;
            try (BufferedReader br = new BufferedReader(new FileReader(f))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("limit=")) {
                        return Integer.parseInt(line.substring(6).trim());
                    }
                }
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    private static void writeNavSlotOwnership(Context context, int limit, int mode) {
        File f = getOwnerMarkerFile(context);
        File tmp = new File(f.getParentFile(), OWNER_MARKER_NAME + ".tmp");
        String body = "limit=" + limit + "\nmode=" + mode + "\nts=" + System.currentTimeMillis() + "\n";
        try {
            try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
                fos.write(body.getBytes(StandardCharsets.UTF_8));
                fos.getFD().sync();
            }
            if (!tmp.renameTo(f)) {
                try (FileOutputStream fos = new FileOutputStream(f, false)) {
                    fos.write(body.getBytes(StandardCharsets.UTF_8));
                    fos.getFD().sync();
                }
                tmp.delete();
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " writeNavSlotOwnership error: " + t);
        }
    }

    public static void clearNavSlotOwnership(Context context) {
        try {
            File f = getOwnerMarkerFile(context);
            if (f.exists()) f.delete();
        } catch (Throwable ignored) {}
    }

    /**
     * Reconciles stale HBI ownership marker after reboot or SecurityCenter process restart.
     */
    public static void reconcileNavSlotOwnership(Context context, ClassLoader classLoader) {
        if (context == null || !isNavSlotOwnedByHbi(context)) return;
        Integer mask = readSmartChgMask(classLoader);
        if (mask == null) return;
        int mode = getProtectMode(context);
        if ((mask & BIT_NAV_SLOT) == 0 && mode != MODE_BATTERY_PROTECTION) {
            clearNavSlotOwnership(context);
            XposedBridge.log(TAG + " Cleared stale post-reboot HBI nav slot marker");
        } else if (mode == MODE_CHARGE_FULLY && (mask & BIT_NAV_SLOT) != 0) {
            releaseHbiNavSlot(context, classLoader);
        }
    }

    private static boolean setSmartChargeHexViaHal(String hexValue, ClassLoader classLoader) {
        try {
            Class<?> utilsCls = XposedHelpers.findClassIfExists("com.miui.powercenter.charge.protect.e", classLoader);
            if (utilsCls != null) {
                try {
                    Object res = XposedHelpers.callStaticMethod(utilsCls, "v", hexValue);
                    if (res instanceof Boolean) return (Boolean) res;
                } catch (Throwable ignored) {}
            }
            Class<?> iMiChargeCls = XposedHelpers.findClassIfExists("miui.util.IMiCharge", classLoader);
            if (iMiChargeCls == null) {
                iMiChargeCls = Class.forName("miui.util.IMiCharge");
            }
            Object instance = XposedHelpers.callStaticMethod(iMiChargeCls, "getInstance");
            if (instance == null) return false;
            Object res = XposedHelpers.callMethod(instance, "setMiChargePath", "smart_chg", hexValue);
            return Boolean.TRUE.equals(res);
        } catch (Throwable t) {
            XposedBridge.log(TAG + " setSmartChargeHexViaHal(" + hexValue + ") error: " + t);
            return false;
        }
    }

    /**
     * Safely releases only HBI-owned smart_chg[1] ("0x2") and clears the ownership marker.
     */
    public static boolean releaseHbiNavSlot(Context context, ClassLoader classLoader) {
        if (!isNavSlotOwnedByHbi(context)) return true;
        Boolean prev = sInternalHalCall.get();
        sInternalHalCall.set(Boolean.TRUE);
        try {
            Integer mask = readSmartChgMask(classLoader);
            boolean ok = true;
            if (mask != null && (mask & BIT_NAV_SLOT) != 0) {
                ok = setSmartChargeHexViaHal("0x2", classLoader);
                Integer after = readSmartChgMask(classLoader);
                ok = ok && after != null && (after & BIT_NAV_SLOT) == 0;
            }
            if (ok) {
                clearNavSlotOwnership(context);
                XposedBridge.log(TAG + " Released HBI-owned smart_chg[1] slot safely");
            }
            return ok;
        } finally {
            if (prev != null) sInternalHalCall.set(prev); else sInternalHalCall.remove();
        }
    }

    /**
     * Applies charging stop limit via Option A prototype:
     * - 80%: clears any HBI-owned smart_chg[1] and uses native ChargeProtectionUtils.p(80) (smart_chg[4]).
     * - non-80%: verifies HAL and absence of native navigation conflict, clears smart_chg[4] (0x10),
     *   claims ownership, and programs smart_chg[1] (0xXX0003) via IMiCharge HAL.
     */
    public static boolean applyLimitOptionA(Context context, int limit, ClassLoader classLoader, int mode) {
        int clamped = Math.max(LIMIT_MIN, Math.min(LIMIT_MAX, limit));
        Boolean prev = sInternalHalCall.get();
        sInternalHalCall.set(Boolean.TRUE);
        try {
            Integer mask = readSmartChgMask(classLoader);
            if (mask == null) return false;

            if (clamped == DEFAULT_LIMIT) {
                if (isNavSlotOwnedByHbi(context)) {
                    if (!releaseHbiNavSlot(context, classLoader)) return false;
                }
                Class<?> utilsCls = XposedHelpers.findClassIfExists("com.miui.powercenter.charge.protect.e", classLoader);
                if (utilsCls == null) return false;
                XposedHelpers.callStaticMethod(utilsCls, "p", DEFAULT_LIMIT);
                Integer after = readSmartChgMask(classLoader);
                boolean ok = after != null && (after & BIT_ENDURANCE_SLOT) != 0;
                XposedBridge.log(TAG + " Applied native 80% endurance slot -> verified=" + ok + ", smart_chg=" + after);
                return ok;
            }

            boolean enduranceWasActive = (mask & BIT_ENDURANCE_SLOT) != 0;
            boolean prevHbiOwned = isNavSlotOwnedByHbi(context);

            if (hasNativeNavigationConflict(context, classLoader, mask)) {
                XposedBridge.log(TAG + " Option A refused due to active native navigation protection conflict");
                return false;
            }

            // Skip redundant HAL write if HBI already owns smart_chg[1] at the exact requested threshold and 0x10 is off
            if (prevHbiOwned
                    && readNavSlotOwnedLimit(context) == clamped
                    && (mask & BIT_NAV_SLOT) != 0
                    && !enduranceWasActive) {
                return true;
            }

            // Disable fixed-80% endurance slot first so kernel VOTE_MIN does not clamp below >80% targets
            if (enduranceWasActive) {
                boolean clearedEndurance = setSmartChargeHexViaHal("0x10", classLoader);
                Integer mid = readSmartChgMask(classLoader);
                if (!clearedEndurance || mid == null || (mid & BIT_ENDURANCE_SLOT) != 0) {
                    XposedBridge.log(TAG + " Failed clearing smart_chg[4] 0x10 cleanly; mask=" + mid);
                    return false;
                }
            }

            writeNavSlotOwnership(context, clamped, mode);
            String hexCmd = "0x" + Integer.toHexString((clamped << 16) | 3);
            boolean wrote = setSmartChargeHexViaHal(hexCmd, classLoader);
            Integer after = readSmartChgMask(classLoader);
            boolean verified = wrote && after != null && (after & BIT_NAV_SLOT) != 0 && (after & BIT_ENDURANCE_SLOT) == 0;
            if (!verified) {
                XposedBridge.log(TAG + " Option A HAL verification failed for " + hexCmd + ", mask=" + after + "; rolling back");
                rollbackFailedOptionA(context, classLoader, mode, enduranceWasActive, prevHbiOwned);
                return false;
            }
            XposedBridge.log(TAG + " Option A applied " + clamped + "% (" + hexCmd + "), smart_chg=" + after);
            return true;
        } catch (Throwable t) {
            XposedBridge.log(TAG + " applyLimitOptionA error: " + t);
            return false;
        } finally {
            if (prev != null) sInternalHalCall.set(prev); else sInternalHalCall.remove();
        }
    }

    private static void rollbackFailedOptionA(Context context, ClassLoader classLoader, int mode,
                                              boolean enduranceWasActive, boolean prevHbiOwned) {
        boolean releaseCallOk = setSmartChargeHexViaHal("0x2", classLoader);
        Integer afterClear = readSmartChgMask(classLoader);
        boolean navCleared = (afterClear != null && (afterClear & BIT_NAV_SLOT) == 0);
        if (!navCleared && (afterClear == null || (afterClear & BIT_NAV_SLOT) != 0)) {
            if (setSmartChargeHexViaHal("0x2", classLoader)) {
                releaseCallOk = true;
                afterClear = readSmartChgMask(classLoader);
                navCleared = (afterClear != null && (afterClear & BIT_NAV_SLOT) == 0);
            }
        }
        if (navCleared || (!prevHbiOwned && releaseCallOk)) {
            clearNavSlotOwnership(context);
        }

        if (mode == MODE_BATTERY_PROTECTION) {
            restoreNative80Endurance(classLoader);
        } else if (mode == MODE_INTELLIGENT) {
            if (enduranceWasActive) {
                restoreNative80Endurance(classLoader);
            }
            triggerIntelligentChargingReevaluation(classLoader);
        }
    }

    private static void restoreNative80Endurance(ClassLoader classLoader) {
        try {
            Class<?> utilsCls = XposedHelpers.findClassIfExists("com.miui.powercenter.charge.protect.e", classLoader);
            if (utilsCls != null) {
                XposedHelpers.callStaticMethod(utilsCls, "p", DEFAULT_LIMIT);
            }
        } catch (Throwable ignored) {}
    }

    private static void triggerIntelligentChargingReevaluation(ClassLoader classLoader) {
        try {
            Class<?> smartMgrCls = XposedHelpers.findClassIfExists("com.miui.powercenter.charge.protect.s", classLoader);
            if (smartMgrCls == null) return;
            Object mgr = XposedHelpers.callStaticMethod(smartMgrCls, "k");
            if (mgr == null) return;
            Object handlerObj = XposedHelpers.getObjectField(mgr, "d");
            if (handlerObj instanceof android.os.Handler) {
                ((android.os.Handler) handlerObj).post(() -> {
                    try {
                        XposedHelpers.callMethod(mgr, "r");
                    } catch (Throwable ignored) {}
                });
            }
        } catch (Throwable ignored) {}
    }

    /**
     * Applies the configured limit using Option A prototype routing.
     */
    public static void applyLimitViaSecurityCenterController(int limit, ClassLoader classLoader) {
        applyLimitOptionA(null, limit, classLoader, MODE_BATTERY_PROTECTION);
    }

    /**
     * Reads verified HyperOS UI SOH only (never raw BMS hardware SOH).
     */
    public static int readVerifiedUiSoh(Context context, ClassLoader classLoader) {
        if (context != null) {
            try {
                int v = Settings.Secure.getInt(context.getContentResolver(), SECURE_KEY_UI_SOH, -1);
                if (v > 0 && v <= 100) return v;
            } catch (Throwable ignored) {}
        }
        try {
            Class<?> bhuCls = XposedHelpers.findClassIfExists("eh.c", classLoader);
            if (bhuCls != null && context != null) {
                Object res = XposedHelpers.callStaticMethod(bhuCls, "u", context);
                if (res instanceof Number) {
                    int v = ((Number) res).intValue();
                    if (v > 0 && v <= 100) return v;
                }
            }
        } catch (Throwable ignored) {}

        int v = readSysfsInt("/sys/class/power_supply/bms/soh_new");
        if (v > 0 && v <= 100) return v;

        try (BufferedReader br = new BufferedReader(new FileReader("/sys/class/power_supply/bms/device/ui_soh"))) {
            String line = br.readLine();
            if (line != null && !line.trim().isEmpty()) {
                String[] parts = line.trim().split("\\s+");
                if (parts.length > 0) {
                    int first = Integer.parseInt(parts[0]);
                    if (first > 0 && first <= 100) return first;
                }
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    public static int computeHyperOSHealthTier(int soh) {
        if (soh <= 0) return -1;
        if (soh >= 95) return 3; // Excellent
        if (soh >= 90) return 2; // Good
        if (soh >= 75) return 1; // Normal
        return 0;                // Poor
    }

    public static String[] getTierLabels(Context context) {
        String poor = getScString(context, "battery_status_level_poor", isIndonesianSystemLocale() ? "Kurang baik" : "Poor");
        String normal = getScString(context, "battery_status_level_normal", "Normal");
        String good = getScString(context, "battery_status_level_good", isIndonesianSystemLocale() ? "Baik" : "Good");
        String excellent = getScString(context, "battery_status_level_excellent", isIndonesianSystemLocale() ? "Sangat baik" : "Excellent");
        return new String[]{poor, normal, good, excellent};
    }

    public static String getScString(Context context, String resName, String fallback) {
        if (context == null || resName == null) return fallback;
        try {
            int id = context.getResources().getIdentifier(resName, "string", "com.miui.securitycenter");
            if (id != 0) {
                return context.getString(id);
            }
        } catch (Throwable ignored) {}
        return fallback;
    }

    public static String getScFormattedPercentSummary(Context context, String resName, int limitPct, String fallback) {
        try {
            int id = context.getResources().getIdentifier(resName, "string", "com.miui.securitycenter");
            if (id != 0) {
                String pct = NumberFormat.getPercentInstance().format(limitPct / 100.0);
                return context.getString(id, pct);
            }
        } catch (Throwable ignored) {}
        return fallback;
    }

    public static final class HistoryResult {
        public final List<HealthHistoryChartView.HealthPoint> points;
        public final boolean hasOfficial;
        public final boolean hasAppCollected;

        HistoryResult(List<HealthHistoryChartView.HealthPoint> points, boolean hasOfficial, boolean hasAppCollected) {
            this.points = points;
            this.hasOfficial = hasOfficial;
            this.hasAppCollected = hasAppCollected;
        }
    }

    /**
     * HyperOS 4 MIUISecurityCenterGlobal does not expose an official historical SOH file/API
     * (only current UI SOH via pc_sec_user0_ui_soh / eh.c.u). Records and reads real timestamped
     * UI SOH measurements in Hyper Battery Info's JSON history inside SecurityCenter's persistent
     * filesDir so history survives restarts and reboots without fabricating missing past data.
     */
    public static synchronized HistoryResult loadAndRecordHealthHistory(Context context, int uiSoh, int cycles) {
        if (uiSoh > 0 && uiSoh <= 100) {
            recordVerifiedUiSohPoint(context, uiSoh, cycles);
        }
        List<HealthHistoryChartView.HealthPoint> appPoints = readAppJsonHistory(context);

        if (!appPoints.isEmpty()) {
            return new HistoryResult(appPoints, false, true);
        }
        return new HistoryResult(new ArrayList<>(), false, false);
    }

    private static List<HealthHistoryChartView.HealthPoint> readAppJsonHistory(Context context) {
        List<HealthHistoryChartView.HealthPoint> out = new ArrayList<>();
        if (context == null) return out;
        try {
            File f = new File(context.getFilesDir(), HISTORY_JSON_NAME);
            if (!f.exists() || !f.canRead()) return out;
            byte[] data = new byte[(int) f.length()];
            try (FileInputStream fis = new FileInputStream(f)) {
                int read = fis.read(data);
                if (read <= 0) return out;
            }
            JSONArray arr = new JSONArray(new String(data, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                int soh = o.optInt("soh", -1);
                if (soh <= 0 || soh > 100) continue;
                long ts = o.optLong("ts", 0L);
                String date = o.optString("date", "");
                int cyc = o.optInt("cycles", -1);
                out.add(new HealthHistoryChartView.HealthPoint(ts, date, soh, cyc, false));
            }
        } catch (Throwable ignored) {}
        return out;
    }

    private static void recordVerifiedUiSohPoint(Context context, int uiSoh, int cycles) {
        if (context == null || uiSoh <= 0 || uiSoh > 100) return;
        try {
            File f = new File(context.getFilesDir(), HISTORY_JSON_NAME);
            JSONArray arr = new JSONArray();
            if (f.exists() && f.canRead() && f.length() > 0 && f.length() < 262144) {
                byte[] buf = new byte[(int) f.length()];
                try (FileInputStream fis = new FileInputStream(f)) {
                    int n = fis.read(buf);
                    if (n > 0) arr = new JSONArray(new String(buf, StandardCharsets.UTF_8));
                }
            }
            long now = System.currentTimeMillis();
            String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(now));
            boolean changed = false;
            int len = arr.length();
            if (len == 0) {
                arr.put(makeJsonPoint(now, today, uiSoh, cycles));
                changed = true;
            } else {
                JSONObject last = arr.optJSONObject(len - 1);
                String lastDate = last != null ? last.optString("date", "") : "";
                int lastSoh = last != null ? last.optInt("soh", -1) : -1;
                int lastCycles = last != null ? last.optInt("cycles", -1) : -1;
                if (!today.equals(lastDate) || lastSoh != uiSoh) {
                    arr.put(makeJsonPoint(now, today, uiSoh, cycles));
                    changed = true;
                } else if (last != null && cycles > 0 && cycles != lastCycles) {
                    last.put("ts", now);
                    last.put("cycles", cycles);
                    changed = true;
                }
            }
            if (changed) {
                while (arr.length() > 365) {
                    arr.remove(0);
                }
                try (FileOutputStream fos = new FileOutputStream(f, false)) {
                    fos.write(arr.toString().getBytes(StandardCharsets.UTF_8));
                    fos.getFD().sync();
                }
            }
        } catch (Throwable ignored) {}
    }

    private static JSONObject makeJsonPoint(long ts, String date, int soh, int cycles) throws Exception {
        JSONObject o = new JSONObject();
        o.put("ts", ts);
        o.put("date", date);
        o.put("soh", soh);
        o.put("cycles", cycles);
        return o;
    }

    /**
     * Populates or updates the custom Health Bar + Health History Graph View inside the
     * injected Preference's ViewHolder itemView inside SecurityCenter's RecyclerView.
     */
    public static void bindHealthCardIntoItemView(View itemView, Context context, int uiSoh, int cycles, HistoryResult hist) {
        if (!(itemView instanceof ViewGroup) || context == null) return;
        ViewGroup vg = (ViewGroup) itemView;
        boolean dark = isDarkMode(context);
        boolean idLang = isIndonesianSystemLocale();

        // Hide original template children cleanly so MIUIX holder recycling stays safe
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if (!"HBI_HEALTH_CARD".equals(child.getTag())) {
                child.setVisibility(View.GONE);
            }
        }

        vg.setMinimumHeight(0);
        vg.setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 10));

        LinearLayout card = null;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if ("HBI_HEALTH_CARD".equals(child.getTag()) && child instanceof LinearLayout) {
                card = (LinearLayout) child;
                break;
            }
        }

        TextView tvHealthTitle;
        TextView tvHealthTier;
        HealthSegmentedBarView barView;
        TextView tvHistTitle;
        TextView tvHistCycles;
        TextView tvHistSource;
        HealthHistoryChartView chartView;

        int primaryText = dark ? Color.WHITE : Color.parseColor("#111111");
        int secondaryText = dark ? Color.parseColor("#9A9AA0") : Color.parseColor("#6C6C70");
        int dividerColor = dark ? Color.parseColor("#2C2C2E") : Color.parseColor("#E5E5EA");
        int greenColor = Color.parseColor("#4CBB55");

        if (card == null) {
            card = new LinearLayout(context);
            card.setTag("HBI_HEALTH_CARD");
            card.setOrientation(LinearLayout.VERTICAL);
            card.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.setPadding(dp(context, 4), dp(context, 8), dp(context, 4), dp(context, 8));

            LinearLayout topRow = new LinearLayout(context);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            tvHealthTitle = new TextView(context);
            tvHealthTitle.setTag("tv_health_title");
            tvHealthTitle.setTextSize(16);
            tvHealthTitle.setTypeface(null, Typeface.BOLD);
            tvHealthTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            topRow.addView(tvHealthTitle);

            tvHealthTier = new TextView(context);
            tvHealthTier.setTag("tv_health_tier");
            tvHealthTier.setTextSize(15);
            tvHealthTier.setTypeface(null, Typeface.BOLD);
            topRow.addView(tvHealthTier);
            card.addView(topRow);

            barView = new HealthSegmentedBarView(context);
            barView.setTag("bar_view");
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            barLp.setMargins(0, dp(context, 10), 0, dp(context, 14));
            barView.setLayoutParams(barLp);
            card.addView(barView);

            View div = new View(context);
            div.setTag("div_line");
            LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(context, 1) / 2));
            divLp.setMargins(0, 0, 0, dp(context, 14));
            div.setLayoutParams(divLp);
            div.setBackgroundColor(dividerColor);
            card.addView(div);

            LinearLayout histRow = new LinearLayout(context);
            histRow.setOrientation(LinearLayout.HORIZONTAL);
            histRow.setGravity(Gravity.CENTER_VERTICAL);

            tvHistTitle = new TextView(context);
            tvHistTitle.setTag("tv_hist_title");
            tvHistTitle.setTextSize(15);
            tvHistTitle.setTypeface(null, Typeface.BOLD);
            tvHistTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            histRow.addView(tvHistTitle);

            tvHistCycles = new TextView(context);
            tvHistCycles.setTag("tv_hist_cycles");
            tvHistCycles.setTextSize(13);
            histRow.addView(tvHistCycles);
            card.addView(histRow);

            tvHistSource = new TextView(context);
            tvHistSource.setTag("tv_hist_source");
            tvHistSource.setTextSize(11.5f);
            tvHistSource.setPadding(0, dp(context, 2), 0, dp(context, 4));
            card.addView(tvHistSource);

            chartView = new HealthHistoryChartView(context);
            chartView.setTag("chart_view");
            LinearLayout.LayoutParams chartLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            chartLp.setMargins(0, dp(context, 4), 0, dp(context, 4));
            chartView.setLayoutParams(chartLp);
            card.addView(chartView);

            vg.addView(card);
        } else {
            card.setVisibility(View.VISIBLE);
            tvHealthTitle = card.findViewWithTag("tv_health_title");
            tvHealthTier = card.findViewWithTag("tv_health_tier");
            barView = card.findViewWithTag("bar_view");
            tvHistTitle = card.findViewWithTag("tv_hist_title");
            tvHistCycles = card.findViewWithTag("tv_hist_cycles");
            tvHistSource = card.findViewWithTag("tv_hist_source");
            chartView = card.findViewWithTag("chart_view");
        }

        String[] tierLabels = getTierLabels(context);
        int tierIdx = computeHyperOSHealthTier(uiSoh);
        String healthBase = getScString(context, "battery_health_level_text", idLang ? "Kondisi baterai" : "Battery health");
        String unavailable = idLang ? "Tidak tersedia" : "Unavailable";

        if (uiSoh > 0) {
            tvHealthTitle.setText(healthBase + " • " + uiSoh + "%");
            String tierText = (tierIdx >= 0 && tierIdx < tierLabels.length) ? tierLabels[tierIdx] : unavailable;
            tvHealthTier.setText(tierText);
            tvHealthTier.setTextColor(tierIdx == 0 ? Color.parseColor("#E0453A")
                    : tierIdx == 1 ? Color.parseColor("#F0A23A") : greenColor);
        } else {
            tvHealthTitle.setText(healthBase + " • " + unavailable);
            tvHealthTier.setText(unavailable);
            tvHealthTier.setTextColor(secondaryText);
        }
        tvHealthTitle.setTextColor(primaryText);

        barView.setData(uiSoh, tierIdx, tierLabels, dark);

        tvHistTitle.setText(idLang ? "Riwayat kesehatan" : "Health history");
        tvHistTitle.setTextColor(primaryText);

        if (cycles >= 0) {
            tvHistCycles.setText(cycles + (idLang ? " siklus" : " cycles"));
        } else {
            tvHistCycles.setText("");
        }
        tvHistCycles.setTextColor(secondaryText);

        String srcText;
        if (hist.hasOfficial && hist.hasAppCollected) {
            srcText = idLang ? "Sumber: Histori Resmi HyperOS + Hyper Battery Info" : "Source: HyperOS Official + Hyper Battery Info";
        } else if (hist.hasOfficial) {
            srcText = idLang ? "Sumber: Histori Resmi HyperOS" : "Source: HyperOS Official History";
        } else if (hist.hasAppCollected) {
            srcText = idLang ? "Sumber: UI SOH Terkumpul (Hyper Battery Info)" : "Source: Collected UI SOH (Hyper Battery Info)";
        } else {
            srcText = "";
        }
        tvHistSource.setText(srcText);
        tvHistSource.setVisibility(srcText.isEmpty() ? View.GONE : View.VISIBLE);
        tvHistSource.setTextColor(secondaryText);

        String emptyMsg = idLang
                ? "Riwayat akan terisi seiring pengukuran kondisi baterai dalam beberapa hari ke depan"
                : "History will populate as battery health readings are recorded over upcoming days";
        chartView.setHistory(hist.points, emptyMsg, dark);
    }

    public static void restoreRecycledItemView(View itemView) {
        if (!(itemView instanceof ViewGroup)) return;
        ViewGroup vg = (ViewGroup) itemView;
        boolean hadCard = false;
        for (int i = 0; i < vg.getChildCount(); i++) {
            View child = vg.getChildAt(i);
            if ("HBI_HEALTH_CARD".equals(child.getTag())) {
                child.setVisibility(View.GONE);
                hadCard = true;
            }
        }
        if (hadCard) {
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (!"HBI_HEALTH_CARD".equals(child.getTag())) {
                    child.setVisibility(View.VISIBLE);
                }
            }
        }
    }

    /**
     * Displays MIUIX-style bottom dialog for "Stop charging at" inside ChargerProtectActivity.
     */
    public static void showStopChargingAtDialog(Context activityContext, int initialLimit,
                                                ClassLoader scClassLoader, OnLimitSavedListener listener) {
        if (activityContext == null) return;
        boolean dark = isDarkMode(activityContext);
        boolean idLang = isIndonesianSystemLocale();

        int bgColor = dark ? Color.parseColor("#242426") : Color.WHITE;
        int primaryText = dark ? Color.WHITE : Color.BLACK;
        int cancelBg = dark ? Color.parseColor("#3A3A3C") : Color.parseColor("#EFEFF4");
        int cancelText = dark ? Color.WHITE : Color.BLACK;
        int okBg = Color.parseColor("#0D84FF");
        int activeGreen = Color.parseColor("#4CBB55");

        final int min = LIMIT_MIN;
        final int max = LIMIT_MAX;
        final int current = Math.max(min, Math.min(max, initialLimit));
        final int[] pending = {current};

        Dialog dialog = new Dialog(activityContext);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(activityContext);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(activityContext, 24), dp(activityContext, 22), dp(activityContext, 24), dp(activityContext, 20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(activityContext, 24));
        root.setBackground(bg);

        TextView tvTitle = new TextView(activityContext);
        tvTitle.setText(getStopChargingAtTitle());
        tvTitle.setTextColor(primaryText);
        tvTitle.setTextSize(18);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        titleLp.setMargins(0, 0, 0, dp(activityContext, 16));
        tvTitle.setLayoutParams(titleLp);
        root.addView(tvTitle);

        TextView tvPercent = new TextView(activityContext);
        tvPercent.setText(current + "%");
        tvPercent.setTextColor(primaryText);
        tvPercent.setTextSize(40);
        tvPercent.setTypeface(null, Typeface.BOLD);
        tvPercent.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams pctLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pctLp.setMargins(0, 0, 0, dp(activityContext, 18));
        tvPercent.setLayoutParams(pctLp);
        root.addView(tvPercent);

        SeekBar seekBar = new SeekBar(activityContext);
        seekBar.setMax(max - min);
        seekBar.setProgress(current - min);
        seekBar.setProgressTintList(ColorStateList.valueOf(activeGreen));
        seekBar.setThumbTintList(ColorStateList.valueOf(activeGreen));
        seekBar.setProgressBackgroundTintList(
                ColorStateList.valueOf(dark ? Color.parseColor("#48484A") : Color.parseColor("#D1D1D6")));
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sbLp.setMargins(0, 0, 0, dp(activityContext, 24));
        seekBar.setLayoutParams(sbLp);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int val = min + progress;
                pending[0] = val;
                tvPercent.setText(val + "%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        root.addView(seekBar);

        LinearLayout btnRow = new LinearLayout(activityContext);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView btnCancel = createPillButton(activityContext, idLang ? "Batal" : "Cancel", cancelBg, cancelText);
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(0, dp(activityContext, 48), 1f);
        cancelLp.setMargins(0, 0, dp(activityContext, 8), 0);
        btnCancel.setLayoutParams(cancelLp);
        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnRow.addView(btnCancel);

        TextView btnOk = createPillButton(activityContext, idLang ? "Oke" : "Confirm", okBg, Color.WHITE);
        LinearLayout.LayoutParams okLp = new LinearLayout.LayoutParams(0, dp(activityContext, 48), 1f);
        okLp.setMargins(dp(activityContext, 8), 0, 0, 0);
        btnOk.setLayoutParams(okLp);
        btnOk.setOnClickListener(v -> {
            int verified = saveAndApplyStopLimit(activityContext, pending[0], scClassLoader);
            if (verified >= LIMIT_MIN) {
                dialog.dismiss();
                if (listener != null) {
                    listener.onSaved(verified);
                }
            } else {
                String failMsg = idLang
                        ? "Gagal menyimpan batas pengisian ke sistem HyperOS"
                        : "Failed to persist charging threshold to HyperOS";
                Toast.makeText(activityContext, failMsg, Toast.LENGTH_SHORT).show();
            }
        });
        btnRow.addView(btnOk);

        root.addView(btnRow);
        dialog.setContentView(root);
        dialog.setCancelable(true);

        Window win = dialog.getWindow();
        if (win != null) {
            win.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.width = activityContext.getResources().getDisplayMetrics().widthPixels - dp(activityContext, 24);
            lp.gravity = Gravity.BOTTOM;
            lp.y = dp(activityContext, 14);
            win.setAttributes(lp);
        }

        dialog.show();
    }

    public static String getStopChargingAtTitle() {
        return isIndonesianSystemLocale() ? "Hentikan pengisian daya pada" : "Stop charging at";
    }

    public static String getStopChargingAtSummary() {
        return isIndonesianSystemLocale()
                ? "Digunakan oleh Perlindungan baterai dan Pengisian daya cerdas. Pengisian daya semalaman tetap berhenti pada 80%"
                : "Used by Battery protection and Intelligent charging. Overnight charging still stops at 80%";
    }

    public static String getOptimizedChargingTitle(Context context) {
        String fb = isIndonesianSystemLocale() ? "Pengisian daya yang dioptimalkan" : "Optimized charging";
        return getScString(context, "power_center_night_charge_protection", fb);
    }

    public static String getOptimizedChargingSummary(Context context) {
        String fb = isIndonesianSystemLocale()
                ? "Otomatis menyesuaikan durasi pengisian daya untuk memperlambat penuaan baterai"
                : "Adjust charging duration automatically to slow down battery aging.";
        return getScString(context, "pc_night_charge_protect_summary", fb);
    }

    private static TextView createPillButton(Context context, String text, int bgColor, int textColor) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setTextColor(textColor);
        btn.setTextSize(15);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(bgColor);
        gd.setCornerRadius(dp(context, 24));
        btn.setBackground(gd);
        return btn;
    }

    private static int readSysfsInt(String path) {
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line = br.readLine();
            if (line != null) return Integer.parseInt(line.trim());
        } catch (Throwable ignored) {}
        return -1;
    }

    private static int dp(Context context, int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
}
