package com.sargaverse.hyperbatteryinfo.ui.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import com.sargaverse.hyperbatteryinfo.R;
import com.sargaverse.hyperbatteryinfo.data.AppSettingsManager;
import com.sargaverse.hyperbatteryinfo.ui.theme.ThemeManager;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * BatteryChartView - High-Performance Redesigned HyperOS Battery Telemetry & Analytical Chart.
 *
 * Performance & Architecture Optimizations:
 * - Near-zero per-frame allocation in onDraw: paints, colors, gradients and
 *   paths are cached/reused; only short-lived axis/scrub label strings are
 *   formatted per frame (keeps GC pressure and UI scroll jank low).
 * - Pre-allocated, dynamically expanding primitive coordinate buffers (mXCoords, mYCoords1, mYCoords2).
 * - Reusable segment pool and cached Path / RectF objects.
 * - Thread-safe snapshot reference updated only on data mutations (setData / addRealtimePoint).
 * - Cached locale-aware SimpleDateFormat instances.
 * - Fully localized empty states and scrub overlays.
 */
public class BatteryChartView extends View {

    public enum ChartMode {
        CONSUMPTION_DRAIN, // 0 - 100% (Green discharging, Red charging, Dashed projection)
        CHARGING_CURVE,    // Power (W) Blue & Temp (°C) Orange
        THERMAL_ANALYSIS,  // Batt Temp (°C) Orange & CPU Temp (°C) Red
        HEALTH_TREND       // Health % Green
    }

    public static class ChartPoint {
        public long timestamp;
        public float value1; // Primary (e.g. Battery %, Power W, Batt Temp)
        public float value2; // Secondary (e.g. Temp °C, CPU Temp)
        public boolean isEstimated;
        public boolean isCharging;

        public ChartPoint(long timestamp, float value1) {
            this(timestamp, value1, 0f, false, false);
        }

        public ChartPoint(long timestamp, float value1, boolean isCharging) {
            this(timestamp, value1, 0f, false, isCharging);
        }

        public ChartPoint(long timestamp, float value1, float value2, boolean isEstimated) {
            this(timestamp, value1, value2, isEstimated, false);
        }

        public ChartPoint(long timestamp, float value1, float value2, boolean isEstimated, boolean isCharging) {
            this.timestamp = timestamp;
            this.value1 = value1;
            this.value2 = value2;
            this.isEstimated = isEstimated;
            this.isCharging = isCharging;
        }
    }

    private static class ColoredSegment {
        final Path linePath = new Path();
        final Path fillPath = new Path();
        int color;
        int pointCount = 0;
        float singleX = 0f;
        float singleY = 0f;

        ColoredSegment(int color) {
            this.color = color;
        }
    }

    private ChartMode mMode = ChartMode.CONSUMPTION_DRAIN;
    private final List<ChartPoint> mPoints = new ArrayList<>();
    private List<ChartPoint> mSnapshotList = Collections.emptyList();

    // Explicit time window bounds
    private long mTimeRangeStart = 0;
    private long mTimeRangeEnd = 0;

    private boolean mIsDarkTheme = true;

    // Configurable chart settings (synced with AppSettingsManager)
    private float mLineThicknessDp = 2.0f;
    private boolean mShowAreaFill = true;
    private boolean mShowProjection = true;
    private int mTimeMarkerCount = 5;

    private final Paint mGridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLinePaint1 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mDashedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mLinePaint2 = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mScrubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mScrubBadgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Hoisted color constants: Color.parseColor() parses strings, so calling it
    // inside onDraw() on every frame is pure waste. Parsed once, reused forever.
    private static final int COLOR_DISCHARGING_GREEN = Color.parseColor("#30D158");
    private static final int COLOR_CHARGING_RED = Color.parseColor("#FF453A");
    private static final int COLOR_TEMP_ORANGE = Color.parseColor("#FF9F0A");
    private static final int COLOR_POWER_BLUE = Color.parseColor("#0A84FF");
    private static final int COLOR_LABEL_DARK = Color.parseColor("#8E8E93");
    private static final int COLOR_LABEL_LIGHT = Color.parseColor("#6C6C70");
    private static final int COLOR_GRID_DARK = Color.parseColor("#262629");
    private static final int COLOR_GRID_LIGHT = Color.parseColor("#E5E5EA");
    private static final int COLOR_TICK_DARK = Color.parseColor("#636366");
    private static final int COLOR_BADGE_DARK = Color.parseColor("#2C2C2E");
    private static final int COLOR_SCRUB_LIGHT = Color.parseColor("#1C1C1E");
    private static final int COLOR_BADGE_LIGHT = Color.parseColor("#3A3A3C");
    private static final int COLOR_PURE_BLACK = Color.parseColor("#000000");

    // Reused area-fill gradient: recreated only when its inputs change, never
    // per frame (a new LinearGradient per segment per frame was a needless
    // allocation on every chart redraw).
    private LinearGradient mFillGradient;
    private int mFillGradientTopColor = -1;
    private float mFillGradientTop = -1f;
    private float mFillGradientBottom = -1f;

    // Reused single-point fill path (was `new Path()` inside onDraw).
    private final Path mSingleFillPath = new Path();

    // Pre-allocated coordinate buffers (zero allocation in onDraw)
    private float[] mXCoords = new float[256];
    private float[] mYCoords1 = new float[256];
    private float[] mYCoords2 = new float[256];

