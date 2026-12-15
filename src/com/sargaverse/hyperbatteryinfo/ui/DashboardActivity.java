package com.sargaverse.hyperbatteryinfo.ui;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.sargaverse.hyperbatteryinfo.R;
import com.sargaverse.hyperbatteryinfo.data.AppSettingsManager;
import com.sargaverse.hyperbatteryinfo.data.BatteryDataRepository;
import com.sargaverse.hyperbatteryinfo.data.BatteryDiagnosticsEngine;
import com.sargaverse.hyperbatteryinfo.data.LocaleHelper;
import com.sargaverse.hyperbatteryinfo.data.db.BatteryDatabase;
import com.sargaverse.hyperbatteryinfo.export.DataExportManager;
import com.sargaverse.hyperbatteryinfo.monitor.BatteryMonitorEngine;
import com.sargaverse.hyperbatteryinfo.monitor.BatteryTelemetryService;
import com.sargaverse.hyperbatteryinfo.ui.theme.ThemeManager;
import com.sargaverse.hyperbatteryinfo.ui.view.BatteryChartView;
import com.sargaverse.hyperbatteryinfo.ui.view.RoundedProgressBar;

import java.io.File;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * DashboardActivity - Modern HyperOS Battery Telemetry & Analytical Dashboard.
 *
 * Performance Architecture:
 * - Single-threaded background executor (sBgExecutor) offloads all database queries & heavy calculations.
 * - Volatile cached stats eliminate database queries from the 1000ms UI telemetry tick.
 * - Selective UI update in setLiveText (skips text assignment when content is unchanged).
 * - Lifecycle-aware telemetry registration in onResume / onPause.
 * - Full Android localization (English canonical & fallback, Indonesian alternate) across all 9 pages,
 *   charts, legends, empty states, and notifications without hardcoded text.
 */
public class DashboardActivity extends Activity {

    // Background executor for all DB operations and calculations
    private static final ExecutorService sBgExecutor = Executors.newSingleThreadExecutor();

    private final Handler mHandler = new Handler(Looper.getMainLooper());
    private Runnable mRefreshRunnable;

    // Asynchronously cached stats for jank-free 1s UI telemetry
    private volatile double mCachedDrainPerHour = 0.0;
    private volatile double mCachedDailyDrain = 0.0;
    private volatile double mCachedAvgChargingPower = 0.0;
    private volatile int mCachedChargesToday = 0;
    private volatile long mCachedLastSnapshotTs = 0L;
    private volatile long mCachedDbSize = 0L;
    private volatile int mCachedDbCount = 0;

    // Main Theme Tokens
    public static class ThemeTokens {
        public final boolean isDark;
        public final int background;
        public final int cardBackground;
        public final int cardBorder;
        public final int textPrimary;
        public final int textSecondary;
        public final int textTertiary;
        public final int accentGreen;
        public final int accentBlue;
        public final int accentOrange;
        public final int accentRed;
        public final int divider;
        public final int buttonBg;
        public final int buttonText;
        public final int buttonBorder;
        public final int buttonSecondaryBg;
        public final int buttonSecondaryText;
        public final int buttonSecondaryBorder;
        public final int chipSelectedBg;
        public final int chipSelectedText;
        public final int chipSelectedBorder;
        public final int chipUnselectedBg;
        public final int chipUnselectedText;

        public ThemeTokens(boolean isDark) {
            this.isDark = isDark;
            if (isDark) {
                background = Color.parseColor("#000000");
                cardBackground = Color.parseColor("#1C1C1E");
                cardBorder = Color.parseColor("#2C2C2E");
                textPrimary = Color.parseColor("#FFFFFF");
                textSecondary = Color.parseColor("#8E8E93");
                textTertiary = Color.parseColor("#636366");
                accentGreen = Color.parseColor("#30D158");
                accentBlue = Color.parseColor("#0A84FF");
                accentOrange = Color.parseColor("#FF9F0A");
                accentRed = Color.parseColor("#FF453A");
                divider = Color.parseColor("#2C2C2E");
                buttonBg = Color.parseColor("#1F3A2A");
                buttonText = Color.parseColor("#4ADE80");
                buttonBorder = Color.parseColor("#2E5A3E");
                buttonSecondaryBg = Color.parseColor("#20232A");
                buttonSecondaryText = Color.parseColor("#60A5FA");
                buttonSecondaryBorder = Color.parseColor("#2D3748");
                chipSelectedBg = Color.parseColor("#0A84FF");
                chipSelectedText = Color.parseColor("#FFFFFF");
                chipSelectedBorder = Color.parseColor("#0A84FF");
                chipUnselectedBg = Color.parseColor("#2C2C2E");
                chipUnselectedText = Color.parseColor("#8E8E93");
            } else {
                background = Color.parseColor("#F2F2F7");
                cardBackground = Color.parseColor("#FFFFFF");
                cardBorder = Color.parseColor("#E5E5EA");
                textPrimary = Color.parseColor("#000000");
                textSecondary = Color.parseColor("#6C6C70");
                textTertiary = Color.parseColor("#8E8E93");
                accentGreen = Color.parseColor("#34C759");
                accentBlue = Color.parseColor("#007AFF");
                accentOrange = Color.parseColor("#FF9500");
                accentRed = Color.parseColor("#FF3B30");
                divider = Color.parseColor("#E5E5EA");
                buttonBg = Color.parseColor("#DCFCE7");
                buttonText = Color.parseColor("#15803D");
                buttonBorder = Color.parseColor("#86EFAC");
                buttonSecondaryBg = Color.parseColor("#EFF6FF");
                buttonSecondaryText = Color.parseColor("#1D4ED8");
                buttonSecondaryBorder = Color.parseColor("#BFDBFE");
                chipSelectedBg = Color.parseColor("#007AFF");
                chipSelectedText = Color.parseColor("#FFFFFF");
                chipSelectedBorder = Color.parseColor("#007AFF");
                chipUnselectedBg = Color.parseColor("#E5E5EA");
                chipUnselectedText = Color.parseColor("#6C6C70");
            }
        }
    }

    private ThemeTokens mTokens;
    private SafeAreaLayout mRootLayout;
    private LinearLayout mHeaderLayout;
    private ImageView mIvBackArrow;
    private ImageView mIvSettings;
    private TextView mTvHeaderTitle;
    private TextView mTvHeaderSubtitle;
    private ScrollView mMainScrollView;
    private LinearLayout mMainContentContainer;
    private FrameLayout mSubpageContainer;

    // Main Dashboard Live Views
    private TextView mTvHealthPct;
    private TextView mTvHealthStatus;
    private TextView mTvCapacityInfo;
    private RoundedProgressBar mPbHealth;
    private TextView mTvTemp;
    private TextView mTvTempStatus;
    private TextView mTvPower;
    private TextView mTvPowerStatus;
    private TextView mTvVoltage;
    private TextView mTvCurrent;

    // Active subpage live references
    private boolean mInSubpage = false;
    private int mCurrentSubpageId = 0;
    private final Map<String, TextView> mLiveSubpageViews = new HashMap<>();
    private BatteryChartView mActiveSubpageChart;
    private Runnable mActiveChartReloadRunnable;

    // Scroll-aware live subpage updates: while the subpage ScrollView is being
    // scrolled/flung, the 1s telemetry tick must not invalidate the chart
    // (a full onDraw mid-fling) nor setText() any live row (a setText() on a
    // WRAP_CONTENT TextView triggers requestLayout() -> a full measure/layout
    // pass of the whole ScrollView content mid-scroll). The latest chart
    // point and the latest text of each live row are held and flushed once
    // idle, so no value is ever lost.
    private boolean mSubpageScrolling;
    private BatteryChartView.ChartPoint mPendingChartPoint;
    private final Map<String, String> mPendingLiveTexts = new HashMap<>();
    private final Runnable mSubpageScrollIdleRunnable = new Runnable() {
        @Override
        public void run() {
            mSubpageScrolling = false;
            if (mPendingChartPoint != null && mActiveSubpageChart != null && mInSubpage) {
                BatteryChartView.ChartPoint pending = mPendingChartPoint;
                mPendingChartPoint = null;
                mActiveSubpageChart.addRealtimePoint(pending);
            }
            if (!mPendingLiveTexts.isEmpty() && mInSubpage) {
                Map<String, String> pending = new HashMap<>(mPendingLiveTexts);
                mPendingLiveTexts.clear();
                for (Map.Entry<String, String> e : pending.entrySet()) {
                    setLiveText(e.getKey(), e.getValue());
                }
            }
        }
    };

    // Last time the Settings "Last Telemetry Update" timestamp was applied
    // (throttled to at most once per 5 s, see updateActiveSubpageLive()).
    private long mLastSettingsTimestampUpdateMs;

    // Persistent time range filters
    private long mConsumptionRangeMs = 24 * 3600 * 1000L;
    private long mChargingRangeMs = 3600 * 1000L;
    private long mThermalRangeMs = 3600 * 1000L;
    private long mHealthRangeMs = 30 * 86400 * 1000L;

    private static final int REQ_POST_NOTIFICATIONS = 2041;
    private int mBottomSafeInset = 0;
    private SetupWizardDialog mSetupWizardDialog;

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.wrap(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }

        boolean isDark = ThemeManager.isEffectiveDarkMode(this);
        mTokens = new ThemeTokens(isDark);
        ThemeManager.applySystemBarAppearance(this, isDark);

        long defaultRange = AppSettingsManager.getInstance(this).getDefaultChartRangeMs();
        mConsumptionRangeMs = defaultRange;
        mChargingRangeMs = defaultRange;
        mThermalRangeMs = defaultRange;

        setupViews();
        buildDashboardContent();
        scheduleBackgroundStatsUpdate();
        refreshData();

        if (savedInstanceState != null) {
            int subId = savedInstanceState.getInt("subpage_id", 0);
            int scrollY = savedInstanceState.getInt("subpage_scroll", 0);
            if (subId != 0) {
                openSubpage(subId, scrollY);
            }
        } else {
            handleIncomingIntent(getIntent());
        }

        if (!AppSettingsManager.getInstance(this).isSetupWizardCompleted()) {
            showSetupWizard(true);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (mInSubpage && mCurrentSubpageId != 0) {
            outState.putInt("subpage_id", mCurrentSubpageId);
            outState.putInt("subpage_scroll", getSubpageScrollY());
        }
    }

    private int getSubpageScrollY() {
        if (mSubpageContainer != null && mSubpageContainer.getChildCount() > 0) {
            View v = mSubpageContainer.getChildAt(0);
            if (v instanceof ScrollView) {
                return ((ScrollView) v).getScrollY();
            }
        }
        return 0;
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        if (intent.getBooleanExtra(BatteryTelemetryService.EXTRA_OPEN_SETTINGS, false)) {
            intent.removeExtra(BatteryTelemetryService.EXTRA_OPEN_SETTINGS);
            openSubpage(R.string.menu_settings);
            return;
        }
        String subpage = intent.getStringExtra("extra_open_subpage");
        if (subpage != null) {
            intent.removeExtra("extra_open_subpage");
            switch (subpage) {
                case "overview":
                    openSubpage(R.string.menu_overview);
                    break;
                case "charging":
                    openSubpage(R.string.menu_charging_history);
                    break;
                case "consumption":
                    openSubpage(R.string.menu_consumption_analysis);
                    break;
                case "health":
                    openSubpage(R.string.menu_health_degradation);
                    break;
                case "thermal":
                    openSubpage(R.string.menu_thermal_analysis);
                    break;
                case "diagnostics":
                    openSubpage(R.string.menu_battery_diagnostics);
                    break;
                case "export":
                    openSubpage(R.string.menu_data_export);
                    break;
                case "settings":
                    openSubpage(R.string.menu_settings);
                    break;
            }
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        boolean isDark = ThemeManager.isEffectiveDarkMode(this);
        if (mTokens == null || mTokens.isDark != isDark) {
            applyTheme(isDark);
        }
    }

    private void applyTheme(boolean isDark) {
        mTokens = new ThemeTokens(isDark);
        ThemeManager.applySystemBarAppearance(this, isDark);

        if (mRootLayout != null) {
            mRootLayout.setBackgroundColor(mTokens.background);
        }
        if (mIvBackArrow != null) {
            mIvBackArrow.setColorFilter(mTokens.textPrimary);
        }
        if (mIvSettings != null) {
            mIvSettings.setColorFilter(mTokens.textPrimary);
        }
        if (mTvHeaderTitle != null) {
            mTvHeaderTitle.setTextColor(mTokens.textPrimary);
        }
        if (mTvHeaderSubtitle != null) {
            mTvHeaderSubtitle.setTextColor(mTokens.textSecondary);
        }
        if (mPbHealth != null) {
            int trackColor = mTokens.isDark ? Color.parseColor("#2C2C2E") : Color.parseColor("#E5E5EA");
            mPbHealth.setColors(trackColor, mTokens.accentGreen);
        }

        if (mMainContentContainer != null) {
            int mainScroll = mMainScrollView != null ? mMainScrollView.getScrollY() : 0;
            mMainContentContainer.removeAllViews();
            buildHealthCard(mMainContentContainer);
            buildLiveMetricsGrid(mMainContentContainer);
            buildMainMenuSection(mMainContentContainer);
            if (mMainScrollView != null && mainScroll > 0) {
                restoreScrollOnLayout(mMainScrollView, mainScroll);
            }
        }
        if (mInSubpage && mCurrentSubpageId != 0) {
            openSubpage(mCurrentSubpageId, getSubpageScrollY());
        }

        refreshData();
    }

    @Override
    protected void onResume() {
        super.onResume();
        BatteryTelemetryService.startServiceSafely(this);
        scheduleBackgroundStatsUpdate();
        refreshData();
        if (mInSubpage && mActiveChartReloadRunnable != null) {
            mActiveChartReloadRunnable.run();
        }
        BatteryMonitorEngine.getInstance(this).setTelemetryListener(this::applyTelemetryDataToUi);
        if (mSetupWizardDialog != null && mSetupWizardDialog.isShowing()) {
            mSetupWizardDialog.refreshAsync(false);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        BatteryMonitorEngine.getInstance(this).setTelemetryListener(null);
        stopAutoRefresh();
    }

    @Override
    protected void onDestroy() {
        if (mSetupWizardDialog != null) {
            mSetupWizardDialog.dismissIfShowing();
        }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_POST_NOTIFICATIONS) {
            if (mSetupWizardDialog != null && mSetupWizardDialog.isShowing()) {
                mSetupWizardDialog.refreshAsync(false);
            }
            if (AppSettingsManager.getInstance(this).isLiveNotificationEnabled()) {
                BatteryTelemetryService.startServiceSafely(this);
            }
            if (mInSubpage && mCurrentSubpageId == R.string.menu_settings) {
                setLiveText("settings_notif_perm", getNotificationPermissionStatusString());
            }
        }
    }

    private void showSetupWizard(boolean firstRunMode) {
        if (mSetupWizardDialog != null && mSetupWizardDialog.isShowing()) {
            mSetupWizardDialog.refreshAsync(false);
            return;
        }
        mSetupWizardDialog = new SetupWizardDialog(
                this,
                mTokens,
                sBgExecutor,
                firstRunMode,
                new SetupWizardDialog.HostCallbacks() {
                    @Override
                    public void onRequestNotificationPermission() {
                        AppSettingsManager.getInstance(DashboardActivity.this).setNotifPermAsked(true);
                        if (Build.VERSION.SDK_INT >= 33) {
                            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_POST_NOTIFICATIONS);
                        } else {
                            openAndroidNotificationSettings();
                        }
                    }

                    @Override
                    public void onOpenNotificationSettings() {
                        openAndroidNotificationSettings();
                    }

                    @Override
                    public void onWizardCompleted() {
                        BatteryTelemetryService.startServiceSafely(DashboardActivity.this);
                        refreshData();
                        if (mInSubpage && mCurrentSubpageId == R.string.menu_settings) {
                            setLiveText("settings_notif_perm", getNotificationPermissionStatusString());
                        }
                    }
                }
        );
        mSetupWizardDialog.show();
    }

