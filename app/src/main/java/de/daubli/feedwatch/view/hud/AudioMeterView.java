package de.daubli.feedwatch.view.hud;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import androidx.core.content.res.ResourcesCompat;
import de.daubli.feedwatch.R;

/**
 * Horizontal stereo meter, styled like the segmented meters on field monitors. It shows either the sample peaks in
 * dBFS with peak hold, or the average level with the ballistics of a VU meter.
 */
public class AudioMeterView extends View {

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

        float contentLeft = getPaddingLeft();
        float contentTop = getPaddingTop();
        float barLeft = contentLeft + labelWidth;
        float barWidth = getWidth() - getPaddingRight() - barLeft;
        float rowHeight = (getHeight() - getPaddingTop() - getPaddingBottom() - rowGap) / 2f;
        int segments = (int) ((barWidth + segmentGap) / (segmentWidth + segmentGap));
        if (segments <= 0 || rowHeight <= 0) {
            return;
        }

        boolean peakHold = mode != AudioMeterMode.VU;
        for (int channel = 0; channel < 2; channel++) {
            float top = contentTop + channel * (rowHeight + rowGap);
            float textY = top + rowHeight / 2f - (labelPaint.descent() + labelPaint.ascent()) / 2f;
            canvas.drawText(LABELS[channel], contentLeft, textY, labelPaint);

            int lit = Math.round(scale.fraction(levelDb[channel]) * segments);
            int peak = peakHold ? Math.round(scale.fraction(peakDb[channel]) * segments) - 1 : -1;

            for (int i = 0; i < segments; i++) {
                boolean on = i < lit || (i == peak && peak > 0);
                segmentPaint.setColor(on ? scale.colorFor(i, segments) : scale.unlitColorFor(i, segments));
                float left = barLeft + i * (segmentWidth + segmentGap);
                canvas.drawRect(left, top, left + segmentWidth, top + rowHeight, segmentPaint);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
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
