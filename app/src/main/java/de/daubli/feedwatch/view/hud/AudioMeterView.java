package de.daubli.feedwatch.view.hud;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.widget.FrameLayout;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;
import de.daubli.feedwatch.R;

/**
 * Stereo meter, styled like the segmented meters on field monitors. It shows either the sample peaks in dBFS with
 * peak hold, or the average level with the ballistics of a VU meter.
 * <p>
 * It sits on the HUD's bar where its layout puts it, or floats over the picture where it was dragged to, there also
 * upright. A drag takes it off the bar. Must be a child of a {@link FrameLayout}: floating, it places itself with
 * margins, and its size on the bar, as laid out, is its size floating too.
 */
public class AudioMeterView extends View {

    public interface OnPlacementChangedListener {

        /**
         * Called when a drag starts, before the meter moves.
         *
         * @param fromBar whether the drag takes the meter off the bar, it floats from now on
         */
        void onDragStarted(boolean fromBar);

        /**
         * Called once a drag ends, with the place as {@link #setPlacement} takes it.
         */
        void onPlacementChanged(float xFraction, float yFraction);
    }

    // floating at the end, above the bar
    public static final float DEFAULT_X_FRACTION = 1f;

    public static final float DEFAULT_Y_FRACTION = 0.6f;

    private static final float EDGE_MARGIN_DP = 8f;

    /**
     * 0 VU at -20 dBFS (SMPTE RP 155), where the NDI level SMPTE plays NDI's reference level.
     */
    public static final int DEFAULT_VU_REFERENCE_DBFS = -20;

    private static final Scale PEAK_SCALE = new Scale(-48f, 0f, -18f, -6f);

    // a VU meter's scale, red above 0 VU
    private static final Scale VU_SCALE = new Scale(-20f, 3f, 0f, 0f);

    private static final float DECAY_DB_PER_SEC = 24f;

    private static final float PEAK_FALL_DB_PER_SEC = 18f;

    private static final long PEAK_HOLD_MS = 1200;

    // A VU needle reaches 99 % of a steady tone in 300 ms and falls back as fast. The mean square is smoothed, its
    // root reaches 99 % when the mean square reaches 98 %: 300 ms / ln(50).
    private static final float VU_TIME_CONSTANT_SEC = 0.077f;

    // levels from longer ago than this are not smoothed into the new ones, e.g. after the meter was hidden
    private static final float MAX_SMOOTHING_GAP_SEC = 0.5f;

    private static final int COLOR_OK = 0xFF2DBE4E;

    private static final int COLOR_WARN = 0xFFF5C623;

    private static final int COLOR_CLIP = 0xFFE5302A;

    private static final int COLOR_UNLIT = 0x26FFFFFF;

    // the unlit segments of the warning and clipping zones keep a trace of their color, so the scale can be read
    private static final int UNLIT_ZONE_ALPHA = 0x40;

    private static final int COLOR_BACKDROP = 0xB3000000;

    private static final long BACKDROP_FADE_MS = 200;

    private static final String[] LABELS = {"L", "R"};

    private AudioMeterMode mode = AudioMeterMode.PEAK;

    private Scale scale = PEAK_SCALE;

    private float vuReferenceDbfs = DEFAULT_VU_REFERENCE_DBFS;

    private final float[] levelDb = new float[2];

    private final float[] peakDb = new float[2];

    private final long[] peakTime = new long[2];

    private final float[] meanSquare = new float[2];

    private long lastUpdate;

    private final Paint segmentPaint = new Paint();

    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint backdropPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final float segmentWidth;

    private final float segmentGap;

    private final float labelWidth;

    private final float rowGap;

    private final float backdropRadius;

    private float backdropAlpha;

    private boolean backdropShown;

    private ValueAnimator backdropAnimator;

    private final float labelHeight;

    private final float edgeMargin;

    private final float touchSlop;

    // start, top, end, bottom as laid out, for the horizontal meter
    private final int[] horizontalPadding;

    // as laid out on the bar, taken before the meter is placed elsewhere
    @Nullable
    private FrameLayout.LayoutParams barParams;

    private boolean movable = true;