    // Reusable segment pool
    private final List<ColoredSegment> mSegmentPool = new ArrayList<>(16);
    private final List<ColoredSegment> mActiveSegments = new ArrayList<>(16);

    // Reusable paths and rects
    private final Path mEstPath = new Path();
    private final Path mSecPath = new Path();
    private final RectF mBadgeRect = new RectF();

    // Cached formatters
    private SimpleDateFormat mFmtTime;
    private SimpleDateFormat mFmtDate;
    private SimpleDateFormat mFmtScrubShort;
    private SimpleDateFormat mFmtScrubLong;
    private Locale mLastFormatLocale;
    private final Date mReusableDate = new Date();
    private final Calendar mReusableCal = Calendar.getInstance();
    private final Calendar mReusableCalStart = Calendar.getInstance();

    private float mMinY = 0f;
    private float mMaxY = 100f;
    private float mTouchX = -1f;
    private float mDownX = 0f;
    private float mDownY = 0f;
    private boolean mIsScrubbing = false;
    private int mTouchSlop = 16;

    public BatteryChartView(Context context) {
        super(context);
        init();
    }

    public BatteryChartView(Context context, android.util.AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        mTouchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        mGridPaint.setStyle(Paint.Style.STROKE);
        mGridPaint.setStrokeWidth(dp(0.75f));

        mTickPaint.setStyle(Paint.Style.STROKE);
        mTickPaint.setStrokeWidth(dp(1.0f));

        mTextPaint.setTextAlign(Paint.Align.LEFT);

        mLinePaint1.setStyle(Paint.Style.STROKE);
        mLinePaint1.setStrokeCap(Paint.Cap.ROUND);
        mLinePaint1.setStrokeJoin(Paint.Join.ROUND);
        mLinePaint1.setColor(COLOR_DISCHARGING_GREEN); // HyperOS Discharging Green

        mDashedPaint.setStyle(Paint.Style.STROKE);
        mDashedPaint.setStrokeCap(Paint.Cap.ROUND);
        mDashedPaint.setStrokeJoin(Paint.Join.ROUND);
        mDashedPaint.setPathEffect(new DashPathEffect(new float[]{dp(5f), dp(4f)}, 0));
        mDashedPaint.setColor(COLOR_DISCHARGING_GREEN);

        mLinePaint2.setStyle(Paint.Style.STROKE);
        mLinePaint2.setStrokeCap(Paint.Cap.ROUND);
        mLinePaint2.setStrokeJoin(Paint.Join.ROUND);
        mLinePaint2.setColor(COLOR_TEMP_ORANGE); // Thermal Orange

        mFillPaint.setStyle(Paint.Style.FILL);

        mScrubPaint.setStyle(Paint.Style.STROKE);
        mScrubPaint.setStrokeWidth(dp(1f));
        mScrubPaint.setColor(COLOR_LABEL_DARK);
        mScrubPaint.setPathEffect(new DashPathEffect(new float[]{dp(4f), dp(3f)}, 0));

        mScrubBadgePaint.setStyle(Paint.Style.FILL);

        syncUserChartSettings();
        applyThemeStyles();
        ensureDateFormats();
    }

    public void syncUserChartSettings() {
        AppSettingsManager prefs = AppSettingsManager.getInstance(getContext());
        mLineThicknessDp = prefs.getChartLineThicknessDp();
        mShowAreaFill = prefs.isShowChartAreaFill();
        mShowProjection = prefs.isShowChartProjection();
        mTimeMarkerCount = prefs.getChartTimeMarkerCount();

        float strokePx = dp(mLineThicknessDp);
        mLinePaint1.setStrokeWidth(strokePx);
        mDashedPaint.setStrokeWidth(strokePx);
        mLinePaint2.setStrokeWidth(strokePx);
    }

    public void setTheme(boolean isDark) {
        if (this.mIsDarkTheme != isDark) {
            this.mIsDarkTheme = isDark;
            applyThemeStyles();
            invalidate();
        }
    }

    private void applyThemeStyles() {
        if (mIsDarkTheme) {
            mGridPaint.setColor(COLOR_GRID_DARK);
            mTickPaint.setColor(COLOR_TICK_DARK);
            mTextPaint.setColor(COLOR_LABEL_DARK);
            mScrubPaint.setColor(COLOR_LABEL_DARK);
            mScrubBadgePaint.setColor(COLOR_BADGE_DARK);
        } else {
            mGridPaint.setColor(COLOR_GRID_LIGHT);
            mTickPaint.setColor(COLOR_LABEL_DARK);
            mTextPaint.setColor(COLOR_LABEL_LIGHT);
            mScrubPaint.setColor(COLOR_SCRUB_LIGHT);
            mScrubBadgePaint.setColor(COLOR_BADGE_LIGHT);
        }
    }

    public void setChartMode(ChartMode mode) {
        this.mMode = mode;
        syncUserChartSettings();
        if (mode == ChartMode.CONSUMPTION_DRAIN || mode == ChartMode.HEALTH_TREND) {
            mMinY = 0f;
            mMaxY = 100f;
            mLinePaint1.setColor(COLOR_DISCHARGING_GREEN);
        } else if (mode == ChartMode.CHARGING_CURVE) {
            mMinY = 0f;
            mMaxY = 67f;
            mLinePaint1.setColor(COLOR_POWER_BLUE); // Power Blue
            mLinePaint2.setColor(COLOR_TEMP_ORANGE); // Temp Orange
        } else if (mode == ChartMode.THERMAL_ANALYSIS) {
            mMinY = 20f;
            mMaxY = 60f;
            mLinePaint1.setColor(COLOR_TEMP_ORANGE); // Batt Temp
            mLinePaint2.setColor(COLOR_CHARGING_RED); // CPU Temp
        }
        invalidate();
    }

