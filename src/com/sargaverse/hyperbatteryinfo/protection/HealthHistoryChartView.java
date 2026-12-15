package com.sargaverse.hyperbatteryinfo.protection;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.view.View;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Minimalist HyperOS Battery Health History Graph:
 * - Y-axis health % labels + thin horizontal grid lines
 * - X-axis real date timeline
 * - Green health line (#4CBB55) with transparent green vertical gradient fill
 * - Empty state when no verified history points exist (no fabricated lines).
 */
public class HealthHistoryChartView extends View {

    public static final class HealthPoint {
        public final long timestampMs;
        public final String date;
        public final int soh;
        public final int cycles;
        public final boolean officialSource;

        public HealthPoint(long timestampMs, String date, int soh, int cycles, boolean officialSource) {
            this.timestampMs = timestampMs;
            this.date = date;
            this.soh = soh;
            this.cycles = cycles;
            this.officialSource = officialSource;
        }
    }

    private static final int LINE_COLOR = Color.parseColor("#4CBB55");

    private final Paint mLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mAxisLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mPointLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path mLinePath = new Path();
    private final Path mFillPath = new Path();

    private List<HealthPoint> mPoints = Collections.emptyList();
    private String mEmptyMessage = "";
    private boolean mDarkMode = false;

    public HealthHistoryChartView(Context context) {
        super(context);
        mLinePaint.setStyle(Paint.Style.STROKE);
        mLinePaint.setStrokeWidth(dp(2.5f));
        mLinePaint.setColor(LINE_COLOR);
        mLinePaint.setStrokeCap(Paint.Cap.ROUND);
        mLinePaint.setStrokeJoin(Paint.Join.ROUND);

        mGridPaint.setStyle(Paint.Style.STROKE);
        mGridPaint.setStrokeWidth(dp(0.8f));

        mAxisLabelPaint.setTextSize(dp(10.5f));

        mPointLabelPaint.setTextSize(dp(11.5f));
        mPointLabelPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));

        mDotPaint.setColor(LINE_COLOR);
        mDotPaint.setStyle(Paint.Style.FILL);
    }

    public void setHistory(List<HealthPoint> points,
                           String emptyMessage,
                           boolean darkMode) {
        mPoints = points != null ? points : Collections.emptyList();
        mEmptyMessage = emptyMessage != null ? emptyMessage : "";
        mDarkMode = darkMode;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int desiredH = Math.round(dp(120));
        int w = resolveSize(400, widthMeasureSpec);
        int h = resolveSize(desiredH, heightMeasureSpec);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;

        int mutedText = mDarkMode ? Color.parseColor("#8E8E93") : Color.parseColor("#6C6C70");
        int primaryText = mDarkMode ? Color.WHITE : Color.BLACK;
        int gridColor = mDarkMode ? Color.parseColor("#2C2C2E") : Color.parseColor("#E5E5EA");

        if (mPoints.isEmpty()) {
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setTextSize(dp(12f));
            tp.setColor(mutedText);
            int maxTextW = Math.max(1, (int) (w - dp(32)));
            StaticLayout layout = StaticLayout.Builder.obtain(
                            mEmptyMessage, 0, mEmptyMessage.length(), tp, maxTextW)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .build();
            canvas.save();
            canvas.translate(dp(16), Math.max(0f, (h - layout.getHeight()) / 2f));
            layout.draw(canvas);
            canvas.restore();
            return;
        }

        float padLeft = dp(38);
        float padRight = dp(12);
        float padTop = dp(18);
        float padBottom = dp(24);
        float plotW = Math.max(1f, w - padLeft - padRight);
        float plotH = Math.max(1f, h - padTop - padBottom);

        int minSoh = 100;
        int maxSoh = 0;
        for (HealthPoint pt : mPoints) {
            if (pt.soh < minSoh) minSoh = pt.soh;
            if (pt.soh > maxSoh) maxSoh = pt.soh;
        }
        int yLow = Math.max(0, minSoh - 2);
        int yHigh = Math.min(100, maxSoh + 2);
        if (yHigh - yLow < 4) {
            if (yLow >= 4) {
                yLow = Math.max(0, yHigh - 4);
            } else {
                yHigh = Math.min(100, yLow + 4);
            }
        }
        int yMid = (yLow + yHigh) / 2;

        // Thin horizontal grid lines + Y-axis health % labels
        mGridPaint.setColor(gridColor);
        mAxisLabelPaint.setColor(mutedText);
        mAxisLabelPaint.setTextAlign(Paint.Align.RIGHT);

        int[] yTicks = {yHigh, yMid, yLow};
        float[] yPos = {padTop, padTop + plotH * 0.5f, padTop + plotH};
        for (int i = 0; i < 3; i++) {
            canvas.drawLine(padLeft, yPos[i], w - padRight, yPos[i], mGridPaint);
            canvas.drawText(yTicks[i] + "%", padLeft - dp(6), yPos[i] + dp(3.5f), mAxisLabelPaint);
        }

        int count = mPoints.size();
        float[] xs = new float[count];
        float[] ys = new float[count];

        for (int i = 0; i < count; i++) {
            xs[i] = count == 1 ? padLeft + plotW * 0.5f : padLeft + (plotW * i) / (count - 1f);
            float norm = (yHigh - mPoints.get(i).soh) / (float) Math.max(1, yHigh - yLow);
            ys[i] = padTop + norm * plotH;
        }

        mLinePath.reset();
        mFillPath.reset();

        if (count == 1) {
            float dotX = xs[0];
            float dotY = ys[0];
            canvas.drawCircle(dotX, dotY, dp(4f), mDotPaint);
            mPointLabelPaint.setColor(primaryText);
            mPointLabelPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(mPoints.get(0).soh + "%", dotX, dotY - dp(8), mPointLabelPaint);
        } else {
            mLinePath.moveTo(xs[0], ys[0]);
            mFillPath.moveTo(xs[0], ys[0]);
            for (int i = 1; i < count; i++) {
                mLinePath.lineTo(xs[i], ys[i]);
                mFillPath.lineTo(xs[i], ys[i]);
            }
            mFillPath.lineTo(xs[count - 1], padTop + plotH);
            mFillPath.lineTo(xs[0], padTop + plotH);
            mFillPath.close();

            mFillPaint.setShader(new LinearGradient(
                    0, padTop, 0, padTop + plotH,
                    Color.argb(72, 76, 187, 85),
                    Color.argb(0, 76, 187, 85),
                    Shader.TileMode.CLAMP));
            canvas.drawPath(mFillPath, mFillPaint);
            canvas.drawPath(mLinePath, mLinePaint);

            for (int i = 0; i < count; i++) {
                canvas.drawCircle(xs[i], ys[i], (i == count - 1) ? dp(3.5f) : dp(2.2f), mDotPaint);
            }

            mPointLabelPaint.setColor(primaryText);
            mPointLabelPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(mPoints.get(0).soh + "%", xs[0], ys[0] - dp(7), mPointLabelPaint);

            mPointLabelPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(mPoints.get(count - 1).soh + "%", xs[count - 1], ys[count - 1] - dp(7), mPointLabelPaint);
        }

        // X-axis real date timeline labels (deduplicated so identical dates never repeat)
        float xLabelY = h - dp(4);
        mAxisLabelPaint.setColor(mutedText);
        String firstDate = formatDate(mPoints.get(0));
        String lastDate = formatDate(mPoints.get(count - 1));
        if (count == 1 || firstDate.equals(lastDate)) {
            mAxisLabelPaint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(firstDate, padLeft + plotW / 2f, xLabelY, mAxisLabelPaint);
        } else {
            mAxisLabelPaint.setTextAlign(Paint.Align.LEFT);
            canvas.drawText(firstDate, padLeft, xLabelY, mAxisLabelPaint);
            if (count >= 3) {
                int midIdx = findDistinctMiddleIndex(firstDate, lastDate);
                if (midIdx > 0 && midIdx < count - 1
                        && (xs[midIdx] - padLeft) > dp(64)
                        && ((w - padRight) - xs[midIdx]) > dp(64)) {
                    mAxisLabelPaint.setTextAlign(Paint.Align.CENTER);
                    canvas.drawText(formatDate(mPoints.get(midIdx)), xs[midIdx], xLabelY, mAxisLabelPaint);
                }
            }
            mAxisLabelPaint.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(lastDate, w - padRight, xLabelY, mAxisLabelPaint);
        }
    }

    private int findDistinctMiddleIndex(String firstDate, String lastDate) {
        int count = mPoints.size();
        int center = count / 2;
        for (int offset = 0; offset < count; offset++) {
            int candA = center + offset;
            if (candA > 0 && candA < count - 1) {
                String d = formatDate(mPoints.get(candA));
                if (!d.equals(firstDate) && !d.equals(lastDate)) return candA;
            }
            int candB = center - offset;
            if (candB > 0 && candB < count - 1 && candB != candA) {
                String d = formatDate(mPoints.get(candB));
                if (!d.equals(firstDate) && !d.equals(lastDate)) return candB;
            }
        }
        return -1;
    }

    private String formatDate(HealthPoint pt) {
        Locale sysLocale = Locale.getDefault();
        if (pt.date != null && pt.date.length() >= 10) {
            try {
                Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(pt.date.substring(0, 10));
                if (d != null) {
                    return new SimpleDateFormat("d MMM", sysLocale).format(d);
                }
            } catch (Throwable ignored) {}
        }
        if (pt.timestampMs > 0) {
            return new SimpleDateFormat("d MMM", sysLocale).format(new Date(pt.timestampMs));
        }
        return pt.date != null ? pt.date : "";
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }
}
