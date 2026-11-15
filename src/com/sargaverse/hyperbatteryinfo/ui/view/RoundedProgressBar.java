package com.sargaverse.hyperbatteryinfo.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * RoundedProgressBar - Custom Pill-shaped Progress Bar matching HyperOS Battery Health concept.
 * Features completely rounded track and progress caps with high-contrast accenting.
 */
public class RoundedProgressBar extends View {

    private int mProgress = 0;
    private int mMax = 100;
    private int mTrackColor = Color.parseColor("#2C2C2E");
    private int mProgressColor = Color.parseColor("#30D158");
    private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mRect = new RectF();

    public RoundedProgressBar(Context context) {
        super(context);
    }

    public void setProgress(int progress) {
        this.mProgress = Math.max(0, Math.min(mMax, progress));
        postInvalidate();
    }

    public void setMax(int max) {
        this.mMax = Math.max(1, max);
        postInvalidate();
    }

    public void setColors(int trackColor, int progressColor) {
        this.mTrackColor = trackColor;
        this.mProgressColor = progressColor;
        postInvalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        float radius = h / 2f;

        // 1. Draw Background Track (Pill Shaped)
        mPaint.setColor(mTrackColor);
        mRect.set(0, 0, w, h);
        canvas.drawRoundRect(mRect, radius, radius, mPaint);

        // 2. Draw Progress (Pill Shaped)
        if (mProgress > 0) {
            float progressW = (w * mProgress) / (float) mMax;
            progressW = Math.max(h, Math.min(w, progressW));
            mPaint.setColor(mProgressColor);
            mRect.set(0, 0, progressW, h);
            canvas.drawRoundRect(mRect, radius, radius, mPaint);
        }
    }
}
