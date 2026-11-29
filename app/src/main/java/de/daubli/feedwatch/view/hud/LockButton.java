package de.daubli.feedwatch.view.hud;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.animation.LinearInterpolator;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageButton;
import de.daubli.feedwatch.R;

/**
 * The touch lock's button. While it guards the lock it has to be held: a ring fills around it until the hold is long
 * enough, letting go before empties it again. Otherwise it is a plain button.
 */
public class LockButton extends AppCompatImageButton {

    private static final long HOLD_MS = 1000;

    private static final long EMPTY_MS = 150;

    private static final float RING_WIDTH_DP = 3f;

    public interface HoldListener {

        /** The button was held long enough. */
        void onHeld();

        /** The button was let go before the ring was full. */
        void onReleasedEarly();
    }

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF ringBounds = new RectF();

    private boolean holdRequired;

    @Nullable
    private HoldListener holdListener;

    @Nullable
    private ValueAnimator holdAnimator;

    // 0..1, how much of the ring is filled
    private float holdProgress;

    public LockButton(Context context) {
        this(context, null);
    }

    public LockButton(Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, android.R.attr.imageButtonStyle);
    }

    public LockButton(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
        ringPaint.setStrokeWidth(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, RING_WIDTH_DP,
                getResources().getDisplayMetrics()));
        ringPaint.setColor(context.getColor(R.color.fw_accent));
    }

    public void setHoldListener(@Nullable HoldListener holdListener) {
        this.holdListener = holdListener;
    }

    /**
     * @param holdRequired whether a touch has to be held, instead of tapping the button
     */
    public void setHoldRequired(boolean holdRequired) {
        this.holdRequired = holdRequired;
        if (!holdRequired) {
            stopHold();
            setHoldProgress(0f);
        }
    }

    @SuppressLint("ClickableViewAccessibility") // accessibility services hold it with a long click
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!holdRequired) {
            return super.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                setPressed(true);
                startHold();
                break;
            case MotionEvent.ACTION_MOVE:
                // sliding off lets go as well
                if (holdAnimator != null && !isInside(event)) {
                    releaseEarly();
                }
                break;
            case MotionEvent.ACTION_UP:
                if (holdAnimator != null) {
                    releaseEarly();
                }
                setPressed(false);
                break;
            case MotionEvent.ACTION_CANCEL:
                // not a tap, e.g. a second finger: no hint, the ring only empties
                stopHold();
                emptyRing();
                setPressed(false);
                break;
            default:
                break;
        }
        return true;
    }

    private boolean isInside(MotionEvent event) {
        return event.getX() >= 0 && event.getY() >= 0 && event.getX() < getWidth() && event.getY() < getHeight();
    }

    private void startHold() {
        stopHold();
        ValueAnimator animator = ValueAnimator.ofFloat(holdProgress, 1f);
        // a ring emptying after an early release continues from where it is
        animator.setDuration((long) (HOLD_MS * (1f - holdProgress)));
        animator.setInterpolator(new LinearInterpolator());
        animator.addUpdateListener(animation -> setHoldProgress((float) animation.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {

            private boolean canceled;

            @Override
            public void onAnimationCancel(Animator animation) {
                canceled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                if (canceled || holdAnimator != animation) {
                    return;
                }
                holdAnimator = null;
                setPressed(false);
                performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
                setHoldProgress(0f);
                if (holdListener != null) {
                    holdListener.onHeld();
                }
            }
        });
        holdAnimator = animator;
        animator.start();
    }

    private void releaseEarly() {
        stopHold();
        emptyRing();
        if (holdListener != null) {
            holdListener.onReleasedEarly();
        }
    }

    private void stopHold() {
        ValueAnimator animator = holdAnimator;
        holdAnimator = null;
        if (animator != null) {
            animator.cancel();
        }
    }

    private void emptyRing() {
        if (holdProgress == 0f) {
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(holdProgress, 0f);
        animator.setDuration(EMPTY_MS);
        animator.addUpdateListener(animation -> {
            // a new hold takes the ring over
            if (holdAnimator == null) {
                setHoldProgress((float) animation.getAnimatedValue());
            }
        });
        animator.start();
    }

    private void setHoldProgress(float progress) {
        holdProgress = progress;
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        stopHold();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (holdProgress <= 0f) {
            return;
        }
        float inset = ringPaint.getStrokeWidth() / 2f;
        ringBounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
        // from the top, clockwise
        canvas.drawArc(ringBounds, -90f, 360f * holdProgress, false, ringPaint);
    }
}