    private void setupViews() {
        mRootLayout = new SafeAreaLayout(this);
        mRootLayout.setBackgroundColor(mTokens.background);
        mRootLayout.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout rootCol = new LinearLayout(this);
        rootCol.setOrientation(LinearLayout.VERTICAL);
        rootCol.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 1. Top Header Bar (Protected by SafeAreaLayout)
        mHeaderLayout = new LinearLayout(this);
        mHeaderLayout.setOrientation(LinearLayout.HORIZONTAL);
        mHeaderLayout.setGravity(Gravity.CENTER_VERTICAL);
        mHeaderLayout.setPadding(dp(20), dp(44), dp(20), dp(14));

        mIvBackArrow = new ImageView(this);
        mIvBackArrow.setImageResource(R.drawable.ic_arrow_back);
        mIvBackArrow.setColorFilter(mTokens.textPrimary);
        mIvBackArrow.setPadding(0, dp(6), dp(16), dp(6));
        mIvBackArrow.setVisibility(mInSubpage ? View.VISIBLE : View.GONE);
        mIvBackArrow.setOnClickListener(v -> onBackPressed());
        mHeaderLayout.addView(mIvBackArrow);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        mTvHeaderTitle = new TextView(this);
        mTvHeaderTitle.setText(R.string.app_name);
        mTvHeaderTitle.setTextColor(mTokens.textPrimary);
        mTvHeaderTitle.setTextSize(22);
        mTvHeaderTitle.setTypeface(null, Typeface.BOLD);
        titleCol.addView(mTvHeaderTitle);

        mTvHeaderSubtitle = new TextView(this);
        mTvHeaderSubtitle.setText(R.string.app_subtitle);
        mTvHeaderSubtitle.setTextColor(mTokens.textSecondary);
        mTvHeaderSubtitle.setTextSize(12);
        titleCol.addView(mTvHeaderSubtitle);

        mHeaderLayout.addView(titleCol);

        mIvSettings = new ImageView(this);
        mIvSettings.setImageResource(R.drawable.ic_settings);
        mIvSettings.setColorFilter(mTokens.textPrimary);
        mIvSettings.setPadding(dp(8), dp(6), 0, dp(6));
        mIvSettings.setVisibility(mInSubpage ? View.GONE : View.VISIBLE);
        mIvSettings.setOnClickListener(v -> openSubpage(R.string.menu_settings));
        mHeaderLayout.addView(mIvSettings);

        rootCol.addView(mHeaderLayout);

        // 2. Content Frame
        FrameLayout contentArea = new FrameLayout(this);
        contentArea.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        mMainScrollView = new ScrollView(this);
        mMainScrollView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mMainScrollView.setVerticalScrollBarEnabled(false);
        mMainScrollView.setClipToPadding(false);

        mMainContentContainer = new LinearLayout(this);
        mMainContentContainer.setOrientation(LinearLayout.VERTICAL);
        mMainContentContainer.setPadding(dp(16), 0, dp(16), dp(36));
        mMainScrollView.addView(mMainContentContainer);
        contentArea.addView(mMainScrollView);

        mSubpageContainer = new FrameLayout(this);
        mSubpageContainer.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        mSubpageContainer.setVisibility(View.GONE);
        contentArea.addView(mSubpageContainer);

        rootCol.addView(contentArea);
        mRootLayout.addView(rootCol);
        setContentView(mRootLayout);

        WindowInsetsManager.applyEdgeToEdge(this, mRootLayout, (topSafe, bottomSafe, leftSafe, rightSafe) -> {
            mBottomSafeInset = bottomSafe;
            mHeaderLayout.setPadding(dp(20), topSafe + dp(6), dp(20), dp(12));
            mMainContentContainer.setPadding(dp(16), 0, dp(16), bottomSafe + dp(36));

            if (mSubpageContainer.getChildCount() > 0) {
                View child = mSubpageContainer.getChildAt(0);
                if (child instanceof ScrollView) {
                    ScrollView sv = (ScrollView) child;
                    if (sv.getChildCount() > 0) {
                        sv.getChildAt(0).setPadding(dp(16), dp(8), dp(16), bottomSafe + dp(40));
                    }
                }
            }
        });
    }

    private void buildHealthCard(LinearLayout parent) {
        LinearLayout card = createCardLayout();
        card.setPadding(dp(18), dp(18), dp(18), dp(18));

        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout iconBadge = new FrameLayout(this);
        int badgeSize = dp(60);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(badgeSize, badgeSize);
        iconBadge.setLayoutParams(badgeLp);

        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setCornerRadius(dp(16));
        iconBg.setColor(mTokens.isDark ? Color.parseColor("#142B1A") : Color.parseColor("#E6F8ED"));
        if (!mTokens.isDark) {
            iconBg.setStroke(dp(1), Color.parseColor("#C3EED2"));
        }
        iconBadge.setBackground(iconBg);

        ImageView ivBattery = new ImageView(this);
        ivBattery.setImageResource(R.drawable.ic_battery_health_large);
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(44), dp(44));
        ivLp.gravity = Gravity.CENTER;
        ivBattery.setLayoutParams(ivLp);
        iconBadge.addView(ivBattery);
        topRow.addView(iconBadge);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textColLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textColLp.setMargins(dp(16), 0, 0, 0);
        textCol.setLayoutParams(textColLp);

        TextView title = new TextView(this);
        title.setText(R.string.battery_health_card_title);
        title.setTextColor(mTokens.textSecondary);
        title.setTextSize(13);
        title.setTypeface(null, Typeface.BOLD);
        textCol.addView(title);

        LinearLayout pctRow = new LinearLayout(this);
        pctRow.setOrientation(LinearLayout.HORIZONTAL);
        pctRow.setGravity(Gravity.CENTER_VERTICAL);
        pctRow.setPadding(0, dp(2), 0, dp(4));

        mTvHealthPct = new TextView(this);
        mTvHealthPct.setText("--%");
        mTvHealthPct.setTextColor(mTokens.textPrimary);
        mTvHealthPct.setTextSize(30);
        mTvHealthPct.setTypeface(null, Typeface.BOLD);
        pctRow.addView(mTvHealthPct);

