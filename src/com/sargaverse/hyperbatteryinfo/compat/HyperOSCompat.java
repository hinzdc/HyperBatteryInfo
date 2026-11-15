package com.sargaverse.hyperbatteryinfo.compat;

import android.content.Context;
import android.os.Build;
import de.robv.android.xposed.XposedBridge;

public class HyperOSCompat {

    private static final String TAG = "[HyperBatteryInfo][Compat]";

    public enum HyperOSVersion {
        HYPEROS_1,
        HYPEROS_2,
        HYPEROS_3,
        HYPEROS_4,
        UNKNOWN
    }

    private static HyperOSVersion sDetectedVersion = null;

    public static HyperOSVersion getHyperOSVersion() {
        if (sDetectedVersion != null) {
            return sDetectedVersion;
        }

        try {
            String osVersion = getSystemProperty("ro.mi.os.version.incremental");
            if (osVersion == null || osVersion.isEmpty()) {
                osVersion = getSystemProperty("ro.build.version.incremental");
            }

            if (osVersion != null) {
                String upper = osVersion.toUpperCase();
                if (upper.startsWith("OS1.") || upper.contains("OS1.")) {
                    sDetectedVersion = HyperOSVersion.HYPEROS_1;
                } else if (upper.startsWith("OS2.") || upper.contains("OS2.")) {
                    sDetectedVersion = HyperOSVersion.HYPEROS_2;
                } else if (upper.startsWith("OS3.") || upper.contains("OS3.")) {
                    sDetectedVersion = HyperOSVersion.HYPEROS_3;
                } else if (upper.startsWith("OS4.") || upper.contains("OS4.")) {
                    sDetectedVersion = HyperOSVersion.HYPEROS_4;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + " Error reading system property: " + t);
        }

        if (sDetectedVersion == null) {
            // Fallback by Android SDK version
            int sdk = Build.VERSION.SDK_INT;
            if (sdk == 34) {
                sDetectedVersion = HyperOSVersion.HYPEROS_1;
            } else if (sdk == 35) {
                sDetectedVersion = HyperOSVersion.HYPEROS_2;
            } else if (sdk >= 36) {
                sDetectedVersion = HyperOSVersion.HYPEROS_3;
            } else {
                sDetectedVersion = HyperOSVersion.UNKNOWN;
            }
        }

        XposedBridge.log(TAG + " Detected Platform: " + sDetectedVersion + " (Android " + Build.VERSION.RELEASE + ", SDK " + Build.VERSION.SDK_INT + ")");
        return sDetectedVersion;
    }

    public static String getSystemProperty(String key) {
        try {
            Class<?> systemProperties = Class.forName("android.os.SystemProperties");
            return (String) systemProperties.getMethod("get", String.class).invoke(null, key);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static int getResourceId(Context context, String name, String type) {
        try {
            return context.getResources().getIdentifier(name, type, context.getPackageName());
        } catch (Throwable t) {
            return 0;
        }
    }
}