    public void setTimeRange(long startTimestamp, long endTimestamp) {
        synchronized (mPoints) {
            this.mTimeRangeStart = startTimestamp;
            this.mTimeRangeEnd = endTimestamp;
        }
        invalidate();
    }

    private boolean isValidPoint(ChartPoint pt) {
        if (pt == null || pt.timestamp <= 0) return false;
        if (Float.isNaN(pt.value1) || Float.isInfinite(pt.value1)) return false;
        if (Float.isNaN(pt.value2) || Float.isInfinite(pt.value2)) return false;
        return true;
    }

    public void setData(List<ChartPoint> points) {
        syncUserChartSettings();
        synchronized (mPoints) {
            mPoints.clear();
            if (points != null && !points.isEmpty()) {
                List<ChartPoint> valid = new ArrayList<>(points.size());
                for (ChartPoint pt : points) {
                    if (isValidPoint(pt)) {
                        if (pt.isEstimated && !mShowProjection) continue;
                        valid.add(new ChartPoint(pt.timestamp, pt.value1, pt.value2, pt.isEstimated, pt.isCharging));
                    }
                }
                Collections.sort(valid, new Comparator<ChartPoint>() {
                    @Override
                    public int compare(ChartPoint a, ChartPoint b) {
                        if (a.isEstimated != b.isEstimated) {
                            return a.isEstimated ? 1 : -1;
                        }
                        return Long.compare(a.timestamp, b.timestamp);
                    }
                });

                for (ChartPoint pt : valid) {
                    if (!mPoints.isEmpty()) {
                        ChartPoint prev = mPoints.get(mPoints.size() - 1);
                        if (prev.isEstimated == pt.isEstimated && prev.timestamp == pt.timestamp) {
                            prev.value1 = pt.value1;
                            prev.value2 = pt.value2;
                            prev.isCharging = prev.isCharging || pt.isCharging;
                            continue;
                        }
                    }
                    mPoints.add(pt);
                }
                calculateBounds();
            }
            mSnapshotList = new ArrayList<>(mPoints);
        }
        invalidate();
    }

    private void calculateBounds() {
        if (mMode == ChartMode.CHARGING_CURVE || mMode == ChartMode.THERMAL_ANALYSIS) {
            float max = 0;
            float min = Float.MAX_VALUE;
            for (ChartPoint p : mPoints) {
                if (p.value1 > max) max = p.value1;
                if (p.value2 > max) max = p.value2;
                if (p.value1 < min) min = p.value1;
                if (p.value2 > 0 && p.value2 < min) min = p.value2;
            }
            if (mMode == ChartMode.CHARGING_CURVE) {
                mMaxY = Math.max(30f, (float) Math.ceil((max * 1.2) / 10.0) * 10);
                mMinY = 0f;
            } else {
                mMaxY = Math.max(50f, (float) Math.ceil((max + 4) / 5.0) * 5);
                mMinY = Math.max(15f, (float) Math.floor((min - 3) / 5.0) * 5);
            }
        } else if (mMode == ChartMode.HEALTH_TREND) {
            mMinY = 50f;
            mMaxY = 100f;
        } else {
            mMinY = 0f;
            mMaxY = 100f;
        }
    }

