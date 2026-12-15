package com.sargaverse.hyperbatteryinfo.monitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;

import com.sargaverse.hyperbatteryinfo.R;
import com.sargaverse.hyperbatteryinfo.data.AppSettingsManager;
import com.sargaverse.hyperbatteryinfo.data.BatteryDataRepository;
import com.sargaverse.hyperbatteryinfo.data.LocaleHelper;
import com.sargaverse.hyperbatteryinfo.ui.DashboardActivity;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Centralized Battery Telemetry & Live Notification Service.
 * Operates independently of Activity lifecycle and manages the real-time
 * "hyper_battery_live" notification panel on Xiaomi HyperOS 1-4.
 */
public class BatteryTelemetryService extends Service {

    public static final String CHANNEL_ID = "hyper_battery_live";
    public static final String CHANNEL_NAME = "Battery Live Information";
    public static final String CHANNEL_ID_HIDDEN = "hyper_battery_live_hidden";
    public static final int NOTIFICATION_ID = 1042;
    public static final String EXTRA_OPEN_SETTINGS = "extra_open_settings";

    private static volatile boolean sServiceRunning = false;
    private static volatile long sLastNotificationPostTime = 0L;

    // Small critical section strictly protecting generation check + nm.notify/nm.cancel atomicity.
    private static final Object sNotificationLock = new Object();
    private static long sNotificationGeneration = 0L;
    private static boolean sHasActiveNotification = false;
    private static final AtomicLong sSuppressedStaleNotifications = new AtomicLong(0);
    private static final ExecutorService sNotifExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "HBI-NotifWorker");
        t.setDaemon(true);
        return t;
    });

    public static long getCurrentNotificationGeneration() {
        synchronized (sNotificationLock) {
            return sNotificationGeneration;
        }
    }

    public static long getSuppressedStaleNotificationCount() {
        return sSuppressedStaleNotifications.get();
    }

    public static boolean isServiceRunning() {
        return sServiceRunning;
    }

    public static void startServiceSafely(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        BatteryMonitorEngine.getInstance(appCtx).ensurePeriodicSamplingActive();
        TelemetryJobService.schedule(appCtx);

        if (!AppSettingsManager.getInstance(appCtx).isLiveNotificationEnabled()) {
            cancelLiveNotification(appCtx);
            try {
                appCtx.stopService(new Intent(appCtx, BatteryTelemetryService.class));
            } catch (Throwable ignored) {}
            return;
        }

        try {
            Intent serviceIntent = new Intent(appCtx, BatteryTelemetryService.class);
            appCtx.startService(serviceIntent);
        } catch (Throwable t1) {
            try {
                Intent serviceIntent = new Intent(appCtx, BatteryTelemetryService.class);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appCtx.startForegroundService(serviceIntent);
                }
            } catch (Throwable ignored) {
                updateLiveNotificationNow(appCtx, null, true);
            }
        }
    }

    public static void stopLiveNotificationService(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        cancelLiveNotification(appCtx);
        try {
            appCtx.stopService(new Intent(appCtx, BatteryTelemetryService.class));
        } catch (Throwable ignored) {}
    }

    public static void cancelLiveNotification(Context context) {
        if (context == null) return;
        Context appCtx = context.getApplicationContext();
        synchronized (sNotificationLock) {
            sNotificationGeneration++;
            sHasActiveNotification = false;
            try {
                NotificationManager nm = (NotificationManager) appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.cancel(NOTIFICATION_ID);
                }
            } catch (Throwable ignored) {}
        }
    }

    /**
     * Build and dispatch the live battery notification if enabled and interval threshold is met.
     * Heavy work (data acquisition and notification construction) runs outside sNotificationLock;
     * only the final generation validation and nm.notify() execute inside the critical section.
     */
    public static void updateLiveNotificationNow(Context context,
                                                 BatteryDataRepository.ComprehensiveBatteryData data,
                                                 boolean forceUpdate) {
        if (context == null) return;
        final Context appCtx = context.getApplicationContext();
        if (Looper.myLooper() == Looper.getMainLooper()) {
            sNotifExecutor.execute(() -> updateLiveNotificationInternal(appCtx, data, forceUpdate));
            return;
        }
        updateLiveNotificationInternal(appCtx, data, forceUpdate);
    }

    private static void updateLiveNotificationInternal(Context appCtx,
                                                     BatteryDataRepository.ComprehensiveBatteryData data,
                                                     boolean forceUpdate) {
        AppSettingsManager prefs = AppSettingsManager.getInstance(appCtx);
        final long capturedGen;
        synchronized (sNotificationLock) {
            if (!prefs.isLiveNotificationEnabled()) {
                if (sHasActiveNotification) {
                    sNotificationGeneration++;
                    sHasActiveNotification = false;
                    try {
                        NotificationManager nm = (NotificationManager) appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
                        if (nm != null) nm.cancel(NOTIFICATION_ID);
                    } catch (Throwable ignored) {}
                }
                return;
            }
            long now = System.currentTimeMillis();
            long intervalMs = prefs.getNotifUpdateIntervalMs();
            if (!forceUpdate && (now - sLastNotificationPostTime) < (intervalMs - 120L)) {
                return;
            }
            capturedGen = sNotificationGeneration;
        }

        if (data == null) {
            data = BatteryDataRepository.getInstance(appCtx).getBatteryData();
        }
        if (data == null) return;

        try {
            ensureNotificationChannel(appCtx);
            Notification notification = buildLiveNotification(appCtx, data, prefs);
            if (notification == null) return;

            synchronized (sNotificationLock) {
                if (!prefs.isLiveNotificationEnabled() || capturedGen != sNotificationGeneration) {
                    sSuppressedStaleNotifications.incrementAndGet();
                    return;
                }
                NotificationManager nm = (NotificationManager) appCtx.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.notify(NOTIFICATION_ID, notification);
                    sHasActiveNotification = true;
                    sLastNotificationPostTime = System.currentTimeMillis();
                }
            }
        } catch (Throwable t) {
            android.util.Log.e("BatteryTelemetryService", "Error in updateLiveNotificationNow", t);
        }
    }

    public static String activeChannelId(Context context) {
        return CHANNEL_ID;
    }

    public static void ensureNotificationChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            try {
                if (nm.getNotificationChannel(CHANNEL_ID_HIDDEN) != null) {
                    nm.deleteNotificationChannel(CHANNEL_ID_HIDDEN);
                }
            } catch (Throwable ignored) {}

            String channelTitle = CHANNEL_NAME;
            String channelDesc = "Continuous real-time battery hardware telemetry for HyperOS";
            try {
                Context localizedCtx = LocaleHelper.wrap(context);
                channelTitle = localizedCtx.getString(R.string.menu_advanced_battery_info);
                channelDesc = localizedCtx.getString(R.string.module_desc);
            } catch (Throwable ignored) {}

            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        channelTitle,
                        NotificationManager.IMPORTANCE_LOW
                );
                channel.setDescription(channelDesc);
                channel.setShowBadge(false);
                channel.enableLights(false);
                channel.enableVibration(false);
                channel.setSound(null, null);
                nm.createNotificationChannel(channel);
            }
        }
    }

    /**
     * In-place live notification update when user toggles settings (e.g. status bar icon or fields)
     * without killing service or dropping foreground state.
     */
    public static void restartLiveNotification(Context context) {
        if (context == null) return;
        updateLiveNotificationNow(context, null, true);
    }

    public static Notification buildLiveNotification(Context context,
                                                     BatteryDataRepository.ComprehensiveBatteryData data,
                                                     AppSettingsManager prefs) {
        prefs.ensureAtLeastOneNotifFieldEnabled();
        Context loc = LocaleHelper.wrap(context);

        String rawStatus = (data.status != null && data.status.isValid() && data.status.value != null)
                ? data.status.value : "Unknown";
        boolean isCharging = "Charging".equalsIgnoreCase(rawStatus);
        boolean isFull = "Full".equalsIgnoreCase(rawStatus);
        String displayStatus;
        if (isCharging) {
            displayStatus = loc.getString(R.string.status_charging);
        } else if (isFull) {
            displayStatus = loc.getString(R.string.status_full);
        } else if ("Discharging".equalsIgnoreCase(rawStatus)) {
            displayStatus = loc.getString(R.string.status_discharging);
        } else if ("Not Charging".equalsIgnoreCase(rawStatus)) {
            displayStatus = loc.getString(R.string.status_idle);
        } else {
            displayStatus = rawStatus;
        }

        NumberFormat intFmt = NumberFormat.getIntegerInstance(Locale.US);

        // 1. Remaining Capacity (mAh) & Battery Percentage (%)
        String mahStr = (data.remainingCapacity != null && data.remainingCapacity.isValid() && data.remainingCapacity.value != null && data.remainingCapacity.value > 0)
                ? (intFmt.format(data.remainingCapacity.value) + " mAh")
                : loc.getString(R.string.not_available);
        String pctStr = (data.level != null && data.level.isValid() && data.level.value != null)
                ? (data.level.value + "%")
                : loc.getString(R.string.not_available);

        // 2. Current (mA): Positive when charging, negative when discharging
        String currentStr = loc.getString(R.string.not_available);
        if (data.currentNow != null && data.currentNow.isValid() && data.currentNow.value != null) {
            double absMa = Math.abs(data.currentNow.value);
            long roundedMa = Math.round(absMa);
            if (isCharging) {
                currentStr = "+" + intFmt.format(roundedMa) + " mA";
            } else if (isFull && roundedMa < 20) {
                currentStr = "0 mA";
            } else {
                currentStr = "-" + intFmt.format(roundedMa) + " mA";
            }
        }

        // 3. Voltage (V): Always positive
        String voltageStr = loc.getString(R.string.not_available);
        if (data.voltage != null && data.voltage.isValid() && data.voltage.value != null && data.voltage.value > 0) {
            voltageStr = String.format(Locale.US, "%.2f V", Math.abs(data.voltage.value));
        }

        // 4. Power (W): Positive when charging, negative when discharging
        String powerStr = loc.getString(R.string.not_available);
        if (data.chargingPower != null && data.chargingPower.isValid() && data.chargingPower.value != null) {
            double absW = Math.abs(data.chargingPower.value);
            if (isCharging) {
                powerStr = String.format(Locale.US, "+%.2f W", absW);
            } else if (isFull && absW < 0.05) {
                powerStr = "0.00 W";
            } else {
                powerStr = String.format(Locale.US, "-%.2f W", absW);
            }
        }

        // 5. Temperature (°C) & Thermal Status
        String tempStr = loc.getString(R.string.not_available);
        String tempCompactStr = loc.getString(R.string.not_available);
        if (data.temperature != null && data.temperature.isValid() && data.temperature.value != null && data.temperature.value > -20) {
            double t = data.temperature.value;
            String thermalState;
            if (t >= 46.0) {
                thermalState = loc.getString(R.string.thermal_critical);
            } else if (t >= 42.0) {
                thermalState = loc.getString(R.string.thermal_hot);
            } else if (t >= 38.0) {
                thermalState = loc.getString(R.string.thermal_warm);
            } else {
                thermalState = loc.getString(R.string.thermal_normal);
            }
            tempStr = String.format(Locale.US, "%.1f °C — %s", t, thermalState);
            tempCompactStr = String.format(Locale.US, "%.1f°C %s", t, thermalState);
        }

        // Build Expanded Multi-line Format (BigTextStyle) with localized field headers
        List<String> expandedLines = new ArrayList<>();
        String notifBatteryLabel = loc.getString(R.string.notif_battery).trim();
        String notifConsumptionLabel = loc.getString(R.string.notif_consumption).trim();
        String notifVoltageLabel = loc.getString(R.string.notif_voltage).trim();
        String notifPowerLabel = loc.getString(R.string.notif_power).trim();
        String notifStatusLabel = loc.getString(R.string.notif_status).trim();
        String notifTempLabel = loc.getString(R.string.notif_temperature).trim();

        if (prefs.isNotifShowMah() && prefs.isNotifShowPercent()) {
            expandedLines.add(notifBatteryLabel + " " + mahStr + " (" + pctStr + ")");
        } else if (prefs.isNotifShowMah()) {
            expandedLines.add(notifBatteryLabel + " " + mahStr);
        } else if (prefs.isNotifShowPercent()) {
            expandedLines.add(notifBatteryLabel + " " + pctStr);
        }

        if (prefs.isNotifShowCurrent()) {
            expandedLines.add(notifConsumptionLabel + " " + currentStr);
        }
        if (prefs.isNotifShowVoltage()) {
            expandedLines.add(notifVoltageLabel + " " + voltageStr);
        }
        if (prefs.isNotifShowPower()) {
            expandedLines.add(notifPowerLabel + " " + powerStr);
        }
        if (prefs.isNotifShowStatus()) {
            expandedLines.add(notifStatusLabel + " " + displayStatus);
        }
        if (prefs.isNotifShowTemp()) {
            expandedLines.add(notifTempLabel + " " + tempStr);
        }

        // Build Compact Title & Summary Line
        StringBuilder titleSb = new StringBuilder();
        if (prefs.isNotifShowMah() && prefs.isNotifShowPercent()) {
            titleSb.append(mahStr).append(" (").append(pctStr).append(")");
        } else if (prefs.isNotifShowPercent()) {
            titleSb.append(notifBatteryLabel).append(" ").append(pctStr);
        } else if (prefs.isNotifShowMah()) {
            titleSb.append(notifBatteryLabel).append(" ").append(mahStr);
        } else {
            titleSb.append(loc.getString(R.string.app_name));
        }
        if (prefs.isNotifShowStatus()) {
            titleSb.append(" • ").append(displayStatus);
        }

        List<String> compactParts = new ArrayList<>();
        if (prefs.isNotifShowCurrent()) compactParts.add(currentStr);
        if (prefs.isNotifShowPower()) compactParts.add(powerStr);
        if (prefs.isNotifShowVoltage()) compactParts.add(voltageStr);
        if (prefs.isNotifShowTemp()) compactParts.add(tempCompactStr);

        String compactText = compactParts.isEmpty()
                ? (loc.getString(R.string.notif_status) + displayStatus)
                : joinStrings(compactParts, " • ");
        String bigText = joinStrings(expandedLines, "\n");

        Intent openDashboardIntent = new Intent(context, DashboardActivity.class);
        openDashboardIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent contentPi = PendingIntent.getActivity(
                context, 100, openDashboardIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent openSettingsIntent = new Intent(context, DashboardActivity.class);
        openSettingsIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        openSettingsIntent.putExtra(EXTRA_OPEN_SETTINGS, true);
        PendingIntent settingsPi = PendingIntent.getActivity(
                context, 101, openSettingsIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder = new Notification.Builder(context, activeChannelId(context));
        } else {
            builder = new Notification.Builder(context);
        }

        builder.setContentTitle(titleSb.toString())
                .setContentText(compactText)
                .setStyle(new Notification.BigTextStyle()
                        .setBigContentTitle(titleSb.toString())
                        .bigText(bigText))
                .setSmallIcon(prefs.isNotifShowStatusBarIcon() ? R.drawable.ic_menu_overview : R.drawable.ic_statusbar_blank)
                .setContentIntent(contentPi)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .setWhen(System.currentTimeMillis());

        Notification.Action settingsAction = new Notification.Action.Builder(
                R.drawable.ic_settings, loc.getString(R.string.menu_settings), settingsPi).build();
        builder.addAction(settingsAction);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }

        return builder.build();
    }

    private static String joinStrings(List<String> items, String delimiter) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) sb.append(delimiter);
            sb.append(items.get(i));
        }
        return sb.toString();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sServiceRunning = true;
        promoteToForegroundSafely();
        BatteryMonitorEngine.getInstance(this).ensurePeriodicSamplingActive();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        sServiceRunning = true;
        // Promptly satisfy startForeground() before deciding whether to stop, preventing ForegroundServiceDidNotStartInTimeException.
        promoteToForegroundSafely();
        if (!AppSettingsManager.getInstance(this).isLiveNotificationEnabled()) {
            try {
                stopForeground(true);
            } catch (Throwable ignored) {}
            cancelLiveNotification(this);
            stopSelf();
            return START_NOT_STICKY;
        }
        BatteryMonitorEngine engine = BatteryMonitorEngine.getInstance(this);
        engine.ensurePeriodicSamplingActive();
        if (intent != null && intent.getAction() != null) {
            engine.handleExternalEvent(intent);
        }
        // Trigger background full-telemetry notification refresh without blocking onCreate/onStartCommand.
        updateLiveNotificationNow(this, null, true);
        return START_STICKY;
    }

    private void promoteToForegroundSafely() {
        try {
            AppSettingsManager prefs = AppSettingsManager.getInstance(this);
            ensureNotificationChannel(this);
            // Non-blocking snapshot only: initial startForeground() must post promptly and never block on root I/O
            // or be suppressed by the ordinary cancellation generation guard.
            BatteryDataRepository.ComprehensiveBatteryData data =
                    BatteryDataRepository.getInstance(this).getQuickNonBlockingBatteryData();
            Notification notification = buildLiveNotification(this, data, prefs);
            if (notification == null) return;

            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            synchronized (sNotificationLock) {
                sHasActiveNotification = true;
            }
            sLastNotificationPostTime = System.currentTimeMillis();
        } catch (Throwable ignored) {}
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        super.onTaskRemoved(rootIntent);
        BatteryMonitorEngine.getInstance(this).flushSessionState();
    }

    @Override
    public void onDestroy() {
        sServiceRunning = false;
        try {
            stopForeground(true);
        } catch (Throwable ignored) {}
        cancelLiveNotification(this);
        BatteryMonitorEngine.getInstance(this).flushSessionState();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
