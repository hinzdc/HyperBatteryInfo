package com.sargaverse.hyperbatteryinfo.ui;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowMetrics;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.sargaverse.hyperbatteryinfo.R;
import com.sargaverse.hyperbatteryinfo.data.AppSettingsManager;
import com.sargaverse.hyperbatteryinfo.data.SetupStatusManager;

import java.util.concurrent.ExecutorService;

/**
 * Compact first-run setup & permissions wizard dialog matching HBI's ThemeTokens and localization.
 * Supports Root access, Android Notification Permission, and Optional Xposed Integration.
 */
public class SetupWizardDialog {

    public interface HostCallbacks {
        void onRequestNotificationPermission();
        void onOpenNotificationSettings();
        void onWizardCompleted();
    }

    private final DashboardActivity mActivity;
    private final DashboardActivity.ThemeTokens mTokens;
    private final ExecutorService mBgExecutor;
    private final HostCallbacks mCallbacks;
    private final boolean mFirstRunMode;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    private Dialog mDialog;
    private boolean mProbeRunning = false;
    private boolean mScRestartWaitingStart = false;
    private SetupStatusManager.SetupSnapshot mLastSnapshot;

    // Live views per card
    private TextView mRootIconBadge;
    private TextView mRootStatusTv;
    private TextView mRootBtn;

    private TextView mNotifIconBadge;
    private TextView mNotifStatusTv;
    private TextView mNotifBtn;

    private TextView mXposedIconBadge;
    private TextView mXposedStatusTv;
    private TextView mXposedManagerBtn;
    private TextView mXposedRestartScBtn;
    private TextView mXposedSkipBtn;

    private TextView mRefreshBtn;
    private TextView mContinueBtn;

    public SetupWizardDialog(DashboardActivity activity,
                             DashboardActivity.ThemeTokens tokens,
                             ExecutorService bgExecutor,
                             boolean firstRunMode,
                             HostCallbacks callbacks) {
        this.mActivity = activity;
        this.mTokens = tokens;
        this.mBgExecutor = bgExecutor;
        this.mFirstRunMode = firstRunMode;
        this.mCallbacks = callbacks;
    }

    public boolean isShowing() {
        return mDialog != null && mDialog.isShowing();
    }

    public void dismissIfShowing() {
        if (mDialog != null && mDialog.isShowing()) {
            try {
                mDialog.dismiss();
            } catch (Throwable ignored) {}
        }
    }

