package com.sargaverse.hyperbatteryinfo.ui;

import android.app.Activity;
import android.graphics.Insets;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;

/**
 * WindowInsetsManager - Unified system bar and display cutout adaptive layout handler.
 * 
 * Ensures true edge-to-edge layout without content clipping behind punch-hole cameras,
 * status bars, display cutouts, navigation bars, or system gesture bars.
 */
public class WindowInsetsManager {

    public interface InsetsListener {
        void onInsetsChanged(int topSafeInset, int bottomSafeInset, int leftSafeInset, int rightSafeInset);
    }

    public static void applyEdgeToEdge(Activity activity, View rootView, InsetsListener listener) {
        if (activity == null || rootView == null) return;

        // 1. Enable layout extension into cutout & system bars
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams params = activity.getWindow().getAttributes();
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            activity.getWindow().setAttributes(params);
        }

        // Set decor fits system windows to false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.getWindow().setDecorFitsSystemWindows(false);
        }

        // 2. Attach adaptive insets listener
        rootView.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0;
            int bottom = 0;
            int left = 0;
            int right = 0;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Combine status bar and cutout
                Insets statusInsets = insets.getInsets(WindowInsets.Type.statusBars());
                Insets navInsets = insets.getInsets(WindowInsets.Type.navigationBars());
                Insets gestureInsets = insets.getInsets(WindowInsets.Type.systemGestures());
                Insets cutoutInsets = insets.getInsets(WindowInsets.Type.displayCutout());

                top = Math.max(statusInsets.top, cutoutInsets.top);
                bottom = Math.max(navInsets.bottom, gestureInsets.bottom);
                left = Math.max(cutoutInsets.left, navInsets.left);
                right = Math.max(cutoutInsets.right, navInsets.right);
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }

            // Provide fallback if insets are unexpectedly 0 on punch-hole devices
            int densityDpi = activity.getResources().getDisplayMetrics().densityDpi;
            float density = activity.getResources().getDisplayMetrics().density;
            int fallbackTop = (int) (38 * density);
            int fallbackBottom = (int) (24 * density);

            int finalTop = Math.max(top, fallbackTop);
            int finalBottom = Math.max(bottom, fallbackBottom);

            if (listener != null) {
                listener.onInsetsChanged(finalTop, finalBottom, left, right);
            }

            return insets;
        });

        // Request initial insets pass
        rootView.requestApplyInsets();
    }
}
