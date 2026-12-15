package com.sargaverse.hyperbatteryinfo.data;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Coordinates live, non-cached verification of Root access, Notification Permission,
 * Optional Xposed runtime activation in Security Center, and silent Security Center
 * process restarts without bringing Security Center UI to the foreground.
 */
public final class SetupStatusManager {

    public static final String SECURITY_CENTER_PKG = "com.miui.securitycenter";
    private static final String VECTOR_CLI_PATH = "/data/adb/lspd/cli";
    private static final long SC_RESTART_COOLDOWN_MS = 10000L;

    private static final String[] KNOWN_XPOSED_MANAGERS = {
            "org.matrix.vector.manager",
            "org.lsposed.manager",
            "io.github.lsposed.manager",
            "org.meowcat.edxposed.manager"
    };

    public enum Indicator {
        GREEN,
        YELLOW,
        GRAY,
        RED
    }

    public enum RootState {
        GRANTED,
        DENIED,
        PENDING_OR_UNAVAILABLE
    }

    public enum NotifState {
        GRANTED,
        NEEDS_RUNTIME_REQUEST,
        BLOCKED_IN_SETTINGS
    }

    public enum XposedState {
        NOT_INSTALLED,
        INSTALLED_NOT_ENABLED,
        ENABLED_NO_SCOPE,
        ENABLED_NOT_LOADED,
        ACTIVE_IN_SECURITY_CENTER
    }

    public static final class SetupSnapshot {
        public RootState rootState = RootState.PENDING_OR_UNAVAILABLE;
        public Indicator rootIndicator = Indicator.GRAY;

        public NotifState notifState = NotifState.NEEDS_RUNTIME_REQUEST;
        public Indicator notifIndicator = Indicator.GRAY;

        public XposedState xposedState = XposedState.NOT_INSTALLED;
        public Indicator xposedIndicator = Indicator.GRAY;
        public boolean xposedSkipped = false;
        public String managerPackage = null;
        public boolean hasManagerLauncher = false;
        public String activeScProcess = "";
        public int activeScPid = -1;
        public boolean scProcessRunning = false;
    }

    public static final class ScRestartResult {
        public boolean allowed;
        public boolean restarted;
        public boolean scRunning;
        public boolean moduleVerifiedActive;
        public String newPids = "";
        public String errorReason = "";
    }

    private static final AtomicBoolean sScRestartInProgress = new AtomicBoolean(false);

    private SetupStatusManager() {}

    public static SetupSnapshot probeAll(Context context, boolean userTriggeredRoot) {
        SetupSnapshot snap = new SetupSnapshot();
        if (context == null) return snap;
        Context appCtx = context.getApplicationContext();
        AppSettingsManager prefs = AppSettingsManager.getInstance(appCtx);

        // 1. Root verification (respects user denial so prompts never repeat automatically)
        if (!userTriggeredRoot && prefs.isRootDeniedByUser()) {
            snap.rootState = RootState.DENIED;
            snap.rootIndicator = Indicator.RED;
        } else {
            boolean granted = BatteryDataRepository.verifyRootAccess();
            if (granted) {
                prefs.setRootEverGranted(true);
                prefs.setRootDeniedByUser(false);
                snap.rootState = RootState.GRANTED;
                snap.rootIndicator = Indicator.GREEN;
            } else if (userTriggeredRoot || prefs.wasRootEverGranted()) {
                prefs.setRootDeniedByUser(true);
                snap.rootState = RootState.DENIED;
                snap.rootIndicator = Indicator.RED;
            } else {
                snap.rootState = RootState.PENDING_OR_UNAVAILABLE;
                snap.rootIndicator = Indicator.YELLOW;
            }
        }

        // 2. Notification permission (live check; never relies on stored boolean alone)
        probeNotificationInto(context, prefs, snap);

        // 3. Optional Xposed / Vector / LSPosed status
        snap.xposedSkipped = prefs.isXposedSkipped();
        probeXposedInto(appCtx, prefs, snap.rootState == RootState.GRANTED, snap);

        return snap;
    }

    private static void probeNotificationInto(Context context, AppSettingsManager prefs, SetupSnapshot snap) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean osEnabled = (nm != null && nm.areNotificationsEnabled());

