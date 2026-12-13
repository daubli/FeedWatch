package de.daubli.feedwatch.view.overlays.ptz;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import de.daubli.feedwatch.R;

/**
 * Steers a PTZ camera with gestures on the picture. Dragging works like a joystick: the camera moves the way the
 * finger went, the further from where it touched down the faster, and stops when the finger lifts. Pinching zooms,
 * spreading the fingers zooms in. A tap is passed on, a double tap focuses automatically.
 * <p>
 * A hint on how it works shows for a few seconds each time the view appears.
 */
public class PtzGestureView extends View {

    public interface Listener {

        /** Speeds from -1 to 1, right and up are positive. 0, 0 stops. */
        void onPanTilt(float pan, float tilt);

        /** -1 (out) to 1 (in), 0 stops. */
        void onZoom(float speed);

        void onAutoFocus();

        void onTap();
    }

    private enum Mode {
        IDLE, PENDING, PAN, ZOOM
    }

    // the drag, as part of the shorter side of the view, that moves the camera at full speed
    private static final float FULL_SPEED_DRAG = 0.3f;

    // doubling the distance between the fingers zooms at full speed
    private static final float FULL_SPEED_SPREAD = 2f;

    // speeds are sent in steps of this, so a slow drag doesn't flood the camera with commands
    private static final float SPEED_STEP = 0.05f;

    private static final long HINT_SHOWN_MS = 5000;

    private static final long HINT_FADE_MS = 400;

    private final float density;

    private final int touchSlop;

    private final GestureDetector tapDetector;

    private final ScaleGestureDetector scaleDetector;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Nullable
    private Listener listener;

    private Mode mode = Mode.IDLE;

    // 1 while the hint shows, fading to 0
    private float hintAlpha = 1f;

    @Nullable
    private ValueAnimator hintFade;

    private final Runnable fadeOutHint = () -> {
        hintFade = ValueAnimator.ofFloat(hintAlpha, 0f).setDuration(HINT_FADE_MS);
        hintFade.addUpdateListener(animator -> {
            hintAlpha = (float) animator.getAnimatedValue();
            invalidate();
        });
        hintFade.start();
    };

    private float downX;

    private float downY;

    private float fingerX;

    private float fingerY;

    private float startSpan;

    private float sentPan;

    private float sentTilt;

    private float sentZoom;

    public PtzGestureView(Context context) {
        this(context, null);
    }

    public PtzGestureView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        int accent = ContextCompat.getColor(context, R.color.fw_accent);
        ringPaint.setColor(accent);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeWidth(2 * density);
        ringPaint.setAlpha(160);
        fillPaint.setColor(accent);
        linePaint.setColor(accent);
        linePaint.setStrokeWidth(3 * density);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        textPaint.setColor(ContextCompat.getColor(context, R.color.fw_text_primary));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(16 * density);
        textPaint.setFakeBoldText(true);
        textPaint.setShadowLayer(4 * density, 0, 0, 0xCC000000);
        hintPaint.set(textPaint);
        hintPaint.setTextSize(12 * density);
        hintPaint.setFakeBoldText(false);
        hintPaint.setColor(ContextCompat.getColor(context, R.color.fw_text_secondary));

        tapDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {

            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                if (listener != null) {
                    listener.onTap();
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if (listener != null) {
                    listener.onAutoFocus();
                }
                return true;
            }
        });

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {

            @Override
            public boolean onScaleBegin(@NonNull ScaleGestureDetector detector) {
                startSpan = Math.max(detector.getCurrentSpan(), 1f);
                return true;
            }

            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                if (mode == Mode.ZOOM) {
                    double spread = Math.log(detector.getCurrentSpan() / startSpan) / Math.log(FULL_SPEED_SPREAD);
                    sendZoom(curve((float) spread));
                }
                // keeps the span measured from where the pinch started
                return false;
            }
        });
        // a quick double tap and drag would zoom otherwise
        scaleDetector.setQuickScaleEnabled(false);
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (changedView != this) {
            return;
        }
        removeCallbacks(fadeOutHint);
        if (hintFade != null) {
            hintFade.cancel();
            hintFade = null;
        }
        if (visibility == VISIBLE) {
            hintAlpha = 1f;
            postDelayed(fadeOutHint, HINT_SHOWN_MS);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(fadeOutHint);
        if (hintFade != null) {
            hintFade.cancel();
        }
        super.onDetachedFromWindow();
    }

    /**
     * Stops whatever moves, for when the control is switched off mid-gesture.
     */
    public void release() {
        stop();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        tapDetector.onTouchEvent(event);
        scaleDetector.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                mode = Mode.PENDING;
                downX = event.getX();
                downY = event.getY();
                fingerX = downX;
                fingerY = downY;
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                // a second finger turns any drag into a pinch
                if (mode == Mode.PAN) {
                    sendPanTilt(0, 0);
                }
                mode = Mode.ZOOM;
                invalidate();
                break;

            case MotionEvent.ACTION_MOVE:
                if (mode == Mode.PENDING && Math.hypot(event.getX() - downX, event.getY() - downY) > touchSlop) {
                    mode = Mode.PAN;
                }
                if (mode == Mode.PAN) {
                    fingerX = event.getX();
                    fingerY = event.getY();
                    float range = FULL_SPEED_DRAG * Math.min(getWidth(), getHeight());
                    sendPanTilt(curve((fingerX - downX) / range), curve((downY - fingerY) / range));
                    invalidate();
                }
                break;

            case MotionEvent.ACTION_POINTER_UP:
                // lifting one finger of a pinch stops the zoom, the other finger doesn't start a drag
                if (mode == Mode.ZOOM) {
                    sendZoom(0);
                }
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                stop();
                break;

            default:
                break;
        }
        return true;
    }

    private void stop() {
        if (sentPan != 0 || sentTilt != 0) {
            sendPanTilt(0, 0);
        }
        if (sentZoom != 0) {
            sendZoom(0);
        }
        mode = Mode.IDLE;
        invalidate();
    }

    /** Slow near the middle for fine moves, full speed at the end of the range. */
    private static float curve(float value) {
        float clamped = Math.max(-1f, Math.min(1f, value));
        float shaped = (float) Math.pow(Math.abs(clamped), 1.5) * Math.signum(clamped);
        return Math.round(shaped / SPEED_STEP) * SPEED_STEP;
    }

    private void sendPanTilt(float pan, float tilt) {
        if (pan == sentPan && tilt == sentTilt) {
            return;
        }
        sentPan = pan;
        sentTilt = tilt;
        if (listener != null) {
            listener.onPanTilt(pan, tilt);
        }
    }

    private void sendZoom(float speed) {
        if (speed == sentZoom) {
            return;
        }
        sentZoom = speed;
        if (listener != null) {
            listener.onZoom(speed);
        }
        invalidate();
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        if (mode == Mode.PAN) {
            float range = FULL_SPEED_DRAG * Math.min(getWidth(), getHeight());
            canvas.drawCircle(downX, downY, range, ringPaint);
            canvas.drawCircle(downX, downY, 4 * density, fillPaint);
            canvas.drawLine(downX, downY, fingerX, fingerY, linePaint);
            canvas.drawCircle(fingerX, fingerY, 10 * density, fillPaint);
        } else if (mode == Mode.ZOOM) {
            String text = sentZoom > 0 ? getContext().getString(R.string.ptz_zoom_in)
                    : sentZoom < 0 ? getContext().getString(R.string.ptz_zoom_out)
                            : getContext().getString(R.string.ptz_zoom);
            canvas.drawText(text, getWidth() / 2f, getHeight() / 2f, textPaint);
        } else if (hintAlpha > 0f) {
            hintPaint.setAlpha(Math.round(255 * hintAlpha));
            canvas.drawText(getContext().getString(R.string.ptz_gesture_hint), getWidth() / 2f,
                    getHeight() - 96 * density, hintPaint);
        }
    }
}
