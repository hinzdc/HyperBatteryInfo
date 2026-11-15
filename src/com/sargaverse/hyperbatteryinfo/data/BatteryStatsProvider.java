package com.sargaverse.hyperbatteryinfo.data;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;

import com.sargaverse.hyperbatteryinfo.monitor.BatteryMonitorEngine;

/**
 * Lightweight exported ContentProvider exposing synchronized battery statistics
 * (e.g. genuine charges today) to the HyperOS Security Center Xposed hook.
 */
public class BatteryStatsProvider extends ContentProvider {

    public static final String AUTHORITY = "com.sargaverse.hyperbatteryinfo.provider";
    public static final String METHOD_GET_STATS = "get_stats";
    public static final String KEY_CHARGES_TODAY = "charges_today";
    public static final String KEY_IS_CHARGING = "is_charging";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (METHOD_GET_STATS.equals(method)) {
            Context ctx = getContext();
            if (ctx != null) {
                BatteryMonitorEngine engine = BatteryMonitorEngine.getInstance(ctx.getApplicationContext());
                Bundle res = new Bundle();
                res.putInt(KEY_CHARGES_TODAY, engine.getChargesToday());
                res.putBoolean(KEY_IS_CHARGING, engine.isCharging());
                return res;
            }
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        Context ctx = getContext();
        MatrixCursor cursor = new MatrixCursor(new String[]{KEY_CHARGES_TODAY, KEY_IS_CHARGING});
        if (ctx != null) {
            BatteryMonitorEngine engine = BatteryMonitorEngine.getInstance(ctx.getApplicationContext());
            cursor.addRow(new Object[]{engine.getChargesToday(), engine.isCharging() ? 1 : 0});
        }
        return cursor;
    }

    @Override
    public String getType(Uri uri) {
        return "vnd.android.cursor.item/vnd.com.sargaverse.hyperbatteryinfo.stats";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
