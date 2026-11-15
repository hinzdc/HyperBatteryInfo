package com.sargaverse.hyperbatteryinfo.monitor;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Static BroadcastReceiver to capture boot and power connection events,
 * ensuring continuous telemetry and charging session tracking even when UI is closed.
 */
public class BatteryEventReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) return;
        BatteryTelemetryService.startServiceSafely(context);
        BatteryMonitorEngine.getInstance(context).handleExternalEvent(intent);
    }
}