    public void show() {
        if (isShowing() || mActivity.isFinishing() || mActivity.isDestroyed()) return;

        mDialog = new Dialog(mActivity);
        mDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        mDialog.setCancelable(!mFirstRunMode);
        mDialog.setCanceledOnTouchOutside(!mFirstRunMode);

        Rect safeViewport = computeSafeViewportBounds();
        int dialogWidth = Math.max(dp(260), (int) (safeViewport.width() * 0.94f));
        int maxDialogHeight = Math.max(dp(260), (int) (safeViewport.height() * 0.90f));

        BoundedMaxHeightLayout root = new BoundedMaxHeightLayout(mActivity, maxDialogHeight);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(18), dp(18), dp(16));
        GradientDrawable dialogBg = new GradientDrawable();
        dialogBg.setColor(mTokens.background);
        dialogBg.setCornerRadius(dp(20));
        dialogBg.setStroke(dp(1), mTokens.cardBorder);
        root.setBackground(dialogBg);
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                Insets bars = insets.getInsetsIgnoringVisibility(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                WindowMetrics metrics = mActivity.getWindowManager().getCurrentWindowMetrics();
                Rect b = metrics.getBounds();
                int safeH = Math.max(dp(260), b.height() - bars.top - bars.bottom);
                root.setMaxHeightPx((int) (safeH * 0.90f));
                return insets;
            });
        }

        // Header
        TextView tvTitle = new TextView(mActivity);
        tvTitle.setText(R.string.wizard_title);
        tvTitle.setTextColor(mTokens.textPrimary);
        tvTitle.setTextSize(19);
        tvTitle.setTypeface(null, Typeface.BOLD);
        root.addView(tvTitle);

        TextView tvSub = new TextView(mActivity);
        tvSub.setText(R.string.wizard_subtitle);
        tvSub.setTextColor(mTokens.textSecondary);
        tvSub.setTextSize(12);
        tvSub.setPadding(0, dp(6), 0, dp(12));
        root.addView(tvSub);

        ScrollView scroll = new ScrollView(mActivity);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams scrollLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        scroll.setLayoutParams(scrollLp);

        LinearLayout cardsCol = new LinearLayout(mActivity);
        cardsCol.setOrientation(LinearLayout.VERTICAL);

        // 1. Root card
        LinearLayout rootCard = buildItemCard();
        mRootIconBadge = createStatusIconBadge();
        mRootStatusTv = createStatusTextView();
        mRootBtn = createSmallActionButton(mActivity.getString(R.string.wizard_root_btn_grant), true);
        mRootBtn.setOnClickListener(v -> refreshAsync(true));
        populateCard(rootCard, mRootIconBadge,
                mActivity.getString(R.string.wizard_root_title),
                mActivity.getString(R.string.wizard_root_desc),
                mRootStatusTv,
                mRootBtn);
        cardsCol.addView(rootCard);

        // 2. Notification card
        LinearLayout notifCard = buildItemCard();
        mNotifIconBadge = createStatusIconBadge();
        mNotifStatusTv = createStatusTextView();
        mNotifBtn = createSmallActionButton(mActivity.getString(R.string.wizard_notif_btn_grant), true);
        mNotifBtn.setOnClickListener(v -> onNotificationActionClicked());
        populateCard(notifCard, mNotifIconBadge,
                mActivity.getString(R.string.wizard_notif_title),
                mActivity.getString(R.string.wizard_notif_desc),
                mNotifStatusTv,
                mNotifBtn);
        cardsCol.addView(notifCard);

        // 3. Optional Xposed card
        LinearLayout xposedCard = buildItemCard();
        mXposedIconBadge = createStatusIconBadge();
        mXposedStatusTv = createStatusTextView();
        mXposedManagerBtn = createSmallActionButton(mActivity.getString(R.string.wizard_xposed_btn_manager), false);
        mXposedManagerBtn.setOnClickListener(v -> onOpenManagerOrGuideClicked());

        mXposedRestartScBtn = createSmallActionButton(mActivity.getString(R.string.wizard_xposed_btn_restart_sc), true);
        mXposedRestartScBtn.setVisibility(View.GONE);
        mXposedRestartScBtn.setOnClickListener(v -> confirmAndRestartSecurityCenter());

        mXposedSkipBtn = createSmallActionButton(mActivity.getString(R.string.wizard_xposed_btn_skip), false);
        mXposedSkipBtn.setMinWidth(dp(84));
        if (mActivity.getResources().getConfiguration().fontScale <= 1.2f) {
            mXposedSkipBtn.setMaxLines(1);
        }
        mXposedSkipBtn.setOnClickListener(v -> {
            mScRestartWaitingStart = false;
            AppSettingsManager prefs = AppSettingsManager.getInstance(mActivity);
            prefs.setXposedSkipped(!prefs.isXposedSkipped());
            refreshAsync(false);
        });

        populateCard(xposedCard, mXposedIconBadge,
                mActivity.getString(R.string.wizard_xposed_title),
                mActivity.getString(R.string.wizard_xposed_desc),
                mXposedStatusTv,
                mXposedManagerBtn, mXposedRestartScBtn, mXposedSkipBtn);
        cardsCol.addView(xposedCard);

        scroll.addView(cardsCol);
        root.addView(scroll);

        // Footer buttons: responsive horizontal split on standard scale, stacked on extreme fontScale/narrow width
        float fontScale = mActivity.getResources().getConfiguration().fontScale;
        boolean stackFooter = (dialogWidth < dp(300)) || (fontScale > 1.35f);

        LinearLayout footer = new LinearLayout(mActivity);
        footer.setOrientation(stackFooter ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        footer.setPadding(0, dp(12), 0, 0);

        mRefreshBtn = createFooterButton(mActivity.getString(R.string.wizard_btn_refresh), false);
        mRefreshBtn.setOnClickListener(v -> refreshAsync(false));

        mContinueBtn = createFooterButton(
                mActivity.getString(mFirstRunMode ? R.string.wizard_btn_continue : R.string.wizard_btn_finish),
                true);
        mContinueBtn.setOnClickListener(v -> {
            AppSettingsManager.getInstance(mActivity).setSetupWizardCompleted(true);
            dismissIfShowing();
            if (mCallbacks != null) {
                mCallbacks.onWizardCompleted();
            }
        });

        if (stackFooter) {
            LinearLayout.LayoutParams contLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            contLp.setMargins(0, 0, 0, dp(8));
            mContinueBtn.setLayoutParams(contLp);

            LinearLayout.LayoutParams refLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mRefreshBtn.setLayoutParams(refLp);

            footer.addView(mContinueBtn);
            footer.addView(mRefreshBtn);
        } else {
            LinearLayout.LayoutParams refLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            refLp.setMargins(0, 0, dp(10), 0);
            mRefreshBtn.setLayoutParams(refLp);

            LinearLayout.LayoutParams contLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f);
            mContinueBtn.setLayoutParams(contLp);

            footer.addView(mRefreshBtn);
            footer.addView(mContinueBtn);
        }

        root.addView(footer);

        mDialog.setContentView(root);
        Window w = mDialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setGravity(Gravity.CENTER);
            w.setLayout(dialogWidth, ViewGroup.LayoutParams.WRAP_CONTENT);
        }

        // Initial GRAY "Checking..." state before async probe
        applyPendingInitialUi();
        mDialog.show();
        refreshAsync(false);
    }

    public void refreshAsync(final boolean userTriggeredRoot) {
        if (!isShowing() || mProbeRunning) return;
        mProbeRunning = true;
        if (mRefreshBtn != null) mRefreshBtn.setEnabled(false);

        mBgExecutor.execute(() -> {
            SetupStatusManager.SetupSnapshot snap = null;
            try {
                snap = SetupStatusManager.probeAll(mActivity, userTriggeredRoot);
            } catch (Throwable ignored) {}
            final SetupStatusManager.SetupSnapshot finalSnap = snap;
            mMainHandler.post(() -> {
                mProbeRunning = false;
                if (mRefreshBtn != null) mRefreshBtn.setEnabled(true);
                if (isShowing() && finalSnap != null) {
                    mLastSnapshot = finalSnap;
                    applySnapshotToUi(finalSnap);
                }
            });
        });
    }

    private void applyPendingInitialUi() {
        applyBadge(mRootIconBadge, SetupStatusManager.Indicator.GRAY);
        mRootStatusTv.setText(R.string.wizard_status_checking);
        mRootStatusTv.setTextColor(mTokens.textSecondary);

        applyBadge(mNotifIconBadge, SetupStatusManager.Indicator.GRAY);
        mNotifStatusTv.setText(R.string.wizard_status_checking);
        mNotifStatusTv.setTextColor(mTokens.textSecondary);

        applyBadge(mXposedIconBadge, SetupStatusManager.Indicator.GRAY);
        mXposedStatusTv.setText(R.string.wizard_status_checking);
        mXposedStatusTv.setTextColor(mTokens.textSecondary);
    }

    private void applySnapshotToUi(SetupStatusManager.SetupSnapshot snap) {
        // 1. Root
        applyBadge(mRootIconBadge, snap.rootIndicator);
        if (snap.rootState == SetupStatusManager.RootState.GRANTED) {
            mRootStatusTv.setText(R.string.wizard_root_granted);
            mRootStatusTv.setTextColor(mTokens.accentGreen);
            mRootBtn.setVisibility(View.GONE);
        } else if (snap.rootState == SetupStatusManager.RootState.DENIED) {
            mRootStatusTv.setText(R.string.wizard_root_denied);
            mRootStatusTv.setTextColor(mTokens.accentRed);
            mRootBtn.setText(R.string.wizard_root_btn_retry);
            mRootBtn.setVisibility(View.VISIBLE);
        } else {
            mRootStatusTv.setText(R.string.wizard_root_pending);
            mRootStatusTv.setTextColor(mTokens.accentOrange);
            mRootBtn.setText(R.string.wizard_root_btn_grant);
            mRootBtn.setVisibility(View.VISIBLE);
        }

        // 2. Notifications
        applyBadge(mNotifIconBadge, snap.notifIndicator);
        if (snap.notifState == SetupStatusManager.NotifState.GRANTED) {
            mNotifStatusTv.setText(R.string.status_perm_granted);
            mNotifStatusTv.setTextColor(mTokens.accentGreen);
            mNotifBtn.setVisibility(View.GONE);
        } else if (snap.notifState == SetupStatusManager.NotifState.NEEDS_RUNTIME_REQUEST) {
            mNotifStatusTv.setText(R.string.status_perm_not_granted);
            mNotifStatusTv.setTextColor(mTokens.accentOrange);
            mNotifBtn.setText(R.string.wizard_notif_btn_grant);
            mNotifBtn.setVisibility(View.VISIBLE);
        } else {
            mNotifStatusTv.setText(R.string.status_perm_blocked);
            mNotifStatusTv.setTextColor(mTokens.accentRed);
            mNotifBtn.setText(R.string.wizard_notif_btn_settings);
            mNotifBtn.setVisibility(View.VISIBLE);
        }

        // 3. Optional Xposed
        applyBadge(mXposedIconBadge, snap.xposedIndicator);
        if (snap.xposedState == SetupStatusManager.XposedState.ACTIVE_IN_SECURITY_CENTER) {
            mScRestartWaitingStart = false;
            String procLabel = (snap.activeScProcess != null && !snap.activeScProcess.isEmpty())
                    ? snap.activeScProcess : ("PID " + snap.activeScPid);
            mXposedStatusTv.setText(mActivity.getString(R.string.wizard_xposed_active, procLabel));
            mXposedStatusTv.setTextColor(mTokens.accentGreen);
            mXposedManagerBtn.setVisibility(View.GONE);
            mXposedRestartScBtn.setVisibility(snap.scProcessRunning ? View.VISIBLE : View.GONE);
            mXposedSkipBtn.setVisibility(View.GONE);
        } else if (snap.xposedSkipped) {
            mScRestartWaitingStart = false;
            mXposedStatusTv.setText(R.string.wizard_xposed_skipped);
            mXposedStatusTv.setTextColor(mTokens.textSecondary);
            mXposedManagerBtn.setVisibility(View.GONE);
            mXposedRestartScBtn.setVisibility(View.GONE);
            mXposedSkipBtn.setText(R.string.wizard_xposed_btn_unskip);
            mXposedSkipBtn.setVisibility(View.VISIBLE);
        } else {
            mXposedSkipBtn.setText(R.string.wizard_xposed_btn_skip);
            mXposedSkipBtn.setVisibility(View.VISIBLE);
            mXposedManagerBtn.setText(snap.hasManagerLauncher
                    ? R.string.wizard_xposed_btn_manager
                    : R.string.wizard_xposed_btn_manual);
            mXposedManagerBtn.setVisibility(View.VISIBLE);

            if (snap.xposedState == SetupStatusManager.XposedState.NOT_INSTALLED) {
                mScRestartWaitingStart = false;
                mXposedStatusTv.setText(R.string.wizard_xposed_not_installed);
                mXposedStatusTv.setTextColor(mTokens.textSecondary);
                mXposedRestartScBtn.setVisibility(View.GONE);
            } else if (snap.xposedState == SetupStatusManager.XposedState.INSTALLED_NOT_ENABLED) {
                mScRestartWaitingStart = false;
                mXposedStatusTv.setText(R.string.wizard_xposed_not_enabled);
                mXposedStatusTv.setTextColor(mTokens.accentOrange);
                mXposedRestartScBtn.setVisibility(View.GONE);
            } else if (snap.xposedState == SetupStatusManager.XposedState.ENABLED_NO_SCOPE) {
                mScRestartWaitingStart = false;
                mXposedStatusTv.setText(R.string.wizard_xposed_no_scope);
                mXposedStatusTv.setTextColor(mTokens.accentOrange);
                mXposedRestartScBtn.setVisibility(View.GONE);
            } else if (snap.scProcessRunning) {
                // ENABLED_NOT_LOADED while Security Center process is currently running (unverified)
                mScRestartWaitingStart = false;
                mXposedStatusTv.setText(R.string.wizard_xposed_running_unverified);
                mXposedStatusTv.setTextColor(mTokens.accentOrange);
                mXposedRestartScBtn.setVisibility(View.VISIBLE);
            } else {
                // ENABLED_NOT_LOADED and Security Center is not running (e.g. stopped silently)
                mXposedStatusTv.setText(mScRestartWaitingStart
                        ? R.string.wizard_sc_restart_stopped_waiting
                        : R.string.wizard_xposed_not_loaded);
                mXposedStatusTv.setTextColor(mTokens.accentOrange);
                mXposedRestartScBtn.setVisibility(View.GONE);
            }
        }
    }

    private void onNotificationActionClicked() {
        if (mLastSnapshot != null
                && mLastSnapshot.notifState == SetupStatusManager.NotifState.NEEDS_RUNTIME_REQUEST
                && Build.VERSION.SDK_INT >= 33) {
            if (mCallbacks != null) {
                mCallbacks.onRequestNotificationPermission();
            }
        } else {
            if (mCallbacks != null) {
                mCallbacks.onOpenNotificationSettings();
            }
        }
    }

    private void onOpenManagerOrGuideClicked() {
        if (mLastSnapshot != null && mLastSnapshot.hasManagerLauncher && mLastSnapshot.managerPackage != null) {
            Intent launch = SetupStatusManager.buildManagerLaunchIntent(mActivity, mLastSnapshot.managerPackage);
            if (launch != null) {
                try {
                    mActivity.startActivity(launch);
                    return;
                } catch (Throwable ignored) {}
            }
        }
        new AlertDialog.Builder(mActivity)
                .setTitle(R.string.wizard_xposed_manual_title)
                .setMessage(R.string.wizard_xposed_manual_msg)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void confirmAndRestartSecurityCenter() {
        if (mLastSnapshot == null
                || (mLastSnapshot.xposedState != SetupStatusManager.XposedState.ENABLED_NOT_LOADED
                && mLastSnapshot.xposedState != SetupStatusManager.XposedState.ACTIVE_IN_SECURITY_CENTER)) {
            Toast.makeText(mActivity, R.string.wizard_sc_restart_blocked, Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(mActivity)
                .setTitle(R.string.wizard_sc_restart_title)
                .setMessage(R.string.wizard_sc_restart_msg)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.wizard_sc_restart_confirm, (d, which) -> executeSecurityCenterRestart())
                .show();
    }

    private void executeSecurityCenterRestart() {
        if (mXposedRestartScBtn != null) mXposedRestartScBtn.setEnabled(false);
        Toast.makeText(mActivity, R.string.wizard_sc_restarting, Toast.LENGTH_SHORT).show();

        mBgExecutor.execute(() -> {
            SetupStatusManager.ScRestartResult res = SetupStatusManager.restartSecurityCenterAndVerify(mActivity);
            SetupStatusManager.SetupSnapshot post = SetupStatusManager.probeAll(mActivity, false);
            mMainHandler.post(() -> {
                if (mXposedRestartScBtn != null) mXposedRestartScBtn.setEnabled(true);
                if (!isShowing()) return;

                if (res.restarted && !res.scRunning) {
                    mScRestartWaitingStart = true;
                } else if ("already_stopped".equals(res.errorReason)) {
                    mScRestartWaitingStart = true;
                } else {
                    mScRestartWaitingStart = false;
                }

                mLastSnapshot = post;
                applySnapshotToUi(post);

                if (res.moduleVerifiedActive) {
                    Toast.makeText(mActivity, R.string.wizard_sc_restart_ok, Toast.LENGTH_LONG).show();
                } else if (res.restarted && !res.scRunning) {
                    Toast.makeText(mActivity, R.string.wizard_sc_restart_stopped_waiting, Toast.LENGTH_LONG).show();
                } else if (res.restarted && res.scRunning) {
                    Toast.makeText(mActivity, mActivity.getString(R.string.wizard_sc_restart_unverified, res.newPids), Toast.LENGTH_LONG).show();
                } else if ("module_not_active_or_scoped".equals(res.errorReason)) {
                    Toast.makeText(mActivity, R.string.wizard_sc_restart_blocked, Toast.LENGTH_LONG).show();
                } else if (!"cooldown".equals(res.errorReason) && !"restart_in_progress".equals(res.errorReason)) {
                    applyBadge(mXposedIconBadge, SetupStatusManager.Indicator.RED);
                    Toast.makeText(mActivity, R.string.wizard_sc_restart_failed, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private LinearLayout buildItemCard() {
        LinearLayout card = new LinearLayout(mActivity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(mTokens.cardBackground);
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), mTokens.cardBorder);
        card.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(10));
        card.setLayoutParams(lp);
        return card;
    }

    private TextView createStatusIconBadge() {
        TextView badge = new TextView(mActivity);
        badge.setGravity(Gravity.CENTER);
        badge.setTextSize(13);
        badge.setTypeface(null, Typeface.BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(26), dp(26));
        lp.setMargins(0, 0, dp(10), 0);
        badge.setLayoutParams(lp);
        return badge;
    }

    private void applyBadge(TextView badge, SetupStatusManager.Indicator indicator) {
        if (badge == null) return;
        int color;
        String symbol;
        if (indicator == SetupStatusManager.Indicator.GREEN) {
            color = mTokens.accentGreen;
            symbol = "\u2713";
        } else if (indicator == SetupStatusManager.Indicator.YELLOW) {
            color = mTokens.accentOrange;
            symbol = "!";
        } else if (indicator == SetupStatusManager.Indicator.RED) {
            color = mTokens.accentRed;
            symbol = "\u2715";
        } else {
            color = mTokens.textSecondary;
            symbol = "\u25CB";
        }
        badge.setText(symbol);
        badge.setTextColor(color);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(Color.argb(38, Color.red(color), Color.green(color), Color.blue(color)));
        bg.setStroke(dp(1), Color.argb(120, Color.red(color), Color.green(color), Color.blue(color)));
        badge.setBackground(bg);
    }

    private TextView createStatusTextView() {
        TextView tv = new TextView(mActivity);
        tv.setTextSize(12);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, dp(6), 0, dp(4));
        return tv;
    }

    private void populateCard(LinearLayout card, TextView badge, String title, String desc,
                              TextView statusTv, TextView... actionButtons) {
        LinearLayout header = new LinearLayout(mActivity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(badge);

        TextView tvTitle = new TextView(mActivity);
        tvTitle.setText(title);
        tvTitle.setTextColor(mTokens.textPrimary);
        tvTitle.setTextSize(14);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(tvTitle);
        card.addView(header);

        TextView tvDesc = new TextView(mActivity);
        tvDesc.setText(desc);
        tvDesc.setTextColor(mTokens.textSecondary);
        tvDesc.setTextSize(11);
        tvDesc.setPadding(0, dp(6), 0, 0);
        card.addView(tvDesc);

        card.addView(statusTv);

        WrapButtonRow btnRow = new WrapButtonRow(mActivity, dp(8), dp(8));
        btnRow.setPadding(0, dp(6), 0, 0);
        for (TextView b : actionButtons) {
            b.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            btnRow.addView(b);
        }
        card.addView(btnRow);
    }

    private TextView createSmallActionButton(String text, boolean primary) {
        TextView btn = new TextView(mActivity);
        btn.setText(text);
        btn.setGravity(Gravity.CENTER);
        btn.setMinHeight(dp(34));
        btn.setTextSize(12);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setPadding(dp(14), dp(7), dp(14), dp(7));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(8));
        if (primary) {
            bg.setColor(mTokens.accentBlue);
            btn.setTextColor(Color.WHITE);
        } else {
            bg.setColor(mTokens.buttonSecondaryBg);
            bg.setStroke(dp(1), mTokens.buttonSecondaryBorder);
            btn.setTextColor(mTokens.buttonSecondaryText);
        }
        btn.setBackground(bg);
        return btn;
    }

    private TextView createFooterButton(String text, boolean primary) {
        TextView btn = new TextView(mActivity);
        btn.setText(text);
        btn.setGravity(Gravity.CENTER);
        btn.setMinWidth(dp(104));
        btn.setMinHeight(dp(44));
        btn.setMaxLines(2);
        btn.setTextSize(13);
        btn.setTypeface(null, Typeface.BOLD);
        btn.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(12));
        if (primary) {
            bg.setColor(mTokens.accentGreen);
            btn.setTextColor(Color.WHITE);
        } else {
            bg.setColor(mTokens.cardBackground);
            bg.setStroke(dp(1), mTokens.cardBorder);
            btn.setTextColor(mTokens.textPrimary);
        }
        btn.setBackground(bg);
        return btn;
    }

    private Rect computeSafeViewportBounds() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = mActivity.getWindowManager().getCurrentWindowMetrics();
            Rect bounds = metrics.getBounds();
            Insets insets = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            int w = Math.max(dp(260), bounds.width() - insets.left - insets.right);
            int h = Math.max(dp(260), bounds.height() - insets.top - insets.bottom);
            return new Rect(0, 0, w, h);
        }
        DisplayMetrics dm = mActivity.getResources().getDisplayMetrics();
        return new Rect(0, 0, dm.widthPixels, Math.max(dp(260), dm.heightPixels - dp(64)));
    }

    private static final class BoundedMaxHeightLayout extends LinearLayout {
        private int mMaxHeightPx;

        BoundedMaxHeightLayout(DashboardActivity ctx, int maxHeightPx) {
            super(ctx);
            mMaxHeightPx = maxHeightPx;
        }

        void setMaxHeightPx(int maxHeightPx) {
            if (maxHeightPx > 0 && mMaxHeightPx != maxHeightPx) {
                mMaxHeightPx = maxHeightPx;
                requestLayout();
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int hMode = MeasureSpec.getMode(heightMeasureSpec);
            int hSize = MeasureSpec.getSize(heightMeasureSpec);
            int specCap = (hMode != MeasureSpec.UNSPECIFIED && hSize > 0)
                    ? (int) (hSize * 0.90f)
                    : mMaxHeightPx;
            int cap = (mMaxHeightPx > 0 && specCap > 0)
                    ? Math.min(mMaxHeightPx, specCap)
                    : Math.max(mMaxHeightPx, specCap);
            if (cap > 0 && (hMode == MeasureSpec.UNSPECIFIED || hSize > cap)) {
                heightMeasureSpec = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST);
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }

    /**
     * Responsive horizontal button row that wraps onto additional rows cleanly instead of squeezing buttons.
     */
    private static final class WrapButtonRow extends ViewGroup {
        private final int mHGap;
        private final int mVGap;

        WrapButtonRow(DashboardActivity ctx, int hGap, int vGap) {
            super(ctx);
            mHGap = hGap;
            mVGap = vGap;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int maxWidth = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
                    ? Integer.MAX_VALUE
                    : Math.max(0, MeasureSpec.getSize(widthMeasureSpec) - getPaddingLeft() - getPaddingRight());

            int rowWidth = 0;
            int rowHeight = 0;
            int totalWidth = 0;
            int totalHeight = 0;

            int count = getChildCount();
            for (int i = 0; i < count; i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;

                int childWSpec = MeasureSpec.makeMeasureSpec(
                        maxWidth == Integer.MAX_VALUE ? 0 : maxWidth,
                        maxWidth == Integer.MAX_VALUE ? MeasureSpec.UNSPECIFIED : MeasureSpec.AT_MOST);
                int childHSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
                child.measure(childWSpec, childHSpec);

                int cw = child.getMeasuredWidth();
                int ch = child.getMeasuredHeight();

                int nextWidth = (rowWidth == 0) ? cw : (rowWidth + mHGap + cw);
                if (rowWidth > 0 && nextWidth > maxWidth) {
                    totalWidth = Math.max(totalWidth, rowWidth);
                    totalHeight += rowHeight + mVGap;
                    rowWidth = cw;
                    rowHeight = ch;
                } else {
                    rowWidth = nextWidth;
                    rowHeight = Math.max(rowHeight, ch);
                }
            }

            if (rowWidth > 0 || rowHeight > 0) {
                totalWidth = Math.max(totalWidth, rowWidth);
                totalHeight += rowHeight;
            }

            int desiredW = totalWidth + getPaddingLeft() + getPaddingRight();
            int desiredH = totalHeight + getPaddingTop() + getPaddingBottom();
            setMeasuredDimension(
                    resolveSize(desiredW, widthMeasureSpec),
                    resolveSize(desiredH, heightMeasureSpec));
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int contentWidth = Math.max(0, (r - l) - getPaddingLeft() - getPaddingRight());
            int x = getPaddingLeft();
            int y = getPaddingTop();
            int rowHeight = 0;

            int count = getChildCount();
            for (int i = 0; i < count; i++) {
                View child = getChildAt(i);
                if (child.getVisibility() == GONE) continue;

                int cw = child.getMeasuredWidth();
                int ch = child.getMeasuredHeight();

                if (x > getPaddingLeft() && (x - getPaddingLeft() + cw) > contentWidth) {
                    x = getPaddingLeft();
                    y += rowHeight + mVGap;
                    rowHeight = 0;
                }

                child.layout(x, y, x + cw, y + ch);
                x += cw + mHGap;
                rowHeight = Math.max(rowHeight, ch);
            }
        }
    }

    private int dp(int v) {
        return (int) (v * mActivity.getResources().getDisplayMetrics().density + 0.5f);
    }
}
