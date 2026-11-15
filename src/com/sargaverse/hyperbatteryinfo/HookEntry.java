package com.sargaverse.hyperbatteryinfo;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.BatteryManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.sargaverse.hyperbatteryinfo.compat.HyperOSCompat;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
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
    private static final String TARGET_FEATURE_VIEW_HOLDER = "com.miui.powercenter.batteryhistory.W";
    private static final String PREF_GROUP = "androidx.preference.PreferenceGroup";
    private static final String TAG_MENU_ADVANCED = "TAG_HYPER_BATTERY_INFO_MENU";
    private static final String PREF_BATTERY_CAPACITY = "reference_battery_capacity_fcc";
    private static final String BMS_PATH = "/sys/class/power_supply/bms/";
    private static final String BATT_PATH = "/sys/class/power_supply/battery/";

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!TARGET_PACKAGE.equals(lpparam.packageName)) {
            return;
        }

        XposedBridge.log(TAG + " SARGAVERSE | Hyper Battery Info injected into " + lpparam.packageName);
        HyperOSCompat.getHyperOSVersion();

        try {
            // 1. Maintain existing Protection Battery features (Health, Cycles, Temp, Today Charges, Manufacture Date, First Use)
            hookPreferenceGroupRemoval(lpparam.classLoader);
            hookChargeProtectFragment(lpparam.classLoader);

            // 2. Add New Menu Entry: "Hyper Battery Info ( advanced )" below "Fitur tambahan" in main Battery screen
            hookPowerFeatureViewHolder(lpparam.classLoader);

        } catch (Throwable t) {
            XposedBridge.log(TAG + " Hook init error: " + t);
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
                                    PREF_BATTERY_CAPACITY.equals(key)) {
                                    
                                    // Cancel removal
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
     * Hook ChargeProtectFragment to keep order and values active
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
                            injectCapacityPreference(param.thisObject, classLoader);
                            applyCustomPreferenceOrder(param.thisObject);
                            updateValuesIfEmpty(param.thisObject);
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
            Class<?> baseFragmentClass = XposedHelpers.findClassIfExists("androidx.fragment.app.Fragment", classLoader);
            if (baseFragmentClass != null) {
                XposedHelpers.findAndHookMethod(
                    baseFragmentClass,
                    "onResume",
                    new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                if (param.thisObject != null &&
                                    TARGET_PROTECT_FRAGMENT.equals(param.thisObject.getClass().getName())) {
                                    injectCapacityPreference(param.thisObject, classLoader);
                                    applyCustomPreferenceOrder(param.thisObject);
                                    updateValuesIfEmpty(param.thisObject);
                                }
                            } catch (Throwable ignored) {}
                        }
                    }
                );
                XposedBridge.log(TAG + " Hooked Fragment.onResume successfully!");
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " hook onResume error: " + t);
        }
    }

    private static void applyCustomPreferenceOrder(Object fragment) {
        try {
            Object category = null;
            try {
                category = XposedHelpers.getObjectField(fragment, "d");
            } catch (Throwable ignored) {}
            if (category == null) {
                category = XposedHelpers.callMethod(fragment, "findPreference", "reference_key_category_battery_info");
            }
            if (category != null) {
                try {
                    XposedHelpers.callMethod(category, "setOrderingAsAdded", false);
                } catch (Throwable ignored) {}
            }
            setOrder(fragment, "reference_battery_health", 1);
            setOrder(fragment, "reference_cycle_count", 2);
            setOrder(fragment, "reference_current_temp", 3);
            setOrder(fragment, "reference_toady_charge_time", 4);
            setOrder(fragment, "reference_production_date", 5);
            setOrder(fragment, "reference_first_use_date", 6);
            setOrder(fragment, PREF_BATTERY_CAPACITY, 7);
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

    private static void injectCapacityPreference(Object fragment, ClassLoader classLoader) {
        try {
            Context context = (Context) XposedHelpers.callMethod(fragment, "getContext");
            if (context == null) return;

            String capacityStr = getBatteryCapacityString(context);
            Object existingPref = XposedHelpers.callMethod(fragment, "findPreference", PREF_BATTERY_CAPACITY);

            if (existingPref != null) {
                try {
                    XposedHelpers.callMethod(existingPref, "setText", capacityStr);
                } catch (Throwable ignored) {}
                try {
                    XposedHelpers.callMethod(existingPref, "setOrder", 7);
                } catch (Throwable ignored) {}
                return;
            }

            Class<?> textPrefClass = XposedHelpers.findClassIfExists("miuix.preference.TextPreference", classLoader);
            boolean isMiuix = (textPrefClass != null);
            if (textPrefClass == null) {
                textPrefClass = XposedHelpers.findClassIfExists("androidx.preference.Preference", classLoader);
            }
            if (textPrefClass == null) return;

            Object newPref = null;
            try {
                java.lang.reflect.Constructor<?> ctor = textPrefClass.getConstructor(Context.class);
                newPref = ctor.newInstance(context);
            } catch (Throwable t1) {
                try {
                    java.lang.reflect.Constructor<?> ctor = textPrefClass.getConstructor(Context.class, android.util.AttributeSet.class);
                    newPref = ctor.newInstance(context, null);
                } catch (Throwable t2) {
                    try {
                        newPref = XposedHelpers.newInstance(textPrefClass, context);
                    } catch (Throwable ignored) {}
                }
            }
            if (newPref == null) return;

            XposedHelpers.callMethod(newPref, "setKey", PREF_BATTERY_CAPACITY);

            boolean isId = "in".equalsIgnoreCase(Locale.getDefault().getLanguage()) ||
                           "id".equalsIgnoreCase(Locale.getDefault().getLanguage());
            String title = isId ? "Kapasitas Baterai" : "Battery Capacity";
            XposedHelpers.callMethod(newPref, "setTitle", title);

            // Copy layout resources from reference_first_use_date or reference_current_temp if available
            Object firstUsePref = null;
            try {
                firstUsePref = XposedHelpers.getObjectField(fragment, "j");
            } catch (Throwable ignored) {}
            if (firstUsePref == null) {
                firstUsePref = XposedHelpers.callMethod(fragment, "findPreference", "reference_first_use_date");
            }
            if (firstUsePref != null) {
                try {
                    int layoutRes = (int) XposedHelpers.callMethod(firstUsePref, "getLayoutResource");
                    if (layoutRes > 0) {
                        XposedHelpers.callMethod(newPref, "setLayoutResource", layoutRes);
                    }
                    int widgetRes = (int) XposedHelpers.callMethod(firstUsePref, "getWidgetLayoutResource");
                    if (widgetRes > 0) {
                        XposedHelpers.callMethod(newPref, "setWidgetLayoutResource", widgetRes);
                    }
                } catch (Throwable ignored) {}
            }

            try {
                XposedHelpers.callMethod(newPref, "setText", capacityStr);
            } catch (Throwable ignored) {}
            if (!isMiuix) {
                try {
                    XposedHelpers.callMethod(newPref, "setSummary", capacityStr);
                } catch (Throwable ignored) {}
            }

            try {
                XposedHelpers.callMethod(newPref, "setClickable", false);
            } catch (Throwable ignored) {}
            try {
                XposedHelpers.callMethod(newPref, "setTouchAnimationEnable", false);
            } catch (Throwable ignored) {}

            int targetOrder = 7;
            if (firstUsePref != null) {
                try {
                    int firstUseOrder = (int) XposedHelpers.callMethod(firstUsePref, "getOrder");
                    if (firstUseOrder > 0) targetOrder = firstUseOrder + 1;
                } catch (Throwable ignored) {}
            }
            XposedHelpers.callMethod(newPref, "setOrder", targetOrder);

            Object category = null;
            try {
                category = XposedHelpers.getObjectField(fragment, "d");
            } catch (Throwable ignored) {}
            if (category == null) {
                category = XposedHelpers.callMethod(fragment, "findPreference", "reference_key_category_battery_info");
            }

            if (category != null) {
                try {
                    XposedHelpers.callMethod(category, "setOrderingAsAdded", false);
                } catch (Throwable ignored) {}
                Object res = XposedHelpers.callMethod(category, "addPreference", newPref);
                XposedBridge.log(TAG + " Injected '" + title + ": " + capacityStr + "' into Info Baterai category (field d), res=" + res);
            } else {
                Object prefScreen = XposedHelpers.callMethod(fragment, "getPreferenceScreen");
                if (prefScreen != null) {
                    try {
                        XposedHelpers.callMethod(prefScreen, "setOrderingAsAdded", false);
                    } catch (Throwable ignored) {}
                    Object res = XposedHelpers.callMethod(prefScreen, "addPreference", newPref);
                    XposedBridge.log(TAG + " Injected '" + title + ": " + capacityStr + "' into screen, res=" + res);
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " injectCapacityPreference error: " + t);
        }
    }

    private static String getBatteryCapacityString(Context context) {
        long fccMah = getFccCapacity();
        long designMah = getDesignCapacity();

        if (fccMah > 0 && designMah > 0) {
            return fccMah + " mAh / " + designMah + " mAh";
        } else if (designMah > 0) {
            return (fccMah > 0 ? fccMah + " mAh" : "Unavailable") + " / " + designMah + " mAh";
        } else if (fccMah > 0) {
            return fccMah + " mAh / Unavailable";
        }
        return "Unavailable";
    }

    private static long getFccCapacity() {
        // 1. Try bms/fcc (direct mAh on Xiaomi devices, e.g. 5826)
        long fcc = readSysfsPositiveLong(BMS_PATH + "fcc");
        if (fcc > 1000 && fcc < 30000) return fcc;
        if (fcc > 100000) return fcc / 1000;

        fcc = readSysfsPositiveLong(BATT_PATH + "fcc");
        if (fcc > 1000 && fcc < 30000) return fcc;
        if (fcc > 100000) return fcc / 1000;

        // 2. Try charge_full (in µAh e.g. 5826000 or mAh)
        long full = readSysfsPositiveLong(BMS_PATH + "charge_full");
        if (full > 100000) return full / 1000;
        if (full > 1000 && full < 30000) return full;

        full = readSysfsPositiveLong(BATT_PATH + "charge_full");
        if (full > 100000) return full / 1000;
        if (full > 1000 && full < 30000) return full;

        return -1;
    }

    private static long getDesignCapacity() {
        // 1. Try bms/design_capacity (mAh, e.g. 6500)
        long design = readSysfsPositiveLong(BMS_PATH + "design_capacity");
        if (design > 1000 && design < 30000) return design;
        if (design > 100000) return design / 1000;

        design = readSysfsPositiveLong(BATT_PATH + "design_capacity");
        if (design > 1000 && design < 30000) return design;
        if (design > 100000) return design / 1000;

        // 2. Try charge_full_design (in µAh e.g. 6500000 or mAh)
        long designFull = readSysfsPositiveLong(BMS_PATH + "charge_full_design");
        if (designFull > 100000) return designFull / 1000;
        if (designFull > 1000 && designFull < 30000) return designFull;

        designFull = readSysfsPositiveLong(BATT_PATH + "charge_full_design");
        if (designFull > 100000) return designFull / 1000;
        if (designFull > 1000 && designFull < 30000) return designFull;

        // Fallback for POCO X8 Pro if sysfs not accessible
        return 6500;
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

            Object capPref = XposedHelpers.callMethod(fragment, "findPreference", PREF_BATTERY_CAPACITY);
            if (capPref != null) {
                String capacityStr = getBatteryCapacityString(context);
                try {
                    XposedHelpers.callMethod(capPref, "setText", capacityStr);
                } catch (Throwable ignored) {}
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
