package com.sargaverse.hyperbatteryinfo.ui.theme;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.WindowInsetsController;

/**
 * ThemeManager - Centralized Color Tokens and Theme Management for Xiaomi HyperOS.
 * Provides unified Dark and Light palette support with automatic system detection.
 */
public class ThemeManager {

    public static class ThemeTokens {
        public final boolean isDark;

        // Surfaces
        public final int background;
        public final int cardBg;
        public final int cardBorder;
        public final int divider;

        // Typography
        public final int textPrimary;
        public final int textSecondary;
        public final int textTertiary;

        // Interactive & Controls
        public final int buttonBg;
        public final int buttonBorder;
        public final int buttonText;
        public final int buttonSecondaryBg;
        public final int buttonSecondaryBorder;
        public final int buttonSecondaryText;
        public final int chipSelectedBg;
        public final int chipSelectedBorder;
        public final int chipSelectedText;
        public final int chipUnselectedBg;
        public final int chipUnselectedText;

        // Charts
        public final int chartGrid;
        public final int chartText;
        public final int chartScrubBadge;

        // Accents (High contrast in both modes)
        public final int accentGreen;
        public final int accentBlue;
        public final int accentOrange;
        public final int accentRed;

        public ThemeTokens(boolean isDark) {
            this.isDark = isDark;
            if (isDark) {
                // HyperOS Pure Dark Palette
                this.background = Color.BLACK;
                this.cardBg = Color.parseColor("#1C1C1E");
                this.cardBorder = Color.parseColor("#2C2C2E");
                this.divider = Color.parseColor("#2C2C2E");

                this.textPrimary = Color.WHITE;
                this.textSecondary = Color.parseColor("#8E8E93");
                this.textTertiary = Color.parseColor("#636366");

                this.buttonBg = Color.parseColor("#1E2D23");
                this.buttonBorder = Color.parseColor("#2E593F");
                this.buttonText = Color.parseColor("#30D158");
                this.buttonSecondaryBg = Color.parseColor("#26262A");
                this.buttonSecondaryBorder = Color.parseColor("#36363C");
                this.buttonSecondaryText = Color.parseColor("#E5E5EA");

                this.chipSelectedBg = Color.parseColor("#2C2C2E");
                this.chipSelectedBorder = Color.parseColor("#30D158");
                this.chipSelectedText = Color.WHITE;
                this.chipUnselectedBg = Color.parseColor("#1C1C1E");
                this.chipUnselectedText = Color.parseColor("#8E8E93");

                this.chartGrid = Color.parseColor("#242426");
                this.chartText = Color.parseColor("#8E8E93");
                this.chartScrubBadge = Color.parseColor("#2C2C2E");

                this.accentGreen = Color.parseColor("#30D158");
                this.accentBlue = Color.parseColor("#0A84FF");
                this.accentOrange = Color.parseColor("#FF9F0A");
                this.accentRed = Color.parseColor("#FF453A");
            } else {
                // HyperOS Clean Light Palette
                this.background = Color.parseColor("#F2F2F7");
                this.cardBg = Color.WHITE;
                this.cardBorder = Color.parseColor("#E5E5EA");
                this.divider = Color.parseColor("#E5E5EA");

                this.textPrimary = Color.parseColor("#000000");
                this.textSecondary = Color.parseColor("#6C6C70");
                this.textTertiary = Color.parseColor("#8E8E93");

                this.buttonBg = Color.parseColor("#EAF6ED");
                this.buttonBorder = Color.parseColor("#B8E0C2");
                this.buttonText = Color.parseColor("#1E7E34");
                this.buttonSecondaryBg = Color.parseColor("#EFEFF4");
                this.buttonSecondaryBorder = Color.parseColor("#D1D1D6");
                this.buttonSecondaryText = Color.parseColor("#1C1C1E");

                this.chipSelectedBg = Color.WHITE;
                this.chipSelectedBorder = Color.parseColor("#30D158");
                this.chipSelectedText = Color.parseColor("#000000");
                this.chipUnselectedBg = Color.parseColor("#E5E5EA");
                this.chipUnselectedText = Color.parseColor("#6C6C70");

                this.chartGrid = Color.parseColor("#E5E5EA");
                this.chartText = Color.parseColor("#6C6C70");
                this.chartScrubBadge = Color.parseColor("#3A3A3C");

                this.accentGreen = Color.parseColor("#248A3D"); // Slightly deeper green for light contrast
                this.accentBlue = Color.parseColor("#007AFF");
                this.accentOrange = Color.parseColor("#FF9500");
                this.accentRed = Color.parseColor("#FF3B30");
            }
        }
    }

    public static boolean isSystemInDarkMode(Context context) {
        if (context == null) return true;
        int nightMode = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return nightMode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static boolean isEffectiveDarkMode(Context context) {
        if (context == null) return true;
        int mode = com.sargaverse.hyperbatteryinfo.data.AppSettingsManager.getInstance(context).getThemeMode();
        if (mode == com.sargaverse.hyperbatteryinfo.data.AppSettingsManager.THEME_DARK) return true;
        if (mode == com.sargaverse.hyperbatteryinfo.data.AppSettingsManager.THEME_LIGHT) return false;
        return isSystemInDarkMode(context);
    }

    public static ThemeTokens getTokens(Context context) {
        return new ThemeTokens(isEffectiveDarkMode(context));
    }

    public static void applySystemBarAppearance(Activity activity, boolean isDark) {
        if (activity == null || activity.getWindow() == null) return;
        try {
            View decor = activity.getWindow().getDecorView();
            if (decor == null) return;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController controller = decor.getWindowInsetsController();
                if (controller != null) {
                    if (isDark) {
                        controller.setSystemBarsAppearance(0,
                                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                    } else {
                        controller.setSystemBarsAppearance(
                                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
                                WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
                    }
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                int flags = decor.getSystemUiVisibility();
                if (isDark) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                } else {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    }
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable t) {
            // Guard against decor not being ready
        }
    }
}