    private boolean floating;

    private boolean vertical;

    // the floating place as fractions of the free space: 0 is the left or top edge, 1 the right or bottom one
    private float xFraction = DEFAULT_X_FRACTION;

    private float yFraction = DEFAULT_Y_FRACTION;

    // the floating place in parent pixels
    private float left;

    private float top;

    @Nullable
    private OnPlacementChangedListener placementListener;

    private final OnLayoutChangeListener parentLayoutListener =
            (v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                // listeners are called on every layout, the place only depends on the size
                if (floating && (r - l != oldR - oldL || b - t != oldB - oldT)) {
                    post(this::applyPlacement);
                }
            };

    private int dragPointerId = MotionEvent.INVALID_POINTER_ID;

    private float downX;

    private float downY;

    private float lastX;

    private float lastY;

    // whether the touch can no longer be a tap
    private boolean moved;

    private boolean dragging;

    // where the finger would put the meter, before it is kept on screen: back from an edge it is under the finger again
    private float dragLeft;

    private float dragTop;

    public AudioMeterView(Context context) {
        this(context, null);
    }

    public AudioMeterView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public AudioMeterView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        segmentWidth = dp(3);
        segmentGap = dp(1);
        labelWidth = dp(14);
        rowGap = dp(4);
        backdropRadius = dp(6);
        labelHeight = dp(14);
        edgeMargin = dp(EDGE_MARGIN_DP);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        horizontalPadding = new int[]{getPaddingStart(), getPaddingTop(), getPaddingEnd(), getPaddingBottom()};