    public void addRealtimePoint(ChartPoint point) {
        if (!isValidPoint(point)) return;

        synchronized (mPoints) {
            int lastActualIdx = -1;
            for (int i = mPoints.size() - 1; i >= 0; i--) {
                if (!mPoints.get(i).isEstimated) {
                    lastActualIdx = i;
                    break;
                }
            }

            long dtFromPrevActual = 0;
            float dVal1FromPrevActual = 0f;

            if (lastActualIdx >= 0) {
                ChartPoint lastActual = mPoints.get(lastActualIdx);
                if (point.timestamp < lastActual.timestamp) {
                    return;
                }
                dtFromPrevActual = point.timestamp - lastActual.timestamp;
                dVal1FromPrevActual = point.value1 - lastActual.value1;

                boolean canUpdateInPlace = false;
                if (lastActualIdx > 0 && dtFromPrevActual < 4000L && lastActual.isCharging == point.isCharging) {
                    ChartPoint beforeLast = mPoints.get(lastActualIdx - 1);
                    if (!beforeLast.isEstimated && (lastActual.timestamp - beforeLast.timestamp) < 4500L
                            && Math.abs(dVal1FromPrevActual) < 0.2f
                            && Math.abs(point.value2 - lastActual.value2) < 0.2f) {
                        canUpdateInPlace = true;
                    }
                }

                if (canUpdateInPlace) {
                    lastActual.timestamp = point.timestamp;
                    lastActual.value1 = point.value1;
                    lastActual.value2 = point.value2;
                    lastActual.isCharging = point.isCharging;
                } else if (dtFromPrevActual >= 400L || Math.abs(dVal1FromPrevActual) >= 0.1f
                        || Math.abs(point.value2 - lastActual.value2) >= 0.1f
                        || lastActual.isCharging != point.isCharging) {
                    mPoints.add(lastActualIdx + 1, new ChartPoint(
                            point.timestamp, point.value1, point.value2, false, point.isCharging));
                    lastActualIdx++;
                } else {
                    return;
                }
            } else {
                mPoints.add(0, new ChartPoint(
                        point.timestamp, point.value1, point.value2, false, point.isCharging));
                lastActualIdx = 0;
            }

            boolean hasEstimatedTail = (lastActualIdx < mPoints.size() - 1);
            if (hasEstimatedTail && dtFromPrevActual > 0) {
                for (int i = lastActualIdx + 1; i < mPoints.size(); i++) {
                    ChartPoint est = mPoints.get(i);
                    est.timestamp += dtFromPrevActual;
                    est.value1 = Math.max(0f, Math.min(100f, est.value1 + dVal1FromPrevActual));
                    est.isCharging = point.isCharging;
                }
                if (mTimeRangeEnd > mTimeRangeStart) {
                    mTimeRangeStart += dtFromPrevActual;
                    mTimeRangeEnd += dtFromPrevActual;
                }
            } else if (!hasEstimatedTail && mTimeRangeEnd > mTimeRangeStart && point.timestamp > mTimeRangeEnd) {
                long windowSpan = mTimeRangeEnd - mTimeRangeStart;
                mTimeRangeEnd = point.timestamp;
                mTimeRangeStart = mTimeRangeEnd - windowSpan;
            }

            if (mTimeRangeStart > 0) {
                while (mPoints.size() > 2 && !mPoints.get(1).isEstimated && mPoints.get(1).timestamp < mTimeRangeStart) {
                    mPoints.remove(0);
                }
            }

            calculateBounds();
            mSnapshotList = new ArrayList<>(mPoints);
        }
        postInvalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mDownX = event.getX();
                mDownY = event.getY();
                mIsScrubbing = false;
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = Math.abs(event.getX() - mDownX);
                float dy = Math.abs(event.getY() - mDownY);
                if (!mIsScrubbing) {
                    if (dy > mTouchSlop && dy > dx) {
                        // Yield vertical scroll gestures cleanly to parent ScrollView
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(false);
                        }
                        if (mTouchX >= 0f) {
                            mTouchX = -1f;
                            invalidate();
                        }
                        return false;
                    }
                    if (dx > mTouchSlop && dx >= dy * 1.2f) {
                        mIsScrubbing = true;
                        if (getParent() != null) {
                            getParent().requestDisallowInterceptTouchEvent(true);
                        }
                    }
                }
                if (mIsScrubbing) {
                    mTouchX = event.getX();
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(false);
                }
                mIsScrubbing = false;
                if (mTouchX >= 0f) {
                    mTouchX = -1f;
                    invalidate();
                }
                return true;
        }
        return super.onTouchEvent(event);
    }

    private void ensureCoordCapacity(int size) {
        if (size > mXCoords.length) {
            int newCap = Math.max(size * 2, 256);
            mXCoords = new float[newCap];
            mYCoords1 = new float[newCap];
            mYCoords2 = new float[newCap];
        }
    }

    private ColoredSegment obtainSegment(int color) {
        ColoredSegment seg;
        if (!mSegmentPool.isEmpty()) {
            seg = mSegmentPool.remove(mSegmentPool.size() - 1);
            seg.color = color;
            seg.linePath.rewind();
            seg.fillPath.rewind();
            seg.pointCount = 0;
            seg.singleX = 0f;
            seg.singleY = 0f;
        } else {
            seg = new ColoredSegment(color);
        }
        mActiveSegments.add(seg);
        return seg;
    }

    private void recycleSegments() {
        mSegmentPool.addAll(mActiveSegments);
        mActiveSegments.clear();
    }

    private void ensureDateFormats() {
        Locale loc = getResources().getConfiguration().locale;
        if (loc == null) loc = Locale.getDefault();
        if (mFmtTime == null || !loc.equals(mLastFormatLocale)) {
            mLastFormatLocale = loc;
            mFmtTime = new SimpleDateFormat("HH:mm", loc);
            mFmtDate = new SimpleDateFormat("dd/MM", loc);
            mFmtScrubShort = new SimpleDateFormat("HH:mm", loc);
            mFmtScrubLong = new SimpleDateFormat("dd/MM HH:mm", loc);
        }
    }

    // Returns the cached area-fill gradient, recreating it only when its inputs
    // (top color / vertical span) changed. Creating a new LinearGradient per
    // segment on every frame was a needless per-frame allocation.
    private Shader fillGradient(int gradTop, float top, float bottom) {
        if (mFillGradient == null || mFillGradientTopColor != gradTop
                || mFillGradientTop != top || mFillGradientBottom != bottom) {
            mFillGradient = new LinearGradient(0, top, 0, bottom,
                    gradTop, Color.TRANSPARENT, Shader.TileMode.CLAMP);
            mFillGradientTopColor = gradTop;
            mFillGradientTop = top;
            mFillGradientBottom = bottom;
        }
        return mFillGradient;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int width = getWidth();
        int height = getHeight();
        if (width <= 0 || height <= 0) return;

        ensureDateFormats();
        recycleSegments();

        float paddingLeft = dp(38);
        float paddingRight = dp(18);
        float paddingTop = dp(16);
        float paddingBottom = dp(30);

        float chartW = width - paddingLeft - paddingRight;
        float chartH = height - paddingTop - paddingBottom;

        // 1. Draw Subtle Horizontal Grid Lines & Y-Axis Labels
        int gridLines = 4;
        mTextPaint.setTextAlign(Paint.Align.LEFT);
        mTextPaint.setTextSize(sp(10f));
        mTextPaint.setColor(mIsDarkTheme ? COLOR_LABEL_DARK : COLOR_LABEL_LIGHT);
        for (int i = 0; i <= gridLines; i++) {
            float ratio = (float) i / gridLines;
            float y = paddingTop + chartH * (1f - ratio);
            canvas.drawLine(paddingLeft, y, width - paddingRight, y, mGridPaint);

            float val = mMinY + (mMaxY - mMinY) * ratio;
            String unit = (mMode == ChartMode.CONSUMPTION_DRAIN || mMode == ChartMode.HEALTH_TREND ? "%" :
                    (mMode == ChartMode.THERMAL_ANALYSIS ? "°C" : "W"));
            String label = String.format(Locale.US, "%.0f", val) + unit;
            canvas.drawText(label, dp(4), y + dp(3.5f), mTextPaint);
        }

        List<ChartPoint> pointsSnapshot;
        long startT;
        long endT;
        synchronized (mPoints) {
            pointsSnapshot = mSnapshotList;
            startT = mTimeRangeStart;
            endT = mTimeRangeEnd;
        }

        // Empty state check with localized resources
        if (pointsSnapshot.isEmpty()) {
            mTextPaint.setTextAlign(Paint.Align.CENTER);
            mTextPaint.setColor(mIsDarkTheme ? Color.WHITE : COLOR_PURE_BLACK);
            mTextPaint.setTextSize(sp(13));
            canvas.drawText(getContext().getString(R.string.chart_empty_title), width / 2f, height / 2f - dp(6), mTextPaint);

            mTextPaint.setColor(mIsDarkTheme ? COLOR_LABEL_DARK : COLOR_LABEL_LIGHT);
            mTextPaint.setTextSize(sp(11));
            canvas.drawText(getContext().getString(R.string.chart_empty_desc), width / 2f, height / 2f + dp(14), mTextPaint);
            mTextPaint.setTextAlign(Paint.Align.LEFT);
            return;
        }

        // Determine Effective Time Window
        if (startT <= 0 || endT <= startT) {
            startT = pointsSnapshot.get(0).timestamp;
            endT = pointsSnapshot.get(pointsSnapshot.size() - 1).timestamp;
            if (endT == startT) endT = startT + 60000L;
        }
        long duration = Math.max(1000L, endT - startT);

        // Gap threshold across range views: preserve continuity across normal standby/sleep intervals,
        // only breaking on genuine multi-hour device-off gaps.
        long maxGapMs;
        if (mMode == ChartMode.HEALTH_TREND) {
            maxGapMs = Long.MAX_VALUE;
        } else if (duration <= 28 * 3600 * 1000L) {
            maxGapMs = (12 * 3600 * 1000L);
        } else {
            maxGapMs = (24 * 3600 * 1000L);
        }

        // 2. Map Points Proportionally into Reusable Coordinate Buffers
        int size = pointsSnapshot.size();
        float rangeY = Math.max(1f, mMaxY - mMinY);

        if (size == 1) {
            ChartPoint pt0 = pointsSnapshot.get(0);
            float clampedY = Math.max(0f, Math.min(1f, (pt0.value1 - mMinY) / rangeY));
            float y = paddingTop + chartH * (1f - clampedY);
            if (mShowAreaFill) {
                mSingleFillPath.rewind();
                mSingleFillPath.moveTo(paddingLeft, paddingTop + chartH);
                mSingleFillPath.lineTo(paddingLeft, y);
                mSingleFillPath.lineTo(width - paddingRight, y);
                mSingleFillPath.lineTo(width - paddingRight, paddingTop + chartH);
                mSingleFillPath.close();
                int c = mLinePaint1.getColor();
                int gradTop = Color.argb(mIsDarkTheme ? 44 : 32, Color.red(c), Color.green(c), Color.blue(c));
                mFillPaint.setShader(fillGradient(gradTop, paddingTop, paddingTop + chartH));
                canvas.drawPath(mSingleFillPath, mFillPaint);
            }
            canvas.drawLine(paddingLeft, y, width - paddingRight, y, mLinePaint1);
            canvas.drawCircle(width - paddingRight, y, dp(3f), mLinePaint1);
            drawCentralizedTimeAxis(canvas, startT, endT, duration, paddingLeft, paddingRight, paddingTop, chartW, chartH, width, height);
            return;
        }

        ensureCoordCapacity(size);
        float[] xCoords = mXCoords;
        float[] yCoords1 = mYCoords1;
        float[] yCoords2 = mYCoords2;

        for (int i = 0; i < size; i++) {
            ChartPoint pt = pointsSnapshot.get(i);
            float progress = (float) (pt.timestamp - startT) / (float) duration;
            xCoords[i] = paddingLeft + chartW * Math.max(0f, Math.min(1f, progress));

            float clampedY1 = Math.max(0f, Math.min(1f, (pt.value1 - mMinY) / rangeY));
            yCoords1[i] = paddingTop + chartH * (1f - clampedY1);

            float clampedY2 = Math.max(0f, Math.min(1f, (pt.value2 - mMinY) / rangeY));
            yCoords2[i] = paddingTop + chartH * (1f - clampedY2);
        }

        // 3. Build Multi-Segment State-Aware Paths
        final int colorDischargingGreen = COLOR_DISCHARGING_GREEN;
        final int colorChargingRed = COLOR_CHARGING_RED;
        final int defaultPrimaryColor = mLinePaint1.getColor();

        ColoredSegment currentSeg = null;
        mEstPath.rewind();
        boolean estIsCharging = false;
        boolean inEstSegment = false;
        int lastActualIdx = -1;
        float lastPathX1 = -1000f;
        float lastPathY1 = -1000f;
        float minStepPx = dp(0.75f);

        int finalActualPointIdx = -1;
        for (int i = size - 1; i >= 0; i--) {
            if (!pointsSnapshot.get(i).isEstimated) {
                finalActualPointIdx = i;
                break;
            }
        }

        for (int i = 0; i < size; i++) {
            ChartPoint pt = pointsSnapshot.get(i);
            boolean isGap = false;
            if (i > 0 && !pt.isEstimated && !pointsSnapshot.get(i - 1).isEstimated) {
                long dt = pt.timestamp - pointsSnapshot.get(i - 1).timestamp;
                if (dt > maxGapMs) {
                    isGap = true;
                }
            }

            if (isGap && currentSeg != null && lastActualIdx >= 0) {
                if (Math.hypot(xCoords[lastActualIdx] - lastPathX1, yCoords1[lastActualIdx] - lastPathY1) > 0.05f) {
                    currentSeg.linePath.lineTo(xCoords[lastActualIdx], yCoords1[lastActualIdx]);
                    currentSeg.fillPath.lineTo(xCoords[lastActualIdx], yCoords1[lastActualIdx]);
                }
                currentSeg.fillPath.lineTo(xCoords[lastActualIdx], paddingTop + chartH);
                currentSeg.fillPath.close();
                currentSeg = null;
                inEstSegment = false;
            }

            if (!pt.isEstimated) {
                int pointColor = defaultPrimaryColor;
                if (mMode == ChartMode.CONSUMPTION_DRAIN) {
                    boolean segCharging = pt.isCharging;
                    if (!segCharging && lastActualIdx >= 0) {
                        ChartPoint prevPt = pointsSnapshot.get(lastActualIdx);
                        if (pt.value1 > prevPt.value1 + 0.05f) {
                            segCharging = true;
                        }
                    }
                    pointColor = segCharging ? colorChargingRed : colorDischargingGreen;
                }

                if (currentSeg == null) {
                    currentSeg = obtainSegment(pointColor);
                    currentSeg.linePath.moveTo(xCoords[i], yCoords1[i]);
                    currentSeg.fillPath.moveTo(xCoords[i], paddingTop + chartH);
                    currentSeg.fillPath.lineTo(xCoords[i], yCoords1[i]);
                    currentSeg.pointCount = 1;
                    currentSeg.singleX = xCoords[i];
                    currentSeg.singleY = yCoords1[i];
                    lastPathX1 = xCoords[i];
                    lastPathY1 = yCoords1[i];
                    lastActualIdx = i;
                } else {
                    if (currentSeg.color != pointColor && lastActualIdx >= 0) {
                        float anchorX = xCoords[lastActualIdx];
                        float anchorY = yCoords1[lastActualIdx];
                        if (Math.hypot(anchorX - lastPathX1, anchorY - lastPathY1) > 0.05f) {
                            currentSeg.linePath.lineTo(anchorX, anchorY);
                            currentSeg.fillPath.lineTo(anchorX, anchorY);
                            currentSeg.pointCount++;
                        }
                        currentSeg.fillPath.lineTo(anchorX, paddingTop + chartH);
                        currentSeg.fillPath.close();

                        currentSeg = obtainSegment(pointColor);
                        currentSeg.linePath.moveTo(anchorX, anchorY);
                        currentSeg.fillPath.moveTo(anchorX, paddingTop + chartH);
                        currentSeg.fillPath.lineTo(anchorX, anchorY);
                        currentSeg.linePath.lineTo(xCoords[i], yCoords1[i]);
                        currentSeg.fillPath.lineTo(xCoords[i], yCoords1[i]);
                        currentSeg.pointCount = 2;
                        lastPathX1 = xCoords[i];
                        lastPathY1 = yCoords1[i];
                        lastActualIdx = i;
                    } else {
                        float dist = (float) Math.hypot(xCoords[i] - lastPathX1, yCoords1[i] - lastPathY1);
                        if (dist >= minStepPx || i == finalActualPointIdx) {
                            currentSeg.linePath.lineTo(xCoords[i], yCoords1[i]);
                            currentSeg.fillPath.lineTo(xCoords[i], yCoords1[i]);
                            lastPathX1 = xCoords[i];
                            lastPathY1 = yCoords1[i];
                            currentSeg.pointCount++;
                        }
                        lastActualIdx = i;
                    }
                }
            } else if (mShowProjection) {
                if (currentSeg != null && lastActualIdx >= 0) {
                    if (Math.hypot(xCoords[lastActualIdx] - lastPathX1, yCoords1[lastActualIdx] - lastPathY1) > 0.05f) {
                        currentSeg.linePath.lineTo(xCoords[lastActualIdx], yCoords1[lastActualIdx]);
                        currentSeg.fillPath.lineTo(xCoords[lastActualIdx], yCoords1[lastActualIdx]);
                        currentSeg.pointCount++;
                    }
                    currentSeg.fillPath.lineTo(xCoords[lastActualIdx], paddingTop + chartH);
                    currentSeg.fillPath.close();
                    currentSeg = null;
                }
                if (!inEstSegment) {
                    if (lastActualIdx >= 0) {
                        mEstPath.moveTo(xCoords[lastActualIdx], yCoords1[lastActualIdx]);
                    } else {
                        mEstPath.moveTo(xCoords[i], yCoords1[i]);
                    }
                    inEstSegment = true;
                    estIsCharging = pt.isCharging;
                }
                mEstPath.lineTo(xCoords[i], yCoords1[i]);
            }
        }

        if (currentSeg != null && lastActualIdx >= 0) {
            if (Math.hypot(xCoords[lastActualIdx] - lastPathX1, yCoords1[lastActualIdx] - lastPathY1) > 0.05f) {
                currentSeg.linePath.lineTo(xCoords[lastActualIdx], yCoords1[lastActualIdx]);
                currentSeg.fillPath.lineTo(xCoords[lastActualIdx], yCoords1[lastActualIdx]);
                currentSeg.pointCount++;
            }
            currentSeg.fillPath.lineTo(xCoords[lastActualIdx], paddingTop + chartH);
            currentSeg.fillPath.close();
        }

        // Draw Historical Area Fills
        if (mShowAreaFill) {
            for (ColoredSegment seg : mActiveSegments) {
                int c = seg.color;
                int gradTop = Color.argb(mIsDarkTheme ? 44 : 32, Color.red(c), Color.green(c), Color.blue(c));
                mFillPaint.setShader(fillGradient(gradTop, paddingTop, paddingTop + chartH));
                canvas.drawPath(seg.fillPath, mFillPaint);
            }
        }

        // Draw Historical Solid Lines
        for (ColoredSegment seg : mActiveSegments) {
            mLinePaint1.setColor(seg.color);
            if (seg.pointCount == 1) {
                mLinePaint1.setStyle(Paint.Style.FILL);
                canvas.drawCircle(seg.singleX, seg.singleY, dp(2.2f), mLinePaint1);
                mLinePaint1.setStyle(Paint.Style.STROKE);
            } else {
                canvas.drawPath(seg.linePath, mLinePaint1);
            }
        }

        // Draw Projection Dashed Line
        if (inEstSegment && mShowProjection) {
            if (mMode == ChartMode.CONSUMPTION_DRAIN) {
                mDashedPaint.setColor(estIsCharging ? colorChargingRed : colorDischargingGreen);
            } else {
                mDashedPaint.setColor(defaultPrimaryColor);
            }
            canvas.drawPath(mEstPath, mDashedPaint);
        }

        // 4. Draw Secondary Line (Temp in Charging Curve or CPU in Thermal Analysis)
        if (mMode == ChartMode.CHARGING_CURVE || mMode == ChartMode.THERMAL_ANALYSIS) {
            mSecPath.rewind();
            boolean inSecSegment = false;
            int secSegmentCount = 0;
            int lastSecIdx = -1;
            float lastPathX2 = -1000f;
            float lastPathY2 = -1000f;
            for (int i = 0; i < size; i++) {
                ChartPoint pt = pointsSnapshot.get(i);
                if (pt.isEstimated) continue;
                boolean isGap = (i > 0 && !pointsSnapshot.get(i - 1).isEstimated
                        && (pt.timestamp - pointsSnapshot.get(i - 1).timestamp) > maxGapMs);
                if (isGap) {
                    if (inSecSegment && secSegmentCount == 1 && lastSecIdx >= 0) {
                        canvas.drawCircle(xCoords[lastSecIdx], yCoords2[lastSecIdx], dp(2.0f), mLinePaint2);
                    }
                    inSecSegment = false;
                    secSegmentCount = 0;
                }
                if (!inSecSegment) {
                    mSecPath.moveTo(xCoords[i], yCoords2[i]);
                    lastPathX2 = xCoords[i];
                    lastPathY2 = yCoords2[i];
                    inSecSegment = true;
                    secSegmentCount = 1;
                    lastSecIdx = i;
                } else {
                    float dist = (float) Math.hypot(xCoords[i] - lastPathX2, yCoords2[i] - lastPathY2);
                    if (dist >= minStepPx || i == finalActualPointIdx) {
                        mSecPath.lineTo(xCoords[i], yCoords2[i]);
                        lastPathX2 = xCoords[i];
                        lastPathY2 = yCoords2[i];
                        secSegmentCount++;
                    }
                    lastSecIdx = i;
                }
            }
            if (inSecSegment && secSegmentCount == 1 && lastSecIdx >= 0) {
                canvas.drawCircle(xCoords[lastSecIdx], yCoords2[lastSecIdx], dp(2.0f), mLinePaint2);
            }
            canvas.drawPath(mSecPath, mLinePaint2);
        }

        // 5. Draw Centralized N-Point X-Axis Time Markers
        drawCentralizedTimeAxis(canvas, startT, endT, duration, paddingLeft, paddingRight, paddingTop, chartW, chartH, width, height);

        // 6. Interactive Touch Scrubbing Indicator
        if (mTouchX >= paddingLeft && mTouchX <= width - paddingRight) {
            canvas.drawLine(mTouchX, paddingTop, mTouchX, paddingTop + chartH, mScrubPaint);

            float minDiff = Float.MAX_VALUE;
            int closestIdx = 0;
            for (int i = 0; i < size; i++) {
                float diff = Math.abs(xCoords[i] - mTouchX);
                if (diff < minDiff) {
                    minDiff = diff;
                    closestIdx = i;
                }
            }

            ChartPoint pt = pointsSnapshot.get(closestIdx);
            mReusableDate.setTime(pt.timestamp);
            SimpleDateFormat scrubFmt = (duration > 28 * 3600 * 1000L) ? mFmtScrubLong : mFmtScrubShort;
            String timeStr = scrubFmt.format(mReusableDate);
            String unit = (mMode == ChartMode.CONSUMPTION_DRAIN || mMode == ChartMode.HEALTH_TREND ? "%" :
                    (mMode == ChartMode.THERMAL_ANALYSIS ? "°C" : "W"));
            String valStr = String.format(Locale.US, "%.1f %s", pt.value1, unit);
            if (mMode == ChartMode.CONSUMPTION_DRAIN && pt.isEstimated) {
                valStr += " " + getContext().getString(R.string.chart_scrub_projection);
            } else if (mMode == ChartMode.CHARGING_CURVE && pt.value2 > 0) {
                valStr += " (" + String.format(Locale.US, "%.0f°C", pt.value2) + ")";
            } else if (mMode == ChartMode.THERMAL_ANALYSIS && pt.value2 > 0) {
                valStr += " (CPU: " + String.format(Locale.US, "%.1f°C", pt.value2) + ")";
            }

            String badgeText = timeStr + " • " + valStr;
            float textW = mTextPaint.measureText(badgeText);
            float badgeW = textW + dp(16);
            float badgeH = dp(24);
            float badgeX = Math.max(paddingLeft, Math.min(width - paddingRight - badgeW, mTouchX - badgeW / 2));
            float badgeY = paddingTop + dp(6);

            mBadgeRect.set(badgeX, badgeY, badgeX + badgeW, badgeY + badgeH);
            canvas.drawRoundRect(mBadgeRect, dp(12), dp(12), mScrubBadgePaint);

            mTextPaint.setColor(Color.WHITE);
            canvas.drawText(badgeText, badgeX + dp(8), badgeY + dp(16), mTextPaint);
            mTextPaint.setColor(mIsDarkTheme ? COLOR_LABEL_DARK : COLOR_LABEL_LIGHT);
        }
    }

    private void drawCentralizedTimeAxis(Canvas canvas, long startT, long endT, long duration,
                                         float paddingLeft, float paddingRight, float paddingTop,
                                         float chartW, float chartH, int width, int height) {
        int markerCount = Math.max(3, Math.min(7, mTimeMarkerCount));
        boolean isMultiDay = duration > 36 * 3600 * 1000L;

        mReusableCalStart.setTimeInMillis(startT);
        mReusableCal.setTimeInMillis(endT);
        boolean crossesMidnight = (mReusableCalStart.get(Calendar.DAY_OF_YEAR) != mReusableCal.get(Calendar.DAY_OF_YEAR))
                || (mReusableCalStart.get(Calendar.YEAR) != mReusableCal.get(Calendar.YEAR));
        int startDayOfYear = mReusableCalStart.get(Calendar.DAY_OF_YEAR);

        mTextPaint.setTextSize(markerCount > 5 ? sp(9.2f) : sp(10f));
        mTextPaint.setColor(mIsDarkTheme ? COLOR_LABEL_DARK : COLOR_LABEL_LIGHT);
        mTextPaint.setTextAlign(Paint.Align.LEFT);

        float axisY = paddingTop + chartH;
        float labelY = height - dp(7);
        float lastDrawnRightEdge = -Float.MAX_VALUE;

        int prevDay = startDayOfYear;
        for (int k = 0; k < markerCount; k++) {
            double fraction = (double) k / (double) (markerCount - 1);
            long tickTime = startT + Math.round(fraction * duration);
            float x = paddingLeft + chartW * (float) fraction;

            canvas.drawLine(x, axisY - dp(1.5f), x, axisY + dp(4.5f), mTickPaint);
            canvas.drawCircle(x, axisY, dp(1.6f), mTickPaint);

            mReusableDate.setTime(tickTime);
            mReusableCal.setTimeInMillis(tickTime);
            int currentDay = mReusableCal.get(Calendar.DAY_OF_YEAR);

            String label;
            if (isMultiDay) {
                label = mFmtDate.format(mReusableDate);
            } else if (crossesMidnight && k > 0 && currentDay != startDayOfYear && prevDay == startDayOfYear) {
                // First tick crossing midnight into next day: display date or date+time
                label = mFmtDate.format(mReusableDate) + " " + mFmtTime.format(mReusableDate);
            } else {
                label = mFmtTime.format(mReusableDate);
            }
            prevDay = currentDay;
            float textW = mTextPaint.measureText(label);

            float drawX;
            if (k == 0) {
                drawX = Math.max(dp(6), paddingLeft - Math.min(textW * 0.25f, dp(6)));
            } else if (k == markerCount - 1) {
                drawX = width - paddingRight - textW;
            } else {
                drawX = x - (textW / 2f);
            }

            drawX = Math.max(dp(4), Math.min(width - dp(4) - textW, drawX));

            if (drawX >= lastDrawnRightEdge + dp(6)) {
                canvas.drawText(label, drawX, labelY, mTextPaint);
                lastDrawnRightEdge = drawX + textW;
            }
        }
    }

    private float dp(float val) {
        return val * getResources().getDisplayMetrics().density;
    }

    private float sp(float val) {
        return val * getResources().getDisplayMetrics().scaledDensity;
    }
}