        mTvHealthStatus = new TextView(this);
        mTvHealthStatus.setText(R.string.loading);
        mTvHealthStatus.setTextColor(mTokens.accentGreen);
        mTvHealthStatus.setTextSize(12);
        mTvHealthStatus.setTypeface(null, Typeface.BOLD);
        mTvHealthStatus.setPadding(dp(10), dp(3), dp(10), dp(3));

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(10));
        pillBg.setColor(mTokens.isDark ? Color.parseColor("#154B28") : Color.parseColor("#D4F4E0"));
        mTvHealthStatus.setBackground(pillBg);

        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.setMargins(dp(10), 0, 0, 0);
        mTvHealthStatus.setLayoutParams(pillLp);

        pctRow.addView(mTvHealthStatus);
        textCol.addView(pctRow);

        mTvCapacityInfo = new TextView(this);
        mTvCapacityInfo.setText(getString(R.string.section_battery_capacity) + ": -- mAh / -- mAh");
        mTvCapacityInfo.setTextColor(mTokens.textSecondary);
        mTvCapacityInfo.setTextSize(12);
        textCol.addView(mTvCapacityInfo);

        topRow.addView(textCol);
        card.addView(topRow);

        int trackColor = mTokens.isDark ? Color.parseColor("#2C2C2E") : Color.parseColor("#E5E5EA");
        mPbHealth = new RoundedProgressBar(this);
        mPbHealth.setColors(trackColor, mTokens.accentGreen);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        pbLp.setMargins(0, dp(14), 0, 0);
        mPbHealth.setLayoutParams(pbLp);
        card.addView(mPbHealth);

        parent.addView(card);
    }

    private void buildLiveMetricsGrid(LinearLayout parent) {
        TextView sectionTitle = new TextView(this);
        sectionTitle.setText(R.string.live_metrics_title);
        sectionTitle.setTextColor(mTokens.textSecondary);
        sectionTitle.setTextSize(13);
        sectionTitle.setPadding(dp(4), dp(20), 0, dp(8));
        parent.addView(sectionTitle);

        // Row 1: Temp & Power
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);

        // Card 1: Suhu (Temp)
        LinearLayout cardTemp = createCardLayout();
        cardTemp.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cardTemp.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout contentTemp = new LinearLayout(this);
        contentTemp.setOrientation(LinearLayout.HORIZONTAL);
        contentTemp.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badgeTemp = createMetricIconBadge(R.drawable.ic_metric_temp,
                mTokens.isDark ? Color.parseColor("#15273C") : Color.parseColor("#E0F2FE"),
                Color.parseColor("#38BDF8"));
        contentTemp.addView(badgeTemp);

        LinearLayout textColTemp = new LinearLayout(this);
        textColTemp.setOrientation(LinearLayout.VERTICAL);
        textColTemp.setPadding(dp(12), 0, 0, 0);

        TextView tLabel = new TextView(this);
        tLabel.setText(R.string.metric_temperature);
        tLabel.setTextColor(mTokens.textSecondary);
        tLabel.setTextSize(12);
        textColTemp.addView(tLabel);

        mTvTemp = new TextView(this);
        mTvTemp.setText("-- °C");
        mTvTemp.setTextColor(mTokens.textPrimary);
        mTvTemp.setTextSize(18);
        mTvTemp.setTypeface(null, Typeface.BOLD);
        // Fixed width: a WRAP_CONTENT value that changes every second forces a
        // full re-layout of the ScrollView content on each tick. MATCH_PARENT
        // keeps the text left-aligned and identical, but setText() then only
        // invalidates instead of re-measuring.
        mTvTemp.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        textColTemp.addView(mTvTemp);

        mTvTempStatus = new TextView(this);
        mTvTempStatus.setText(R.string.temp_status_normal);
        mTvTempStatus.setTextColor(mTokens.accentGreen);
        mTvTempStatus.setTextSize(11);
        mTvTempStatus.setTypeface(null, Typeface.BOLD);
        mTvTempStatus.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        textColTemp.addView(mTvTempStatus);

        contentTemp.addView(textColTemp);
        cardTemp.addView(contentTemp);
        row1.addView(cardTemp);

        View spacer1 = new View(this);
        spacer1.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        row1.addView(spacer1);

        // Card 2: Daya Pengisian (Power)
        LinearLayout cardPower = createCardLayout();
        cardPower.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cardPower.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout contentPower = new LinearLayout(this);
        contentPower.setOrientation(LinearLayout.HORIZONTAL);
        contentPower.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badgePower = createMetricIconBadge(R.drawable.ic_metric_power,
                mTokens.isDark ? Color.parseColor("#332711") : Color.parseColor("#FEF3C7"),
                Color.parseColor("#FBBF24"));
        contentPower.addView(badgePower);

        LinearLayout textColPower = new LinearLayout(this);
        textColPower.setOrientation(LinearLayout.VERTICAL);
        textColPower.setPadding(dp(12), 0, 0, 0);

        TextView pLabel = new TextView(this);
        pLabel.setText(R.string.metric_charging_power);
        pLabel.setTextColor(mTokens.textSecondary);
        pLabel.setTextSize(12);
        textColPower.addView(pLabel);

        mTvPower = new TextView(this);
        mTvPower.setText("-- W");
        mTvPower.setTextColor(mTokens.textPrimary);
        mTvPower.setTextSize(18);
        mTvPower.setTypeface(null, Typeface.BOLD);
        // Fixed width (see mTvTemp): avoids a re-layout on every 1s tick.
        mTvPower.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        textColPower.addView(mTvPower);

        mTvPowerStatus = new TextView(this);
        mTvPowerStatus.setText(R.string.power_status_discharging);
        mTvPowerStatus.setTextColor(mTokens.accentGreen);
        mTvPowerStatus.setTextSize(11);
        mTvPowerStatus.setTypeface(null, Typeface.BOLD);
        mTvPowerStatus.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        textColPower.addView(mTvPowerStatus);

        contentPower.addView(textColPower);
        cardPower.addView(contentPower);
        row1.addView(cardPower);
        parent.addView(row1);

        addSpacing(parent, dp(10));

        // Row 2: Voltage & Current
        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);

        // Card 3: Tegangan (Voltage)
        LinearLayout cardVolt = createCardLayout();
        cardVolt.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cardVolt.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout contentVolt = new LinearLayout(this);
        contentVolt.setOrientation(LinearLayout.HORIZONTAL);
        contentVolt.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badgeVolt = createMetricIconBadge(R.drawable.ic_metric_voltage,
                mTokens.isDark ? Color.parseColor("#26173B") : Color.parseColor("#F3E8FF"),
                Color.parseColor("#C084FC"));
        contentVolt.addView(badgeVolt);

        LinearLayout textColVolt = new LinearLayout(this);
        textColVolt.setOrientation(LinearLayout.VERTICAL);
        textColVolt.setPadding(dp(12), 0, 0, 0);

        TextView vLabel = new TextView(this);
        vLabel.setText(R.string.metric_voltage);
        vLabel.setTextColor(mTokens.textSecondary);
        vLabel.setTextSize(12);
        textColVolt.addView(vLabel);

        mTvVoltage = new TextView(this);
        mTvVoltage.setText("-- V");
        mTvVoltage.setTextColor(mTokens.textPrimary);
        mTvVoltage.setTextSize(18);
        mTvVoltage.setTypeface(null, Typeface.BOLD);
        // Fixed width (see mTvTemp): avoids a re-layout on every 1s tick.
        mTvVoltage.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        textColVolt.addView(mTvVoltage);

        TextView vStatus = new TextView(this);
        vStatus.setText(R.string.status_active);
        vStatus.setTextColor(mTokens.textSecondary);
        vStatus.setTextSize(11);
        textColVolt.addView(vStatus);

        contentVolt.addView(textColVolt);
        cardVolt.addView(contentVolt);
        row2.addView(cardVolt);

        View spacer2 = new View(this);
        spacer2.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        row2.addView(spacer2);

        // Card 4: Arus (Current)
        LinearLayout cardCurr = createCardLayout();
        cardCurr.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        cardCurr.setPadding(dp(14), dp(14), dp(14), dp(14));

        LinearLayout contentCurr = new LinearLayout(this);
        contentCurr.setOrientation(LinearLayout.HORIZONTAL);
        contentCurr.setGravity(Gravity.CENTER_VERTICAL);

        FrameLayout badgeCurr = createMetricIconBadge(R.drawable.ic_metric_current,
                mTokens.isDark ? Color.parseColor("#142B1A") : Color.parseColor("#DCFCE7"),
                Color.parseColor("#4ADE80"));
        contentCurr.addView(badgeCurr);

        LinearLayout textColCurr = new LinearLayout(this);
        textColCurr.setOrientation(LinearLayout.VERTICAL);
        textColCurr.setPadding(dp(12), 0, 0, 0);

        TextView cLabel = new TextView(this);
        cLabel.setText(R.string.metric_current);
        cLabel.setTextColor(mTokens.textSecondary);
        cLabel.setTextSize(12);
        textColCurr.addView(cLabel);

        mTvCurrent = new TextView(this);
        mTvCurrent.setText("-- mA");
        mTvCurrent.setTextColor(mTokens.textPrimary);
        mTvCurrent.setTextSize(18);
        mTvCurrent.setTypeface(null, Typeface.BOLD);
        // Fixed width (see mTvTemp): avoids a re-layout on every 1s tick.
        mTvCurrent.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        textColCurr.addView(mTvCurrent);

        TextView cStatus = new TextView(this);
        cStatus.setText(R.string.status_active);
        cStatus.setTextColor(mTokens.textSecondary);
        cStatus.setTextSize(11);
        textColCurr.addView(cStatus);

        contentCurr.addView(textColCurr);
        cardCurr.addView(contentCurr);
        row2.addView(cardCurr);
        parent.addView(row2);
    }

    private FrameLayout createMetricIconBadge(int iconRes, int bgColor, int tintColor) {
        FrameLayout badge = new FrameLayout(this);
        int size = dp(42);
        badge.setLayoutParams(new LinearLayout.LayoutParams(size, size));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        bg.setColor(bgColor);
        badge.setBackground(bg);

        ImageView iv = new ImageView(this);
        iv.setImageResource(iconRes);
        iv.setColorFilter(tintColor);
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(22), dp(22));
        ivLp.gravity = Gravity.CENTER;
        iv.setLayoutParams(ivLp);
        badge.addView(iv);

        return badge;
    }

    private void buildDashboardContent() {
        buildHealthCard(mMainContentContainer);
        buildLiveMetricsGrid(mMainContentContainer);
        buildMainMenuSection(mMainContentContainer);
    }

    private void buildMainMenuSection(LinearLayout parent) {
        TextView sectionTitle = new TextView(this);
        sectionTitle.setText(R.string.main_menu_title);
        sectionTitle.setTextColor(mTokens.textSecondary);
        sectionTitle.setTextSize(13);
        sectionTitle.setPadding(dp(4), dp(20), 0, dp(8));
        parent.addView(sectionTitle);

        LinearLayout card = createCardLayout();
        card.setOrientation(LinearLayout.VERTICAL);

        class MenuItem {
            final int menuId;
            final int descId;
            final int iconRes;
            final int badgeColor;

            MenuItem(int menuId, int descId, int iconRes, int badgeColor) {
                this.menuId = menuId;
                this.descId = descId;
                this.iconRes = iconRes;
                this.badgeColor = badgeColor;
            }
        }

        MenuItem[] menus = {
                new MenuItem(R.string.menu_overview, R.string.menu_overview_desc, R.drawable.ic_menu_overview, Color.parseColor("#16A34A")),
                new MenuItem(R.string.menu_charging_history, R.string.menu_charging_history_desc, R.drawable.ic_menu_charging, Color.parseColor("#7C3AED")),
                new MenuItem(R.string.menu_consumption_analysis, R.string.menu_consumption_analysis_desc, R.drawable.ic_menu_consumption, Color.parseColor("#2563EB")),
                new MenuItem(R.string.menu_health_degradation, R.string.menu_health_degradation_desc, R.drawable.ic_menu_health, Color.parseColor("#DC2626")),
                new MenuItem(R.string.menu_thermal_analysis, R.string.menu_thermal_analysis_desc, R.drawable.ic_menu_thermal, Color.parseColor("#EA580C")),
                new MenuItem(R.string.menu_battery_diagnostics, R.string.menu_battery_diagnostics_desc, R.drawable.ic_menu_diagnostics, Color.parseColor("#059669")),
                new MenuItem(R.string.menu_data_export, R.string.menu_data_export_desc, R.drawable.ic_menu_export, Color.parseColor("#0284C7"))
        };

        for (int i = 0; i < menus.length; i++) {
            final MenuItem mi = menus[i];
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(dp(16), dp(12), dp(16), dp(12));
            item.setClickable(true);
            item.setOnClickListener(v -> openSubpage(mi.menuId));

            FrameLayout badge = new FrameLayout(this);
            int badgeSize = dp(44);
            badge.setLayoutParams(new LinearLayout.LayoutParams(badgeSize, badgeSize));

            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(dp(13));
            badgeBg.setColor(mi.badgeColor);
            badge.setBackground(badgeBg);

            ImageView iv = new ImageView(this);
            iv.setImageResource(mi.iconRes);
            iv.setColorFilter(Color.WHITE);
            FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(dp(26), dp(26));
            ivLp.gravity = Gravity.CENTER;
            iv.setLayoutParams(ivLp);
            badge.addView(iv);
            item.addView(badge);

            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams textColLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            textColLp.setMargins(dp(14), 0, dp(10), 0);
            textCol.setLayoutParams(textColLp);

            TextView label = new TextView(this);
            label.setText(mi.menuId);
            label.setTextColor(mTokens.textPrimary);
            label.setTextSize(15);
            label.setTypeface(null, Typeface.BOLD);
            textCol.addView(label);

            TextView subLabel = new TextView(this);
            subLabel.setText(mi.descId);
            subLabel.setTextColor(mTokens.textSecondary);
            subLabel.setTextSize(12);
            subLabel.setPadding(0, dp(2), 0, 0);
            textCol.addView(subLabel);

            item.addView(textCol);

            TextView arrow = new TextView(this);
            arrow.setText("›");
            arrow.setTextColor(mTokens.textTertiary);
            arrow.setTextSize(20);
            item.addView(arrow);

            card.addView(item);

            if (i < menus.length - 1) {
                View divider = new View(this);
                divider.setBackgroundColor(mTokens.divider);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
                lp.setMargins(dp(72), 0, dp(16), 0);
                divider.setLayoutParams(lp);
                card.addView(divider);
            }
        }

        parent.addView(card);
    }

    private void restoreScrollOnLayout(final ScrollView sv, final int y) {
        sv.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                sv.getViewTreeObserver().removeOnPreDrawListener(this);
                sv.scrollTo(0, y);
                return true;
            }
        });
    }

    private void openSubpage(int menuId) {
        openSubpage(menuId, 0);
    }

    private void openSubpage(int menuId, int restoreScrollY) {
        mInSubpage = true;
        mCurrentSubpageId = menuId;
        mLiveSubpageViews.clear();
        mActiveSubpageChart = null;
        mActiveChartReloadRunnable = null;
        resetSubpageScrollState();

        if (mIvBackArrow != null) {
            mIvBackArrow.setVisibility(View.VISIBLE);
        }
        if (mIvSettings != null) {
            mIvSettings.setVisibility(View.GONE);
        }

        mMainScrollView.setVisibility(View.GONE);
        mSubpageContainer.removeAllViews();
        mSubpageContainer.setVisibility(View.VISIBLE);

        mTvHeaderTitle.setText(menuId);
        mTvHeaderSubtitle.setText(R.string.app_name);

        ScrollView subScroll = new ScrollView(this);
        subScroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        subScroll.setVerticalScrollBarEnabled(false);
        subScroll.setClipToPadding(false);
        // Track scrolling so the 1s telemetry tick can pause live chart redraws
        // while the user scrolls (400 ms of no scroll/touch = idle).
        subScroll.setOnScrollChangeListener((v, scrollX, scrollY, oldScrollX, oldScrollY) -> {
            mSubpageScrolling = true;
            mHandler.removeCallbacks(mSubpageScrollIdleRunnable);
            mHandler.postDelayed(mSubpageScrollIdleRunnable, 400);
        });
        subScroll.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                    || event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                mSubpageScrolling = true;
                mHandler.removeCallbacks(mSubpageScrollIdleRunnable);
                mHandler.postDelayed(mSubpageScrollIdleRunnable, 400);
            }
            return false;
        });

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(8), dp(16), mBottomSafeInset + dp(40));

        BatteryDataRepository.ComprehensiveBatteryData data = BatteryDataRepository.getInstance(this).getQuickNonBlockingBatteryData();

        scheduleBackgroundStatsUpdate();

        if (menuId == R.string.menu_overview) {
            buildOverviewPage(content, data);
        } else if (menuId == R.string.menu_charging_history) {
            buildChargingHistoryPage(content, data);
        } else if (menuId == R.string.menu_consumption_analysis) {
            buildConsumptionPage(content, data);
        } else if (menuId == R.string.menu_health_degradation) {
            buildHealthDegradationPage(content, data);
        } else if (menuId == R.string.menu_thermal_analysis) {
            buildThermalPage(content, data);
        } else if (menuId == R.string.menu_battery_diagnostics) {
            buildDiagnosticsPage(content, data);
        } else if (menuId == R.string.menu_data_export) {
            buildExportPage(content, data);
        } else if (menuId == R.string.menu_settings) {
            buildSettingsPage(content, data);
        }

        subScroll.addView(content);
        mSubpageContainer.addView(subScroll);
        if (restoreScrollY > 0) {
            restoreScrollOnLayout(subScroll, restoreScrollY);
        }
    }

    private void scheduleBackgroundStatsUpdate() {
        sBgExecutor.execute(() -> {
            try {
                long now = System.currentTimeMillis();
                long startOfDay = getStartOfDayTimestamp();
                BatteryDatabase db = BatteryDatabase.getInstance(DashboardActivity.this);
                double drain = db.getRecentDrainRatePerHour(3 * 3600 * 1000L);
                if (drain <= 0) {
                    drain = db.getRecentDrainRatePerHour(12 * 3600 * 1000L);
                }
                mCachedDrainPerHour = drain;
                mCachedDailyDrain = db.getDailyDrainRate(now - 7 * 86400 * 1000L);
                mCachedAvgChargingPower = db.getAverageChargingPower(startOfDay);
                mCachedChargesToday = BatteryMonitorEngine.getInstance(DashboardActivity.this).getChargesToday();
                mCachedLastSnapshotTs = db.getLastSnapshotTimestamp();
                mCachedDbSize = db.getDatabaseSize(DashboardActivity.this);
                mCachedDbCount = db.getTotalSnapshotCount();
                final BatteryDataRepository.ComprehensiveBatteryData cur =
                        BatteryDataRepository.getInstance(DashboardActivity.this).getBatteryData();

                mHandler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        if (cur != null && mInSubpage) {
                            updateActiveSubpageLive(cur);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        });
    }

    // --- Subpage 1: Battery Overview ---
    private void buildOverviewPage(LinearLayout parent, BatteryDataRepository.ComprehensiveBatteryData data) {
        addSectionHeader(parent, getString(R.string.menu_overview));
        LinearLayout card1 = createCardLayout();
        addLiveDetailRow(card1, "overview_level", getString(R.string.overview_battery_level), data.level.toString());
        addLiveDetailRow(card1, "overview_health", getString(R.string.battery_health_card_title), data.healthPercentage.toString() + " (" + data.healthRating.value + ")");
        addLiveDetailRow(card1, "overview_sys_health", getString(R.string.overview_sys_health), (data.systemHealth != null && data.systemHealth.isValid()) ? getString(R.string.overview_calibrated, data.systemHealth.toString()) : getString(R.string.status_unavailable));
        addLiveDetailRow(card1, "overview_bms_soh", getString(R.string.overview_bms_soh), (data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid()) ? getString(R.string.overview_bms_sensor, data.hardwareBmsSoh.toString()) : getString(R.string.status_unavailable));
        addLiveDetailRow(card1, "overview_coulomb_ratio", getString(R.string.overview_capacity_retention), (data.capacityHealthRatio != null && data.capacityHealthRatio.isValid()) ? String.format(Locale.US, getString(R.string.overview_fcc_ratio), data.capacityHealthRatio.value) : getString(R.string.status_unavailable));
        addLiveDetailRow(card1, "overview_status", getString(R.string.overview_battery_status), data.status.value);
        addLiveDetailRow(card1, "overview_plug", getString(R.string.overview_power_source), data.plugType.value);
        addLiveDetailRow(card1, "overview_temp", getString(R.string.metric_temperature), String.format(Locale.US, "%.1f °C", data.temperature.value));
        addLiveDetailRow(card1, "overview_volt", getString(R.string.metric_voltage), String.format(Locale.US, "%.3f V", data.voltage.value));
        addLiveDetailRow(card1, "overview_curr", getString(R.string.metric_current), formatSigned(data.currentNow.value, isBatteryCharging(data), "%.1f mA", 1.0));
        addLiveDetailRow(card1, "overview_power", getString(R.string.metric_charging_power), formatSigned(data.chargingPower.value, isBatteryCharging(data), "%.2f W", 0.01));
        parent.addView(card1);

        addSectionHeader(parent, getString(R.string.section_battery_capacity));
        LinearLayout card2 = createCardLayout();
        addLiveDetailRow(card2, "overview_design", getString(R.string.overview_design_capacity), data.designCapacity.toString());
        addLiveDetailRow(card2, "overview_full", getString(R.string.overview_estimated_capacity), data.estimatedFullCapacity.toString());
        addLiveDetailRow(card2, "overview_remain", getString(R.string.overview_remaining_capacity), data.remainingCapacity.toString());
        addLiveDetailRow(card2, "overview_loss", getString(R.string.overview_capacity_loss), data.capacityLoss.toString());
        parent.addView(card2);

        addSectionHeader(parent, getString(R.string.section_hardware_info));
        LinearLayout card3 = createCardLayout();
        addLiveDetailRow(card3, "overview_tech", getString(R.string.overview_technology), data.technology.value);
        addLiveDetailRow(card3, "overview_mfr", getString(R.string.overview_manufacturer), "Xiaomi / Sunwoda / ATL");
        addLiveDetailRow(card3, "overview_model", getString(R.string.overview_battery_model), data.modelName.value);
        addLiveDetailRow(card3, "overview_sn", getString(R.string.overview_serial), data.serialNumber.value);
        addLiveDetailRow(card3, "overview_cycles", getString(R.string.overview_cycle_count), data.cycleCount.toString());
        parent.addView(card3);

        addSectionHeader(parent, getString(R.string.section_telemetry_sources));
        LinearLayout card4 = createCardLayout();
        addDetailRow(card4, getString(R.string.overview_primary_source), data.healthPercentage.source);
        addDetailRow(card4, getString(R.string.overview_calc_method), data.healthPercentage.calculationMethod);
        addDetailRow(card4, getString(R.string.overview_fuel_gauge), "TI BQ28Z610 1-2S Impedance Track™");
        addDetailRow(card4, getString(R.string.overview_anti_aging), getString(R.string.status_active) + " (Monotonic Decay Enforced)");
        addDetailRow(card4, getString(R.string.overview_data_arch), "Dual Telemetry (System + Hardware BMS)");
        parent.addView(card4);
    }

    // --- Subpage 2: Charging History ---
    private void buildChargingHistoryPage(LinearLayout parent, BatteryDataRepository.ComprehensiveBatteryData data) {
        int chargesToday = mCachedChargesToday;

        LinearLayout rowKpi = new LinearLayout(this);
        rowKpi.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout card1 = createCardLayout();
        card1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card1.setPadding(dp(14), dp(12), dp(14), dp(12));
        addLiveKpiText(card1, "chg_sessions_today", getString(R.string.charge_history_sessions_today), String.valueOf(chargesToday), mTokens.accentGreen);
        rowKpi.addView(card1);

        View sp1 = new View(this);
        sp1.setLayoutParams(new LinearLayout.LayoutParams(dp(10), 1));
        rowKpi.addView(sp1);

        double avgPower = mCachedAvgChargingPower;
        String avgSpeedStr;
        if (isBatteryCharging(data) && data.chargingPower.isValid() && data.chargingPower.value > 0) {
            avgSpeedStr = String.format(Locale.US, "%.1f W " + getString(R.string.label_active_inline), data.chargingPower.value);
        } else if (avgPower > 0) {
            avgSpeedStr = String.format(Locale.US, "%.1f W", avgPower);
        } else {
            avgSpeedStr = "0.0 W";
        }

        LinearLayout card2 = createCardLayout();
        card2.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card2.setPadding(dp(14), dp(12), dp(14), dp(12));
        addLiveKpiText(card2, "chg_avg_speed", getString(R.string.charge_history_avg_speed), avgSpeedStr, mTokens.accentBlue);
        rowKpi.addView(card2);
        parent.addView(rowKpi);

        // Charging Power & Thermal Curve
        addSectionHeader(parent, getString(R.string.section_charging_curve));
        LinearLayout chartCard = createCardLayout();
        chartCard.setPadding(dp(12), dp(16), dp(12), dp(16));

        String[] labels = {
                getString(R.string.time_range_30m),
                getString(R.string.time_range_1h),
                getString(R.string.time_range_3h),
                getString(R.string.time_range_6h),
                getString(R.string.time_range_12h),
                getString(R.string.time_range_20h),
                getString(R.string.time_range_24h)
        };
        long[] ranges = {
                30 * 60 * 1000L, 3600 * 1000L, 3 * 3600 * 1000L, 6 * 3600 * 1000L,
                12 * 3600 * 1000L, 20 * 3600 * 1000L, 24 * 3600 * 1000L
        };

        BatteryChartView chart = new BatteryChartView(this);
        chart.setTheme(mTokens.isDark);
        chart.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(195)));
        chart.setChartMode(BatteryChartView.ChartMode.CHARGING_CURVE);

        Runnable loadChargingData = () -> {
            long now = System.currentTimeMillis();
            long range = mChargingRangeMs;
            sBgExecutor.execute(() -> {
                BatteryDataRepository.ComprehensiveBatteryData curData =
                        BatteryDataRepository.getInstance(DashboardActivity.this).getBatteryData();
                List<BatteryDatabase.SnapshotRecord> snaps =
                        BatteryDatabase.getInstance(DashboardActivity.this).getSnapshots(now - range, now, 140);
                List<BatteryChartView.ChartPoint> curvePoints = new ArrayList<>();
                for (BatteryDatabase.SnapshotRecord s : snaps) {
                    float watt = (float) Math.max(0.0, s.power);
                    float temp = (float) s.temp;
                    curvePoints.add(new BatteryChartView.ChartPoint(s.timestamp, watt, temp, false, s.isCharging));
                }
                if (curData != null && curData.chargingPower.isValid()) {
                    float watt = (float) Math.max(0.0, curData.chargingPower.value != null ? curData.chargingPower.value : 0.0);
                    float temp = (float) (curData.temperature.isValid() && curData.temperature.value != null ? curData.temperature.value : 30.0);
                    if (curvePoints.isEmpty() || (now - curvePoints.get(curvePoints.size() - 1).timestamp) >= 1000L) {
                        curvePoints.add(new BatteryChartView.ChartPoint(now, watt, temp, false, isBatteryCharging(curData)));
                    }
                }
                mHandler.post(() -> {
                    if (mCurrentSubpageId == R.string.menu_charging_history && mActiveSubpageChart == chart) {
                        chart.setTimeRange(now - range, now);
                        chart.setData(curvePoints);
                    }
                });
            });
        };
        mActiveChartReloadRunnable = loadChargingData;

        int defIdx = findRangeIndex(ranges, mChargingRangeMs, 1);
        View selector = createTimeRangeSelector(labels, ranges, defIdx, rangeMs -> {
            mChargingRangeMs = rangeMs;
            loadChargingData.run();
        });
        chartCard.addView(selector);

        loadChargingData.run();
        if (AppSettingsManager.getInstance(this).isShowChartLegend()) {
            chartCard.addView(createChartLegend(
                    new LegendItem(Color.parseColor("#0A84FF"), getString(R.string.legend_charging_power), false),
                    new LegendItem(Color.parseColor("#FF9F0A"), getString(R.string.legend_battery_temp), false)
            ));
        }
        chartCard.addView(chart);
        mActiveSubpageChart = chart;
        parent.addView(chartCard);

        addSectionHeader(parent, getString(R.string.section_recorded_sessions));
        LinearLayout sessionsContainer = new LinearLayout(this);
        sessionsContainer.setOrientation(LinearLayout.VERTICAL);
        parent.addView(sessionsContainer);

        sBgExecutor.execute(() -> {
            List<BatteryDatabase.ChargingSessionRecord> sessions =
                    BatteryDatabase.getInstance(DashboardActivity.this).getRecentChargingSessions(15);
            mHandler.post(() -> {
                if (mCurrentSubpageId != R.string.menu_charging_history) return;
                sessionsContainer.removeAllViews();
                if (sessions.isEmpty()) {
                    LinearLayout emptyCard = createCardLayout();
                    emptyCard.setPadding(dp(20), dp(24), dp(20), dp(24));
                    TextView tvEmpty = new TextView(DashboardActivity.this);
                    tvEmpty.setText(R.string.charging_no_sessions);
                    tvEmpty.setTextColor(mTokens.textSecondary);
                    tvEmpty.setGravity(Gravity.CENTER);
                    emptyCard.addView(tvEmpty);
                    sessionsContainer.addView(emptyCard);
                } else {
                    for (BatteryDatabase.ChargingSessionRecord s : sessions) {
                        LinearLayout sCard = createCardLayout();
                        sCard.setPadding(dp(16), dp(14), dp(16), dp(14));
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        lp.setMargins(0, 0, 0, dp(10));
                        sCard.setLayoutParams(lp);

                        addDetailRow(sCard, getString(R.string.session_date), s.date);
                        addDetailRow(sCard, getString(R.string.session_battery_range), s.startLevel + "% → " + s.endLevel + "% (+" + (s.endLevel - s.startLevel) + "%)");
                        addDetailRow(sCard, getString(R.string.session_duration), getString(R.string.duration_mins, s.durationMs / 60000));
                        addDetailRow(sCard, getString(R.string.session_classification), s.chargeType);
                        addDetailRow(sCard, getString(R.string.session_peak_power), String.format(Locale.US, "%.1f W", s.maxPower));
                        addDetailRow(sCard, getString(R.string.session_energy_added), String.format(Locale.US, "%.2f Wh", s.energyAdded));

                        sessionsContainer.addView(sCard);
                    }
                }
            });
        });
    }

    // --- Subpage 3: Consumption Analysis ---
    private void buildConsumptionPage(LinearLayout parent, BatteryDataRepository.ComprehensiveBatteryData data) {
        LinearLayout rowKpi = new LinearLayout(this);
        rowKpi.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout card1 = createCardLayout();
        card1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card1.setPadding(dp(12), dp(12), dp(12), dp(12));
        addLiveKpiText(card1, "consume_left", getString(R.string.usage_battery_left), data.level.toString(), mTokens.accentGreen);
        rowKpi.addView(card1);

        View sp1 = new View(this);
        sp1.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        rowKpi.addView(sp1);

        String estRemainStr;
        if (isBatteryCharging(data)) {
            estRemainStr = getString(R.string.status_charging);
        } else if (mCachedDrainPerHour > 0.5) {
            int remainingMins = (int) ((data.level.value / mCachedDrainPerHour) * 60);
            estRemainStr = getString(R.string.est_remaining_format, remainingMins / 60, remainingMins % 60);
        } else {
            int remainingMins = (int) (data.level.value * (14.0 * 60.0 / 100.0));
            estRemainStr = getString(R.string.est_remaining_format_approx, remainingMins / 60, remainingMins % 60);
        }

        LinearLayout card2 = createCardLayout();
        card2.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card2.setPadding(dp(12), dp(12), dp(12), dp(12));
        addLiveKpiText(card2, "consume_remain", getString(R.string.kpi_est_remaining), estRemainStr, mTokens.accentBlue);
        rowKpi.addView(card2);

        View sp2 = new View(this);
        sp2.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        rowKpi.addView(sp2);

        LinearLayout card3 = createCardLayout();
        card3.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card3.setPadding(dp(12), dp(12), dp(12), dp(12));
        String dailyDrainStr = mCachedDailyDrain > 0 ? String.format(Locale.getDefault(), getString(R.string.drain_rate_day_format), mCachedDailyDrain) : getString(R.string.not_available);
        addLiveKpiText(card3, "consume_daily", getString(R.string.usage_daily_average), dailyDrainStr, mTokens.accentOrange);
        rowKpi.addView(card3);
        parent.addView(rowKpi);

        // Battery Consumption Graph
        addSectionHeader(parent, getString(R.string.section_level_history_proj));
        LinearLayout chartCard = createCardLayout();
        chartCard.setPadding(dp(12), dp(16), dp(12), dp(16));

        String[] labels = {
                getString(R.string.time_range_30m),
                getString(R.string.time_range_1h),
                getString(R.string.time_range_3h),
                getString(R.string.time_range_6h),
                getString(R.string.time_range_12h),
                getString(R.string.time_range_20h),
                getString(R.string.time_range_24h),
                getString(R.string.time_range_7d)
        };
        long[] ranges = {
                30 * 60 * 1000L, 3600 * 1000L, 3 * 3600 * 1000L, 6 * 3600 * 1000L,
                12 * 3600 * 1000L, 20 * 3600 * 1000L, 24 * 3600 * 1000L, 7 * 86400 * 1000L
        };

        BatteryChartView chart = new BatteryChartView(this);
        chart.setTheme(mTokens.isDark);
        chart.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(205)));
        chart.setChartMode(BatteryChartView.ChartMode.CONSUMPTION_DRAIN);

        TextView tvProjNote = new TextView(this);
        tvProjNote.setTextColor(mTokens.textSecondary);
        tvProjNote.setTextSize(11);
        tvProjNote.setPadding(dp(4), 0, dp(4), dp(8));
        tvProjNote.setVisibility(View.GONE);

        Runnable loadConsumptionData = () -> {
            long now = System.currentTimeMillis();
            long range = mConsumptionRangeMs;
            boolean userWantsProj = AppSettingsManager.getInstance(DashboardActivity.this).isShowChartProjection();
            sBgExecutor.execute(() -> {
                BatteryDataRepository.ComprehensiveBatteryData curData =
                        BatteryDataRepository.getInstance(DashboardActivity.this).getBatteryData();
                boolean chargingNow = curData != null && isBatteryCharging(curData);

                double projRatePerHour = 0.0;
                if (userWantsProj && curData != null) {
                    double liveCurrentMa = (curData.currentNow != null && curData.currentNow.isValid() && curData.currentNow.value != null)
                            ? Math.abs(curData.currentNow.value) : 0.0;
                    double fullCapMah = (curData.estimatedFullCapacity != null && curData.estimatedFullCapacity.isValid() && curData.estimatedFullCapacity.value != null && curData.estimatedFullCapacity.value > 0)
                            ? curData.estimatedFullCapacity.value : 5000.0;
                    double liveRatePerHour = (liveCurrentMa / fullCapMah) * 100.0;

                    BatteryDatabase db = BatteryDatabase.getInstance(DashboardActivity.this);
                    if (chargingNow) {
                        double dbChargeRate = db.getRecentChargeRatePerHour(6 * 3600 * 1000L);
                        if (dbChargeRate > 1.0 && liveRatePerHour > 1.0) {
                            projRatePerHour = 0.5 * dbChargeRate + 0.5 * liveRatePerHour;
                        } else if (liveRatePerHour > 1.0) {
                            projRatePerHour = liveRatePerHour;
                        } else if (dbChargeRate > 1.0) {
                            projRatePerHour = dbChargeRate;
                        }
                    } else {
                        double dbDrainRate = mCachedDrainPerHour > 0 ? mCachedDrainPerHour
                                : db.getRecentDrainRatePerHour(24 * 3600 * 1000L);
                        if (dbDrainRate > 0.4 && liveRatePerHour > 0.4) {
                            projRatePerHour = 0.65 * dbDrainRate + 0.35 * liveRatePerHour;
                        } else if (dbDrainRate > 0.4) {
                            projRatePerHour = dbDrainRate;
                        } else if (liveRatePerHour > 0.4) {
                            projRatePerHour = liveRatePerHour;
                        }
                    }
                }

                boolean canProject = userWantsProj && projRatePerHour > 0.3 && curData != null && curData.level.isValid()
                        && ((chargingNow && curData.level.value < 100) || (!chargingNow && curData.level.value > 2));

                long projHorizon = canProject ? (range / 4L) : 0L;
                long histStart = now - (range - projHorizon);
                BatteryDatabase db = BatteryDatabase.getInstance(DashboardActivity.this);
                List<BatteryDatabase.SnapshotRecord> snaps = db.getSnapshots(histStart, now, 150);
                if (snaps.size() < 2) {
                    canProject = false;
                    projHorizon = 0L;
                    histStart = now - range;
                    snaps = db.getSnapshots(histStart, now, 150);
                }

                List<BatteryChartView.ChartPoint> drainPoints = new ArrayList<>();
                for (BatteryDatabase.SnapshotRecord s : snaps) {
                    drainPoints.add(new BatteryChartView.ChartPoint(s.timestamp, (float) s.level, s.isCharging));
                }

                if (curData != null && curData.level.isValid()) {
                    if (drainPoints.isEmpty() || (now - drainPoints.get(drainPoints.size() - 1).timestamp) >= 1000L) {
                        drainPoints.add(new BatteryChartView.ChartPoint(now, curData.level.value.floatValue(), chargingNow));
                    }
                }

                final boolean finalCanProject = canProject;
                final long finalProjHorizon = projHorizon;
                final long finalHistStart = histStart;
                final double finalProjRate = projRatePerHour;

                if (finalCanProject && finalProjHorizon > 0) {
                    float curLevel = curData.level.value.floatValue();
                    int steps = 4;
                    for (int i = 1; i <= steps; i++) {
                        long dtMs = (finalProjHorizon * i) / steps;
                        long t = now + dtMs;
                        double hoursAhead = dtMs / (3600.0 * 1000.0);
                        float projLevel;
                        if (chargingNow) {
                            projLevel = (float) Math.min(100.0, curLevel + hoursAhead * finalProjRate);
                        } else {
                            projLevel = (float) Math.max(0.0, curLevel - hoursAhead * finalProjRate);
                        }
                        drainPoints.add(new BatteryChartView.ChartPoint(t, projLevel, 0f, true, chargingNow));
                    }
                }

                mHandler.post(() -> {
                    if (mCurrentSubpageId == R.string.menu_consumption_analysis && mActiveSubpageChart == chart) {
                        if (finalCanProject && finalProjHorizon > 0) {
                            chart.setTimeRange(finalHistStart, now + finalProjHorizon);
                            tvProjNote.setVisibility(View.GONE);
                        } else {
                            chart.setTimeRange(now - range, now);
                            if (userWantsProj && (curData == null || !curData.level.isValid() || (chargingNow && curData.level.value < 100) || (!chargingNow && curData.level.value > 2))) {
                                tvProjNote.setText(R.string.proj_collecting_data);
                                tvProjNote.setVisibility(View.VISIBLE);
                            } else {
                                tvProjNote.setVisibility(View.GONE);
                            }
                        }
                        chart.setData(drainPoints);
                    }
                });
            });
        };
        mActiveChartReloadRunnable = loadConsumptionData;

        int defIdx = findRangeIndex(ranges, mConsumptionRangeMs, 6);
        View selector = createTimeRangeSelector(labels, ranges, defIdx, rangeMs -> {
            mConsumptionRangeMs = rangeMs;
            loadConsumptionData.run();
        });
        chartCard.addView(selector);

        loadConsumptionData.run();
        if (AppSettingsManager.getInstance(this).isShowChartLegend()) {
            int projLegendColor = isBatteryCharging(data) ? Color.parseColor("#FF453A") : Color.parseColor("#30D158");
            chartCard.addView(createChartLegend(
                    new LegendItem(Color.parseColor("#30D158"), getString(R.string.legend_discharging), false),
                    new LegendItem(Color.parseColor("#FF453A"), getString(R.string.legend_charging), false),
                    new LegendItem(projLegendColor, getString(R.string.legend_projection), true)
            ));
        }
        chartCard.addView(tvProjNote);
        chartCard.addView(chart);
        mActiveSubpageChart = chart;
        parent.addView(chartCard);

        addSectionHeader(parent, getString(R.string.section_drain_diagnostics));
        LinearLayout alertCard = createCardLayout();
        alertCard.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView tvAlertTitle = new TextView(this);
        tvAlertTitle.setText(R.string.drain_status_optimal_title);
        tvAlertTitle.setTextColor(mTokens.accentGreen);
        tvAlertTitle.setTypeface(null, Typeface.BOLD);
        tvAlertTitle.setTextSize(14);
        alertCard.addView(tvAlertTitle);

        TextView tvAlertDesc = new TextView(this);
        tvAlertDesc.setText(R.string.drain_status_optimal_desc);
        tvAlertDesc.setTextColor(mTokens.textSecondary);
        tvAlertDesc.setTextSize(12);
        tvAlertDesc.setPadding(0, dp(4), 0, 0);
        alertCard.addView(tvAlertDesc);
        parent.addView(alertCard);

        addSectionHeader(parent, getString(R.string.section_discharge_rates));
        LinearLayout cardMetrics = createCardLayout();
        String drainRateStr = mCachedDrainPerHour > 0 ? String.format(Locale.US, getString(R.string.drain_rate_format), mCachedDrainPerHour) : getString(R.string.drain_collecting_data);
        addDetailRow(cardMetrics, getString(R.string.usage_screen_on_drain), drainRateStr);
        String estSotStr;
        if (mCachedDrainPerHour > 0.5) {
            double sotHours = (data.level.value != null ? data.level.value : 100) / mCachedDrainPerHour;
            estSotStr = String.format(Locale.US, getString(R.string.sot_hours_format), sotHours);
        } else {
            estSotStr = getString(R.string.drain_collecting_data);
        }
        addDetailRow(cardMetrics, getString(R.string.sot_estimate), estSotStr);
        parent.addView(cardMetrics);
    }

    // --- Subpage 4: Health & Degradation ---
    private void buildHealthDegradationPage(LinearLayout parent, BatteryDataRepository.ComprehensiveBatteryData data) {
        LinearLayout card = createCardLayout();
        card.setPadding(dp(20), dp(18), dp(20), dp(18));
        TextView tTitle = new TextView(this);
        tTitle.setText(R.string.section_health_assessment);
        tTitle.setTextColor(mTokens.textSecondary);
        tTitle.setTextSize(13);
        tTitle.setTypeface(null, Typeface.BOLD);
        card.addView(tTitle);

        TextView tVal = new TextView(this);
        tVal.setText(data.healthPercentage.toString() + " • " + data.healthRating.value);
        tVal.setTextColor(mTokens.accentGreen);
        tVal.setTextSize(26);
        tVal.setTypeface(null, Typeface.BOLD);
        tVal.setPadding(0, dp(6), 0, dp(6));
        // Fixed width: updated every second via setLiveText(), same reason
        // as addLiveDetailRow (WRAP_CONTENT + changing text = requestLayout).
        tVal.setLayoutParams(new LinearLayout.LayoutParams(
                fixedLiveValueWidth(tVal, tVal.getText().toString()),
                ViewGroup.LayoutParams.WRAP_CONTENT));
        mLiveSubpageViews.put("health_assessment_header", tVal);
        card.addView(tVal);

        TextView tDesc = new TextView(this);
        tDesc.setText(getString(R.string.health_coulomb_calc, data.estimatedFullCapacity.toString(), data.designCapacity.toString()));
        tDesc.setTextColor(mTokens.textSecondary);
        tDesc.setTextSize(12);
        mLiveSubpageViews.put("health_assessment_desc", tDesc);
        card.addView(tDesc);
        parent.addView(card);

        // Degradation Trend
        addSectionHeader(parent, getString(R.string.section_degradation_trend));
        LinearLayout chartCard = createCardLayout();
        chartCard.setPadding(dp(12), dp(16), dp(12), dp(16));

        String[] labels = {
                getString(R.string.time_range_24h),
                getString(R.string.time_range_7d),
                getString(R.string.time_range_30d),
                getString(R.string.time_range_90d)
        };
        long[] ranges = {24 * 3600 * 1000L, 7 * 86400 * 1000L, 30 * 86400 * 1000L, 90 * 86400 * 1000L};

        BatteryChartView chart = new BatteryChartView(this);
        chart.setTheme(mTokens.isDark);
        chart.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(190)));
        chart.setChartMode(BatteryChartView.ChartMode.HEALTH_TREND);

        Runnable loadHealthData = () -> {
            long now = System.currentTimeMillis();
            long range = mHealthRangeMs;
            sBgExecutor.execute(() -> {
                BatteryDataRepository.ComprehensiveBatteryData curData =
                        BatteryDataRepository.getInstance(DashboardActivity.this).getBatteryData();
                List<BatteryDatabase.HealthPoint> history =
                        BatteryDatabase.getInstance(DashboardActivity.this).getHealthHistory(now - range);
                List<BatteryChartView.ChartPoint> healthPoints = new ArrayList<>();
                for (BatteryDatabase.HealthPoint hp : history) {
                    healthPoints.add(new BatteryChartView.ChartPoint(hp.timestamp, (float) hp.healthPct));
                }
                if (curData != null && curData.healthPercentage.isValid()) {
                    if (healthPoints.isEmpty() || (now - healthPoints.get(healthPoints.size() - 1).timestamp) >= 1000L) {
                        healthPoints.add(new BatteryChartView.ChartPoint(now, curData.healthPercentage.value.floatValue()));
                    }
                }
                if (!healthPoints.isEmpty()) {
                    long firstTs = healthPoints.get(0).timestamp;
                    if (firstTs > (now - range + 60000L)) {
                        healthPoints.add(0, new BatteryChartView.ChartPoint(now - range, healthPoints.get(0).value1));
                    }
                }
                mHandler.post(() -> {
                    if (mCurrentSubpageId == R.string.menu_health_degradation && mActiveSubpageChart == chart) {
                        chart.setTimeRange(now - range, now);
                        chart.setData(healthPoints);
                    }
                });
            });
        };
        mActiveChartReloadRunnable = loadHealthData;

        int defIdx = findRangeIndex(ranges, mHealthRangeMs, 2);
        View selector = createTimeRangeSelector(labels, ranges, defIdx, rangeMs -> {
            mHealthRangeMs = rangeMs;
            loadHealthData.run();
        });
        chartCard.addView(selector);

        loadHealthData.run();
        if (AppSettingsManager.getInstance(this).isShowChartLegend()) {
            chartCard.addView(createChartLegend(
                    new LegendItem(Color.parseColor("#30D158"), getString(R.string.legend_health_pct), false)
            ));
        }
        chartCard.addView(chart);
        mActiveSubpageChart = chart;
        parent.addView(chartCard);

        addSectionHeader(parent, getString(R.string.section_aging_metrics));
        LinearLayout cardDetails = createCardLayout();
        addLiveDetailRow(cardDetails, "health_sys", getString(R.string.overview_sys_health), (data.systemHealth != null && data.systemHealth.isValid()) ? getString(R.string.overview_calibrated, data.systemHealth.toString()) : getString(R.string.status_unavailable));
        addLiveDetailRow(cardDetails, "health_bms", getString(R.string.overview_bms_soh), (data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid()) ? getString(R.string.overview_bms_sensor, data.hardwareBmsSoh.toString()) : getString(R.string.status_unavailable));
        addLiveDetailRow(cardDetails, "health_ratio", getString(R.string.overview_capacity_retention), (data.capacityHealthRatio != null && data.capacityHealthRatio.isValid()) ? String.format(Locale.US, getString(R.string.overview_fcc_ratio), data.capacityHealthRatio.value) : getString(R.string.status_unavailable));
        addLiveDetailRow(cardDetails, "health_design", getString(R.string.overview_design_capacity), data.designCapacity.toString());
        addLiveDetailRow(cardDetails, "health_full", getString(R.string.overview_estimated_capacity), data.estimatedFullCapacity.toString());
        addLiveDetailRow(cardDetails, "health_loss", getString(R.string.overview_capacity_loss), data.capacityLoss.toString());
        addLiveDetailRow(cardDetails, "health_cycles", getString(R.string.overview_cycle_count), data.cycleCount.toString());
        addDetailRow(cardDetails, getString(R.string.overview_anti_aging), getString(R.string.status_active));

        TextView tvRecalNote = new TextView(this);
        tvRecalNote.setText(R.string.health_recal_optimal);
        tvRecalNote.setTextColor(mTokens.textSecondary);
        tvRecalNote.setTextSize(12);
        tvRecalNote.setPadding(dp(18), dp(2), dp(18), dp(14));
        cardDetails.addView(tvRecalNote);

        parent.addView(cardDetails);
    }

    // --- Subpage 5: Thermal Analysis ---
    private void buildThermalPage(LinearLayout parent, BatteryDataRepository.ComprehensiveBatteryData data) {
        LinearLayout rowKpi = new LinearLayout(this);
        rowKpi.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout card1 = createCardLayout();
        card1.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card1.setPadding(dp(12), dp(12), dp(12), dp(12));
        addLiveKpiText(card1, "thermal_batt", getString(R.string.thermal_kpi_battery), String.format(Locale.US, "%.1f °C", data.temperature.value), mTokens.accentOrange);
        rowKpi.addView(card1);

        View sp1 = new View(this);
        sp1.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        rowKpi.addView(sp1);

        LinearLayout card2 = createCardLayout();
        card2.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card2.setPadding(dp(12), dp(12), dp(12), dp(12));
        addLiveKpiText(card2, "thermal_cpu", getString(R.string.thermal_kpi_cpu), String.format(Locale.US, "%.1f °C", data.cpuTemperature.value), mTokens.accentRed);
        rowKpi.addView(card2);

        View sp2 = new View(this);
        sp2.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
        rowKpi.addView(sp2);

        LinearLayout card3 = createCardLayout();
        card3.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card3.setPadding(dp(12), dp(12), dp(12), dp(12));
        addLiveKpiText(card3, "thermal_gpu", getString(R.string.thermal_kpi_gpu), String.format(Locale.US, "%.1f °C", data.gpuTemperature.value), mTokens.accentBlue);
        rowKpi.addView(card3);
        parent.addView(rowKpi);

        // Thermal Curve
        addSectionHeader(parent, getString(R.string.section_thermal_curve));
        LinearLayout chartCard = createCardLayout();
        chartCard.setPadding(dp(12), dp(16), dp(12), dp(16));

        String[] labels = {
                getString(R.string.time_range_30m),
                getString(R.string.time_range_1h),
                getString(R.string.time_range_3h),
                getString(R.string.time_range_6h),
                getString(R.string.time_range_12h),
                getString(R.string.time_range_24h)
        };
        long[] ranges = {
                30 * 60 * 1000L, 3600 * 1000L, 3 * 3600 * 1000L,
                6 * 3600 * 1000L, 12 * 3600 * 1000L, 24 * 3600 * 1000L
        };

        BatteryChartView chart = new BatteryChartView(this);
        chart.setTheme(mTokens.isDark);
        chart.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(195)));
        chart.setChartMode(BatteryChartView.ChartMode.THERMAL_ANALYSIS);

        Runnable loadThermalData = () -> {
            long now = System.currentTimeMillis();
            long range = mThermalRangeMs;
            sBgExecutor.execute(() -> {
                BatteryDataRepository.ComprehensiveBatteryData curData =
                        BatteryDataRepository.getInstance(DashboardActivity.this).getBatteryData();
                List<BatteryDatabase.SnapshotRecord> snaps =
                        BatteryDatabase.getInstance(DashboardActivity.this).getSnapshots(now - range, now, 140);
                List<BatteryChartView.ChartPoint> thermalPoints = new ArrayList<>();
                for (BatteryDatabase.SnapshotRecord s : snaps) {
                    thermalPoints.add(new BatteryChartView.ChartPoint(s.timestamp, (float) s.temp, (float) s.cpuTemp, false));
                }
                if (curData != null && curData.temperature.isValid()) {
                    float bT = curData.temperature.value != null ? curData.temperature.value.floatValue() : 0f;
                    float cT = (curData.cpuTemperature.isValid() && curData.cpuTemperature.value != null) ? curData.cpuTemperature.value.floatValue() : bT;
                    if (thermalPoints.isEmpty() || (now - thermalPoints.get(thermalPoints.size() - 1).timestamp) >= 1000L) {
                        thermalPoints.add(new BatteryChartView.ChartPoint(now, bT, cT, false));
                    }
                }
                mHandler.post(() -> {
                    if (mCurrentSubpageId == R.string.menu_thermal_analysis && mActiveSubpageChart == chart) {
                        chart.setTimeRange(now - range, now);
                        chart.setData(thermalPoints);
                    }
                });
            });
        };
        mActiveChartReloadRunnable = loadThermalData;

        int defIdx = findRangeIndex(ranges, mThermalRangeMs, 1);
        View selector = createTimeRangeSelector(labels, ranges, defIdx, rangeMs -> {
            mThermalRangeMs = rangeMs;
            loadThermalData.run();
        });
        chartCard.addView(selector);

        loadThermalData.run();
        if (AppSettingsManager.getInstance(this).isShowChartLegend()) {
            chartCard.addView(createChartLegend(
                    new LegendItem(Color.parseColor("#FF9F0A"), getString(R.string.legend_batt_temp), false),
                    new LegendItem(Color.parseColor("#FF453A"), getString(R.string.legend_cpu_temp), false)
            ));
        }
        chartCard.addView(chart);
        mActiveSubpageChart = chart;
        parent.addView(chartCard);

        addSectionHeader(parent, getString(R.string.section_thermal_behavior));
        LinearLayout alertCard = createCardLayout();
        alertCard.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView tvAlertTitle = new TextView(this);
        tvAlertTitle.setText(R.string.thermal_safe_title);
        tvAlertTitle.setTextColor(mTokens.accentGreen);
        tvAlertTitle.setTypeface(null, Typeface.BOLD);
        tvAlertTitle.setTextSize(14);
        alertCard.addView(tvAlertTitle);

        TextView tvAlertDesc = new TextView(this);
        tvAlertDesc.setText(R.string.thermal_safe_desc);
        tvAlertDesc.setTextColor(mTokens.textSecondary);
        tvAlertDesc.setTextSize(12);
        tvAlertDesc.setPadding(0, dp(4), 0, 0);
        alertCard.addView(tvAlertDesc);
        parent.addView(alertCard);

        LinearLayout cardDetails = createCardLayout();
        addDetailRow(cardDetails, getString(R.string.thermal_row_status), getString(R.string.thermal_normal));
        addDetailRow(cardDetails, getString(R.string.thermal_row_charge_limit), getString(R.string.thermal_row_charge_limit_val));
        addDetailRow(cardDetails, getString(R.string.thermal_row_protect), getString(R.string.thermal_row_protect_val));
        parent.addView(cardDetails);
    }

    // --- Subpage 6: Battery Diagnostics ---
    private void buildDiagnosticsPage(LinearLayout parent, BatteryDataRepository.ComprehensiveBatteryData data) {
        final LinearLayout diagHost = new LinearLayout(this);
        diagHost.setOrientation(LinearLayout.VERTICAL);
        parent.addView(diagHost);

        sBgExecutor.execute(() -> {
            final BatteryDiagnosticsEngine.FullDiagnosticResult diag =
                    BatteryDiagnosticsEngine.runDiagnostics(DashboardActivity.this);
            mHandler.post(() -> {
                if (mCurrentSubpageId == R.string.menu_battery_diagnostics && !isFinishing() && !isDestroyed()) {
                    diagHost.removeAllViews();
                    renderDiagnosticsResult(diagHost, diag);
                }
            });
        });
    }

    private void renderDiagnosticsResult(LinearLayout parent, BatteryDiagnosticsEngine.FullDiagnosticResult diag) {
        if (diag == null) return;

        LinearLayout cardSummary = createCardLayout();
        cardSummary.setPadding(dp(20), dp(18), dp(20), dp(18));
        TextView tTitle = new TextView(this);
        tTitle.setText(R.string.diag_header_score);
        tTitle.setTextColor(mTokens.textSecondary);
        tTitle.setTextSize(13);
        tTitle.setTypeface(null, Typeface.BOLD);
        cardSummary.addView(tTitle);

        LinearLayout scoreCard = new LinearLayout(this);
        scoreCard.setOrientation(LinearLayout.HORIZONTAL);
        scoreCard.setGravity(Gravity.CENTER_VERTICAL);
        scoreCard.setPadding(0, dp(4), 0, dp(4));

        TextView tvScore = new TextView(this);
        tvScore.setText(diag.overallScore + "/100");
        int scoreColor = diag.overallScore >= 80 ? mTokens.accentGreen :
                (diag.overallScore >= 60 ? mTokens.accentOrange : mTokens.accentRed);
        tvScore.setTextColor(scoreColor);
        tvScore.setTextSize(32);
        tvScore.setTypeface(null, Typeface.BOLD);
        scoreCard.addView(tvScore);

        TextView tvAssess = new TextView(this);
        tvAssess.setText(diag.overallAssessment);
        tvAssess.setTextColor(scoreColor);
        tvAssess.setTextSize(14);
        tvAssess.setTypeface(null, Typeface.BOLD);
        tvAssess.setPadding(dp(12), dp(4), dp(12), dp(4));

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dp(10));
        pillBg.setColor(mTokens.isDark ? Color.parseColor("#1C2C20") : Color.parseColor("#DCFCE7"));
        tvAssess.setBackground(pillBg);

        LinearLayout.LayoutParams assessLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        assessLp.setMargins(dp(14), 0, 0, 0);
        tvAssess.setLayoutParams(assessLp);
        scoreCard.addView(tvAssess);

        cardSummary.addView(scoreCard);

        TextView tDesc = new TextView(this);
        tDesc.setText(getString(R.string.diag_subtitle_tests, diag.testItems.size()));
        tDesc.setTextColor(mTokens.textSecondary);
        tDesc.setTextSize(12);
        cardSummary.addView(tDesc);
        parent.addView(cardSummary);

        addSectionHeader(parent, getString(R.string.section_diag_results));
        for (BatteryDiagnosticsEngine.DiagnosticItem item : diag.testItems) {
            LinearLayout tCard = createCardLayout();
            tCard.setPadding(dp(18), dp(14), dp(18), dp(14));
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) tCard.getLayoutParams();
            lp.setMargins(0, 0, 0, dp(10));

            LinearLayout headerRow = new LinearLayout(this);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView tvName = new TextView(this);
            tvName.setText(item.title);
            tvName.setTextColor(mTokens.textPrimary);
            tvName.setTextSize(15);
            tvName.setTypeface(null, Typeface.BOLD);
            tvName.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            headerRow.addView(tvName);

            TextView tvStatus = new TextView(this);
            tvStatus.setText(item.status);
            int statusColor = "PASS".equals(item.status) ? mTokens.accentGreen :
                    ("WARNING".equals(item.status) ? mTokens.accentOrange : mTokens.textSecondary);
            tvStatus.setTextColor(statusColor);
            tvStatus.setTextSize(14);
            tvStatus.setTypeface(null, Typeface.BOLD);
            headerRow.addView(tvStatus);
            tCard.addView(headerRow);

            addDetailRow(tCard, getString(R.string.diag_row_measured), item.actualValue);
            addDetailRow(tCard, getString(R.string.diag_row_reference), item.referenceValue);

            TextView tvExpl = new TextView(this);
            tvExpl.setText(item.explanation);
            tvExpl.setTextColor(mTokens.textSecondary);
            tvExpl.setTextSize(12);
            tvExpl.setPadding(0, dp(6), 0, 0);
            tCard.addView(tvExpl);

            parent.addView(tCard);
        }
    }

    // --- Subpage 7: Data Export ---
    private void buildExportPage(LinearLayout parent, BatteryDataRepository.ComprehensiveBatteryData data) {
        addSectionHeader(parent, getString(R.string.section_export_formats));
        LinearLayout card = createCardLayout();
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView btnCsv = createButton(getString(R.string.btn_export_csv));
        btnCsv.setOnClickListener(v -> sBgExecutor.execute(() -> {
            try {
                File f = DataExportManager.exportSummaryToCsv(DashboardActivity.this);
                mHandler.post(() -> Toast.makeText(DashboardActivity.this, getString(R.string.toast_saved, f.getName()), Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                mHandler.post(() -> Toast.makeText(DashboardActivity.this, getString(R.string.toast_export_error, e.getMessage()), Toast.LENGTH_SHORT).show());
            }
        }));
        card.addView(btnCsv);
        addSpacing(card, dp(12));

        TextView btnJson = createSecondaryButton(getString(R.string.btn_export_json));
        btnJson.setOnClickListener(v -> sBgExecutor.execute(() -> {
            try {
                File f = DataExportManager.exportSummaryToJson(DashboardActivity.this);
                mHandler.post(() -> Toast.makeText(DashboardActivity.this, getString(R.string.toast_saved, f.getName()), Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                mHandler.post(() -> Toast.makeText(DashboardActivity.this, getString(R.string.toast_export_error, e.getMessage()), Toast.LENGTH_SHORT).show());
            }
        }));
        card.addView(btnJson);
        addSpacing(card, dp(12));

        TextView btnTxt = createSecondaryButton(getString(R.string.btn_export_diag_txt));
        btnTxt.setOnClickListener(v -> sBgExecutor.execute(() -> {
            try {
                File f = DataExportManager.exportDiagnosticsTxt(DashboardActivity.this);
                mHandler.post(() -> Toast.makeText(DashboardActivity.this, getString(R.string.toast_saved, f.getName()), Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                mHandler.post(() -> Toast.makeText(DashboardActivity.this, getString(R.string.toast_export_error, e.getMessage()), Toast.LENGTH_SHORT).show());
            }
        }));
        card.addView(btnTxt);
        addSpacing(card, dp(12));

        TextView btnSessionsCsv = createSecondaryButton(getString(R.string.btn_export_sessions_csv));
        btnSessionsCsv.setOnClickListener(v -> sBgExecutor.execute(() -> {
            try {
                File f = DataExportManager.exportChargingHistoryCsv(DashboardActivity.this);
                mHandler.post(() -> Toast.makeText(DashboardActivity.this, getString(R.string.toast_saved, f.getName()), Toast.LENGTH_LONG).show());
            } catch (Exception e) {
                mHandler.post(() -> Toast.makeText(DashboardActivity.this, getString(R.string.toast_export_error, e.getMessage()), Toast.LENGTH_SHORT).show());
            }
        }));
        card.addView(btnSessionsCsv);
        parent.addView(card);

        addSectionHeader(parent, getString(R.string.section_db_mgmt));
        LinearLayout dbCard = createCardLayout();
        long dbSize = mCachedDbSize;
        addDetailRow(dbCard, getString(R.string.db_size_label), (dbSize > 0 ? (dbSize / 1024) + " KB" : "Nominal (< 100 KB)"));
        addDetailRow(dbCard, getString(R.string.db_persistence_label), "SQLite3 WAL Mode");
        addDetailRow(dbCard, getString(R.string.db_retention_label), getString(R.string.db_retention_val));
        parent.addView(dbCard);
    }

    // --- Subpage 8: Settings ---
    private void buildSettingsPage(LinearLayout parent, BatteryDataRepository.ComprehensiveBatteryData data) {
        AppSettingsManager prefs = AppSettingsManager.getInstance(this);

        // 1. Notification Settings
        addSectionHeader(parent, getString(R.string.settings_notif_section));
        LinearLayout notifCard = createCardLayout();
        notifCard.setPadding(0, dp(6), 0, dp(10));

        Switch[] fieldSwitches = new Switch[7];
        Runnable syncNotifNow = () -> {
            boolean forcedPct = prefs.ensureAtLeastOneNotifFieldEnabled();
            if (forcedPct && fieldSwitches[0] != null && !fieldSwitches[0].isChecked()) {
                fieldSwitches[0].setChecked(true);
                Toast.makeText(this, R.string.settings_toast_min_one_field, Toast.LENGTH_SHORT).show();
            }
            if (prefs.isLiveNotificationEnabled()) {
                BatteryTelemetryService.startServiceSafely(this);
                BatteryTelemetryService.updateLiveNotificationNow(this, null, true);
            } else {
                BatteryTelemetryService.stopLiveNotificationService(this);
            }
        };

        addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_enable_title),
                getString(R.string.settings_notif_enable_desc),
                prefs.isLiveNotificationEnabled(),
                (sw, isChecked) -> {
                    prefs.setLiveNotificationEnabled(isChecked);
                    syncNotifNow.run();
                });

        addSettingDivider(notifCard);

        fieldSwitches[0] = addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_pct_title),
                getString(R.string.settings_notif_pct_desc),
                prefs.isNotifShowPercent(),
                (sw, isChecked) -> {
                    prefs.setNotifShowPercent(isChecked);
                    syncNotifNow.run();
                });

        fieldSwitches[1] = addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_mah_title),
                getString(R.string.settings_notif_mah_desc),
                prefs.isNotifShowMah(),
                (sw, isChecked) -> {
                    prefs.setNotifShowMah(isChecked);
                    syncNotifNow.run();
                });

        fieldSwitches[2] = addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_current_title),
                getString(R.string.settings_notif_current_desc),
                prefs.isNotifShowCurrent(),
                (sw, isChecked) -> {
                    prefs.setNotifShowCurrent(isChecked);
                    syncNotifNow.run();
                });

        fieldSwitches[3] = addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_power_title),
                getString(R.string.settings_notif_power_desc),
                prefs.isNotifShowPower(),
                (sw, isChecked) -> {
                    prefs.setNotifShowPower(isChecked);
                    syncNotifNow.run();
                });

        fieldSwitches[4] = addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_voltage_title),
                getString(R.string.settings_notif_voltage_desc),
                prefs.isNotifShowVoltage(),
                (sw, isChecked) -> {
                    prefs.setNotifShowVoltage(isChecked);
                    syncNotifNow.run();
                });

        fieldSwitches[5] = addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_temp_title),
                getString(R.string.settings_notif_temp_desc),
                prefs.isNotifShowTemp(),
                (sw, isChecked) -> {
                    prefs.setNotifShowTemp(isChecked);
                    syncNotifNow.run();
                });

        fieldSwitches[6] = addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_status_title),
                getString(R.string.settings_notif_status_desc),
                prefs.isNotifShowStatus(),
                (sw, isChecked) -> {
                    prefs.setNotifShowStatus(isChecked);
                    syncNotifNow.run();
                });

        addSettingDivider(notifCard);

        addSettingSwitchRow(notifCard,
                getString(R.string.settings_notif_statusbar_icon_title),
                getString(R.string.settings_notif_statusbar_icon_desc),
                prefs.isNotifShowStatusBarIcon(),
                (sw, isChecked) -> {
                    prefs.setNotifShowStatusBarIcon(isChecked);
                    if (prefs.isLiveNotificationEnabled()) {
                        BatteryTelemetryService.restartLiveNotification(this);
                    }
                });

        String[] intervalLabels = {"1s (Real-time)", "2s", "5s", "10s"};
        long[] intervalValues = {1000L, 2000L, 5000L, 10000L};
        int curIntervalIdx = findRangeIndex(intervalValues, prefs.getNotifUpdateIntervalMs(), 0);
        addSettingChipSelectorRow(notifCard,
                getString(R.string.settings_notif_interval_title),
                getString(R.string.settings_notif_interval_desc),
                intervalLabels,
                curIntervalIdx,
                idx -> {
                    prefs.setNotifUpdateIntervalMs(intervalValues[idx]);
                    if (prefs.isLiveNotificationEnabled()) {
                        BatteryTelemetryService.restartLiveNotification(this);
                    }
                });

        parent.addView(notifCard);

        // 2. Chart Settings
        addSectionHeader(parent, getString(R.string.settings_chart_section));
        LinearLayout chartSettingsCard = createCardLayout();
        chartSettingsCard.setPadding(0, dp(6), 0, dp(10));

        String[] thicknessLabels = {"1.8 dp", "2.0 dp", "2.2 dp", "2.5 dp"};
        float[] thicknessValues = {1.8f, 2.0f, 2.2f, 2.5f};
        int curThickIdx = 1;
        float savedThick = prefs.getChartLineThicknessDp();
        for (int i = 0; i < thicknessValues.length; i++) {
            if (Math.abs(thicknessValues[i] - savedThick) < 0.08f) {
                curThickIdx = i;
                break;
            }
        }
        addSettingChipSelectorRow(chartSettingsCard,
                getString(R.string.settings_chart_thickness_title),
                getString(R.string.settings_chart_thickness_desc),
                thicknessLabels,
                curThickIdx,
                idx -> {
                    prefs.setChartLineThicknessDp(thicknessValues[idx]);
                    if (mActiveSubpageChart != null) {
                        mActiveSubpageChart.syncUserChartSettings();
                        mActiveSubpageChart.invalidate();
                    }
                });

        addSettingDivider(chartSettingsCard);

        addSettingSwitchRow(chartSettingsCard,
                getString(R.string.settings_chart_legend_title),
                getString(R.string.settings_chart_legend_desc),
                prefs.isShowChartLegend(),
                (sw, isChecked) -> prefs.setShowChartLegend(isChecked));

        addSettingSwitchRow(chartSettingsCard,
                getString(R.string.settings_chart_fill_title),
                getString(R.string.settings_chart_fill_desc),
                prefs.isShowChartAreaFill(),
                (sw, isChecked) -> prefs.setShowChartAreaFill(isChecked));

        addSettingSwitchRow(chartSettingsCard,
                getString(R.string.settings_chart_proj_title),
                getString(R.string.settings_chart_proj_desc),
                prefs.isShowChartProjection(),
                (sw, isChecked) -> prefs.setShowChartProjection(isChecked));

        addSettingDivider(chartSettingsCard);

        String[] markerLabels = {
                getString(R.string.markers_3),
                getString(R.string.markers_5),
                getString(R.string.markers_7)
        };
        int[] markerCounts = {3, 5, 7};
        int curMarkerIdx = 1;
        int savedMarkers = prefs.getChartTimeMarkerCount();
        for (int i = 0; i < markerCounts.length; i++) {
            if (markerCounts[i] == savedMarkers) {
                curMarkerIdx = i;
                break;
            }
        }
        addSettingChipSelectorRow(chartSettingsCard,
                getString(R.string.settings_chart_markers_title),
                getString(R.string.settings_chart_markers_desc),
                markerLabels,
                curMarkerIdx,
                idx -> {
                    prefs.setChartTimeMarkerCount(markerCounts[idx]);
                    if (mActiveSubpageChart != null) {
                        mActiveSubpageChart.syncUserChartSettings();
                        mActiveSubpageChart.invalidate();
                    }
                });

        addSettingDivider(chartSettingsCard);

        String[] defRangeLabels = {
                getString(R.string.time_range_30m),
                getString(R.string.time_range_1h),
                getString(R.string.time_range_3h),
                getString(R.string.time_range_6h),
                getString(R.string.time_range_12h),
                getString(R.string.time_range_20h),
                getString(R.string.time_range_24h)
        };
        long[] defRangeValues = {
                30 * 60 * 1000L, 3600 * 1000L, 3 * 3600 * 1000L, 6 * 3600 * 1000L,
                12 * 3600 * 1000L, 20 * 3600 * 1000L, 24 * 3600 * 1000L
        };
        int curDefRangeIdx = findRangeIndex(defRangeValues, prefs.getDefaultChartRangeMs(), 6);
        addSettingChipSelectorRow(chartSettingsCard,
                getString(R.string.settings_chart_range_title),
                getString(R.string.settings_chart_range_desc),
                defRangeLabels,
                curDefRangeIdx,
                idx -> {
                    long chosenRange = defRangeValues[idx];
                    prefs.setDefaultChartRangeMs(chosenRange);
                    mConsumptionRangeMs = chosenRange;
                    mChargingRangeMs = chosenRange;
                    mThermalRangeMs = chosenRange;
                });

        parent.addView(chartSettingsCard);

        // 3. Theme & Language Settings
        addSectionHeader(parent, getString(R.string.settings_theme_section));
        LinearLayout themeCard = createCardLayout();
        themeCard.setPadding(0, dp(6), 0, dp(10));

        String[] themeLabels = {
                getString(R.string.settings_theme_system),
                getString(R.string.settings_theme_dark),
                getString(R.string.settings_theme_light)
        };
        int curThemeMode = prefs.getThemeMode();
        addSettingChipSelectorRow(themeCard,
                getString(R.string.settings_theme_mode_title),
                getString(R.string.settings_theme_mode_desc),
                themeLabels,
                curThemeMode,
                idx -> {
                    prefs.setThemeMode(idx);
                    boolean isDarkNow = ThemeManager.isEffectiveDarkMode(this);
                    applyTheme(isDarkNow);
                });

        addSettingDivider(themeCard);
        addLanguageDropdownRow(themeCard, prefs);
        parent.addView(themeCard);

        // 4. Data & Telemetry Status
        addSectionHeader(parent, getString(R.string.settings_status_section));
        LinearLayout statusCard = createCardLayout();
        statusCard.setPadding(0, dp(6), 0, dp(6));

        addLiveDetailRow(statusCard, "settings_service_status", getString(R.string.settings_status_service), getTelemetryServiceStatusString());
        addLiveDetailRow(statusCard, "settings_last_update", getString(R.string.settings_status_last_update), getLastUpdateTimestampString());
        addLiveDetailRow(statusCard, "settings_db_status", getString(R.string.settings_status_db), getDatabaseStatusString());
        addLiveDetailRow(statusCard, "settings_last_sample", getString(R.string.settings_status_last_sample), getLastRecordedSampleString());
        addLiveDetailRow(statusCard, "settings_notif_perm", getString(R.string.settings_status_notif_perm), getNotificationPermissionStatusString());
        parent.addView(statusCard);

        // 5. Actions
        addSectionHeader(parent, getString(R.string.settings_actions_section));
        LinearLayout actionsCard = createCardLayout();
        actionsCard.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView btnRestart = createButton(getString(R.string.settings_btn_restart));
        btnRestart.setOnClickListener(v -> {
            BatteryMonitorEngine.getInstance(this).restartMonitoring();
            BatteryTelemetryService.updateLiveNotificationNow(this, null, true);
            refreshData();
            Toast.makeText(this, R.string.settings_toast_restarted, Toast.LENGTH_SHORT).show();
        });
        actionsCard.addView(btnRestart);
        addSpacing(actionsCard, dp(12));

        TextView btnNotifSettings = createSecondaryButton(getString(R.string.settings_btn_notif_settings));
        btnNotifSettings.setOnClickListener(v -> openAndroidNotificationSettings());
        actionsCard.addView(btnNotifSettings);
        addSpacing(actionsCard, dp(12));

        TextView btnBatteryOpt = createSecondaryButton(getString(R.string.settings_btn_battery_opt));
        btnBatteryOpt.setOnClickListener(v -> openBatteryOptimizationSettings());
        actionsCard.addView(btnBatteryOpt);
        addSpacing(actionsCard, dp(12));

        TextView btnSetupWizard = createSecondaryButton(getString(R.string.settings_btn_setup_wizard));
        btnSetupWizard.setOnClickListener(v -> showSetupWizard(false));
        actionsCard.addView(btnSetupWizard);
        parent.addView(actionsCard);

        buildAboutSection(parent);
    }

    private void addLanguageDropdownRow(LinearLayout card, AppSettingsManager prefs) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(10), dp(18), dp(10));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMargins(0, 0, dp(12), 0);
        textCol.setLayoutParams(textLp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(R.string.settings_language_title);
        tvTitle.setTextColor(mTokens.textPrimary);
        tvTitle.setTextSize(14);
        tvTitle.setTypeface(null, Typeface.BOLD);
        textCol.addView(tvTitle);

        TextView tvSub = new TextView(this);
        tvSub.setText(R.string.settings_language_desc);
        tvSub.setTextColor(mTokens.textSecondary);
        tvSub.setTextSize(11);
        tvSub.setPadding(0, dp(2), 0, 0);
        textCol.addView(tvSub);
        row.addView(textCol);

        final String current = prefs.getLanguage();
        final TextView dropdown = new TextView(this);
        dropdown.setText(languageLabel(current) + "  \u25BE");
        dropdown.setTextColor(mTokens.accentBlue);
        dropdown.setTextSize(13);
        dropdown.setTypeface(null, Typeface.BOLD);
        dropdown.setPadding(dp(12), dp(6), dp(12), dp(6));

        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(10));
        bg.setColor(mTokens.isDark ? Color.parseColor("#20232A") : Color.parseColor("#EFF6FF"));
        bg.setStroke(dp(1), mTokens.isDark ? Color.parseColor("#2D3748") : Color.parseColor("#BFDBFE"));
        dropdown.setBackground(bg);

        dropdown.setOnClickListener(v -> {
            PopupMenu popup = new PopupMenu(this, dropdown);
            for (int i = 0; i < LocaleHelper.LANGUAGES.length; i++) {
                String tag = LocaleHelper.LANGUAGES[i][0];
                String label = languageLabel(tag);
                popup.getMenu().add(0, i, i, label);
            }
            popup.setOnMenuItemClickListener(item -> {
                int id = item.getItemId();
                if (id >= 0 && id < LocaleHelper.LANGUAGES.length) {
                    String chosenTag = LocaleHelper.LANGUAGES[id][0];
                    if (!chosenTag.equals(current)) {
                        prefs.setLanguage(chosenTag);
                        BatteryTelemetryService.updateLiveNotificationNow(DashboardActivity.this, null, true);
                        recreate();
                    }
                }
                return true;
            });
            popup.show();
        });

        row.addView(dropdown);
        card.addView(row);
    }

    private String languageLabel(String tag) {
        if (LocaleHelper.LANG_SYSTEM.equals(tag)) {
            return getString(R.string.settings_theme_system);
        }
        for (String[] pair : LocaleHelper.LANGUAGES) {
            if (pair[0].equals(tag)) return pair[1];
        }
        return tag;
    }

    private void buildAboutSection(LinearLayout parent) {
        addSectionHeader(parent, getString(R.string.about_title));
        LinearLayout card = createCardLayout();
        card.setPadding(0, dp(14), 0, dp(10));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(18), 0, dp(18), dp(8));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_launcher_app);
        logo.setLayoutParams(new LinearLayout.LayoutParams(dp(56), dp(56)));
        head.addView(logo);

        LinearLayout nameCol = new LinearLayout(this);
        nameCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.setMargins(dp(14), 0, 0, 0);
        nameCol.setLayoutParams(nlp);
        TextView tvName = new TextView(this);
        tvName.setText(R.string.app_name);
        tvName.setTextColor(mTokens.textPrimary);
        tvName.setTextSize(18);
        tvName.setTypeface(null, Typeface.BOLD);
        nameCol.addView(tvName);
        TextView tvTag = new TextView(this);
        tvTag.setText(R.string.app_subtitle);
        tvTag.setTextColor(mTokens.textSecondary);
        tvTag.setTextSize(12);
        nameCol.addView(tvTag);
        head.addView(nameCol);
        card.addView(head);

        String versionName = "-";
        long versionCode = 0;
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            versionName = pi.versionName;
            versionCode = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
        } catch (Throwable ignored) {}

        TextView tvDesc = new TextView(this);
        tvDesc.setText(R.string.about_description);
        tvDesc.setTextColor(mTokens.textSecondary);
        tvDesc.setTextSize(12);
        tvDesc.setPadding(dp(18), dp(4), dp(18), dp(8));
        card.addView(tvDesc);

        addSettingDivider(card);
        addDetailRow(card, getString(R.string.about_version), versionName + " (" + versionCode + ")");
        addDetailRow(card, getString(R.string.about_publisher), "SARGAVERSE");
        addDetailRow(card, getString(R.string.about_package), getPackageName());
        addDetailRow(card, getString(R.string.about_compatibility), "Xiaomi HyperOS 1 - 4");
        addDetailRow(card, getString(R.string.about_device), Build.MANUFACTURER + " " + Build.MODEL);
        addDetailRow(card, getString(R.string.about_system), "Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")");
        addSettingDivider(card);

        TextView tvNote = new TextView(this);
        tvNote.setText(R.string.about_notes);
        tvNote.setTextColor(mTokens.textSecondary);
        tvNote.setTextSize(11);
        tvNote.setLineSpacing(dp(2), 1f);
        tvNote.setPadding(dp(18), dp(8), dp(18), dp(4));
        card.addView(tvNote);

        parent.addView(card);

        TextView footer = new TextView(this);
        footer.setText("\u00A9 SARGAVERSE \u2022 Hyper Battery Info " + versionName);
        footer.setTextColor(mTokens.textTertiary);
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        footer.setPadding(0, dp(16), 0, dp(8));
        parent.addView(footer);
    }

    private interface OnSwitchChangedListener {
        void onChanged(Switch switchView, boolean isChecked);
    }

    private interface OnChipIndexSelectedListener {
        void onSelected(int index);
    }

    private Switch addSettingSwitchRow(LinearLayout parent, String title, String subtitle,
                                       boolean initialChecked, OnSwitchChangedListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(10), dp(18), dp(10));

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMargins(0, 0, dp(12), 0);
        textCol.setLayoutParams(textLp);

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(mTokens.textPrimary);
        tvTitle.setTextSize(14);
        tvTitle.setTypeface(null, Typeface.BOLD);
        textCol.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText(subtitle);
            tvSub.setTextColor(mTokens.textSecondary);
            tvSub.setTextSize(11);
            tvSub.setPadding(0, dp(2), 0, 0);
            textCol.addView(tvSub);
        }

        row.addView(textCol);

        Switch sw = new Switch(this);
        sw.setChecked(initialChecked);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            int[][] states = new int[][]{
                    new int[]{android.R.attr.state_checked},
                    new int[]{-android.R.attr.state_checked}
            };
            int[] thumbColors = new int[]{Color.WHITE, Color.parseColor("#AEAEB2")};
            int[] trackColors = new int[]{mTokens.accentGreen, mTokens.isDark ? Color.parseColor("#3A3A3C") : Color.parseColor("#D1D1D6")};
            sw.setThumbTintList(new ColorStateList(states, thumbColors));
            sw.setTrackTintList(new ColorStateList(states, trackColors));
        }
        sw.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (listener != null) {
                listener.onChanged(sw, isChecked);
            }
        });
        row.addView(sw);

        row.setOnClickListener(v -> sw.setChecked(!sw.isChecked()));
        parent.addView(row);
        return sw;
    }

    private void addSettingChipSelectorRow(LinearLayout parent, String title, String subtitle,
                                           String[] labels, int selectedIdx, OnChipIndexSelectedListener listener) {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(18), dp(10), dp(18), dp(10));

        TextView tvTitle = new TextView(this);
        tvTitle.setText(title);
        tvTitle.setTextColor(mTokens.textPrimary);
        tvTitle.setTextSize(14);
        tvTitle.setTypeface(null, Typeface.BOLD);
        container.addView(tvTitle);

        if (subtitle != null && !subtitle.isEmpty()) {
            TextView tvSub = new TextView(this);
            tvSub.setText(subtitle);
            tvSub.setTextColor(mTokens.textSecondary);
            tvSub.setTextSize(11);
            tvSub.setPadding(0, dp(2), 0, dp(8));
            container.addView(tvSub);
        } else {
            addSpacing(container, dp(8));
        }

        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        TextView[] chips = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(12);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(14), dp(6), dp(14), dp(6));
            updateChipStyle(chip, i == selectedIdx);

            chip.setOnClickListener(v -> {
                for (int j = 0; j < chips.length; j++) {
                    updateChipStyle(chips[j], j == idx);
                }
                if (listener != null) {
                    listener.onSelected(idx);
                }
            });

            chips[i] = chip;
            row.addView(chip);
            if (i < labels.length - 1) {
                View sp = new View(this);
                sp.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                row.addView(sp);
            }
        }
        hsv.addView(row);
        if (selectedIdx >= 3 && selectedIdx < chips.length) {
            final TextView targetChip = chips[selectedIdx];
            hsv.post(() -> hsv.scrollTo(Math.max(0, targetChip.getLeft() - dp(48)), 0));
        }
        container.addView(hsv);
        parent.addView(container);
    }

    private void addSettingDivider(LinearLayout card) {
        View divider = new View(this);
        divider.setBackgroundColor(mTokens.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        lp.setMargins(dp(18), dp(4), dp(18), dp(4));
        divider.setLayoutParams(lp);
        card.addView(divider);
    }

    private String getTelemetryServiceStatusString() {
        boolean engineActive = BatteryMonitorEngine.getInstance(this).isSamplingActive();
        boolean fgsRunning = BatteryTelemetryService.isServiceRunning();
        boolean notifEnabled = AppSettingsManager.getInstance(this).isLiveNotificationEnabled();
        if (engineActive && fgsRunning) {
            return getString(R.string.status_service_active_fgs);
        } else if (engineActive) {
            return notifEnabled ? getString(R.string.status_service_active_engine) : getString(R.string.status_service_active_no_notif);
        }
        return getString(R.string.status_service_stopped);
    }

    private String getLastUpdateTimestampString() {
        long ts = AppSettingsManager.getInstance(this).getLastTelemetryUpdateMs();
        if (ts <= 0) ts = System.currentTimeMillis();
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        return "Live • " + sdf.format(new java.util.Date(ts));
    }

    private String getDatabaseStatusString() {
        long kb = Math.max(1L, mCachedDbSize / 1024L);
        return getString(R.string.status_db_healthy, (int) kb, mCachedDbCount);
    }

    private String getLastRecordedSampleString() {
        if (mCachedLastSnapshotTs <= 0) return getString(R.string.status_no_samples);
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault());
        return sdf.format(new java.util.Date(mCachedLastSnapshotTs));
    }

    private String getNotificationPermissionStatusString() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            boolean enabled = (nm != null && nm.areNotificationsEnabled());
            if (Build.VERSION.SDK_INT >= 33) {
                boolean runtimeGranted = (checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED);
                if (enabled && runtimeGranted) return getString(R.string.status_perm_granted);
                if (!runtimeGranted) return getString(R.string.status_perm_not_granted);
            }
            return enabled ? getString(R.string.status_perm_granted) : getString(R.string.status_perm_blocked);
        } catch (Throwable ignored) {
            return getString(R.string.status_active);
        }
    }

    private void openAndroidNotificationSettings() {
        try {
            Intent intent = new Intent();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                intent.setAction(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                intent.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            } else {
                intent.setAction(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent.setData(Uri.fromParts("package", getPackageName(), null));
            }
            startActivity(intent);
        } catch (Throwable t) {
            try {
                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                fallback.setData(Uri.fromParts("package", getPackageName(), null));
                startActivity(fallback);
            } catch (Throwable ignored) {
                Toast.makeText(this, "Tidak dapat membuka pengaturan notifikasi", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void openBatteryOptimizationSettings() {
        try {
            Intent intent = new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
            startActivity(intent);
        } catch (Throwable t) {
            try {
                Intent fallback = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                fallback.setData(Uri.fromParts("package", getPackageName(), null));
                startActivity(fallback);
            } catch (Throwable ignored) {
                Toast.makeText(this, "Tidak dapat membuka optimasi baterai", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void addLiveDetailRow(LinearLayout card, String key, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(18), dp(10), dp(18), dp(10));

        TextView tvLabel = new TextView(this);
        tvLabel.setText(label);
        tvLabel.setTextColor(mTokens.textSecondary);
        tvLabel.setTextSize(14);
        tvLabel.setPadding(0, 0, dp(12), 0);
        tvLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tvLabel);

        TextView tvVal = new TextView(this);
        tvVal.setText(value);
        tvVal.setTextColor(mTokens.textPrimary);
        tvVal.setTextSize(14);
        tvVal.setTypeface(null, Typeface.BOLD);
        tvVal.setGravity(Gravity.END);
        tvVal.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.52f));
        // Fixed width (see fixedLiveValueWidth): with WRAP_CONTENT, every
        // per-second setText() whose length changed triggered requestLayout()
        // -> a full measure/layout pass of the whole subpage ScrollView.
        tvVal.setLayoutParams(new LinearLayout.LayoutParams(
                fixedLiveValueWidth(tvVal, value), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(tvVal);

        mLiveSubpageViews.put(key, tvVal);
        card.addView(row);
    }

    // Fixed width for a live-updating value TextView, so a per-second
    // setText() can no longer trigger requestLayout() (WRAP_CONTENT +
    // changing text = a full ScrollView re-measure every second while
    // scrolling). The width is measured from the real initial text (with a
    // small margin), floored so short initial values still have room to grow
    // (e.g. "5%" -> "100%", "0.0 W" -> "55.0 W (Aktif)"), and capped at the
    // pre-existing 52%-of-screen maxWidth, so values that already wrapped
    // keep wrapping exactly as before. A literal fixed 52% width was NOT
    // used: it would shrink the label column and wrap several labels
    // ("Telemetry Service Status", "Last Telemetry Update", ...) to two
    // lines, visibly changing the rows.
    private int fixedLiveValueWidth(TextView tv, String initialValue) {
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int cap = (int) (screenW * 0.52f);
        int floor = (int) (screenW * 0.35f);
        int measured = 0;
        if (initialValue != null && !initialValue.isEmpty()) {
            measured = (int) Math.ceil(tv.getPaint().measureText(initialValue) * 1.06f) + 2;
        }
        return Math.min(Math.max(measured, floor), cap);
    }

    private void addLiveKpiText(LinearLayout parent, String key, String label, String value, int color) {
        TextView tvLabel = new TextView(this);
        tvLabel.setText(label);
        tvLabel.setTextColor(mTokens.textSecondary);
        tvLabel.setTextSize(11);
        parent.addView(tvLabel);

        TextView tvVal = new TextView(this);
        tvVal.setText(value);
        tvVal.setTextColor(color);
        tvVal.setTextSize(18);
        tvVal.setTypeface(null, Typeface.BOLD);
        tvVal.setPadding(0, dp(4), 0, 0);
        // Fixed width, same reason as addLiveDetailRow: this value is
        // updated every second via setLiveText().
        tvVal.setLayoutParams(new LinearLayout.LayoutParams(
                fixedLiveValueWidth(tvVal, value), ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(tvVal);

        mLiveSubpageViews.put(key, tvVal);
    }

    private void addDetailRow(LinearLayout card, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(18), dp(10), dp(18), dp(10));

        TextView tvLabel = new TextView(this);
        tvLabel.setText(label);
        tvLabel.setTextColor(mTokens.textSecondary);
        tvLabel.setTextSize(14);
        tvLabel.setPadding(0, 0, dp(12), 0);
        tvLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tvLabel);

        TextView tvVal = new TextView(this);
        tvVal.setText(value);
        tvVal.setTextColor(mTokens.textPrimary);
        tvVal.setTextSize(14);
        tvVal.setTypeface(null, Typeface.BOLD);
        tvVal.setGravity(Gravity.END);
        tvVal.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.52f));
        row.addView(tvVal);

        card.addView(row);
    }

    private void addSectionHeader(LinearLayout parent, String title) {
        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextColor(mTokens.textSecondary);
        tv.setTextSize(13);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(dp(4), dp(20), 0, dp(8));
        parent.addView(tv);
    }

    private void addSpacing(LinearLayout parent, int heightPx) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx));
        parent.addView(v);
    }

    private int findRangeIndex(long[] ranges, long currentVal, int defaultIdx) {
        for (int i = 0; i < ranges.length; i++) {
            if (ranges[i] == currentVal) return i;
        }
        return defaultIdx;
    }

    private interface OnTimeRangeSelectedListener {
        void onRangeSelected(long rangeMs);
    }

    private View createTimeRangeSelector(String[] labels, long[] rangesMs, int defaultIdx, OnTimeRangeSelectedListener listener) {
        HorizontalScrollView hsv = new HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsvLp.setMargins(0, 0, 0, dp(12));
        hsv.setLayoutParams(hsvLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, 0);

        TextView[] chipViews = new TextView[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            final long range = rangesMs[i];

            TextView chip = new TextView(this);
            chip.setText(labels[i]);
            chip.setTextSize(12);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(14), dp(6), dp(14), dp(6));

            boolean isSelected = (i == defaultIdx);
            updateChipStyle(chip, isSelected);

            chip.setOnClickListener(v -> {
                for (int j = 0; j < chipViews.length; j++) {
                    updateChipStyle(chipViews[j], j == idx);
                }
                if (listener != null) {
                    listener.onRangeSelected(range);
                }
            });

            chipViews[i] = chip;
            row.addView(chip);

            if (i < labels.length - 1) {
                View spacer = new View(this);
                spacer.setLayoutParams(new LinearLayout.LayoutParams(dp(8), 1));
                row.addView(spacer);
            }
        }
        hsv.addView(row);
        if (defaultIdx >= 3 && defaultIdx < chipViews.length) {
            final TextView targetChip = chipViews[defaultIdx];
            hsv.post(() -> hsv.scrollTo(Math.max(0, targetChip.getLeft() - dp(48)), 0));
        }
        return hsv;
    }

    private void updateChipStyle(TextView chip, boolean selected) {
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        if (selected) {
            bg.setColor(mTokens.chipSelectedBg);
            bg.setStroke(dp(1), mTokens.chipSelectedBorder);
            chip.setTextColor(mTokens.chipSelectedText);
            chip.setTypeface(null, Typeface.BOLD);
        } else {
            bg.setColor(mTokens.chipUnselectedBg);
            if (!mTokens.isDark) {
                bg.setStroke(dp(1), mTokens.cardBorder);
            }
            chip.setTextColor(mTokens.chipUnselectedText);
            chip.setTypeface(null, Typeface.NORMAL);
        }
        chip.setBackground(bg);
    }

    private TextView createButton(String text) {
        return createStyledButton(text, true);
    }

    private TextView createSecondaryButton(String text) {
        return createStyledButton(text, false);
    }

    private TextView createStyledButton(String text, boolean isPrimary) {
        TextView btn = new TextView(this);
        btn.setText(text);
        btn.setTextColor(isPrimary ? mTokens.buttonText : mTokens.buttonSecondaryText);
        btn.setTextSize(14);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(16), dp(13), dp(16), dp(13));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(isPrimary ? mTokens.buttonBg : mTokens.buttonSecondaryBg);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), isPrimary ? mTokens.buttonBorder : mTokens.buttonSecondaryBorder);
        btn.setBackground(bg);
        return btn;
    }

    @Override
    public void onBackPressed() {
        if (mInSubpage) {
            mInSubpage = false;
            mCurrentSubpageId = 0;
            mLiveSubpageViews.clear();
            mActiveSubpageChart = null;
            mActiveChartReloadRunnable = null;
            resetSubpageScrollState();

            if (mIvBackArrow != null) {
                mIvBackArrow.setVisibility(View.GONE);
            }
            if (mIvSettings != null) {
                mIvSettings.setVisibility(View.VISIBLE);
            }

            mSubpageContainer.setVisibility(View.GONE);
            mMainScrollView.setVisibility(View.VISIBLE);
            mTvHeaderTitle.setText(R.string.app_name);
            mTvHeaderSubtitle.setText(R.string.app_subtitle);
        } else {
            super.onBackPressed();
        }
    }

    private volatile boolean mIsRefreshingData = false;

    private void refreshData() {
        if (mIsRefreshingData) return;
        mIsRefreshingData = true;
        sBgExecutor.execute(() -> {
            try {
                BatteryDataRepository.ComprehensiveBatteryData data =
                        BatteryDataRepository.getInstance(DashboardActivity.this).getBatteryData();
                mHandler.post(() -> {
                    mIsRefreshingData = false;
                    if (!isFinishing() && !isDestroyed()) {
                        applyTelemetryDataToUi(data);
                    }
                });
            } catch (Throwable t) {
                mIsRefreshingData = false;
                android.util.Log.e("HyperBatteryInfo", "Error in refreshData: " + t.getMessage(), t);
            }
        });
    }

    private void applyTelemetryDataToUi(BatteryDataRepository.ComprehensiveBatteryData data) {
        if (data == null) return;
        try {
            boolean isCharging = isBatteryCharging(data);

            if (mTvHealthPct != null) setDashboardText(mTvHealthPct, data.healthPercentage.toString());
            if (mTvHealthStatus != null) {
                if (data.isSystemHealthFallback) {
                    setDashboardText(mTvHealthStatus, data.healthRating.value + " (BMS Fallback)");
                    mTvHealthStatus.setTextColor(mTokens.accentOrange);
                } else {
                    setDashboardText(mTvHealthStatus, data.healthRating.value);
                    mTvHealthStatus.setTextColor(mTokens.accentGreen);
                }
            }
            if (mPbHealth != null) mPbHealth.setProgress(data.healthPercentage.isValid() ? data.healthPercentage.value : 0);
            if (mTvCapacityInfo != null) {
                String capText = getString(R.string.section_battery_capacity) + ": " + data.estimatedFullCapacity.toString() + " / " + data.designCapacity.toString();
                if (data.capacityHealthRatio != null && data.capacityHealthRatio.isValid()) {
                    capText += String.format(Locale.US, " (%.1f%%)", data.capacityHealthRatio.value);
                }
                if (data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid()) {
                    capText += " • BMS: " + data.hardwareBmsSoh.toString();
                }
                setDashboardText(mTvCapacityInfo, capText);
            }

            if (mTvTemp != null) setDashboardText(mTvTemp, String.format(Locale.US, "%.1f °C", data.temperature.value));
            if (mTvTempStatus != null) {
                if (data.temperature.value > 42.0) {
                    setDashboardText(mTvTempStatus, R.string.temp_status_hot);
                    mTvTempStatus.setTextColor(mTokens.accentRed);
                } else if (data.temperature.value > 38.0) {
                    setDashboardText(mTvTempStatus, R.string.temp_status_warm);
                    mTvTempStatus.setTextColor(mTokens.accentOrange);
                } else {
                    setDashboardText(mTvTempStatus, R.string.temp_status_normal);
                    mTvTempStatus.setTextColor(mTokens.accentGreen);
                }
            }

            if (mTvPower != null) setDashboardText(mTvPower, formatSigned(data.chargingPower.value, isCharging, "%.1f W", 0.05));
            if (mTvPowerStatus != null) {
                if (isCharging) {
                    if (data.chargingPower.value >= 30.0) {
                        setDashboardText(mTvPowerStatus, R.string.power_status_flash);
                    } else if (data.chargingPower.value >= 18.0) {
                        setDashboardText(mTvPowerStatus, R.string.power_status_fast);
                    } else {
                        setDashboardText(mTvPowerStatus, R.string.power_status_charging);
                    }
                    mTvPowerStatus.setTextColor(mTokens.accentGreen);
                } else {
                    boolean full = "Full".equalsIgnoreCase(data.status.value);
                    setDashboardText(mTvPowerStatus, full ? getString(R.string.status_full) : getString(R.string.power_status_discharging));
                    mTvPowerStatus.setTextColor(mTokens.textSecondary);
                }
            }

            if (mTvVoltage != null) setDashboardText(mTvVoltage, String.format(Locale.US, "%.2f V", Math.abs(data.voltage.value)));
            if (mTvCurrent != null) setDashboardText(mTvCurrent, formatSigned(data.currentNow.value, isCharging, "%.0f mA", 1.0));

            if (mInSubpage && mCurrentSubpageId != 0) {
                updateActiveSubpageLive(data);
            }
        } catch (Throwable t) {
            android.util.Log.e("HyperBatteryInfo", "Error in refreshData: " + t.getMessage(), t);
        }
    }

    private void updateActiveSubpageLive(BatteryDataRepository.ComprehensiveBatteryData data) {
        long now = System.currentTimeMillis();

        if (mCurrentSubpageId == R.string.menu_overview) {
            setLiveText("overview_level", data.level.toString());
            setLiveText("overview_health", data.healthPercentage.toString() + " (" + data.healthRating.value + ")");
            setLiveText("overview_sys_health", (data.systemHealth != null && data.systemHealth.isValid()) ? getString(R.string.overview_calibrated, data.systemHealth.toString()) : getString(R.string.status_unavailable));
            setLiveText("overview_bms_soh", (data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid()) ? getString(R.string.overview_bms_sensor, data.hardwareBmsSoh.toString()) : getString(R.string.status_unavailable));
            setLiveText("overview_coulomb_ratio", (data.capacityHealthRatio != null && data.capacityHealthRatio.isValid()) ? String.format(Locale.US, getString(R.string.overview_fcc_ratio), data.capacityHealthRatio.value) : getString(R.string.status_unavailable));
            setLiveText("overview_status", data.status.value);
            setLiveText("overview_plug", data.plugType.value);
            setLiveText("overview_temp", String.format(Locale.US, "%.1f °C", data.temperature.value));
            setLiveText("overview_volt", String.format(Locale.US, "%.3f V", Math.abs(data.voltage.value)));
            setLiveText("overview_curr", formatSigned(data.currentNow.value, isBatteryCharging(data), "%.1f mA", 1.0));
            setLiveText("overview_power", formatSigned(data.chargingPower.value, isBatteryCharging(data), "%.2f W", 0.01));
            setLiveText("overview_design", data.designCapacity.toString());
            setLiveText("overview_full", data.estimatedFullCapacity.toString());
            setLiveText("overview_remain", data.remainingCapacity.toString());
            setLiveText("overview_loss", data.capacityLoss.toString());
        } else if (mCurrentSubpageId == R.string.menu_thermal_analysis) {
            setLiveText("thermal_batt", String.format(Locale.US, "%.1f °C", data.temperature.value));
            setLiveText("thermal_cpu", String.format(Locale.US, "%.1f °C", data.cpuTemperature.value));
            setLiveText("thermal_gpu", String.format(Locale.US, "%.1f °C", data.gpuTemperature.value));
            setLiveText("thermal_avg", String.format(Locale.US, "%.1f °C", data.temperature.value));

            if (mActiveSubpageChart != null) {
                float bT = data.temperature.isValid() && data.temperature.value != null ? data.temperature.value.floatValue() : 0f;
                float cT = (data.cpuTemperature.isValid() && data.cpuTemperature.value != null) ? data.cpuTemperature.value.floatValue() : bT;
                addChartRealtimePoint(new BatteryChartView.ChartPoint(now, bT, cT, false));
            }
        } else if (mCurrentSubpageId == R.string.menu_consumption_analysis) {
            setLiveText("consume_left", data.level.toString());

            String estRemainStr;
            if (isBatteryCharging(data)) {
                estRemainStr = getString(R.string.status_charging);
            } else if (mCachedDrainPerHour > 0.5) {
                int remainingMins = (int) ((data.level.value / mCachedDrainPerHour) * 60);
                estRemainStr = getString(R.string.est_remaining_format, remainingMins / 60, remainingMins % 60);
            } else {
                int remainingMins = (int) (data.level.value * (14.0 * 60.0 / 100.0));
                estRemainStr = getString(R.string.est_remaining_format_approx, remainingMins / 60, remainingMins % 60);
            }
            setLiveText("consume_remain", estRemainStr);

            if (mCachedDailyDrain > 0) {
                setLiveText("consume_daily", String.format(Locale.getDefault(), getString(R.string.drain_rate_day_format), mCachedDailyDrain));
            }

            if (mActiveSubpageChart != null) {
                float lvl = data.level.isValid() && data.level.value != null ? data.level.value.floatValue() : 0f;
                addChartRealtimePoint(new BatteryChartView.ChartPoint(now, lvl, 0f, false, isBatteryCharging(data)));
            }
        } else if (mCurrentSubpageId == R.string.menu_charging_history) {
            if (isBatteryCharging(data) && data.chargingPower.isValid() && data.chargingPower.value > 0) {
                setLiveText("chg_avg_speed", String.format(Locale.US, "%.1f W " + getString(R.string.label_active_inline), data.chargingPower.value));
            } else if (mCachedAvgChargingPower > 0) {
                setLiveText("chg_avg_speed", String.format(Locale.US, "%.1f W", mCachedAvgChargingPower));
            } else {
                setLiveText("chg_avg_speed", "0.0 W");
            }
            setLiveText("chg_sessions_today", String.valueOf(mCachedChargesToday));

            if (mActiveSubpageChart != null) {
                float pW = data.chargingPower.isValid() && data.chargingPower.value != null ? (float) Math.max(0.0, data.chargingPower.value.doubleValue()) : 0f;
                float bT = data.temperature.isValid() && data.temperature.value != null ? data.temperature.value.floatValue() : 0f;
                addChartRealtimePoint(new BatteryChartView.ChartPoint(now, pW, bT, false, isBatteryCharging(data)));
            }
        } else if (mCurrentSubpageId == R.string.menu_health_degradation) {
            setLiveText("health_assessment_header", data.healthPercentage.toString() + " • " + data.healthRating.value);
            setLiveText("health_sys", (data.systemHealth != null && data.systemHealth.isValid()) ? getString(R.string.overview_calibrated, data.systemHealth.toString()) : getString(R.string.status_unavailable));
            setLiveText("health_bms", (data.hardwareBmsSoh != null && data.hardwareBmsSoh.isValid()) ? getString(R.string.overview_bms_sensor, data.hardwareBmsSoh.toString()) : getString(R.string.status_unavailable));
            setLiveText("health_ratio", (data.capacityHealthRatio != null && data.capacityHealthRatio.isValid()) ? String.format(Locale.US, getString(R.string.overview_fcc_ratio), data.capacityHealthRatio.value) : getString(R.string.status_unavailable));
            setLiveText("health_design", data.designCapacity.toString());
            setLiveText("health_full", data.estimatedFullCapacity.toString());
            setLiveText("health_loss", data.capacityLoss.toString());
            setLiveText("health_cycles", data.cycleCount.toString());
        } else if (mCurrentSubpageId == R.string.menu_settings) {
            setLiveText("settings_service_status", getTelemetryServiceStatusString());
            // The timestamp string changes every second by construction, so
            // without throttling it forced a layout/invalidate every tick
            // even though nothing else on this page changes that fast.
            if (now - mLastSettingsTimestampUpdateMs >= 5000L) {
                mLastSettingsTimestampUpdateMs = now;
                setLiveText("settings_last_update", getLastUpdateTimestampString());
            }
            setLiveText("settings_db_status", getDatabaseStatusString());
            setLiveText("settings_last_sample", getLastRecordedSampleString());
            setLiveText("settings_notif_perm", getNotificationPermissionStatusString());
        }
    }

    // Same guard as setLiveText(): only call setText() when the text actually
    // changed. The 1s telemetry tick calls this every second, and an unconditional
    // setText() on a WRAP_CONTENT TextView triggers requestLayout() -> a full
    // measure/layout pass of the whole ScrollView content on the UI thread,
    // which is what made scrolling stutter every second.
    private void setDashboardText(TextView tv, String text) {
        if (tv != null && text != null) {
            CharSequence current = tv.getText();
            if (current == null || !text.contentEquals(current)) {
                tv.setText(text);
            }
        }
    }

    private void setDashboardText(TextView tv, int resId) {
        if (tv != null) {
            setDashboardText(tv, getString(resId));
        }
    }

    // Adds a realtime point to the active subpage chart, unless the subpage is
    // currently being scrolled — in that case the point is held and flushed
    // once scrolling goes idle, so the tick never forces a full chart redraw
    // mid-fling. Live texts are held the same way by setLiveText().
    private void addChartRealtimePoint(BatteryChartView.ChartPoint point) {
        if (mActiveSubpageChart == null || point == null) return;
        if (mSubpageScrolling) {
            mPendingChartPoint = point;
            return;
        }
        mActiveSubpageChart.addRealtimePoint(point);
    }

    private void resetSubpageScrollState() {
        mSubpageScrolling = false;
        mPendingChartPoint = null;
        mPendingLiveTexts.clear();
        mHandler.removeCallbacks(mSubpageScrollIdleRunnable);
    }

    // Same guard as setDashboardText(): only call setText() when the text
    // actually changed. While the subpage is being scrolled the latest text
    // is only remembered in mPendingLiveTexts and applied once scrolling
    // goes idle, so the 1s tick never triggers a layout/invalidate
    // mid-scroll. No value is lost: the pending map keeps the newest text
    // per key and the idle runnable flushes all of it.
    private void setLiveText(String key, String text) {
        TextView tv = mLiveSubpageViews.get(key);
        if (tv == null || text == null) return;
        CharSequence current = tv.getText();
        if (current != null && text.contentEquals(current)) return;
        if (mSubpageScrolling) {
            mPendingLiveTexts.put(key, text);
            return;
        }
        tv.setText(text);
    }

    private void startAutoRefresh() {
        stopAutoRefresh();
        mRefreshRunnable = new Runnable() {
            @Override
            public void run() {
                refreshData();
                mHandler.postDelayed(this, 1000);
            }
        };
        mHandler.post(mRefreshRunnable);
    }

    private void stopAutoRefresh() {
        if (mRefreshRunnable != null) {
            mHandler.removeCallbacks(mRefreshRunnable);
            mRefreshRunnable = null;
        }
    }

    private LinearLayout createCardLayout() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(mTokens.cardBackground);
        bg.setCornerRadius(dp(18));
        if (!mTokens.isDark) {
            bg.setStroke(dp(1), mTokens.cardBorder);
        }
        card.setBackground(bg);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        card.setLayoutParams(lp);
        return card;
    }

    private long getStartOfDayTimestamp() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    private boolean isBatteryCharging(BatteryDataRepository.ComprehensiveBatteryData data) {
        if (data == null || data.status == null || !data.status.isValid() || data.status.value == null) {
            return false;
        }
        return "Charging".equalsIgnoreCase(data.status.value);
    }

    private String formatSigned(Double value, boolean charging, String format, double epsilon) {
        if (value == null || Double.isNaN(value) || Double.isInfinite(value)) {
            return getString(R.string.not_available);
        }
        double abs = Math.abs(value);
        if (abs < epsilon) {
            return String.format(Locale.US, format, 0.0);
        }
        String formatted = String.format(Locale.US, format, abs);
        return charging ? ("+" + formatted) : ("-" + formatted);
    }

    private static class LegendItem {
        final int color;
        final String label;
        final boolean isDashed;

        LegendItem(int color, String label, boolean isDashed) {
            this.color = color;
            this.label = label;
            this.isDashed = isDashed;
        }
    }

    private View createChartLegend(LegendItem... items) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
        row.setPadding(dp(4), dp(2), dp(4), dp(10));

        for (int i = 0; i < items.length; i++) {
            LegendItem it = items[i];
            LinearLayout itemRow = new LinearLayout(this);
            itemRow.setOrientation(LinearLayout.HORIZONTAL);
            itemRow.setGravity(Gravity.CENTER_VERTICAL);

            if (it.isDashed) {
                LinearLayout dashGroup = new LinearLayout(this);
                dashGroup.setOrientation(LinearLayout.HORIZONTAL);
                dashGroup.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams dgLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dgLp.setMargins(0, 0, dp(6), 0);
                dashGroup.setLayoutParams(dgLp);
                for (int d = 0; d < 2; d++) {
                    View dash = new View(this);
                    LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(6), dp(3));
                    if (d > 0) dlp.setMargins(dp(3), 0, 0, 0);
                    dash.setLayoutParams(dlp);
                    GradientDrawable gd = new GradientDrawable();
                    gd.setCornerRadius(dp(2));
                    gd.setColor(it.color);
                    dash.setBackground(gd);
                    dashGroup.addView(dash);
                }
                itemRow.addView(dashGroup);
            } else {
                View indicator = new View(this);
                LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(dp(12), dp(4));
                indLp.setMargins(0, 0, dp(6), 0);
                indicator.setLayoutParams(indLp);

                GradientDrawable indBg = new GradientDrawable();
                indBg.setColor(it.color);
                indBg.setCornerRadius(dp(2));
                indicator.setBackground(indBg);
                itemRow.addView(indicator);
            }

            TextView tvLabel = new TextView(this);
            tvLabel.setText(it.label);
            tvLabel.setTextColor(mTokens.textSecondary);
            tvLabel.setTextSize(11);
            itemRow.addView(tvLabel);

            row.addView(itemRow);

            if (i < items.length - 1) {
                View sp = new View(this);
                sp.setLayoutParams(new LinearLayout.LayoutParams(dp(14), 1));
                row.addView(sp);
            }
        }
        return row;
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}
