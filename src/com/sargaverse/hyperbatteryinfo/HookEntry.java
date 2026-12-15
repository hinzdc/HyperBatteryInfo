package com.sargaverse.hyperbatteryinfo;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.ContentObserver;
import android.graphics.Color;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.sargaverse.hyperbatteryinfo.compat.HyperOSCompat;
import com.sargaverse.hyperbatteryinfo.protection.LiveTelemetryController;
import com.sargaverse.hyperbatteryinfo.protection.ProtectionUiHelper;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.Locale;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class HookEntry implements IXposedHookLoadPackage {

    private static final String TAG = "[HyperBatteryInfo]";
    private static final String TARGET_PACKAGE = "com.miui.securitycenter";
    private static final String TARGET_PROTECT_FRAGMENT = "com.miui.powercenter.nightcharge.ChargeProtectFragment";
    private static final String TARGET_INTELLECT_FRAGMENT = "com.miui.powercenter.nightcharge.IntellectProtectSettingFragment";
    private static final String TARGET_INTELLECT_ACTIVITY = "com.miui.powercenter.nightcharge.IntellectProtectSettingActivity";
    private static final String TARGET_CHARGE_UTILS = "com.miui.powercenter.charge.protect.e";
    private static final String TARGET_SMART_PROTECT_MGR = "com.miui.powercenter.charge.protect.s";
    private static final String TARGET_CAMERA_HANDLE_MGR = "com.miui.powercenter.charge.protect.c";
    private static final String TARGET_HIGH_TEMP_MGR = "com.miui.powercenter.charge.protect.f";
    private static final String TARGET_LONG_TIME_MGR = "com.miui.powercenter.charge.protect.h";
    private static final String TARGET_NAV_PROTECT_MGR = "com.miui.powercenter.charge.protect.NavigationChargeProtectManager";
    private static final String TARGET_FEATURE_VIEW_HOLDER = "com.miui.powercenter.batteryhistory.W";
    private static final String PREF_GROUP = "androidx.preference.PreferenceGroup";
    private static final String TAG_MENU_ADVANCED = "TAG_HYPER_BATTERY_INFO_MENU";

    private static final String PREF_BATTERY_CAPACITY = "reference_battery_capacity_fcc";
    private static final String KEY_HEALTH_CARD = "hbi_battery_health_card";
    private static final String KEY_DESIGN_CAPACITY = "hbi_battery_design_capacity";
    private static final String KEY_CURRENT_NOW = "hbi_battery_current";
    private static final String KEY_VOLTAGE_NOW = "hbi_battery_voltage";
    private static final String KEY_POWER_NOW = "hbi_battery_power";
    private static final String KEY_STOP_CHARGING_AT = "hbi_stop_charging_at";
    private static final String KEY_OPTIMIZED_CHARGING = "hbi_optimized_charging";

    private static final String BMS_PATH = "/sys/class/power_supply/bms/";
    private static final String BATT_PATH = "/sys/class/power_supply/battery/";

    private static volatile Context sScAppContext;
    private static volatile WeakReference<Object> sActiveProtectFragmentRef;
    private static volatile boolean sRemoteObserverRegistered = false;
    private static volatile ContentObserver sUiSettingsObserver = null;
    private static volatile long sLastClickHandledMs = 0L;
    private static volatile String sLastCurrentText = null;
    private static volatile String sLastVoltageText = null;
    private static volatile String sLastPowerText = null;
    private static volatile String sLastTempText = null;
    private static volatile String sScProcessName = TARGET_PACKAGE;
    private static volatile boolean sActivationReported = false;
    private static volatile boolean sActivationHookInstalled = false;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }

        sScProcessName = (lpparam.processName != null && !lpparam.processName.isEmpty())
                ? lpparam.processName : TARGET_PACKAGE;
        XposedBridge.log(TAG + " SARGAVERSE | Hyper Battery Info injected into " + lpparam.packageName + " (" + sScProcessName + ")");
        HyperOSCompat.getHyperOSVersion();
        hookActivationHeartbeat(sScProcessName);

        try {
            // 1. Intercept Security Center charging controller so 80% is never hardcoded over user threshold
            hookChargeProtectControllers(lpparam.classLoader);

            // 2. Preserve and integrate original Security Center ChargeProtectFragment & IntellectProtectSettingFragment
            hookPreferenceGroupRemoval(lpparam.classLoader);
            hookPreferenceBindAndClick(lpparam.classLoader);
            hookChargeProtectFragment(lpparam.classLoader);
            hookIntellectProtectSettingFragment(lpparam.classLoader);

            // 3. Optional dashboard launcher menu on legacy PowerSaveMainFragment (no-op when absent on HyperOS 4)
            hookPowerFeatureViewHolder(lpparam.classLoader);

        } catch (Throwable t) {
            XposedBridge.log(TAG + " Hook init error: " + t);
        }
    }

    private static void hookActivationHeartbeat(final String processName) {
        if (sActivationHookInstalled) return;
        sActivationHookInstalled = true;
        try {
            XposedHelpers.findAndHookMethod(
                android.app.Application.class,
                "onCreate",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        try {
                            if (param.thisObject instanceof Context) {
                                reportActivationToHbiAsync((Context) param.thisObject, processName);
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            );
        } catch (Throwable t) {
            XposedBridge.log(TAG + " Activation heartbeat hook warning: " + t);
        }
    }

    private static void reportActivationToHbiAsync(final Context candidate, final String processName) {
        if (sActivationReported || candidate == null) return;
        final Context appCtx = candidate.getApplicationContext() != null ? candidate.getApplicationContext() : candidate;
        sActivationReported = true;
        Thread t = new Thread(() -> {
            try {
                int bootCount = -1;
                try {
                    bootCount = Settings.Global.getInt(appCtx.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
                } catch (Throwable ignored) {}
                Bundle extras = new Bundle();
                extras.putInt("pid", android.os.Process.myPid());
                extras.putString("process_name", processName != null ? processName : TARGET_PACKAGE);
                extras.putInt("boot_count", bootCount);
                extras.putLong("reported_at_ms", System.currentTimeMillis());
                Uri providerUri = Uri.parse("content://com.sargaverse.hyperbatteryinfo.provider");
                appCtx.getContentResolver().call(providerUri, "report_xposed_active", processName, extras);
            } catch (Throwable ignored) {
                sActivationReported = false;
            }
        }, "HBI-XposedHeartbeat");
        t.setDaemon(true);
        t.start();
    }

    private static Context resolveScContext(Context candidate) {
        if (candidate != null) {
            try {
                Context app = candidate.getApplicationContext();
                sScAppContext = (app != null) ? app : candidate;
                if (!sActivationReported) {
                    reportActivationToHbiAsync(sScAppContext, sScProcessName);
                }
                return candidate;
            } catch (Throwable ignored) {}
        }
        if (sScAppContext != null) return sScAppContext;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) {
                sScAppContext = (Context) app;
                if (!sActivationReported) {
                    reportActivationToHbiAsync(sScAppContext, sScProcessName);
                }
                return (Context) app;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static int hookAllMethodsByName(Class<?> cls, String name, XC_MethodHook callback) {
        if (cls == null || name == null || callback == null) return 0;
        int count = 0;
        for (java.lang.reflect.Method m : cls.getDeclaredMethods()) {
            if (name.equals(m.getName())) {
                XposedBridge.hookMethod(m, callback);
                count++;
            }
        }
        return count;
    }

    /**
     * Hooks Xiaomi's ChargeProtectionUtils.p(int) and SmartChargeProtectManager.o(Context)
     * inside com.miui.securitycenter(:remote) so the persisted Stop Charging At threshold
     * replaces Xiaomi's hardcoded 80% in AlwaysProtectManager / HighTemp / LongTime / Camera managers.
     */
    private void hookChargeProtectControllers(ClassLoader classLoader) {
        hookSafetyOverrideProtectManagers(classLoader);
        hookNavigationProtectManager(classLoader);

        try {
            Class<?> utilsCls = XposedHelpers.findClassIfExists(TARGET_CHARGE_UTILS, classLoader);
            if (utilsCls != null) {
                XposedHelpers.findAndHookMethod(
                    utilsCls,
                    "p",
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (ProtectionUiHelper.isInternalHalCall()) return;
                                Context ctx = resolveScContext(null);
                                // Preserve native Xiaomi safety overrides (HighTemp / CameraHandle / LongTime) untouched at 80%
                                if (ProtectionUiHelper.isNativeSafetyOverrideActive()
                                        || isCallerThermalOrHandleProtect()) {
                                    if (ctx != null && ProtectionUiHelper.isNavSlotOwnedByHbi(ctx)) {
                                        ProtectionUiHelper.releaseHbiNavSlot(ctx, classLoader);
                                    }
                                    return;
                                }
                                int requested = (int) param.args[0];
                                if (requested == ProtectionUiHelper.DEFAULT_LIMIT) {
                                    int configured = ProtectionUiHelper.getConfiguredStopLimit(ctx);
                                    int mode = ProtectionUiHelper.getProtectMode(ctx);
                                    if (configured != ProtectionUiHelper.DEFAULT_LIMIT) {
                                        boolean ok = ProtectionUiHelper.applyLimitOptionA(ctx, configured, classLoader, mode);
                                        if (ok) {
                                            param.setResult(null);
                                            XposedBridge.log(TAG + " Option A routed controller 80% call -> " + configured + "% (smart_chg[1])");
                                            return;
                                        }
                                        // Fail safely: release any HBI slot and allow native 80% endurance protection
                                        ProtectionUiHelper.releaseHbiNavSlot(ctx, classLoader);
                                        XposedBridge.log(TAG + " Option A unavailable/conflict; fell back safely to native 80%");
                                    } else {
                                        ProtectionUiHelper.releaseHbiNavSlot(ctx, classLoader);
                                    }
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + " ChargeProtectionUtils.p beforeHook error: " + t);
                            }
                        }
                    }
                );

                // Close custom HBI smart_chg[1] state whenever native protection closes (Mode 0 / unplug / idle)
                XposedHelpers.findAndHookMethod(
                    utilsCls,
                    "a",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (ProtectionUiHelper.isInternalHalCall()) return;
                                Context ctx = resolveScContext(null);
                                if (ctx != null && ProtectionUiHelper.isNavSlotOwnedByHbi(ctx)) {
                                    ProtectionUiHelper.releaseHbiNavSlot(ctx, classLoader);
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + " ChargeProtectionUtils.a afterHook error: " + t);
                            }
                        }
                    }
                );

                // Protect HBI-owned slot from spurious navigation cleanup, while yielding to active native navigation
                XposedHelpers.findAndHookMethod(
                    utilsCls,
                    "b",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (ProtectionUiHelper.isInternalHalCall()) return;
                                Context ctx = resolveScContext(null);
                                if (ctx != null && ProtectionUiHelper.isNavSlotOwnedByHbi(ctx)) {
                                    int mode = ProtectionUiHelper.getProtectMode(ctx);
                                    if (mode != 0 && !isCallerNavigationManager()) {
                                        param.setResult(null);
                                        XposedBridge.log(TAG + " Guarded HBI-owned smart_chg[1] from unrelated e.b() close");
                                    } else {
                                        ProtectionUiHelper.clearNavSlotOwnership(ctx);
                                    }
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );

                XposedHelpers.findAndHookMethod(
                    utilsCls,
                    "c",
                    String.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (ProtectionUiHelper.isInternalHalCall()) return;
                                Object typeObj = param.args != null && param.args.length > 0 ? param.args[0] : null;
                                Context ctx = resolveScContext(null);
                                if ("navigation".equals(typeObj) && ctx != null && ProtectionUiHelper.isNavSlotOwnedByHbi(ctx)) {
                                    int mode = ProtectionUiHelper.getProtectMode(ctx);
                                    if (mode != 0 && !isCallerNavigationManager()) {
                                        param.setResult(null);
                                        XposedBridge.log(TAG + " Guarded HBI-owned smart_chg[1] from unrelated e.c(navigation)");
                                    } else {
                                        ProtectionUiHelper.clearNavSlotOwnership(ctx);
                                    }
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );

                XposedHelpers.findAndHookMethod(
                    utilsCls,
                    "q",
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (ProtectionUiHelper.isInternalHalCall()) return;
                                Context ctx = resolveScContext(null);
                                if (ctx != null && ProtectionUiHelper.isNavSlotOwnedByHbi(ctx)) {
                                    ProtectionUiHelper.clearNavSlotOwnership(ctx);
                                    XposedBridge.log(TAG + " Yielded smart_chg[1] ownership to native e.q()");
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );

                XposedHelpers.findAndHookMethod(
                    utilsCls,
                    "r",
                    String.class,
                    int.class,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (ProtectionUiHelper.isInternalHalCall()) return;
                                Object typeObj = param.args != null && param.args.length > 0 ? param.args[0] : null;
                                Context ctx = resolveScContext(null);
                                if ("navigation".equals(typeObj) && ctx != null && ProtectionUiHelper.isNavSlotOwnedByHbi(ctx)) {
                                    ProtectionUiHelper.clearNavSlotOwnership(ctx);
                                    XposedBridge.log(TAG + " Yielded smart_chg[1] ownership to native e.r(navigation)");
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );

                XposedBridge.log(TAG + " Hooked ChargeProtectionUtils Option A prototype (p/a/b/c/q/r)!");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hookChargeProtectControllers(utils) error: " + t);
        }

        try {
            Class<?> smartMgrCls = XposedHelpers.findClassIfExists(TARGET_SMART_PROTECT_MGR, classLoader);
            if (smartMgrCls != null) {
                XposedHelpers.findAndHookMethod(
                    smartMgrCls,
                    "o",
                    Context.class,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                Context ctx = resolveScContext((Context) param.args[0]);
                                if (ctx == null) return;

                                Handler targetHandler = null;
                                try {
                                    Object dObj = XposedHelpers.getObjectField(param.thisObject, "d");
                                    if (dObj instanceof Handler) targetHandler = (Handler) dObj;
                                } catch (Throwable ignored) {}
                                if (targetHandler == null) {
                                    targetHandler = new Handler(Looper.getMainLooper());
                                }

                                if (!sRemoteObserverRegistered) {
                                    sRemoteObserverRegistered = true;
                                    final Context appCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                                    ContentResolver cr = appCtx.getContentResolver();
                                    Uri limitUri = Settings.System.getUriFor(ProtectionUiHelper.SYSTEM_KEY_STOP_LIMIT);
                                    cr.registerContentObserver(limitUri, false, new ContentObserver(targetHandler) {
                                        @Override
                                        public void onChange(boolean selfChange) {
                                            syncControllerStopLimit(appCtx, classLoader);
                                        }
                                    });
                                    XposedBridge.log(TAG + " Registered remote ContentObserver for " + ProtectionUiHelper.SYSTEM_KEY_STOP_LIMIT);
                                }

                                final Context syncCtx = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
                                targetHandler.postDelayed(() -> syncControllerStopLimit(syncCtx, classLoader), 600L);
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + " SmartChargeProtectManager.o hook error: " + t);
                            }
                        }
                    }
                );
                XposedBridge.log(TAG + " Hooked SmartChargeProtectManager.o(Context)!");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hookChargeProtectControllers(smartMgr) error: " + t);
        }
    }

    private void hookSafetyOverrideProtectManagers(ClassLoader classLoader) {
        String[] safetyManagers = {
                TARGET_HIGH_TEMP_MGR,
                TARGET_CAMERA_HANDLE_MGR,
                TARGET_LONG_TIME_MGR
        };
        for (String clsName : safetyManagers) {
            try {
                Class<?> mgrCls = XposedHelpers.findClassIfExists(clsName, classLoader);
                if (mgrCls != null) {
                    XposedHelpers.findAndHookMethod(
                        mgrCls,
                        "g",
                        new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                                ProtectionUiHelper.enterNativeSafetyOverride();
                            }

                            @Override
                            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                                ProtectionUiHelper.exitNativeSafetyOverride();
                            }
                        }
                    );
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + " hookSafetyOverrideProtectManagers(" + clsName + ") warning: " + t);
            }
        }
    }

    private void hookNavigationProtectManager(ClassLoader classLoader) {
        try {
            Class<?> navCls = XposedHelpers.findClassIfExists(TARGET_NAV_PROTECT_MGR, classLoader);
            if (navCls != null) {
                XC_MethodHook navExecutionGuard = new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        ProtectionUiHelper.enterNativeNavigation();
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        ProtectionUiHelper.exitNativeNavigation();
                    }
                };
                XposedHelpers.findAndHookMethod(navCls, "g", navExecutionGuard);
                XposedHelpers.findAndHookMethod(navCls, "h", navExecutionGuard);
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hookNavigationProtectManager warning: " + t);
        }
    }

    private static boolean isSafetyOverrideClassName(String cn) {
        if (cn == null) return false;
        return TARGET_HIGH_TEMP_MGR.equals(cn) || cn.startsWith(TARGET_HIGH_TEMP_MGR + "$")
                || TARGET_CAMERA_HANDLE_MGR.equals(cn) || cn.startsWith(TARGET_CAMERA_HANDLE_MGR + "$")
                || TARGET_LONG_TIME_MGR.equals(cn) || cn.startsWith(TARGET_LONG_TIME_MGR + "$");
    }

    private static boolean isNavigationClassName(String cn) {
        if (cn == null) return false;
        return TARGET_NAV_PROTECT_MGR.equals(cn) || cn.startsWith(TARGET_NAV_PROTECT_MGR + "$");
    }

    private static boolean isCallerThermalOrHandleProtect() {
        if (ProtectionUiHelper.isNativeSafetyOverrideActive()) {
            return true;
        }
        StackTraceElement[] trace = Thread.currentThread().getStackTrace();
        for (StackTraceElement el : trace) {
            if (isSafetyOverrideClassName(el.getClassName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isCallerNavigationManager() {
        if (ProtectionUiHelper.isNativeNavigationActive()) {
            return true;
        }
        StackTraceElement[] trace = Thread.currentThread().getStackTrace();
        for (StackTraceElement el : trace) {
            if (isNavigationClassName(el.getClassName())) {
                return true;
            }
        }
        return false;
    }

    private static void syncControllerStopLimit(Context context, ClassLoader classLoader) {
        if (context == null) return;
        try {
            ProtectionUiHelper.reconcileNavSlotOwnership(context, classLoader);
            int limit = ProtectionUiHelper.getConfiguredStopLimit(context);
            int mode = ProtectionUiHelper.getProtectMode(context);
            if (mode == 2
                    || ProtectionUiHelper.isProtectionSlotActive(context, classLoader)) {
                ProtectionUiHelper.applyLimitOptionA(context, limit, classLoader, mode);
            } else if (mode == 0 && ProtectionUiHelper.isNavSlotOwnedByHbi(context)) {
                ProtectionUiHelper.releaseHbiNavSlot(context, classLoader);
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " syncControllerStopLimit error: " + t);
        }
    }

    /**
     * Prevent SecurityCenter from removing temperature, today charges, and custom preferences
     */
    private void hookPreferenceGroupRemoval(ClassLoader classLoader) {
        try {
            Class<?> prefGroupClass = XposedHelpers.findClassIfExists(PREF_GROUP, classLoader);
            Class<?> prefClass = XposedHelpers.findClassIfExists("androidx.preference.Preference", classLoader);

            if (prefGroupClass != null && prefClass != null) {
                XposedHelpers.findAndHookMethod(
                    prefGroupClass,
                    "removePreference",
                    prefClass,
                    new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                Object pref = param.args[0];
                                if (pref == null) return;

                                Object keyObj = XposedHelpers.callMethod(pref, "getKey");
                                if (keyObj == null) return;
                                String key = keyObj.toString();

                                if ("reference_current_temp".equals(key) ||
                                    "reference_toady_charge_time".equals(key) ||
                                    "reference_cycle_count".equals(key) ||
                                    "reference_production_date".equals(key) ||
                                    "reference_first_use_date".equals(key) ||
                                    KEY_DESIGN_CAPACITY.equals(key) ||
                                    PREF_BATTERY_CAPACITY.equals(key) ||
                                    KEY_CURRENT_NOW.equals(key) ||
                                    KEY_VOLTAGE_NOW.equals(key) ||
                                    KEY_POWER_NOW.equals(key) ||
                                    KEY_HEALTH_CARD.equals(key) ||
                                    KEY_STOP_CHARGING_AT.equals(key) ||
                                    KEY_OPTIMIZED_CHARGING.equals(key) ||
                                    "key_pc_smart_discharge_protection".equals(key)) {

                                    // Cancel removal so verified info / controls remain visible
                                    param.setResult(false);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hookPreferenceGroupRemoval error: " + t);
        }
    }

    /**
     * Hook Preference.onBindViewHolder (via hookAllMethods to handle R8 obfuscated ViewHolder class)
     * and Preference.performClick to render Health History card safely with recycling cleanup
     * and launch Stop Charging At / Optimized Charging.
     */
    private void hookPreferenceBindAndClick(ClassLoader classLoader) {
        try {
            Class<?> prefClass = XposedHelpers.findClassIfExists("androidx.preference.Preference", classLoader);
            if (prefClass == null) return;

            hookAllMethodsByName(
                prefClass,
                "onBindViewHolder",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        try {
                            if (param.thisObject == null || param.args == null || param.args.length == 0) return;
                            View itemView = extractViewHolderItemView(param.args[0]);
                            if (itemView == null) return;

                            Object keyObj = XposedHelpers.callMethod(param.thisObject, "getKey");
                            String key = keyObj != null ? keyObj.toString() : "";

                            if (KEY_HEALTH_CARD.equals(key)) {
                                Context ctx = itemView.getContext();
                                resolveScContext(ctx);
                                int uiSoh = ProtectionUiHelper.readVerifiedUiSoh(ctx, classLoader);
                                int cycles = resolveCycleCount(getActiveFragment(), ctx);
                                ProtectionUiHelper.HistoryResult hist = ProtectionUiHelper.loadAndRecordHealthHistory(ctx, uiSoh, cycles);
                                ProtectionUiHelper.bindHealthCardIntoItemView(itemView, ctx, uiSoh, cycles, hist);
                            } else {
                                ProtectionUiHelper.restoreRecycledItemView(itemView);
                            }
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + " onBindViewHolder hook error: " + t);
                        }
                    }
                }
            );

            hookAllMethodsByName(
                prefClass,
                "performClick",
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        try {
                            if (param.thisObject == null) return;
                            Object keyObj = XposedHelpers.callMethod(param.thisObject, "getKey");
                            if (keyObj == null) return;
                            String key = keyObj.toString();
                            if (KEY_STOP_CHARGING_AT.equals(key) || KEY_OPTIMIZED_CHARGING.equals(key)) {
                                handleCustomPreferenceClick(param.thisObject, key, classLoader);
                                param.setResult(null);
                            }
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + " performClick hook error: " + t);
                        }
                    }
                }
            );
            XposedBridge.log(TAG + " Hooked Preference.onBindViewHolder & performClick!");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hookPreferenceBindAndClick error: " + t);
        }
    }

    private static View extractViewHolderItemView(Object holder) {
        if (holder == null) return null;
        try {
            Field named = findFieldRecursive(holder.getClass(), "itemView");
            if (named != null) {
                named.setAccessible(true);
                Object v = named.get(holder);
                if (v instanceof View) return (View) v;
            }
        } catch (Throwable ignored) {}
        java.util.List<Class<?>> hierarchy = new java.util.ArrayList<>();
        Class<?> c = holder.getClass();
        while (c != null && c != Object.class) {
            hierarchy.add(0, c);
            c = c.getSuperclass();
        }
        for (Class<?> layer : hierarchy) {
            for (Field f : layer.getDeclaredFields()) {
                if (f.getType() == View.class) {
                    try {
                        f.setAccessible(true);
                        Object v = f.get(holder);
                        if (v instanceof View) return (View) v;
                    } catch (Throwable ignored) {}
                }
            }
        }
        return null;
    }

    private static Field findFieldRecursive(Class<?> cls, String name) {
        while (cls != null && cls != Object.class) {
            try {
                return cls.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                cls = cls.getSuperclass();
            }
        }
        return null;
    }

    private static Object getActiveFragment() {
        WeakReference<Object> ref = sActiveProtectFragmentRef;
        return ref != null ? ref.get() : null;
    }

    private static void handleCustomPreferenceClick(Object pref, String key, ClassLoader classLoader) {
        long now = System.currentTimeMillis();
        if (now - sLastClickHandledMs < 250L) return;
        sLastClickHandledMs = now;

        Object frag = getActiveFragment();
        Context uiContext = null;
        if (frag != null) {
            try {
                uiContext = (Context) XposedHelpers.callMethod(frag, "getActivity");
            } catch (Throwable ignored) {}
        }
        if (uiContext == null && pref != null) {
            try {
                uiContext = (Context) XposedHelpers.callMethod(pref, "getContext");
            } catch (Throwable ignored) {}
        }
        if (uiContext == null) return;
        resolveScContext(uiContext);

        if (KEY_STOP_CHARGING_AT.equals(key)) {
            int currentLimit = ProtectionUiHelper.getConfiguredStopLimit(uiContext);
            ProtectionUiHelper.showStopChargingAtDialog(uiContext, currentLimit, classLoader, verifiedLimit -> {
                Object activeFrag = getActiveFragment();
                if (activeFrag != null) {
                    refreshProtectFragment(activeFrag, classLoader);
                }
            });
        } else if (KEY_OPTIMIZED_CHARGING.equals(key)) {
            try {
                Intent intent = new Intent();
                intent.setComponent(new ComponentName(TARGET_PACKAGE, TARGET_INTELLECT_ACTIVITY));
                if (!(uiContext instanceof android.app.Activity)) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                }
                uiContext.startActivity(intent);
            } catch (Throwable t) {
                XposedBridge.log(TAG + " Failed opening IntellectProtectSettingActivity: " + t);
            }
        }
    }

    /**
     * Hook ChargeProtectFragment to integrate Health History, Stop Charging At,
     * Optimized Charging, dynamic % summaries, and real-time Settings observers.
     */
    private void hookChargeProtectFragment(ClassLoader classLoader) {
        Class<?> fragmentClass = XposedHelpers.findClassIfExists(TARGET_PROTECT_FRAGMENT, classLoader);
        if (fragmentClass == null) return;

        try {
            XposedHelpers.findAndHookMethod(
                fragmentClass,
                "onCreatePreferences",
                Bundle.class,
                String.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        try {
                            sActiveProtectFragmentRef = new WeakReference<>(param.thisObject);
                            refreshProtectFragment(param.thisObject, classLoader);
                            new Handler(Looper.getMainLooper()).postDelayed(
                                () -> refreshProtectFragment(param.thisObject, classLoader),
                                250L
                            );
                        } catch (Throwable t) {
                            XposedBridge.log(TAG + " onCreatePreferences hook error: " + t);
                        }
                    }
                }
            );
            XposedBridge.log(TAG + " Hooked ChargeProtectFragment.onCreatePreferences successfully!");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hook onCreatePreferences error: " + t);
        }

        try {
            hookAllMethodsByName(
                fragmentClass,
                "onPreferenceChange",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        new Handler(Looper.getMainLooper()).postDelayed(
                            () -> refreshProtectFragment(param.thisObject, classLoader),
                            150L
                        );
                    }
                }
            );
            hookAllMethodsByName(
                fragmentClass,
                "onPreferenceClick",
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        try {
                            if (param.args != null && param.args.length > 0 && param.args[0] != null) {
                                Object keyObj = XposedHelpers.callMethod(param.args[0], "getKey");
                                String key = keyObj != null ? keyObj.toString() : "";
                                if (KEY_STOP_CHARGING_AT.equals(key) || KEY_OPTIMIZED_CHARGING.equals(key)) {
                                    handleCustomPreferenceClick(param.args[0], key, classLoader);
                                    param.setResult(true);
                                }
                            }
                        } catch (Throwable ignored) {}
                    }
                }
            );
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hook onPreferenceChange/Click error: " + t);
        }

        try {
            Class<?> baseFragmentClass = XposedHelpers.findClassIfExists("androidx.fragment.app.Fragment", classLoader);
            if (baseFragmentClass != null) {
                XposedHelpers.findAndHookMethod(
                    baseFragmentClass,
                    "onResume",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (param.thisObject == null) return;
                                String name = param.thisObject.getClass().getName();
                                if (TARGET_PROTECT_FRAGMENT.equals(name)) {
                                    sActiveProtectFragmentRef = new WeakReference<>(param.thisObject);
                                    resetTelemetryTextCache();
                                    refreshProtectFragment(param.thisObject, classLoader);
                                    disableRecyclerChangeAnimations(param.thisObject);
                                    registerUiObservers(param.thisObject, classLoader);
                                    try {
                                        Context ctx = (Context) XposedHelpers.callMethod(param.thisObject, "getContext");
                                        if (ctx != null) {
                                            LiveTelemetryController.getInstance().start(
                                                ctx, param.thisObject, HookEntry::applyLiveTelemetryToFragment);
                                        }
                                    } catch (Throwable ignored) {}
                                } else if (TARGET_INTELLECT_FRAGMENT.equals(name)) {
                                    refreshIntellectFragmentState(param.thisObject, classLoader);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );
                XposedHelpers.findAndHookMethod(
                    baseFragmentClass,
                    "onPause",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (param.thisObject != null && TARGET_PROTECT_FRAGMENT.equals(param.thisObject.getClass().getName())) {
                                    LiveTelemetryController.getInstance().stop(param.thisObject);
                                    unregisterUiObservers(param.thisObject);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );
                XposedHelpers.findAndHookMethod(
                    baseFragmentClass,
                    "onDestroyView",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (param.thisObject != null && TARGET_PROTECT_FRAGMENT.equals(param.thisObject.getClass().getName())) {
                                    LiveTelemetryController.getInstance().stop(param.thisObject);
                                    unregisterUiObservers(param.thisObject);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );
                XposedBridge.log(TAG + " Hooked Fragment.onResume/onPause/onDestroyView successfully!");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hook onResume/onPause error: " + t);
        }
    }

    /**
     * Hook IntellectProtectSettingFragment (Optimized Charging page).
     * Nighttime Charging Protection runs natively via Xiaomi's RemoteProvider.
     * Charging Auto-disconnect is only enabled on ROMs where ChargeProtectionUtils.n() is true;
     * on Global ROMs where Xiaomi disables it (e.n() == false), keep it visibly disabled with
     * an honest explanation instead of simulating a fake toggle.
     */
    private void hookIntellectProtectSettingFragment(ClassLoader classLoader) {
        Class<?> intellectCls = XposedHelpers.findClassIfExists(TARGET_INTELLECT_FRAGMENT, classLoader);
        if (intellectCls == null) return;
        try {
            XposedHelpers.findAndHookMethod(
                intellectCls,
                "onCreatePreferences",
                Bundle.class,
                String.class,
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        refreshIntellectFragmentState(param.thisObject, classLoader);
                    }
                }
            );
            XposedBridge.log(TAG + " Hooked IntellectProtectSettingFragment!");
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hookIntellectProtectSettingFragment error: " + t);
        }
    }

    private static void refreshIntellectFragmentState(Object fragment, ClassLoader classLoader) {
        if (fragment == null) return;
        try {
            Context ctx = (Context) XposedHelpers.callMethod(fragment, "getContext");
            if (ctx == null) return;
            resolveScContext(ctx);

            boolean autoDisconnectSupported = false;
            try {
                Class<?> utilsCls = XposedHelpers.findClassIfExists(TARGET_CHARGE_UTILS, classLoader);
                if (utilsCls != null) {
                    Object supported = XposedHelpers.callStaticMethod(utilsCls, "n");
                    if (supported instanceof Boolean) {
                        autoDisconnectSupported = (Boolean) supported;
                    }
                }
            } catch (Throwable ignored) {}

            Object smartDischargePref = XposedHelpers.callMethod(fragment, "findPreference", "key_pc_smart_discharge_protection");
            if (smartDischargePref != null && !autoDisconnectSupported) {
                try {
                    XposedHelpers.callMethod(smartDischargePref, "setChecked", false);
                } catch (Throwable ignored) {}
                try {
                    XposedHelpers.callMethod(smartDischargePref, "setEnabled", false);
                } catch (Throwable ignored) {}
                String baseSummary = ProtectionUiHelper.isIndonesianSystemLocale()
                        ? "Saat menggunakan fitur navigasi, pengisian daya akan berhenti otomatis pada persentase yang ditentukan. Penghemat baterai akan dimatikan.\n\n[Tidak tersedia pada HyperOS Global ROM]"
                        : "When using navigation features, charging will stop automatically at a specified percentage. Battery saver will be turned off.\n\n[Unavailable on Global HyperOS ROM]";
                try {
                    XposedHelpers.callMethod(smartDischargePref, "setSummary", (CharSequence) baseSummary);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " refreshIntellectFragmentState error: " + t);
        }
    }

    private static void registerUiObservers(Object fragment, ClassLoader classLoader) {
        try {
            Context ctx = (Context) XposedHelpers.callMethod(fragment, "getContext");
            if (ctx == null) return;
            unregisterUiObservers(fragment);
            ContentResolver cr = ctx.getContentResolver();
            final WeakReference<Object> fragRef = new WeakReference<>(fragment);
            sUiSettingsObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    Object f = fragRef.get();
                    if (f != null) {
                        refreshProtectFragment(f, classLoader);
                    }
                }
            };
            cr.registerContentObserver(Settings.System.getUriFor(ProtectionUiHelper.SYSTEM_KEY_STOP_LIMIT), false, sUiSettingsObserver);
            cr.registerContentObserver(Settings.Secure.getUriFor(ProtectionUiHelper.SECURE_KEY_PROTECT_MODE), false, sUiSettingsObserver);
        } catch (Throwable ignored) {}
    }

    private static void unregisterUiObservers(Object fragment) {
        try {
            if (sUiSettingsObserver != null && fragment != null) {
                Context ctx = (Context) XposedHelpers.callMethod(fragment, "getContext");
                if (ctx != null) {
                    ctx.getContentResolver().unregisterContentObserver(sUiSettingsObserver);
                }
            }
        } catch (Throwable ignored) {}
        sUiSettingsObserver = null;
    }

    private static void refreshProtectFragment(Object fragment, ClassLoader classLoader) {
        if (fragment == null) return;
        try {
            Context ctx = (Context) XposedHelpers.callMethod(fragment, "getContext");
            if (ctx == null) return;
            resolveScContext(ctx);

            boolean healthCardAdded = injectHealthCardPreference(fragment, ctx, classLoader);
            if (healthCardAdded) {
                Object origHealthPref = XposedHelpers.callMethod(fragment, "findPreference", "reference_battery_health");
                if (origHealthPref != null) {
                    try {
                        XposedHelpers.callMethod(origHealthPref, "setVisible", false);
                    } catch (Throwable ignored) {}
                }
            }

            LiveTelemetryController.TelemetrySnapshot snap = LiveTelemetryController.getInstance().getLatestSnapshot();
            if (snap == null) {
                snap = LiveTelemetryController.getInstance().readSnapshotSync(ctx);
            }
            injectBatteryInfoTelemetryPreferences(fragment, ctx, classLoader, snap);
            injectStopChargingAndOptimizedPrefs(fragment, ctx, classLoader);
            applyCustomPreferenceOrder(fragment);
            updateValuesIfEmpty(fragment);
            updateProtectModeSummariesAndChecks(fragment, ctx);
        } catch (Throwable t) {
            XposedBridge.log(TAG + " refreshProtectFragment error: " + t);
        }
    }

    private static boolean injectHealthCardPreference(Object fragment, Context context, ClassLoader classLoader) {
        try {
            Object existing = XposedHelpers.callMethod(fragment, "findPreference", KEY_HEALTH_CARD);
            if (existing != null) {
                try {
                    XposedHelpers.callMethod(existing, "setVisible", true);
                    XposedHelpers.callMethod(existing, "setOrder", 0);
                } catch (Throwable ignored) {}
                return true;
            }
            Class<?> prefCls = XposedHelpers.findClassIfExists("androidx.preference.Preference", classLoader);
            if (prefCls == null) return false;

            Object cardPref = constructPreference(prefCls, context);
            if (cardPref == null) return false;

            XposedHelpers.callMethod(cardPref, "setKey", KEY_HEALTH_CARD);
            XposedHelpers.callMethod(cardPref, "setTitle", " ");
            XposedHelpers.callMethod(cardPref, "setOrder", 0);
            try {
                XposedHelpers.callMethod(cardPref, "setLayoutResource", android.R.layout.two_line_list_item);
            } catch (Throwable ignored) {}
            try {
                XposedHelpers.callMethod(cardPref, "setSelectable", false);
            } catch (Throwable ignored) {}
            try {
                XposedHelpers.callMethod(cardPref, "setClickable", false);
            } catch (Throwable ignored) {}

            Object infoCategory = getBatteryInfoCategory(fragment);
            if (infoCategory != null) {
                try {
                    XposedHelpers.callMethod(infoCategory, "setOrderingAsAdded", false);
                } catch (Throwable ignored) {}
                Object res = XposedHelpers.callMethod(infoCategory, "addPreference", cardPref);
                return Boolean.TRUE.equals(res);
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " injectHealthCardPreference error: " + t);
        }
        return false;
    }

    private static void injectStopChargingAndOptimizedPrefs(Object fragment, Context context, ClassLoader classLoader) {
        try {
            int limit = ProtectionUiHelper.getConfiguredStopLimit(context);

            Object stopPref = XposedHelpers.callMethod(fragment, "findPreference", KEY_STOP_CHARGING_AT);
            if (stopPref == null) {
                stopPref = createMiuixTextPreference(fragment, context, classLoader);
                if (stopPref != null) {
                    XposedHelpers.callMethod(stopPref, "setKey", KEY_STOP_CHARGING_AT);
                    XposedHelpers.callMethod(stopPref, "setTitle", ProtectionUiHelper.getStopChargingAtTitle());
                    XposedHelpers.callMethod(stopPref, "setSummary", ProtectionUiHelper.getStopChargingAtSummary());
                    XposedHelpers.callMethod(stopPref, "setOrder", 50);
                    try {
                        XposedHelpers.callMethod(stopPref, "setClickable", true);
                        XposedHelpers.callMethod(stopPref, "setEnabled", true);
                        XposedHelpers.callMethod(stopPref, "setOnPreferenceClickListener", fragment);
                    } catch (Throwable ignored) {}
                    addToProtectCategory(fragment, stopPref);
                }
            }
            if (stopPref != null) {
                try {
                    XposedHelpers.callMethod(stopPref, "setTitle", ProtectionUiHelper.getStopChargingAtTitle());
                    XposedHelpers.callMethod(stopPref, "setSummary", ProtectionUiHelper.getStopChargingAtSummary());
                    XposedHelpers.callMethod(stopPref, "setText", limit + "%");
                } catch (Throwable ignored) {}
            }

            Object optPref = XposedHelpers.callMethod(fragment, "findPreference", KEY_OPTIMIZED_CHARGING);
            if (optPref == null) {
                optPref = createMiuixTextPreference(fragment, context, classLoader);
                if (optPref != null) {
                    XposedHelpers.callMethod(optPref, "setKey", KEY_OPTIMIZED_CHARGING);
                    XposedHelpers.callMethod(optPref, "setTitle", ProtectionUiHelper.getOptimizedChargingTitle(context));
                    XposedHelpers.callMethod(optPref, "setSummary", ProtectionUiHelper.getOptimizedChargingSummary(context));
                    XposedHelpers.callMethod(optPref, "setOrder", 51);
                    try {
                        XposedHelpers.callMethod(optPref, "setClickable", true);
                        XposedHelpers.callMethod(optPref, "setEnabled", true);
                        XposedHelpers.callMethod(optPref, "setOnPreferenceClickListener", fragment);
                    } catch (Throwable ignored) {}
                    addToProtectCategory(fragment, optPref);
                }
            } else {
                try {
                    XposedHelpers.callMethod(optPref, "setTitle", ProtectionUiHelper.getOptimizedChargingTitle(context));
                    XposedHelpers.callMethod(optPref, "setSummary", ProtectionUiHelper.getOptimizedChargingSummary(context));
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " injectStopChargingAndOptimizedPrefs error: " + t);
        }
    }

    private static void addToProtectCategory(Object fragment, Object pref) {
        try {
            Object protectCat = XposedHelpers.callMethod(fragment, "findPreference", "preference_key_category_battery_protect");
            if (protectCat != null) {
                try {
                    XposedHelpers.callMethod(protectCat, "setOrderingAsAdded", false);
                } catch (Throwable ignored) {}
                Object res = XposedHelpers.callMethod(protectCat, "addPreference", pref);
                if (Boolean.TRUE.equals(res)) return;
            }
            Object screen = XposedHelpers.callMethod(fragment, "getPreferenceScreen");
            if (screen != null) {
                XposedHelpers.callMethod(screen, "addPreference", pref);
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " addToProtectCategory error: " + t);
        }
    }

    private static void updateProtectModeSummariesAndChecks(Object fragment, Context context) {
        try {
            int limit = ProtectionUiHelper.getConfiguredStopLimit(context);
            int mode = ProtectionUiHelper.getProtectMode(context);

            Object cbAlways = XposedHelpers.callMethod(fragment, "findPreference", "cb_always_charge_protect");
            if (cbAlways != null) {
                String fallback = ProtectionUiHelper.isIndonesianSystemLocale()
                        ? "Untuk memperpanjang umur baterai, perangkat akan berhenti mengisi daya saat level baterai mencapai " + limit + "% dan hanya mengisi penuh saat dijadwalkan."
                        : "To extend battery life, the device will stop charging when battery level reaches " + limit + "% and charge fully only when scheduled.";
                String summary = ProtectionUiHelper.getScFormattedPercentSummary(context, "pc_health_charge_protect_summary_new", limit, fallback);
                XposedHelpers.callMethod(cbAlways, "setSummary", (CharSequence) summary);
                try {
                    XposedHelpers.callMethod(cbAlways, "setChecked", mode == 2);
                } catch (Throwable ignored) {}
            }

            Object cbIntellect = XposedHelpers.callMethod(fragment, "findPreference", "cb_intellect_charge_protect");
            if (cbIntellect != null) {
                String fallback = ProtectionUiHelper.isIndonesianSystemLocale()
                        ? "Berdasarkan kebiasaan pengisian daya Anda, perangkat berhenti mengisi daya pada " + limit + "% atau melanjutkan pengisian untuk mengurangi penuaan baterai."
                        : "Based on your charging habits, stops charging at " + limit + "% or resumes charging when needed to slow battery aging.";
                String summary = ProtectionUiHelper.getScFormattedPercentSummary(context, "pc_smart_charge_button_summary_new", limit, fallback);
                XposedHelpers.callMethod(cbIntellect, "setSummary", (CharSequence) summary);
                try {
                    XposedHelpers.callMethod(cbIntellect, "setChecked", mode == 1);
                } catch (Throwable ignored) {}
            }

            Object cbNormal = XposedHelpers.callMethod(fragment, "findPreference", "cb_charge_normal");
            if (cbNormal != null) {
                try {
                    XposedHelpers.callMethod(cbNormal, "setChecked", mode == 0);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private static Object getBatteryInfoCategory(Object fragment) {
        Object category = null;
        try {
            category = XposedHelpers.getObjectField(fragment, "d");
        } catch (Throwable ignored) {}
        if (category == null) {
            try {
                category = XposedHelpers.callMethod(fragment, "findPreference", "preference_key_category_battery_info");
            } catch (Throwable ignored) {}
        }
        if (category == null) {
            try {
                category = XposedHelpers.callMethod(fragment, "findPreference", "reference_key_category_battery_info");
            } catch (Throwable ignored) {}
        }
        return category;
    }

    private static Object constructPreference(Class<?> prefCls, Context context) {
        try {
            return prefCls.getConstructor(Context.class).newInstance(context);
        } catch (Throwable t1) {
            try {
                return prefCls.getConstructor(Context.class, android.util.AttributeSet.class).newInstance(context, null);
            } catch (Throwable t2) {
                try {
                    return XposedHelpers.newInstance(prefCls, context);
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static Object createMiuixTextPreference(Object fragment, Context context, ClassLoader classLoader) {
        Class<?> textPrefClass = XposedHelpers.findClassIfExists("miuix.preference.TextPreference", classLoader);
        if (textPrefClass == null) {
            textPrefClass = XposedHelpers.findClassIfExists("androidx.preference.Preference", classLoader);
        }
        if (textPrefClass == null) return null;
        Object pref = constructPreference(textPrefClass, context);
        if (pref == null) return null;

        Object refPref = null;
        try {
            refPref = XposedHelpers.getObjectField(fragment, "j");
        } catch (Throwable ignored) {}
        if (refPref == null) {
            try {
                refPref = XposedHelpers.callMethod(fragment, "findPreference", "reference_first_use_date");
            } catch (Throwable ignored) {}
        }
        if (refPref != null) {
            try {
                int layoutRes = (int) XposedHelpers.callMethod(refPref, "getLayoutResource");
                if (layoutRes > 0) XposedHelpers.callMethod(pref, "setLayoutResource", layoutRes);
                int widgetRes = (int) XposedHelpers.callMethod(refPref, "getWidgetLayoutResource");
                if (widgetRes > 0) XposedHelpers.callMethod(pref, "setWidgetLayoutResource", widgetRes);
            } catch (Throwable ignored) {}
        }
        return pref;
    }

    private static void applyCustomPreferenceOrder(Object fragment) {
        try {
            Object category = getBatteryInfoCategory(fragment);
            if (category != null) {
                try {
                    XposedHelpers.callMethod(category, "setOrderingAsAdded", false);
                } catch (Throwable ignored) {}
            }
            setOrder(fragment, KEY_HEALTH_CARD, 0);
            setOrder(fragment, "reference_battery_health", 1);
            setOrder(fragment, "reference_cycle_count", 2);
            setOrder(fragment, "reference_current_temp", 3);
            setOrder(fragment, "reference_toady_charge_time", 4);
            setOrder(fragment, KEY_DESIGN_CAPACITY, 5);
            setOrder(fragment, PREF_BATTERY_CAPACITY, 6);
            setOrder(fragment, KEY_CURRENT_NOW, 7);
            setOrder(fragment, KEY_VOLTAGE_NOW, 8);
            setOrder(fragment, KEY_POWER_NOW, 9);
            setOrder(fragment, "reference_production_date", 10);
            setOrder(fragment, "reference_first_use_date", 11);
        } catch (Throwable ignored) {}
    }

    private static void setOrder(Object fragment, String key, int order) {
        try {
            Object pref = XposedHelpers.callMethod(fragment, "findPreference", key);
            if (pref != null) {
                XposedHelpers.callMethod(pref, "setOrder", order);
            }
        } catch (Throwable ignored) {}
    }

    private static void resetTelemetryTextCache() {
        sLastCurrentText = null;
        sLastVoltageText = null;
        sLastPowerText = null;
        sLastTempText = null;
    }

    private static void disableRecyclerChangeAnimations(Object fragment) {
        if (fragment == null) return;
        try {
            Object rv = XposedHelpers.callMethod(fragment, "getListView");
            if (rv == null) return;
            Object animator = XposedHelpers.callMethod(rv, "getItemAnimator");
            if (animator != null) {
                try {
                    XposedHelpers.callMethod(animator, "setSupportsChangeAnimations", false);
                } catch (Throwable ignored) {}
                try {
                    XposedHelpers.callMethod(animator, "setChangeDuration", 0L);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    private static void injectBatteryInfoTelemetryPreferences(
            Object fragment, Context context, ClassLoader classLoader,
            LiveTelemetryController.TelemetrySnapshot snap) {
        boolean idLang = ProtectionUiHelper.isIndonesianSystemLocale();

        String designTitle = idLang ? "Kapasitas desain" : "Design capacity";
        String actualTitle = idLang ? "Kapasitas aktual" : "Actual capacity";
        String currentTitle = idLang ? "Arus" : "Current";
        String voltageTitle = idLang ? "Tegangan" : "Voltage";
        String powerTitle = idLang ? "Daya" : "Power";

        String designStr = LiveTelemetryController.formatCapacity(snap.designCapacityMah);
        String actualStr = LiveTelemetryController.formatCapacity(snap.actualCapacityMah);
        String currentStr = LiveTelemetryController.formatCurrent(snap.currentMa);
        String voltageStr = LiveTelemetryController.formatVoltage(snap.voltageV);
        String powerStr = LiveTelemetryController.formatPower(snap.powerW);

        upsertInfoPreference(fragment, context, classLoader, KEY_DESIGN_CAPACITY, designTitle, designStr, 5);
        upsertInfoPreference(fragment, context, classLoader, PREF_BATTERY_CAPACITY, actualTitle, actualStr, 6);
        upsertInfoPreference(fragment, context, classLoader, KEY_CURRENT_NOW, currentTitle, currentStr, 7);
        upsertInfoPreference(fragment, context, classLoader, KEY_VOLTAGE_NOW, voltageTitle, voltageStr, 8);
        upsertInfoPreference(fragment, context, classLoader, KEY_POWER_NOW, powerTitle, powerStr, 9);

        sLastCurrentText = currentStr;
        sLastVoltageText = voltageStr;
        sLastPowerText = powerStr;
    }

    private static void upsertInfoPreference(
            Object fragment, Context context, ClassLoader classLoader,
            String key, String title, String value, int order) {
        try {
            Object existing = XposedHelpers.callMethod(fragment, "findPreference", key);
            if (existing != null) {
                try {
                    XposedHelpers.callMethod(existing, "setTitle", title);
                    XposedHelpers.callMethod(existing, "setText", value);
                    XposedHelpers.callMethod(existing, "setOrder", order);
                } catch (Throwable ignored) {}
                return;
            }

            Object newPref = createMiuixTextPreference(fragment, context, classLoader);
            if (newPref == null) return;

            XposedHelpers.callMethod(newPref, "setKey", key);
            XposedHelpers.callMethod(newPref, "setTitle", title);
            try {
                XposedHelpers.callMethod(newPref, "setText", value);
            } catch (Throwable ignored) {}
            try {
                XposedHelpers.callMethod(newPref, "setClickable", false);
                XposedHelpers.callMethod(newPref, "setTouchAnimationEnable", false);
            } catch (Throwable ignored) {}
            XposedHelpers.callMethod(newPref, "setOrder", order);

            Object category = getBatteryInfoCategory(fragment);
            if (category != null) {
                try {
                    XposedHelpers.callMethod(category, "setOrderingAsAdded", false);
                } catch (Throwable ignored) {}
                XposedHelpers.callMethod(category, "addPreference", newPref);
            } else {
                Object prefScreen = XposedHelpers.callMethod(fragment, "getPreferenceScreen");
                if (prefScreen != null) {
                    XposedHelpers.callMethod(prefScreen, "addPreference", newPref);
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " upsertInfoPreference(" + key + ") error: " + t);
        }
    }

    private static void applyLiveTelemetryToFragment(
            Object fragment, LiveTelemetryController.TelemetrySnapshot snap) {
        if (fragment == null || snap == null) return;
        try {
            disableRecyclerChangeAnimations(fragment);

            String curText = LiveTelemetryController.formatCurrent(snap.currentMa);
            if (!curText.equals(sLastCurrentText)) {
                if (updatePrefTextIfPresent(fragment, KEY_CURRENT_NOW, curText)) {
                    sLastCurrentText = curText;
                }
            }

            String voltText = LiveTelemetryController.formatVoltage(snap.voltageV);
            if (!voltText.equals(sLastVoltageText)) {
                if (updatePrefTextIfPresent(fragment, KEY_VOLTAGE_NOW, voltText)) {
                    sLastVoltageText = voltText;
                }
            }

            String powText = LiveTelemetryController.formatPower(snap.powerW);
            if (!powText.equals(sLastPowerText)) {
                if (updatePrefTextIfPresent(fragment, KEY_POWER_NOW, powText)) {
                    sLastPowerText = powText;
                }
            }

            if (snap.temperatureC != null && snap.temperatureC.valid) {
                long tRounded = Math.round(snap.temperatureC.convertedValue);
                String tText = tRounded + " ℃";
                if (!tText.equals(sLastTempText)) {
                    if (updatePrefTextIfPresent(fragment, "reference_current_temp", tText)) {
                        sLastTempText = tText;
                    }
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " applyLiveTelemetryToFragment error: " + t);
        }
    }

    private static boolean updatePrefTextIfPresent(Object fragment, String key, String value) {
        try {
            Object pref = XposedHelpers.callMethod(fragment, "findPreference", key);
            if (pref == null) return false;
            CharSequence cur = (CharSequence) XposedHelpers.callMethod(pref, "getText");
            if (cur == null || !value.contentEquals(cur)) {
                XposedHelpers.callMethod(pref, "setText", value);
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int resolveCycleCount(Object fragment, Context context) {
        if (fragment != null) {
            try {
                Object cycPref = XposedHelpers.callMethod(fragment, "findPreference", "reference_cycle_count");
                if (cycPref != null) {
                    CharSequence text = (CharSequence) XposedHelpers.callMethod(cycPref, "getText");
                    if (text != null) {
                        String digits = text.toString().replaceAll("[^0-9]", "");
                        if (!digits.isEmpty()) {
                            int v = Integer.parseInt(digits);
                            if (v > 0) return v;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        long cyc = readSysfsPositiveLong(BMS_PATH + "cycle_count");
        if (cyc <= 0) cyc = readSysfsPositiveLong(BATT_PATH + "cycle_count");
        return cyc > 0 ? (int) cyc : -1;
    }

    private static long readSysfsPositiveLong(String path) {
        try {
            File file = new File(path);
            if (file.exists() && file.canRead()) {
                try (BufferedReader br = new BufferedReader(new FileReader(file))) {
                    String line = br.readLine();
                    if (line != null) {
                        long val = Long.parseLong(line.trim());
                        if (val > 0) return val;
                    }
                }
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    private static void updateValuesIfEmpty(Object fragment) {
        try {
            Context context = (Context) XposedHelpers.callMethod(fragment, "getContext");
            if (context == null) return;

            Object tempPref = XposedHelpers.callMethod(fragment, "findPreference", "reference_current_temp");
            if (tempPref != null) {
                CharSequence text = (CharSequence) XposedHelpers.callMethod(tempPref, "getText");
                if (text == null || text.length() == 0 || "null".contentEquals(text)) {
                    int tempC = getBatteryTemperature(context);
                    if (tempC > 0) {
                        XposedHelpers.callMethod(tempPref, "setText", tempC + " ℃");
                    }
                }
            }

            Object chargePref = XposedHelpers.callMethod(fragment, "findPreference", "reference_toady_charge_time");
            if (chargePref != null) {
                int count = getChargesToday(context, fragment.getClass().getClassLoader());
                if (count >= 0) {
                    XposedHelpers.callMethod(chargePref, "setText", String.valueOf(count));
                }
            }
        } catch (Throwable ignored) {}
    }

    private static int getBatteryTemperature(Context context) {
        try {
            Intent intent = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (intent != null) {
                int raw = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
                if (raw > 0) return raw / 10;
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    private static int getChargesToday(Context context, ClassLoader cl) {
        try {
            android.net.Uri providerUri = android.net.Uri.parse("content://com.sargaverse.hyperbatteryinfo.provider");
            Bundle res = context.getContentResolver().call(providerUri, "get_stats", null, null);
            if (res != null && res.containsKey("charges_today")) {
                return res.getInt("charges_today", 0);
            }
        } catch (Throwable ignored) {}

        try {
            int count = com.sargaverse.hyperbatteryinfo.monitor.BatteryMonitorEngine.getInstance(context).getChargesToday();
            if (count > 0) return count;
        } catch (Throwable ignored) {}

        try {
            Class<?> helper = XposedHelpers.findClassIfExists("g7.d", cl);
            if (helper != null) {
                Object res = XposedHelpers.callStaticMethod(helper, "g", context);
                if (res instanceof Number) return ((Number) res).intValue();
            }
        } catch (Throwable ignored) {}
        return 0;
    }

    /**
     * Hook com.miui.powercenter.batteryhistory.W ViewHolder to add "Hyper Battery Info ( advanced )"
     * right below "Fitur tambahan" in the native Battery page
     */
    private void hookPowerFeatureViewHolder(ClassLoader classLoader) {
        try {
            Class<?> viewHolderClass = XposedHelpers.findClassIfExists(TARGET_FEATURE_VIEW_HOLDER, classLoader);
            Class<?> fragmentClass = XposedHelpers.findClassIfExists("com.miui.powercenter.PowerSaveMainFragment", classLoader);

            if (viewHolderClass != null && fragmentClass != null) {
                XposedHelpers.findAndHookConstructor(
                    viewHolderClass,
                    ViewGroup.class,
                    Context.class,
                    fragmentClass,
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                View itemView = (View) XposedHelpers.getObjectField(param.thisObject, "itemView");
                                if (itemView != null) {
                                    insertAdvancedBatteryMenuIfFound(itemView);
                                }
                            } catch (Throwable t) {
                                XposedBridge.log(TAG + " Error in W.<init> afterHook: " + t);
                            }
                        }
                    }
                );
                XposedBridge.log(TAG + " Hooked " + TARGET_FEATURE_VIEW_HOLDER + " successfully!");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hookPowerFeatureViewHolder error: " + t);
        }
    }

    private static void insertAdvancedBatteryMenuIfFound(View root) {
        try {
            if (root.findViewWithTag(TAG_MENU_ADVANCED) != null) {
                return;
            }

            // Find "Fitur tambahan" by Resource ID (0x7f0b0487 on HyperOS 3) or by searching text
            View moreFeatureCell = root.findViewById(0x7f0b0487);
            if (moreFeatureCell == null) {
                moreFeatureCell = findViewByTextRecursive(root, "Fitur tambahan", "Additional features");
                if (moreFeatureCell != null && !(moreFeatureCell instanceof ViewGroup)) {
                    moreFeatureCell = (View) moreFeatureCell.getParent();
                }
            }

            if (moreFeatureCell != null && moreFeatureCell.getParent() instanceof ViewGroup) {
                ViewGroup parent = (ViewGroup) moreFeatureCell.getParent();
                int index = parent.indexOfChild(moreFeatureCell);

                Context context = root.getContext();
                LinearLayout customCell = new LinearLayout(context);
                customCell.setTag(TAG_MENU_ADVANCED);
                customCell.setOrientation(LinearLayout.HORIZONTAL);
                customCell.setGravity(Gravity.CENTER_VERTICAL);
                
                ViewGroup.LayoutParams srcLp = moreFeatureCell.getLayoutParams();
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 
                        srcLp != null && srcLp.height > 0 ? srcLp.height : dp(context, 54));
                lp.setMargins(dp(context, 0), dp(context, 2), dp(context, 0), dp(context, 0));
                customCell.setLayoutParams(lp);

                if (moreFeatureCell.getBackground() != null) {
                    try {
                        customCell.setBackground(moreFeatureCell.getBackground().getConstantState().newDrawable().mutate());
                    } catch (Throwable t) {
                        customCell.setBackground(moreFeatureCell.getBackground());
                    }
                }

                customCell.setPadding(moreFeatureCell.getPaddingLeft(), 0, moreFeatureCell.getPaddingRight(), 0);
                customCell.setClickable(true);

                // Title TextView
                TextView tvTitle = new TextView(context);
                tvTitle.setText("Hyper Battery Info");
                tvTitle.setTextColor(Color.WHITE);
                tvTitle.setTextSize(15);
                tvTitle.setTypeface(null, android.graphics.Typeface.BOLD);
                LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                tvTitle.setLayoutParams(titleLp);
                customCell.addView(tvTitle);

                // Chevron Arrow
                TextView tvArrow = new TextView(context);
                tvArrow.setText("›");
                tvArrow.setTextColor(Color.parseColor("#8E8E93"));
                tvArrow.setTextSize(22);
                customCell.addView(tvArrow);

                // Launch DashboardActivity on Click
                customCell.setOnClickListener(v -> {
                    try {
                        Intent intent = new Intent();
                        intent.setComponent(new ComponentName(
                                "com.sargaverse.hyperbatteryinfo",
                                "com.sargaverse.hyperbatteryinfo.ui.DashboardActivity"));
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(intent);
                    } catch (Throwable e) {
                        XposedBridge.log(TAG + " Error launching DashboardActivity: " + e);
                    }
                });

                // Add right below "Fitur tambahan"
                parent.addView(customCell, index + 1);
                XposedBridge.log(TAG + " Successfully inserted 'Hyper Battery Info' below 'Fitur tambahan'!");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " insertAdvancedBatteryMenuIfFound error: " + t);
        }
    }

    private static View findViewByTextRecursive(View v, String text1, String text2) {
        if (v instanceof TextView) {
            CharSequence txt = ((TextView) v).getText();
            if (txt != null && (txt.toString().contains(text1) || txt.toString().contains(text2))) {
                return v;
            }
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View found = findViewByTextRecursive(vg.getChildAt(i), text1, text2);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int dp(Context context, int value) {
        return (int) (value * context.getResources().getDisplayMetrics().density + 0.5f);
    }
}
