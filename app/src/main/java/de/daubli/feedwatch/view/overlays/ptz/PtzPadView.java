package de.daubli.feedwatch.view.overlays.ptz;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.widget.FrameLayout;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import de.daubli.feedwatch.R;

/**
 * Buttons to steer a PTZ camera: zoom on the left, a direction pad with auto focus in its middle, focus on the right.
 * A move lasts while its button is held. Directions include the diagonals.
 * <p>
 * The grip along the top moves the panel. Its place is kept as fractions of the free space, so it stays in the same
 * spot when the screen size changes. Must be a child of a {@link FrameLayout}, it positions itself with margins.
 * <p>
 * On a TV the remote steers instead, see {@link #setKeyMode} and {@link #handleKey}: the arrow keys pan and tilt while
 * held, OK switches them to zoom (up and down) and focus (right is closer), holding OK focuses automatically. The
 * panel then has no grip, it shows which of the two the arrows do and a hint on the keys.
 */
public class PtzPadView extends View {

    public interface Listener {

        /** Pan and tilt directions, each -1, 0 or 1 (right and up are positive). 0, 0 stops. */
        void onPanTilt(float pan, float tilt);

        /** 1 zooms in, -1 out, 0 stops. */
        void onZoom(float direction);

        /** 1 focuses closer, -1 further away, 0 stops. */
        void onFocus(float direction);

        void onAutoFocus();
    }

    public interface OnPlacementChangedListener {

        /**
         * Called once the panel was dragged somewhere else.
         */
        void onPlacementChanged(float xFraction, float yFraction);
    }

    /** Right edge, halfway down. */
    public static final float DEFAULT_X_FRACTION = 1f;

    public static final float DEFAULT_Y_FRACTION = 0.5f;

    private enum Target {
        NONE, GRIP, PAD, AUTO_FOCUS, ZOOM_IN, ZOOM_OUT, FOCUS_NEAR, FOCUS_FAR
    }

    private static final float PANEL_PADDING_DP = 10f;

    private static final float GRIP_HEIGHT_DP = 22f;

    private static final float CONTROLS_HEIGHT_DP = 150f;

    private static final float EDGE_MARGIN_DP = 8f;

    private static final float COLUMN_WIDTH_DP = 52f;

    private static final float GAP_DP = 10f;

    private static final float LABEL_HEIGHT_DP = 16f;

    // the row with the hint on the keys, below the controls in key mode
    private static final float HINT_HEIGHT_DP = 22f;

    // holding OK this long focuses automatically instead of switching what the arrows do
    private static final long AUTO_FOCUS_HOLD_MS = 600;

    private static final int KEY_UP = 1;

    private static final int KEY_DOWN = 1 << 1;

    private static final int KEY_LEFT = 1 << 2;

    private static final int KEY_RIGHT = 1 << 3;

    private static final int KEY_ZOOM_IN = 1 << 4;

    private static final int KEY_ZOOM_OUT = 1 << 5;

    // the middle of the pad that is auto focus, relative to its radius
    private static final float CENTER_FRACTION = 0.34f;

    private final float density;

    private final Paint panelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint buttonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint pressedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint pressedStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF panel = new RectF();

    private final RectF grip = new RectF();

    private final Paint gripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF zoomIn = new RectF();

    private final RectF zoomOut = new RectF();

    private final RectF focusNear = new RectF();

    private final RectF focusFar = new RectF();

    private final Path arrow = new Path();

    private float padX;

    private float padY;

    private float padRadius;

    @Nullable
    private Listener listener;

    // the pointer steering, the pad only follows one
    private int activePointer = MotionEvent.INVALID_POINTER_ID;

    private Target activeTarget = Target.NONE;

    // the pad direction held, in steps of 45 degrees, -1 for none
    private int activeDirection = -1;

    @Nullable
    private OnPlacementChangedListener placementListener;

    // placement, as saved
    private float xFraction = DEFAULT_X_FRACTION;

    private float yFraction = DEFAULT_Y_FRACTION;

    // placement in parent pixels
    private float left;

    private float top;

    // the finger dragging the grip, in screen coordinates as the panel moves under it
    private float lastRawX;

    private float lastRawY;

    // steered by the keys of a remote instead of touches
    private boolean keyMode;

    // the arrow keys zoom and focus instead of panning and tilting
    private boolean lensKeys;

    // the KEY_ flags of the keys held
    private int heldKeys;