        labelPaint.setColor(0xFF9AA0AA);
        labelPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10,
                getResources().getDisplayMetrics()));
        labelPaint.setTypeface(ResourcesCompat.getFont(context, R.font.public_sans_semibold));
        backdropPaint.setColor(COLOR_BACKDROP);

        reset();
    }

    public void setMode(AudioMeterMode mode) {
        if (mode == this.mode) {
            return;
        }
        this.mode = mode;
        scale = mode == AudioMeterMode.VU ? VU_SCALE : PEAK_SCALE;
        reset();
        invalidate();
    }

    /**
     * @param dbfs the level that is shown as 0 VU, a negative number
     */
    public void setVuReference(int dbfs) {
        vuReferenceDbfs = dbfs;
    }

    /**
     * Shows a dark backdrop behind the meter, for when it is shown over the picture rather than on the HUD's bar.
     */
    public void setBackdropShown(boolean shown) {
        if (shown == backdropShown) {
            return;
        }
        backdropShown = shown;
        if (backdropAnimator != null) {
            backdropAnimator.cancel();
        }
        if (!isAttachedToWindow() || getVisibility() != VISIBLE) {
            backdropAlpha = shown ? 1f : 0f;
            invalidate();
            return;
        }
        backdropAnimator = ValueAnimator.ofFloat(backdropAlpha, shown ? 1f : 0f);
        backdropAnimator.setDuration(BACKDROP_FADE_MS);
        backdropAnimator.addUpdateListener(animator -> {
            backdropAlpha = (float) animator.getAnimatedValue();
            invalidate();
        });
        backdropAnimator.start();
    }

    private void reset() {
        for (int channel = 0; channel < 2; channel++) {
            levelDb[channel] = scale.minDb;
            peakDb[channel] = scale.minDb;
            peakTime[channel] = 0;
            meanSquare[channel] = 0f;
        }
        lastUpdate = 0;
    }

    /**
     * Feeds the linear peak levels and the mean square of the samples since the last call, all 0..1. Call it once
     * per display frame or audio buffer.
     */
    public void setLevels(float peakLeft, float peakRight, float meanSquareLeft, float meanSquareRight) {
        long now = SystemClock.uptimeMillis();
        float dt = lastUpdate == 0 ? Float.MAX_VALUE : (now - lastUpdate) / 1000f;
        lastUpdate = now;

        if (mode == AudioMeterMode.VU) {
            applyVuLevel(0, meanSquareLeft, dt);
            applyVuLevel(1, meanSquareRight, dt);
        } else {
            float decayDt = dt > MAX_SMOOTHING_GAP_SEC ? MAX_SMOOTHING_GAP_SEC : dt;
            applyPeakLevel(0, peakLeft, now, decayDt);
            applyPeakLevel(1, peakRight, now, decayDt);
        }
        invalidate();
    }

    private void applyPeakLevel(int channel, float linear, long now, float dt) {
        float db = linear <= 0f ? scale.minDb : clampToScale((float) (20.0 * Math.log10(linear)));
        levelDb[channel] = Math.max(db, levelDb[channel] - DECAY_DB_PER_SEC * dt);

        if (db >= peakDb[channel]) {
            peakDb[channel] = db;
            peakTime[channel] = now;
        } else if (now - peakTime[channel] > PEAK_HOLD_MS) {
            peakDb[channel] = Math.max(scale.minDb, peakDb[channel] - PEAK_FALL_DB_PER_SEC * dt);
        }
    }

    private void applyVuLevel(int channel, float value, float dt) {
        float weight = dt > MAX_SMOOTHING_GAP_SEC ? 1f : (float) (1.0 - Math.exp(-dt / VU_TIME_CONSTANT_SEC));
        meanSquare[channel] += (value - meanSquare[channel]) * weight;

        // twice the mean square: a sine reads its peak level, as VU meters are calibrated with a sine
        float ms = 2f * meanSquare[channel];
        levelDb[channel] = ms <= 0f ? scale.minDb
                : clampToScale((float) (10.0 * Math.log10(ms)) - vuReferenceDbfs);
    }

    private float clampToScale(float db) {
        return Math.max(scale.minDb, Math.min(scale.maxDb, db));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        if (backdropAlpha > 0f) {
            backdropPaint.setAlpha(Math.round(Color.alpha(COLOR_BACKDROP) * backdropAlpha));
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), backdropRadius, backdropRadius, backdropPaint);
        }

        // upright the channels are columns rising from their labels, lying they are rows starting after them
        boolean upright = isUpright();
        float contentLeft = getPaddingLeft();
        float contentTop = getPaddingTop();
        float contentRight = getWidth() - getPaddingRight();
        float contentBottom = getHeight() - getPaddingBottom();
        // where the scale starts, its length and the thickness of a channel across it
        float barStart = upright ? contentBottom - labelHeight : contentLeft + labelWidth;
        float barLength = upright ? barStart - contentTop : contentRight - barStart;
        float thickness = ((upright ? contentRight - contentLeft : contentBottom - contentTop) - rowGap) / 2f;
        int segments = (int) ((barLength + segmentGap) / (segmentWidth + segmentGap));
        if (segments <= 0 || thickness <= 0) {
            return;
        }

        boolean peakHold = mode != AudioMeterMode.VU;
        float textCenterOffset = -(labelPaint.descent() + labelPaint.ascent()) / 2f;
        for (int channel = 0; channel < 2; channel++) {
            float across = (upright ? contentLeft : contentTop) + channel * (thickness + rowGap);
            if (upright) {
                float textX = across + (thickness - labelPaint.measureText(LABELS[channel])) / 2f;
                canvas.drawText(LABELS[channel], textX, contentBottom - labelHeight / 2f + textCenterOffset,
                        labelPaint);
            } else {
                canvas.drawText(LABELS[channel], contentLeft, across + thickness / 2f + textCenterOffset, labelPaint);
            }

            int lit = Math.round(scale.fraction(levelDb[channel]) * segments);
            int peak = peakHold ? Math.round(scale.fraction(peakDb[channel]) * segments) - 1 : -1;

            for (int i = 0; i < segments; i++) {
                boolean on = i < lit || (i == peak && peak > 0);
                segmentPaint.setColor(on ? scale.colorFor(i, segments) : scale.unlitColorFor(i, segments));
                float along = i * (segmentWidth + segmentGap);
                if (upright) {
                    float bottom = barStart - along;
                    canvas.drawRect(across, bottom - segmentWidth, across + thickness, bottom, segmentPaint);
                } else {
                    float start = barStart + along;
                    canvas.drawRect(start, across, start + segmentWidth, across + thickness, segmentPaint);
                }
            }
        }
    }

    // ------------------------------------------------------------
    // Placement
    // ------------------------------------------------------------

    public void setOnPlacementChangedListener(@Nullable OnPlacementChangedListener listener) {
        this.placementListener = listener;
    }

    /**
     * @param movable whether the meter can be dragged, a tap is passed on as a click either way
     */
    public void setMovable(boolean movable) {
        this.movable = movable;
    }

    /**
     * @param floating whether the meter floats over the picture rather than sitting on the bar
     */
    public void setFloating(boolean floating) {
        if (floating == this.floating) {
            return;
        }
        this.floating = floating;
        applyPlacement();
    }

    public boolean isFloating() {
        return floating;
    }

    /**
     * Stands the meter upright while it floats, on the bar it always lies.
     */
    public void setVertical(boolean vertical) {
        if (vertical == this.vertical) {
            return;
        }
        this.vertical = vertical;
        applyPlacement();
    }

    /**
     * Places the floating meter in the free space of its parent: 0 is the left or top edge, 1 the right or bottom
     * one.
     */
    public void setPlacement(float xFraction, float yFraction) {
        this.xFraction = clamp(xFraction, 0f, 1f);
        this.yFraction = clamp(yFraction, 0f, 1f);
        applyPlacement();
    }

    private boolean isUpright() {
        return floating && vertical;
    }

    private FrameLayout.LayoutParams barParams() {
        if (barParams == null) {
            barParams = new FrameLayout.LayoutParams((FrameLayout.LayoutParams) getLayoutParams());
        }
        return barParams;
    }

    private int floatingWidth() {
        return isUpright() ? barParams().height : barParams().width;
    }

    private int floatingHeight() {
        return isUpright() ? barParams().width : barParams().height;
    }

    private void applyPlacement() {
        FrameLayout.LayoutParams bar = barParams();
        int[] p = horizontalPadding;
        // upright the padding turns with the meter
        if (isUpright()) {
            setPaddingRelative(p[1], p[0], p[3], p[2]);
        } else {
            setPaddingRelative(p[0], p[1], p[2], p[3]);
        }
        invalidate();
        if (!floating) {
            setLayoutParams(new FrameLayout.LayoutParams(bar));
            return;
        }
        View parent = (View) getParent();
        if (parent == null || parent.getWidth() == 0 || parent.getHeight() == 0) {
            // placed once the parent is laid out
            setLayoutParams(new FrameLayout.LayoutParams(floatingWidth(), floatingHeight()));
            return;
        }
        left = minLeft(parent) + xFraction * Math.max(0f, freeWidth(parent));
        top = minTop(parent) + yFraction * Math.max(0f, freeHeight(parent));
        clampAndLayout();
    }

    private float minLeft(View parent) {
        return parent.getPaddingLeft() + edgeMargin;
    }

    private float minTop(View parent) {
        return parent.getPaddingTop() + edgeMargin;
    }

    private float freeWidth(View parent) {
        return parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight() - 2 * edgeMargin
                - floatingWidth();
    }

    private float freeHeight(View parent) {
        return parent.getHeight() - parent.getPaddingTop() - parent.getPaddingBottom() - 2 * edgeMargin
                - floatingHeight();
    }

    private void clampAndLayout() {
        View parent = (View) getParent();
        if (parent == null) {
            return;
        }
        left = clamp(left, minLeft(parent), minLeft(parent) + Math.max(0f, freeWidth(parent)));
        top = clamp(top, minTop(parent), minTop(parent) + Math.max(0f, freeHeight(parent)));

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(floatingWidth(), floatingHeight(),
                Gravity.TOP | Gravity.LEFT);
        params.leftMargin = Math.round(left - parent.getPaddingLeft());
        params.topMargin = Math.round(top - parent.getPaddingTop());
        setLayoutParams(params);
    }

    private void savePlacement() {
        View parent = (View) getParent();
        if (parent == null) {
            return;
        }
        float freeWidth = freeWidth(parent);
        float freeHeight = freeHeight(parent);
        xFraction = freeWidth > 0 ? clamp((left - minLeft(parent)) / freeWidth, 0f, 1f) : 0f;
        yFraction = freeHeight > 0 ? clamp((top - minTop(parent)) / freeHeight, 0f, 1f) : 0f;
        if (placementListener != null) {
            placementListener.onPlacementChanged(xFraction, yFraction);
        }
    }

    // ------------------------------------------------------------
    // Dragging, with one finger
    // ------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!movable) {
            return super.onTouchEvent(event);
        }
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            dragPointerId = event.getPointerId(0);
            moved = false;
            dragging = false;
            ViewParent parent = getParent();
            if (parent != null) {
                parent.requestDisallowInterceptTouchEvent(true);
            }
        }
        int index = event.findPointerIndex(dragPointerId);
        if (index < 0) {
            // the dragging finger is gone, further fingers do not move the meter
            return true;
        }
        // in parent coordinates, the meter moves under the finger
        float x = event.getX(index) + getLeft();
        float y = event.getY(index) + getTop();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                // a second finger makes it no tap
                moved = true;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && Math.hypot(x - downX, y - downY) > touchSlop) {
                    moved = true;
                    dragging = true;
                    startDrag(x, y);
                } else if (dragging) {
                    dragTo(dragLeft + x - lastX, dragTop + y - lastY);
                }
                break;
            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) == dragPointerId) {
                    endDrag();
                }
                break;
            case MotionEvent.ACTION_UP:
                boolean tap = !moved;
                endDrag();
                if (tap) {
                    performClick();
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                endDrag();
                break;
            default:
                break;
        }
        lastX = x;
        lastY = y;
        return true;
    }

    private void startDrag(float x, float y) {
        boolean fromBar = !floating;
        if (fromBar) {
            // keeps the point under the finger, also when the meter stands up off the bar
            float relativeX = getWidth() > 0 ? (x - getLeft()) / getWidth() : 0.5f;
            float relativeY = getHeight() > 0 ? (y - getTop()) / getHeight() : 0.5f;
            floating = true;
            applyPlacement();
            dragTo(x - relativeX * floatingWidth(), y - relativeY * floatingHeight());
        } else {
            dragTo(left + x - lastX, top + y - lastY);
        }
        if (placementListener != null) {
            placementListener.onDragStarted(fromBar);
        }
    }

    private void dragTo(float newLeft, float newTop) {
        dragLeft = newLeft;
        dragTop = newTop;
        left = newLeft;
        top = newTop;
        clampAndLayout();
    }

    private void endDrag() {
        dragPointerId = MotionEvent.INVALID_POINTER_ID;
        if (dragging) {
            dragging = false;
            savePlacement();
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ((View) getParent()).addOnLayoutChangeListener(parentLayoutListener);
        if (floating) {
            post(this::applyPlacement);
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    @Override
    protected void onDetachedFromWindow() {
        ((View) getParent()).removeOnLayoutChangeListener(parentLayoutListener);
        super.onDetachedFromWindow();
        if (backdropAnimator != null) {
            backdropAnimator.cancel();
        }
    }

    private float dp(float value) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    private static final class Scale {

        final float minDb;

        final float maxDb;

        // segments above these levels are yellow and red
        final float warnDb;

        final float clipDb;

        Scale(float minDb, float maxDb, float warnDb, float clipDb) {
            this.minDb = minDb;
            this.maxDb = maxDb;
            this.warnDb = warnDb;
            this.clipDb = clipDb;
        }

        float fraction(float db) {
            return (db - minDb) / (maxDb - minDb);
        }

        int colorFor(int segment, int segments) {
            // by the middle of the segment: by its top a tone right at 0 VU already lit the first red one
            float db = minDb + (segment + 0.5f) / segments * (maxDb - minDb);
            if (db > clipDb) {
                return COLOR_CLIP;
            }
            if (db > warnDb) {
                return COLOR_WARN;
            }
            return COLOR_OK;
        }

        int unlitColorFor(int segment, int segments) {
            int color = colorFor(segment, segments);
            return color == COLOR_OK ? COLOR_UNLIT : (color & 0x00FFFFFF) | (UNLIT_ZONE_ALPHA << 24);
        }
    }
}
