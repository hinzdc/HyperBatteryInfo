package com.sargaverse.hyperbatteryinfo.protection;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * 4-segment battery health bar with indicator dot and tier labels
 * matching HyperOS Battery Protection (Poor / Normal / Good / Excellent).
 */
public class HealthSegmentedBarView extends View {

    private static final int[][] SEGMENT_COLORS = {
            {Color.parseColor("#D93A33"), Color.parseColor("#E0453A")}, // Poor
            {Color.parseColor("#E24A33"), Color.parseColor("#F0A23A")}, // Normal
            {Color.parseColor("#E2B33A"), Color.parseColor("#66C85C")}, // Good
            {Color.parseColor("#5CCB5F"), Color.parseColor("#4CBB55")}  // Excellent
    };

    private final Paint mBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDotFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDotRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();

    private String[] mLabels = {"Poor", "Normal", "Good", "Excellent"};
    private int mHealthPercent = -1;
    private int mActiveTier = -1;
    private boolean mDarkMode = false;

    public HealthSegmentedBarView(Context context) {
        super(context);
        mLabelPaint.setTextSize(dp(12));
        mLabelPaint.setTextAlign(Paint.Align.CENTER);
        mDotRingPaint.setStyle(Paint.Style.STROKE);
        mDotRingPaint.setStrokeWidth(dp(2.5f));
    }

    public void setData(int healthPercent, int activeTier, String[] labels, boolean darkMode) {
        mHealthPercent = healthPercent;
        mActiveTier = activeTier;
        if (labels != null && labels.length == 4) {
            mLabels = labels;
        }
        mDarkMode = darkMode;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredH = Math.round(dp(42));
        int w = resolveSize(400, widthMeasureSpec);
        int h = resolveSize(desiredH, heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        if (w <= 0) return;

        float barHeight = dp(9);
        float gap = dp(4);
        float segWidth = (w - gap * 3f) / 4f;
        float top = dp(4);
        float radius = barHeight / 2f;

        for (int i = 0; i < 4; i++) {
            float left = i * (segWidth + gap);
            float right = left + segWidth;
            mRect.set(left, top, right, top + barHeight);
            mBarPaint.setShader(new LinearGradient(
                    left, top, right, top,
                    SEGMENT_COLORS[i][0], SEGMENT_COLORS[i][1],
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(mRect, radius, radius, mBarPaint);

            mLabelPaint.setTypeface(i == mActiveTier
                    ? Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    : Typeface.DEFAULT);
            mLabelPaint.setColor(i == mActiveTier
                    ? (mDarkMode ? Color.WHITE : Color.BLACK)
                    : (mDarkMode ? Color.parseColor("#8E8E93") : Color.parseColor("#6C6C70")));
            canvas.drawText(mLabels[i], left + segWidth / 2f, top + barHeight + dp(20), mLabelPaint);
        }

        // Indicator dot along active segment (map 60..100% smoothly across 4 segments)
        if (mHealthPercent > 0 && mActiveTier >= 0) {
            float dotX;
            if (mActiveTier == 3) {
                float frac = Math.min(1f, Math.max(0.15f, (mHealthPercent - 95f) / 5f));
                dotX = 3f * (segWidth + gap) + segWidth * (0.25f + 0.65f * frac);
            } else if (mActiveTier == 2) {
                float frac = Math.min(1f, Math.max(0f, (mHealthPercent - 90f) / 5f));
                dotX = 2f * (segWidth + gap) + segWidth * (0.15f + 0.7f * frac);
            } else if (mActiveTier == 1) {
                float frac = Math.min(1f, Math.max(0f, (mHealthPercent - 75f) / 15f));
                dotX = 1f * (segWidth + gap) + segWidth * (0.15f + 0.7f * frac);
            } else {
                dotX = segWidth * 0.5f;
            }
            float cy = top + barHeight / 2f;
            mDotFillPaint.setColor(mDarkMode ? Color.parseColor("#1C1C1E") : Color.WHITE);
            mDotRingPaint.setColor(Color.WHITE);
            canvas.drawCircle(dotX, cy, dp(5.5f), mDotFillPaint);
            canvas.drawCircle(dotX, cy, dp(4.5f), mDotRingPaint);
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