    // OK is held, it has not focused automatically yet
    private boolean okHeld;

    // speeds sent for the keys, so only changes are sent
    private float sentPan;

    private float sentTilt;

    private float sentZoom;

    private float sentFocus;

    // lights the auto focus button for a moment after it was triggered by a key
    private boolean autoFocusFlash;

    private final Runnable endAutoFocusFlash = () -> {
        autoFocusFlash = false;
        invalidate();
    };

    private final Runnable autoFocusByHold = () -> {
        okHeld = false;
        autoFocusFlash = true;
        if (listener != null) {
            listener.onAutoFocus();
        }
        invalidate();
        postDelayed(endAutoFocusFlash, 300);
    };

    private final OnLayoutChangeListener parentLayoutListener =
            (v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                // listeners are called on every layout, the placement only depends on the size
                if (r - l != oldR - oldL || b - t != oldB - oldT) {
                    post(this::applyPlacement);
                }
            };

    public PtzPadView(Context context) {
        this(context, null);
    }

    public PtzPadView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;

        panelPaint.setColor(ContextCompat.getColor(context, R.color.fw_hud_scrim));
        buttonPaint.setColor(ContextCompat.getColor(context, R.color.fw_hud_chip));
        pressedPaint.setColor(ContextCompat.getColor(context, R.color.fw_accent_dim));
        pressedStrokePaint.setColor(ContextCompat.getColor(context, R.color.fw_accent));
        pressedStrokePaint.setStyle(Paint.Style.STROKE);
        pressedStrokePaint.setStrokeWidth(density);
        iconPaint.setColor(ContextCompat.getColor(context, R.color.fw_text_primary));
        textPaint.setColor(ContextCompat.getColor(context, R.color.fw_text_primary));
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(13 * density);
        textPaint.setFakeBoldText(true);
        labelPaint.setColor(ContextCompat.getColor(context, R.color.fw_text_secondary));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(10 * density);
        labelPaint.setLetterSpacing(0.08f);
        gripPaint.setColor(ContextCompat.getColor(context, R.color.fw_text_secondary));
        hintPaint.set(labelPaint);
        hintPaint.setLetterSpacing(0.02f);
        dimPaint.setColor(ContextCompat.getColor(context, R.color.fw_hud_scrim));
    }

    public void setListener(@Nullable Listener listener) {
        this.listener = listener;
    }

    public void setOnPlacementChangedListener(@Nullable OnPlacementChangedListener listener) {
        this.placementListener = listener;
    }

    /**
     * Places the panel in the free space of its parent: 0 is the left or top edge, 1 the right or bottom one.
     */
    public void setPlacement(float xFraction, float yFraction) {
        this.xFraction = clamp(xFraction, 0f, 1f);
        this.yFraction = clamp(yFraction, 0f, 1f);
        applyPlacement();
    }

    /**
     * Steers with the keys of a remote, passed in through {@link #handleKey}, rather than touches. The panel loses its
     * grip, as it can't be dragged, and shows a hint on the keys instead.
     */
    public void setKeyMode(boolean keyMode) {
        if (this.keyMode != keyMode) {
            release();
            this.keyMode = keyMode;
            requestLayout();
            invalidate();
        }
    }

    /**
     * Steers the camera with a key of the remote, in key mode.
     *
     * @return whether the key was used; back is not, it is left to end the control
     */
    public boolean handleKey(KeyEvent event) {
        if (!keyMode) {
            return false;
        }
        boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
        if (event.getAction() != KeyEvent.ACTION_DOWN && event.getAction() != KeyEvent.ACTION_UP) {
            return false;
        }
        int flag;
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP:
                flag = KEY_UP;
                break;
            case KeyEvent.KEYCODE_DPAD_DOWN:
                flag = KEY_DOWN;
                break;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                flag = KEY_LEFT;
                break;
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                flag = KEY_RIGHT;
                break;
            // remotes with channel or zoom keys zoom with them whatever the arrows do
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_ZOOM_IN:
                flag = KEY_ZOOM_IN;
                break;
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_PAGE_DOWN:
            case KeyEvent.KEYCODE_ZOOM_OUT:
                flag = KEY_ZOOM_OUT;
                break;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                handleOk(down, event);
                return true;
            default:
                return false;
        }
        // repeats of a held key change nothing
        int held = down ? heldKeys | flag : heldKeys & ~flag;
        if (held != heldKeys) {
            heldKeys = held;
            applyHeldKeys();
        }
        return true;
    }

    private void handleOk(boolean down, KeyEvent event) {
        if (down) {
            // the first press only, repeats come while it is held
            if (event.getRepeatCount() == 0 && !okHeld) {
                okHeld = true;
                postDelayed(autoFocusByHold, AUTO_FOCUS_HOLD_MS);
            } else if (okHeld && event.isLongPress()) {
                // the system tells a long press on its own; the timer is for remotes that send no repeats
                removeCallbacks(autoFocusByHold);
                autoFocusByHold.run();
            }
        } else if (okHeld) {
            // let go before it focused: a press, which switches what the arrows do
            okHeld = false;
            removeCallbacks(autoFocusByHold);
            lensKeys = !lensKeys;
            applyHeldKeys();
            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        }
    }

    /** Sends the moves for the keys held, in the meaning the arrows have now. */
    private void applyHeldKeys() {
        float vertical = bit(KEY_UP) - bit(KEY_DOWN);
        float horizontal = bit(KEY_RIGHT) - bit(KEY_LEFT);
        float pan = lensKeys ? 0 : horizontal;
        float tilt = lensKeys ? 0 : vertical;
        float focus = lensKeys ? horizontal : 0;
        float zoom = bit(KEY_ZOOM_IN) - bit(KEY_ZOOM_OUT);
        if (zoom == 0 && lensKeys) {
            zoom = vertical;
        }
        sendKeyMoves(pan, tilt, zoom, focus);
        invalidate();
    }

    private float bit(int flag) {
        return (heldKeys & flag) != 0 ? 1 : 0;
    }

    private void sendKeyMoves(float pan, float tilt, float zoom, float focus) {
        if (listener != null) {
            if (pan != sentPan || tilt != sentTilt) {
                listener.onPanTilt(pan, tilt);
            }
            if (zoom != sentZoom) {
                listener.onZoom(zoom);
            }
            if (focus != sentFocus) {
                listener.onFocus(focus);
            }
        }
        sentPan = pan;
        sentTilt = tilt;
        sentZoom = zoom;
        sentFocus = focus;
    }

    /**
     * Lets go of whatever is held, for when the control is switched off mid-move.
     */
    public void release() {
        stopActive();
        activePointer = MotionEvent.INVALID_POINTER_ID;
        heldKeys = 0;
        okHeld = false;
        removeCallbacks(autoFocusByHold);
        sendKeyMoves(0, 0, 0, 0);
        // the next time starts with panning, as the hint at first shows
        lensKeys = false;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(panelWidth(), panelHeight());
    }

    private int panelWidth() {
        float padSize = (CONTROLS_HEIGHT_DP - 2 * PANEL_PADDING_DP) * density;
        return Math.round((2 * PANEL_PADDING_DP + 2 * COLUMN_WIDTH_DP + 2 * GAP_DP) * density + padSize);
    }

    private int panelHeight() {
        return Math.round((GRIP_HEIGHT_DP + CONTROLS_HEIGHT_DP + (keyMode ? HINT_HEIGHT_DP : 0)) * density);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        float padding = PANEL_PADDING_DP * density;
        float column = COLUMN_WIDTH_DP * density;
        float gap = GAP_DP * density;
        float label = LABEL_HEIGHT_DP * density;

        float gripHeight = GRIP_HEIGHT_DP * density;
        panel.set(0, 0, w, h);
        grip.set(0, 0, w, gripHeight);

        // the controls sit below the grip
        float top = gripHeight;
        float hint = keyMode ? HINT_HEIGHT_DP * density : 0;
        h -= Math.round(hint);
        float bottom = h - padding - label;
        float middle = (top + bottom) / 2;
        float half = gap / 4;
        zoomIn.set(padding, top, padding + column, middle - half);
        zoomOut.set(padding, middle + half, padding + column, bottom);
        focusNear.set(w - padding - column, top, w - padding, middle - half);
        focusFar.set(w - padding - column, middle + half, w - padding, bottom);

        float padLeft = padding + column + gap;
        float padRight = w - padding - column - gap;
        padX = (padLeft + padRight) / 2;
        padY = (gripHeight + h) / 2f;
        padRadius = Math.min(padRight - padLeft, h - gripHeight - padding) / 2;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        float corner = 16 * density;
        canvas.drawRoundRect(panel, corner, corner, panelPaint);

        if (keyMode) {
            // no grip, the title tells what the arrow keys do
            canvas.drawText(getContext().getString(lensKeys ? R.string.ptz_keys_lens : R.string.ptz_keys_pan_tilt),
                    grip.centerX(), grip.centerY() - (textPaint.descent() + textPaint.ascent()) / 2 + 2 * density,
                    textPaint);
        } else {
            // the grip: a bar like on a bottom sheet, lit while dragged
            float barWidth = 36 * density;
            float barHeight = 4 * density;
            gripPaint.setColor(ContextCompat.getColor(getContext(),
                    activeTarget == Target.GRIP ? R.color.fw_accent : R.color.fw_text_secondary));
            canvas.drawRoundRect(grip.centerX() - barWidth / 2, grip.centerY() - barHeight / 2 + 2 * density,
                    grip.centerX() + barWidth / 2, grip.centerY() + barHeight / 2 + 2 * density, barHeight / 2,
                    barHeight / 2, gripPaint);
        }

        drawButton(canvas, zoomIn, activeTarget == Target.ZOOM_IN || (keyMode && sentZoom > 0), "+");
        drawButton(canvas, zoomOut, activeTarget == Target.ZOOM_OUT || (keyMode && sentZoom < 0), "−");
        drawButton(canvas, focusNear, activeTarget == Target.FOCUS_NEAR || (keyMode && sentFocus > 0),
                getContext().getString(R.string.ptz_near));
        drawButton(canvas, focusFar, activeTarget == Target.FOCUS_FAR || (keyMode && sentFocus < 0),
                getContext().getString(R.string.ptz_far));

        float hintHeight = keyMode ? HINT_HEIGHT_DP * density : 0;
        float labelY = getHeight() - hintHeight - PANEL_PADDING_DP * density;
        // with the arrows on zoom and focus, the labels tell which arrows do which
        boolean arrowLabels = keyMode && lensKeys;
        canvas.drawText(getContext().getString(arrowLabels ? R.string.ptz_keys_zoom : R.string.ptz_zoom),
                zoomIn.centerX(), labelY, labelPaint);
        canvas.drawText(getContext().getString(arrowLabels ? R.string.ptz_keys_focus : R.string.ptz_focus),
                focusNear.centerX(), labelY, labelPaint);

        canvas.drawCircle(padX, padY, padRadius, buttonPaint);
        int direction = keyMode ? keyDirection() : activeTarget == Target.PAD ? activeDirection : -1;
        if (direction >= 0) {
            // the held sector lights up
            float start = -direction * 45f - 22.5f;
            RectF oval = new RectF(padX - padRadius, padY - padRadius, padX + padRadius, padY + padRadius);
            canvas.drawArc(oval, start, 45f, true, pressedPaint);
        }
        for (int arrowDirection = 0; arrowDirection < 8; arrowDirection += 2) {
            drawArrow(canvas, arrowDirection);
        }
        if (keyMode && lensKeys) {
            // the arrows don't pan now; auto focus on top of it stays, holding OK works either way
            canvas.drawCircle(padX, padY, padRadius, dimPaint);
        }

        float centerRadius = padRadius * CENTER_FRACTION;
        canvas.drawCircle(padX, padY, centerRadius, panelPaint);
        if (activeTarget == Target.AUTO_FOCUS || autoFocusFlash) {
            canvas.drawCircle(padX, padY, centerRadius, pressedPaint);
            canvas.drawCircle(padX, padY, centerRadius, pressedStrokePaint);
        }
        canvas.drawText(getContext().getString(R.string.ptz_auto_focus), padX,
                padY - (textPaint.descent() + textPaint.ascent()) / 2, textPaint);

        if (keyMode) {
            // what the arrows don't do now fades back, with the corners of the buttons
            float buttonCorner = 10 * density;
            if (!lensKeys) {
                canvas.drawRoundRect(zoomIn.left, zoomIn.top, zoomOut.right, zoomOut.bottom, buttonCorner,
                        buttonCorner, dimPaint);
                canvas.drawRoundRect(focusNear.left, focusNear.top, focusFar.right, focusFar.bottom, buttonCorner,
                        buttonCorner, dimPaint);
            }
            canvas.drawText(getContext().getString(R.string.ptz_keys_hint), getWidth() / 2f,
                    getHeight() - PANEL_PADDING_DP * density, hintPaint);
        }
    }

    /** The direction the arrow keys pan and tilt in, in steps of 45 degrees, -1 for none. */
    private int keyDirection() {
        if (sentPan == 0 && sentTilt == 0) {
            return -1;
        }
        double angle = Math.toDegrees(Math.atan2(sentTilt, sentPan));
        return (int) Math.round((angle + 360) / 45) % 8;
    }

    private void drawButton(Canvas canvas, RectF rect, boolean pressed, String text) {
        float corner = 10 * density;
        canvas.drawRoundRect(rect, corner, corner, pressed ? pressedPaint : buttonPaint);
        if (pressed) {
            canvas.drawRoundRect(rect, corner, corner, pressedStrokePaint);
        }
        Paint paint = textPaint;
        float size = paint.getTextSize();
        // the signs are drawn larger than the words
        if (text.length() == 1) {
            paint.setTextSize(24 * density);
        }
        canvas.drawText(text, rect.centerX(), rect.centerY() - (paint.descent() + paint.ascent()) / 2, paint);
        paint.setTextSize(size);
    }

    /** An arrow pointing in a direction in steps of 45 degrees, counter-clockwise from right. */
    private void drawArrow(Canvas canvas, int direction) {
        double angle = Math.toRadians(direction * 45);
        float distance = padRadius * 0.68f;
        float size = padRadius * 0.16f;
        float cx = padX + (float) Math.cos(angle) * distance;
        float cy = padY - (float) Math.sin(angle) * distance;
        float dx = (float) Math.cos(angle);
        float dy = (float) -Math.sin(angle);

        arrow.reset();
        arrow.moveTo(cx + dx * size, cy + dy * size);
        arrow.lineTo(cx - dx * size - dy * size, cy - dy * size + dx * size);
        arrow.lineTo(cx - dx * size + dy * size, cy - dy * size - dx * size);
        arrow.close();
        canvas.drawPath(arrow, iconPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activePointer = event.getPointerId(0);
                if (grip.contains(event.getX(), event.getY())) {
                    startDrag(event);
                } else {
                    press(event.getX(), event.getY());
                }
                return true;

            case MotionEvent.ACTION_MOVE: {
                int index = event.findPointerIndex(activePointer);
                if (index >= 0) {
                    if (activeTarget == Target.GRIP) {
                        drag(event);
                    } else {
                        move(event.getX(index), event.getY(index));
                    }
                }
                return true;
            }

            case MotionEvent.ACTION_POINTER_UP:
                if (event.getPointerId(event.getActionIndex()) == activePointer) {
                    release();
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                release();
                return true;

            default:
                return true;
        }
    }

    private void press(float x, float y) {
        Target target = targetAt(x, y);
        activeTarget = target;
        if (listener != null) {
            switch (target) {
                case PAD:
                    activeDirection = directionAt(x, y);
                    listener.onPanTilt(panOf(activeDirection), tiltOf(activeDirection));
                    break;
                case AUTO_FOCUS:
                    listener.onAutoFocus();
                    break;
                case ZOOM_IN:
                    listener.onZoom(1);
                    break;
                case ZOOM_OUT:
                    listener.onZoom(-1);
                    break;
                case FOCUS_NEAR:
                    listener.onFocus(1);
                    break;
                case FOCUS_FAR:
                    listener.onFocus(-1);
                    break;
                default:
                    break;
            }
        }
        if (target != Target.NONE) {
            performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        }
        invalidate();
    }

    private void move(float x, float y) {
        // sliding around the pad changes direction; the other buttons stay held until released
        if (activeTarget != Target.PAD) {
            return;
        }
        double distance = Math.hypot(x - padX, y - padY);
        if (distance < padRadius * CENTER_FRACTION) {
            return;
        }
        int direction = directionAt(x, y);
        if (direction != activeDirection) {
            activeDirection = direction;
            if (listener != null) {
                listener.onPanTilt(panOf(direction), tiltOf(direction));
            }
            invalidate();
        }
    }

    private void stopActive() {
        if (activeTarget == Target.GRIP) {
            savePlacement();
        }
        if (listener != null) {
            switch (activeTarget) {
                case PAD:
                    listener.onPanTilt(0, 0);
                    break;
                case ZOOM_IN:
                case ZOOM_OUT:
                    listener.onZoom(0);
                    break;
                case FOCUS_NEAR:
                case FOCUS_FAR:
                    listener.onFocus(0);
                    break;
                default:
                    break;
            }
        }
        activeTarget = Target.NONE;
        activeDirection = -1;
    }

    // ------------------------------------------------------------
    // Moving
    // ------------------------------------------------------------

    private void startDrag(MotionEvent event) {
        activeTarget = Target.GRIP;
        lastRawX = event.getRawX();
        lastRawY = event.getRawY();
        ViewParent parent = getParent();
        if (parent != null) {
            parent.requestDisallowInterceptTouchEvent(true);
        }
        invalidate();
    }

    private void drag(MotionEvent event) {
        // raw coordinates, the panel moves under the finger; dragging is single finger, so the first pointer counts
        left += event.getRawX() - lastRawX;
        top += event.getRawY() - lastRawY;
        lastRawX = event.getRawX();
        lastRawY = event.getRawY();
        clampAndLayout();
    }

    private void applyPlacement() {
        View parent = (View) getParent();
        if (parent == null || parent.getWidth() == 0 || parent.getHeight() == 0) {
            return;
        }
        float edge = EDGE_MARGIN_DP * density;
        left = edge + xFraction * freeWidth(parent);
        top = edge + yFraction * freeHeight(parent);
        clampAndLayout();
    }

    private void savePlacement() {
        View parent = (View) getParent();
        if (parent == null) {
            return;
        }
        float edge = EDGE_MARGIN_DP * density;
        float freeWidth = freeWidth(parent);
        float freeHeight = freeHeight(parent);
        xFraction = freeWidth > 0 ? clamp((left - edge) / freeWidth, 0f, 1f) : 0f;
        yFraction = freeHeight > 0 ? clamp((top - edge) / freeHeight, 0f, 1f) : 0f;
        if (placementListener != null) {
            placementListener.onPlacementChanged(xFraction, yFraction);
        }
    }

    private float freeWidth(View parent) {
        return parent.getWidth() - 2 * EDGE_MARGIN_DP * density - panelWidth();
    }

    private float freeHeight(View parent) {
        return parent.getHeight() - 2 * EDGE_MARGIN_DP * density - panelHeight();
    }

    private void clampAndLayout() {
        View parent = (View) getParent();
        if (parent == null) {
            return;
        }
        float edge = EDGE_MARGIN_DP * density;
        left = clamp(left, edge, Math.max(edge, edge + freeWidth(parent)));
        top = clamp(top, edge, Math.max(edge, edge + freeHeight(parent)));

        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) getLayoutParams();
        params.gravity = Gravity.TOP | Gravity.START;
        params.leftMargin = Math.round(left);
        params.topMargin = Math.round(top);
        setLayoutParams(params);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        View parent = (View) getParent();
        if (parent != null) {
            parent.addOnLayoutChangeListener(parentLayoutListener);
        }
        post(this::applyPlacement);
    }

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(autoFocusByHold);
        removeCallbacks(endAutoFocusFlash);
        View parent = (View) getParent();
        if (parent != null) {
            parent.removeOnLayoutChangeListener(parentLayoutListener);
        }
        super.onDetachedFromWindow();
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private Target targetAt(float x, float y) {
        double distance = Math.hypot(x - padX, y - padY);
        if (distance <= padRadius * CENTER_FRACTION) {
            return Target.AUTO_FOCUS;
        }
        if (distance <= padRadius) {
            return Target.PAD;
        }
        if (zoomIn.contains(x, y)) {
            return Target.ZOOM_IN;
        }
        if (zoomOut.contains(x, y)) {
            return Target.ZOOM_OUT;
        }
        if (focusNear.contains(x, y)) {
            return Target.FOCUS_NEAR;
        }
        if (focusFar.contains(x, y)) {
            return Target.FOCUS_FAR;
        }
        return Target.NONE;
    }

    /** @return the direction in steps of 45 degrees, counter-clockwise from right */
    private int directionAt(float x, float y) {
        double angle = Math.toDegrees(Math.atan2(padY - y, x - padX));
        return (int) Math.round((angle + 360) / 45) % 8;
    }

    private static float panOf(int direction) {
        return Math.round(Math.cos(Math.toRadians(direction * 45)));
    }

    private static float tiltOf(int direction) {
        return Math.round(Math.sin(Math.toRadians(direction * 45)));
    }
}
