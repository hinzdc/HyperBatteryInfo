package com.sargaverse.hyperbatteryinfo.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Insets;
import android.os.Build;
import android.util.AttributeSet;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * SafeAreaLayout - Global unified layout container providing edge-to-edge support
 * with full cutout, status bar, gesture pill, and navigation bar protection.
 *
 * Implements Android WindowInsetsCompat / WindowInsets.Type mechanisms:
 * - WindowInsets.Type.statusBars()
 * - WindowInsets.Type.navigationBars()
 * - WindowInsets.Type.displayCutout()
 * - WindowInsets.Type.systemGestures()
 *
 * Avoids double-insets while ensuring headers never clip behind punch holes
 * and bottom content never clips behind navigation gestures.
 */
public class SafeAreaLayout extends FrameLayout {

    public interface OnSafeInsetsChangedListener {
        void onSafeInsetsChanged(int top, int bottom, int left, int right);
    }

    private int mTopSafe = 0;
    private int mBottomSafe = 0;
    private int mLeftSafe = 0;
    private int mRightSafe = 0;
    private OnSafeInsetsChangedListener mInsetsListener;

    public SafeAreaLayout(Context context) {
        super(context);
        init(context);
    }

    public SafeAreaLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public SafeAreaLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        if (context instanceof Activity) {
            Activity activity = (Activity) context;
            // Allow drawing into cutout and system bars
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WindowManager.LayoutParams params = activity.getWindow().getAttributes();
                params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
                activity.getWindow().setAttributes(params);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                activity.getWindow().setDecorFitsSystemWindows(false);
            }
        }

        setOnApplyWindowInsetsListener((v, insets) -> {
            int top = 0;
            int bottom = 0;
            int left = 0;
            int right = 0;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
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

            // Fallback for punch-hole camera on HyperOS / Android 14-16 devices
            float density = getResources().getDisplayMetrics().density;
            int fallbackTop = (int) (38 * density);
            int fallbackBottom = (int) (24 * density);

            mTopSafe = Math.max(top, fallbackTop);
            mBottomSafe = Math.max(bottom, fallbackBottom);
            mLeftSafe = left;
            mRightSafe = right;

            if (mInsetsListener != null) {
                mInsetsListener.onSafeInsetsChanged(mTopSafe, mBottomSafe, mLeftSafe, mRightSafe);
            }

            return insets;
        });
    }

    public void setOnSafeInsetsChangedListener(OnSafeInsetsChangedListener listener) {
        this.mInsetsListener = listener;
        if (mTopSafe > 0 || mBottomSafe > 0) {
            listener.onSafeInsetsChanged(mTopSafe, mBottomSafe, mLeftSafe, mRightSafe);
        }
    }

    public int getTopSafe() {
        return mTopSafe;
    }

    public int getBottomSafe() {
        return mBottomSafe;
    }

    public int getLeftSafe() {
        return mLeftSafe;
    }

    public int getRightSafe() {
        return mRightSafe;
    }
}