        if (Build.VERSION.SDK_INT >= 33) {
            boolean runtimeGranted = context.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == PackageManager.PERMISSION_GRANTED;
            if (runtimeGranted && osEnabled) {
                snap.notifState = NotifState.GRANTED;
                snap.notifIndicator = Indicator.GREEN;
            } else if (!runtimeGranted) {
                boolean rationale = false;
                if (context instanceof Activity) {
                    try {
                        rationale = ((Activity) context).shouldShowRequestPermissionRationale("android.permission.POST_NOTIFICATIONS");
                    } catch (Throwable ignored) {}
                }
                if (!prefs.wasNotifPermAsked() || rationale) {
                    snap.notifState = NotifState.NEEDS_RUNTIME_REQUEST;
                    snap.notifIndicator = Indicator.YELLOW;
                } else {
                    snap.notifState = NotifState.BLOCKED_IN_SETTINGS;
                    snap.notifIndicator = Indicator.RED;
                }
            } else {
                snap.notifState = NotifState.BLOCKED_IN_SETTINGS;
                snap.notifIndicator = Indicator.RED;
            }
        } else {
            if (osEnabled) {
                snap.notifState = NotifState.GRANTED;
                snap.notifIndicator = Indicator.GREEN;
            } else {
                snap.notifState = NotifState.BLOCKED_IN_SETTINGS;
                snap.notifIndicator = Indicator.RED;
            }
        }
    }

    private static void probeXposedInto(Context appCtx, AppSettingsManager prefs, boolean rootGranted, SetupSnapshot snap) {
        PackageManager pm = appCtx.getPackageManager();
        for (String pkg : KNOWN_XPOSED_MANAGERS) {
            if (isPackageInstalled(pm, pkg)) {
                snap.managerPackage = pkg;
                snap.hasManagerLauncher = (pm.getLaunchIntentForPackage(pkg) != null);
                break;
            }
        }

        int currentBoot = getSystemBootCount(appCtx);
        HeartbeatInfo hb = readLatestHeartbeat(appCtx, prefs);
        int hbPid = hb.pid;
        String hbProc = hb.processName;
        int hbBoot = hb.bootCount;
        boolean bootMatches = (currentBoot < 0 || hbBoot < 0 || currentBoot == hbBoot);

        if (!rootGranted) {
            if (snap.managerPackage == null) {
                snap.xposedState = XposedState.NOT_INSTALLED;
                snap.xposedIndicator = Indicator.GRAY;
            } else {
                // Without root we cannot query framework config/PIDs; avoid falsely marking active.
                snap.xposedState = XposedState.INSTALLED_NOT_ENABLED;
                snap.xposedIndicator = snap.xposedSkipped ? Indicator.GRAY : Indicator.YELLOW;
            }
            return;
        }

        String hbiPkg = appCtx.getPackageName();
        String probeCmd = "if [ -x " + VECTOR_CLI_PATH + " ]; then "
                + "echo CLI_OK=1; "
                + VECTOR_CLI_PATH + " --json modules ls 2>/dev/null; "
                + "echo __SC_SCOPE__; "
                + VECTOR_CLI_PATH + " --json scope ls " + hbiPkg + " 2>/dev/null; "
                + "elif [ -d /data/adb/lspd ] || [ -d /data/adb/modules/zygisk_vector ] || [ -d /data/adb/modules/zygisk_lsposed ]; then "
                + "echo LSPD_DIR=1; "
                + "fi; "
                + "echo __SC_PIDS__; "
                + "pidof com.miui.securitycenter com.miui.securitycenter.remote com.miui.securitycenter:ui com.miui.securitycenter.power 2>/dev/null";

        String out = BatteryDataRepository.execPrivilegedUtility(probeCmd, 3500L);
        if (out == null) {
            snap.xposedState = snap.managerPackage != null ? XposedState.INSTALLED_NOT_ENABLED : XposedState.NOT_INSTALLED;
            snap.xposedIndicator = snap.xposedSkipped ? Indicator.GRAY : Indicator.YELLOW;
            return;
        }

        boolean hasFramework = out.contains("CLI_OK=1") || out.contains("LSPD_DIR=1") || snap.managerPackage != null;
        if (!hasFramework) {
            snap.xposedState = XposedState.NOT_INSTALLED;
            snap.xposedIndicator = Indicator.GRAY;
            return;
        }

        Set<Integer> liveScPids = parsePidsAfterMarker(out, "__SC_PIDS__");
        snap.scProcessRunning = !liveScPids.isEmpty();

        if (out.contains("CLI_OK=1")) {
            String modulesJson = extractBetween(out, "CLI_OK=1", "__SC_SCOPE__");
            String scopeJson = extractBetween(out, "__SC_SCOPE__", "__SC_PIDS__");

            Boolean enabled = parseModuleEnabled(modulesJson, hbiPkg);
            if (enabled == null || !enabled) {
                snap.xposedState = XposedState.INSTALLED_NOT_ENABLED;
                snap.xposedIndicator = snap.xposedSkipped ? Indicator.GRAY : Indicator.YELLOW;
                return;
            }

            boolean scoped = parseScopeContains(scopeJson, SECURITY_CENTER_PKG);
            if (!scoped) {
                snap.xposedState = XposedState.ENABLED_NO_SCOPE;
                snap.xposedIndicator = snap.xposedSkipped ? Indicator.GRAY : Indicator.YELLOW;
                return;
            }

            if (hbPid > 0 && bootMatches && liveScPids.contains(hbPid)) {
                snap.xposedState = XposedState.ACTIVE_IN_SECURITY_CENTER;
                snap.xposedIndicator = Indicator.GREEN;
                snap.activeScPid = hbPid;
                snap.activeScProcess = hbProc;
                return;
            }

            snap.xposedState = XposedState.ENABLED_NOT_LOADED;
            snap.xposedIndicator = snap.xposedSkipped ? Indicator.GRAY : Indicator.YELLOW;
            return;
        }

        // Non-Vector LSPosed fallback without vector-cli: only verify runtime if live heartbeat matches live SC PID
        if (hbPid > 0 && bootMatches && liveScPids.contains(hbPid)) {
            snap.xposedState = XposedState.ACTIVE_IN_SECURITY_CENTER;
            snap.xposedIndicator = Indicator.GREEN;
            snap.activeScPid = hbPid;
            snap.activeScProcess = hbProc;
        } else {
            snap.xposedState = XposedState.INSTALLED_NOT_ENABLED;
            snap.xposedIndicator = snap.xposedSkipped ? Indicator.GRAY : Indicator.YELLOW;
        }
    }

    public static Intent buildManagerLaunchIntent(Context context, String managerPackage) {
        if (context == null || managerPackage == null || managerPackage.isEmpty()) return null;
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(managerPackage);
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        return intent;
    }

    /**
     * Safely stops ONLY the verified Security Center package when HBI is confirmed enabled & scoped
     * (and active/loaded or stale-running) and root is authorized. Does NOT launch Security Center's
     * launcher UI, keeping Hyper Battery Info visible in the foreground.
     */
    public static ScRestartResult restartSecurityCenterAndVerify(Context context) {
        ScRestartResult res = new ScRestartResult();
        if (context == null) {
            res.errorReason = "invalid_context";
            return res;
        }
        if (!sScRestartInProgress.compareAndSet(false, true)) {
            res.errorReason = "restart_in_progress";
            return res;
        }
        try {
            Context appCtx = context.getApplicationContext();
            AppSettingsManager prefs = AppSettingsManager.getInstance(appCtx);

            long now = System.currentTimeMillis();
            if (now - prefs.getLastSecurityCenterRestartMs() < SC_RESTART_COOLDOWN_MS) {
                res.errorReason = "cooldown";
                return res;
            }

            PackageManager pm = appCtx.getPackageManager();
            if (!isPackageInstalled(pm, SECURITY_CENTER_PKG)) {
                res.errorReason = "package_not_found";
                return res;
            }

            SetupSnapshot pre = probeAll(context, false);
            if (pre.rootState != RootState.GRANTED) {
                res.errorReason = "root_not_granted";
                return res;
            }
            if (pre.xposedState != XposedState.ENABLED_NOT_LOADED
                    && pre.xposedState != XposedState.ACTIVE_IN_SECURITY_CENTER) {
                res.errorReason = "module_not_active_or_scoped";
                return res;
            }
            if (!pre.scProcessRunning) {
                res.allowed = true;
                res.restarted = true;
                res.scRunning = false;
                res.moduleVerifiedActive = false;
                res.errorReason = "already_stopped";
                return res;
            }
            res.allowed = true;

            prefs.setLastSecurityCenterRestartMs(now);
            prefs.clearXposedHeartbeat();
            BatteryStatsProvider.clearCachedHeartbeat();

            // Inspected com.miui.securitycenter components: UI hooks (ChargeProtectFragment) run in
            // com.miui.securitycenter:ui and no unprivileged silent init service exists; after force-stop,
            // HyperOS leaves Security Center stopped until the user/system starts it again.
            String stopOut = BatteryDataRepository.execPrivilegedUtility(
                    "am force-stop " + SECURITY_CENTER_PKG + " && echo STOPPED",
                    3000L
            );
            if (stopOut == null || !stopOut.contains("STOPPED")) {
                res.errorReason = "force_stop_failed";
                return res;
            }

            res.restarted = true;

            try {
                Thread.sleep(600L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
            }

            // Re-check Security Center process & heartbeat without launching any Security Center UI activity
            String pidOut = BatteryDataRepository.execPrivilegedUtility(
                    "pidof com.miui.securitycenter com.miui.securitycenter.remote com.miui.securitycenter:ui com.miui.securitycenter.power 2>/dev/null",
                    1500L
            );
            Set<Integer> newPids = parsePidsAfterMarker("X\n" + (pidOut != null ? pidOut : ""), "X");
            res.scRunning = !newPids.isEmpty();

            boolean verifiedActive = false;
            if (res.scRunning) {
                int currentBoot = getSystemBootCount(appCtx);
                HeartbeatInfo hb = readLatestHeartbeat(appCtx, prefs);
                if (hb.pid > 0 && newPids.contains(hb.pid) && (currentBoot < 0 || hb.bootCount < 0 || currentBoot == hb.bootCount)) {
                    verifiedActive = true;
                }
            }

            res.moduleVerifiedActive = verifiedActive;
            StringBuilder sb = new StringBuilder();
            for (Integer pid : newPids) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(pid);
            }
            res.newPids = sb.toString();
            return res;
        } finally {
            sScRestartInProgress.set(false);
        }
    }

    private static final class HeartbeatInfo {
        int pid = -1;
        String processName = "";
        int bootCount = -1;
    }

    private static HeartbeatInfo readLatestHeartbeat(Context appCtx, AppSettingsManager prefs) {
        HeartbeatInfo hb = new HeartbeatInfo();
        try {
            Bundle res = appCtx.getContentResolver().call(
                    Uri.parse("content://" + BatteryStatsProvider.AUTHORITY),
                    BatteryStatsProvider.METHOD_GET_XPOSED_HEARTBEAT,
                    null,
                    null
            );
            if (res != null) {
                hb.pid = res.getInt("pid", -1);
                hb.processName = res.getString("process_name", "");
                hb.bootCount = res.getInt("boot_count", -1);
                if (hb.pid > 0) return hb;
            }
        } catch (Throwable ignored) {}
        hb.pid = prefs.getXposedHeartbeatPid();
        hb.processName = prefs.getXposedHeartbeatProcess();
        hb.bootCount = prefs.getXposedHeartbeatBootCount();
        return hb;
    }

    private static boolean isPackageInstalled(PackageManager pm, String pkg) {
        try {
            pm.getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int getSystemBootCount(Context ctx) {
        try {
            return Settings.Global.getInt(ctx.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static String extractBetween(String text, String startMarker, String endMarker) {
        int s = text.indexOf(startMarker);
        if (s < 0) return "";
        s += startMarker.length();
        int e = text.indexOf(endMarker, s);
        if (e < 0) return text.substring(s).trim();
        return text.substring(s, e).trim();
    }

    private static Boolean parseModuleEnabled(String jsonText, String pkgName) {
        if (jsonText == null || jsonText.isEmpty()) return null;
        try {
            int brace = jsonText.indexOf('{');
            if (brace > 0) jsonText = jsonText.substring(brace);
            JSONObject obj = new JSONObject(jsonText);
            JSONArray arr = obj.optJSONArray("data");
            if (arr == null) return null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item != null && pkgName.equals(item.optString("PACKAGE"))) {
                    return "enabled".equalsIgnoreCase(item.optString("STATUS"));
                }
            }
            return Boolean.FALSE;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean parseScopeContains(String jsonText, String targetPkg) {
        if (jsonText == null || jsonText.isEmpty()) return false;
        try {
            int brace = jsonText.indexOf('{');
            if (brace > 0) jsonText = jsonText.substring(brace);
            JSONObject obj = new JSONObject(jsonText);
            JSONArray arr = obj.optJSONArray("data");
            if (arr == null) return false;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject item = arr.optJSONObject(i);
                if (item != null && targetPkg.equals(item.optString("APP_PACKAGE"))) {
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static Set<Integer> parsePidsAfterMarker(String text, String marker) {
        Set<Integer> pids = new HashSet<>();
        if (text == null) return pids;
        int idx = text.indexOf(marker);
        String tail = idx >= 0 ? text.substring(idx + marker.length()) : text;
        for (String tok : tail.trim().split("\\s+")) {
            if (tok.isEmpty()) continue;
            try {
                int pid = Integer.parseInt(tok);
                if (pid > 0) pids.add(pid);
            } catch (NumberFormatException ignored) {}
        }
        return pids;
    }
}
