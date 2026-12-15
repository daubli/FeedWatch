package de.daubli.feedwatch;

import android.app.PictureInPictureParams;
import android.content.Intent;
import android.content.res.Configuration;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.util.Rational;
import android.view.*;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.ToIntFunction;

import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.Lifecycle;
import de.daubli.feedwatch.databinding.StreamVideoActivityBinding;
import de.daubli.feedwatch.ndi.NdiAudioLevel;
import de.daubli.feedwatch.ndi.NdiDiscoveryManager;
import de.daubli.feedwatch.ndi.NdiSource;
import de.daubli.feedwatch.ndi.StreamNDIVideoRunner;
import de.daubli.feedwatch.ptz.PtzControl;
import de.daubli.feedwatch.ptz.PtzMode;
import de.daubli.feedwatch.settings.SettingsStore;
import de.daubli.feedwatch.sources.VideoSource;
import de.daubli.feedwatch.uvc.StreamUvcVideoRunner;
import de.daubli.feedwatch.uvc.UVCSource;
import de.daubli.feedwatch.view.SystemInsets;
import de.daubli.feedwatch.view.hud.AudioMeterMode;
import de.daubli.feedwatch.view.hud.AudioMeterView;
import de.daubli.feedwatch.view.hud.LockButton;
import de.daubli.feedwatch.view.hud.StreamStatsPopup;
import de.daubli.feedwatch.view.hud.ToolSettingsPopup;
import de.daubli.feedwatch.view.overlays.focusassist.FocusPeakingColor;
import de.daubli.feedwatch.view.overlays.framehelper.FrameLines;
import de.daubli.feedwatch.view.overlays.framehelper.FramingGrid;
import de.daubli.feedwatch.view.overlays.framehelper.GuideColor;
import de.daubli.feedwatch.view.overlays.framehelper.SafeArea;
import de.daubli.feedwatch.view.overlays.ptz.PtzGestureView;
import de.daubli.feedwatch.view.overlays.ptz.PtzPadView;
import de.daubli.feedwatch.view.overlays.vectorscope.VectorscopeMode;
import de.daubli.feedwatch.view.overlays.vectorscope.VectorscopeZoom;
import de.daubli.feedwatch.view.overlays.waveform.WaveformMode;

public class StreamVideoActivity extends AppCompatActivity {

    private static final String TAG = "StreamVideoActivity";

    private static final long MENU_HIDE_DELAY_MS = 5000;

    // zebra thresholds below this mark mid-tones, not highlights
    private static final int ZEBRA_THRESHOLD_MIN = 50;

    private static final int ZEBRA_THRESHOLD_MAX = 100;

    // how long the lock stays visible after a touch while locked
    private static final long LOCK_SHOW_DELAY_MS = 3000;

    private static final String STATE_LOCKED = "locked";

    // below this window height the tool bar would cover the top bar, e.g. a small split screen or pop-up window
    private static final int COMPACT_HUD_MAX_HEIGHT_DP = 150;

    private StreamVideoActivityBinding viewBinding;

    private VideoSource videoSource;

    private StreamVideoRunner runner;

    private NdiDiscoveryManager ndiDiscoveryManager;

    // only the picture, plus the close and audio buttons
    private boolean viewerMode;

    private Handler menuHandler;

    private Runnable hideMenuCallback;

    private boolean hudShown;

    private AudioMeterMode audioMeterMode = AudioMeterMode.PEAK;

    private boolean audioMeterAlwaysShown;

    private boolean audioMeterFloating;

    // the meter is placed by dragging it, which a TV cannot do
    private boolean audioMeterMovable;

    private boolean audioEnabled;

    // where a TV remote was in the HUD when it hid, it continues there when the HUD comes back
    @Nullable
    private View lastHudFocus;

    @Nullable
    private ToolSettingsPopup toolSettingsPopup;

    // the audio settings belong to the source they were opened for
    private ToolSettingsPopup audioSettingsPopup;

    @Nullable
    private StreamStatsPopup statsPopup;

    private int lastVideoWidth;

    private boolean audioOnlyShown;

    // a frame arrived, even when its size did not change
    private boolean videoReceived;

    private boolean audioReceived;

    // the stream was kept running when the screen went off
    private boolean playingInBackground;

    private int lastVideoHeight;

    private float lastFrameRate = -1f;

    private String lastFormat;

    // camera control is on, through the buttons or gestures
    private boolean ptzActive;

    // the touch lock exists only for a touchscreen, a TV remote cannot press anything by accident
    private boolean lockAvailable;

    // all touches are taken, apart from the lock button
    private boolean locked;

    // the current touch started on the lock button while locked and goes to it
    private boolean touchOnLock;

    private Runnable hideLockCallback;

    // a phone or tablet shrinks the stream to a floating window when it is left, a TV keeps its own behavior
    private boolean pipAvailable;

    // the close button or a controller ended the stream, the activity finishes once the runner has stopped
    private boolean closing;

    // the overlays hidden for the floating window, with the visibility each had before
    private final List<View> pipHiddenViews = new ArrayList<>();

    private final List<Integer> pipHiddenVisibilities = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        viewBinding = StreamVideoActivityBinding.inflate(getLayoutInflater());
        setContentView(viewBinding.getRoot());
        SystemInsets.padForDisplayCutout(viewBinding.getRoot());

        videoSource = resolveVideoSource(getIntent());
        viewerMode = new SettingsStore().isViewerModeEnabled();
        RemoteSourceHandler.setStreamActivity(this);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        initMenu();
        initHud();
        setFullScreen();
        if (viewerMode) {
            hideMonitoringUi();
        } else {
            initSavedState();
        }
        initPictureInPicture();
        applyOrientationLock();
        initCompactHud();
        showMenuAndScheduleHide();
        // otherwise the window puts a remote on the close button, the first button in the layout
        defaultHudFocus().requestFocus();
        // e.g. recreated for the lock screen's orientation
        if (lockAvailable && savedInstanceState != null && savedInstanceState.getBoolean(STATE_LOCKED)) {
            setLocked(true);
        }
        // recreated in the floating window, e.g. for a USB camera picked in the source list: no mode change follows
        if (isInPictureInPictureModeCompat()) {
            enterPictureOnly();
        }
    }

    /**
     * A source picked in the source list while the stream is open, e.g. in a pop-up window next to the list.
     */
    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        showSource(intent);
    }

    /**
     * Takes the selected source while the stream floats in picture-in-picture: starting the activity for it would
     * bring the stream back to full screen.
     *
     * @return false when the stream is not floating, it is then started as usual
     */
    boolean showSourceWhileFloating() {
        if (isFinishing() || !isInPictureInPictureModeCompat()) {
            return false;
        }
        showSource(new Intent(this, StreamVideoActivity.class));
        return true;
    }

    private void showSource(Intent intent) {
        VideoSource source = resolveVideoSource(intent);
        if (source == null) {
            return;
        }
        setIntent(intent);
        if (videoSource != null && source.getClass() == videoSource.getClass()
                && source.getSourceName().equals(videoSource.getSourceName())) {
            // the same source again only shows which one is on
            if (!isPopupShowing()) {
                showMenuAndScheduleHide();
            }
            return;
        }
        if (source instanceof NdiSource && videoSource instanceof NdiSource) {
            switchNdiSource((NdiSource) source);
            return;
        }
        // a USB camera has other tools and another runner, the screen starts over with the new source
        recreate();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_LOCKED, locked);
    }

    private VideoSource resolveVideoSource(Intent intent) {
        UsbDevice usbDevice = null;

        if (intent != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                usbDevice = intent.getParcelableExtra(
                        UsbManager.EXTRA_DEVICE,
                        UsbDevice.class
                );
            } else {
                usbDevice = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
            }
        }

        if (usbDevice != null) {
            Log.d(TAG, "Starting from USB device: "
                    + usbDevice.getDeviceName()
                    + ", vendorId=" + usbDevice.getVendorId()
                    + ", productId=" + usbDevice.getProductId());
            return new UVCSource(usbDevice);
        }

        VideoSource source = MainActivity.getSource();

        if (source == null) {
            Log.e(TAG, "No VideoSource available");
        }

        return source;
    }

    private void initMenu() {
        initializeZebraButton();
        initializeToggleFocusAssistButton();
        initializeToggleGridButton();
        initializeWaveformButton();
        initializeVectorscopeButton();
        initializeTallyButton();
        initializePtzButton();
        initializeAudioButton();
        initializeStatsButton();
        initializeCloseButton();
        initializeLockButton();
        initShowHideMenu();
    }

    private void initSavedState() {
        SettingsStore settingsStore = new SettingsStore();
        viewBinding.openGLVideoView.setFocusPeakingColor(settingsStore.getFocusPeakingColor().getColor());
        viewBinding.openGLVideoView.setFocusPeakingSensitivity(settingsStore.getFocusPeakingSensitivity());
        viewBinding.openGLVideoView.setFocusPeakingMono(settingsStore.isFocusPeakingMono());
        viewBinding.openGLVideoView.setZebraThreshold(settingsStore.getZebraThreshold());
        applyFramingGuides(settingsStore);
        viewBinding.waveformMonitorView.setMode(settingsStore.getWaveformMode());
        viewBinding.waveformMonitorView.setPlacement(settingsStore.getWaveformX(), settingsStore.getWaveformY(),
                settingsStore.getWaveformWidthDp());
        if (settingsStore.isWaveformEnabled()) {
            setWaveformEnabled(true);
        }
        viewBinding.vectorscopeView.setMode(settingsStore.getVectorscopeMode());
        viewBinding.vectorscopeView.setZoom(settingsStore.getVectorscopeZoom());
        viewBinding.vectorscopeView.setPlacement(settingsStore.getVectorscopeX(), settingsStore.getVectorscopeY(),
                settingsStore.getVectorscopeWidthDp());
        if (settingsStore.isVectorscopeEnabled()) {
            setVectorscopeEnabled(true);
        }
        if (settingsStore.isFramingHelperOverlayEnabled()) {
            viewBinding.framingHelperOverlayView.setVisibility(View.VISIBLE);
            viewBinding.gridButton.setActivated(true);
        }
        if (settingsStore.isFocusAssistEnabled()) {
            viewBinding.openGLVideoView.setFocusAssistEnabled(true);
            viewBinding.focusAssistButton.setActivated(true);
        }
        if (settingsStore.isZebraEnabled()) {
            viewBinding.openGLVideoView.setZebraOverlayEnabled(true);
            viewBinding.zebraButton.setActivated(true);
        }
        if (settingsStore.isTallyEnabled() && !(videoSource instanceof UVCSource)) {
            viewBinding.tallyOverlayView.setVisibility(View.VISIBLE);
            viewBinding.tallyOverlayView.setTallyEnabled(true);
            viewBinding.tallyButton.setActivated(true);
        }
    }

    private void hideMonitoringUi() {
        View[] views = {viewBinding.sourceTypeBadge, viewBinding.sourceNameText, viewBinding.lowBandwidthChip,
                viewBinding.tallyChip, viewBinding.resolutionChip, viewBinding.fpsChip, viewBinding.statsButton, viewBinding.formatChip,
                viewBinding.gridButton, viewBinding.zebraButton, viewBinding.focusAssistButton,
                viewBinding.waveformButton, viewBinding.vectorscopeButton, viewBinding.tallyButton, viewBinding.ptzButton,
                viewBinding.audioMeterView, viewBinding.audioMeterSpace};
        for (View view : views) {
            view.setVisibility(View.GONE);
        }
    }

    private void showMenuAndScheduleHide() {
        // the floating window only shows the picture, e.g. when a source is picked while it floats
        if (isInPictureInPictureModeCompat()) {
            return;
        }
        // while locked only the lock comes up
        if (locked) {
            showLock();
            return;
        }
        hudShown = true;
        fadeIn(viewBinding.hudLayout);
        if (lockAvailable) {
            fadeIn(viewBinding.lockBar);
        }
        updateAudioMeter();

        menuHandler.removeCallbacks(hideMenuCallback);
        menuHandler.postDelayed(hideMenuCallback, MENU_HIDE_DELAY_MS);
    }

    private static void fadeIn(View view) {
        // cancelling also drops a pending fade-out end action
        view.animate().cancel();
        if (view.getVisibility() != View.VISIBLE) {
            view.setAlpha(0f);
            view.setVisibility(View.VISIBLE);
        }
        view.animate().alpha(1f).setDuration(150);
    }

    private static void fadeOut(View view) {
        fadeOut(view, () -> {
        });
    }

    /**
     * @param onHidden runs once the view is gone, unless it is shown again before
     */
    private static void fadeOut(View view, Runnable onHidden) {
        view.animate().cancel();
        view.animate().alpha(0f).setDuration(200).withEndAction(() -> {
            view.setVisibility(View.GONE);
            onHidden.run();
        });
    }

    private void hideMenuNow() {
        menuHandler.removeCallbacks(hideMenuCallback);
        fadeOutHud();
    }

    private void fadeOutHud() {
        hudShown = false;
        View hud = viewBinding.hudLayout;
        View focused = hud.findFocus();
        if (focused != null) {
            lastHudFocus = focused;
        }
        fadeOut(hud);
        // while locked the lock has a timeout of its own
        if (lockAvailable && !locked) {
            fadeOut(viewBinding.lockBar);
        }
        updateAudioMeter();
    }

    private void initializeLockButton() {
        lockAvailable = getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        if (!lockAvailable) {
            return;
        }
        placeLock(0);
        // a rounded display corner would cut the lock off
        ViewCompat.setOnApplyWindowInsetsListener(viewBinding.lockBar, (view, insets) -> {
            View root = viewBinding.getRoot();
            int top = root.getPaddingTop() + ((ViewGroup.MarginLayoutParams) view.getLayoutParams()).topMargin;
            int clearance = SystemInsets.topRightCornerClearance(view, insets, top,
                    viewBinding.lockButton.getLayoutParams().height);
            // a little room, the ring should not touch the curve
            placeLock(clearance > 0 ? clearance + getResources().getDimensionPixelSize(R.dimen.hud_lock_corner_gap)
                    - root.getPaddingRight() : 0);
            return insets;
        });

        // the hint only comes with a tap on the lock, a touch elsewhere brings up the lock alone
        hideLockCallback = () -> fadeOut(viewBinding.lockBar, () -> viewBinding.lockHint.setVisibility(View.GONE));
        viewBinding.lockButton.setOnClickListener(view -> {
            if (locked) {
                // only an accessibility service still taps it while locked
                showLockHint();
            } else {
                setLocked(true);
            }
        });
        // while locked the button has to be held, a tap could be an accident as well
        viewBinding.lockButton.setHoldListener(new LockButton.HoldListener() {

            @Override
            public void onHeld() {
                setLocked(false);
            }

            @Override
            public void onReleasedEarly() {
                showLockHint();
            }
        });
        // how an accessibility service holds it
        viewBinding.lockButton.setOnLongClickListener(view -> {
            if (!locked) {
                return false;
            }
            setLocked(false);
            return true;
        });
    }

    /**
     * Puts the lock at least {@code clearance} pixels from the end, and makes room for it at the end of the top bar.
     */
    private void placeLock(int clearance) {
        int defaultMargin = getResources().getDimensionPixelSize(R.dimen.hud_lock_margin);
        int margin = Math.max(defaultMargin, clearance);
        ViewGroup.MarginLayoutParams params = (ViewGroup.MarginLayoutParams) viewBinding.lockBar.getLayoutParams();
        if (params.getMarginEnd() != margin) {
            params.setMarginEnd(margin);
            viewBinding.lockBar.setLayoutParams(params);
        }
        View topBar = viewBinding.topBar;
        topBar.setPaddingRelative(topBar.getPaddingStart(), topBar.getPaddingTop(),
                getResources().getDimensionPixelSize(R.dimen.hud_lock_reserve) + margin - defaultMargin,
                topBar.getPaddingBottom());
    }

    private void setLocked(boolean locked) {
        this.locked = locked;
        viewBinding.lockButton.setActivated(locked);
        viewBinding.lockButton.setHoldRequired(locked);
        viewBinding.lockButton.setImageResource(locked ? R.drawable.ic_lock : R.drawable.ic_lock_open);
        viewBinding.lockButton.setContentDescription(getString(locked ? R.string.hud_unlock : R.string.hud_lock));
        viewBinding.lockHint.setVisibility(View.GONE);
        if (locked) {
            dismissToolSettings();
            dismissStats();
            // a finger still on the PTZ pad or a scope would otherwise never be lifted for it
            cancelTouches();
            hideMenuNow();
            showLock();
        } else {
            menuHandler.removeCallbacks(hideLockCallback);
            showMenuAndScheduleHide();
        }
    }

    /**
     * Shows the lock with the hint how to unlock it, after a tap on it.
     */
    private void showLockHint() {
        viewBinding.lockHint.setVisibility(View.VISIBLE);
        showLock();
    }

    /**
     * Shows the lock for a while, as the only control while locked.
     */
    private void showLock() {
        fadeIn(viewBinding.lockBar);
        menuHandler.removeCallbacks(hideLockCallback);
        menuHandler.postDelayed(hideLockCallback, LOCK_SHOW_DELAY_MS);
    }

    /**
     * Ends the touches the views are handling, as if they left the window.
     */
    private void cancelTouches() {
        long now = SystemClock.uptimeMillis();
        MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0, 0, 0);
        // past the lock in dispatchTouchEvent
        super.dispatchTouchEvent(cancel);
        cancel.recycle();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        if (!locked) {
            return super.dispatchTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // a touch where the lock is hidden only brings it up, like a touch anywhere else
                touchOnLock = viewBinding.lockBar.getVisibility() == View.VISIBLE
                        && isOnView(event, viewBinding.lockButton);
                showLock();
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
                // a second finger would reach the views below, the lock takes one only
                if (touchOnLock) {
                    touchOnLock = false;
                    cancelTouches();
                }
                break;
            default:
                break;
        }
        if (touchOnLock) {
            return super.dispatchTouchEvent(event);
        }
        return true;
    }

    private static boolean isOnView(MotionEvent event, View view) {
        int[] location = new int[2];
        view.getLocationInWindow(location);
        float x = event.getX() - location[0];
        float y = event.getY() - location[1];
        return x >= 0 && y >= 0 && x < view.getWidth() && y < view.getHeight();
    }

    private void extendMenuTimeout() {
        menuHandler.removeCallbacks(hideMenuCallback);
        menuHandler.postDelayed(hideMenuCallback, MENU_HIDE_DELAY_MS);
    }

    private void initShowHideMenu() {
        this.menuHandler = new Handler(Looper.getMainLooper());
        this.hideMenuCallback = this::fadeOutHud;

        // taps on the bars keep the HUD open instead of falling through to the video view
        viewBinding.topBar.setOnClickListener(v -> extendMenuTimeout());
        viewBinding.bottomBar.setOnClickListener(v -> extendMenuTimeout());

        // on the root rather than the video view, which stays invisible until the first frame arrives
        viewBinding.getRoot().setOnClickListener(v -> onScreenTapped());
        // the scopes take touches to be moved, a tap on one counts as a tap on the picture
        viewBinding.waveformMonitorView.setOnClickListener(v -> onScreenTapped());
        viewBinding.vectorscopeView.setOnClickListener(v -> onScreenTapped());
    }

    private void onScreenTapped() {
        // a tap next to an open popup only closes it
        if (dismissToolSettings() || dismissStats()) {
            return;
        }
        if (hudShown) {
            hideMenuNow();
        } else {
            showMenuAndScheduleHide();
        }
    }

    /**
     * Shows the HUD for a TV remote or keyboard and puts the focus on a button in it, as there is no screen to tap.
     */
    private void showHudForKeys() {
        showMenuAndScheduleHide();
        View target = lastHudFocus;
        if (target == null || !target.isShown()) {
            target = defaultHudFocus();
        }
        target.requestFocus();
    }

    /**
     * The first tool, or the close button when there is none, like for a USB source in viewer mode or in a low window.
     */
    private View defaultHudFocus() {
        View firstTool = viewBinding.bottomBar.getVisibility() == View.VISIBLE
                ? firstVisibleChild(viewBinding.bottomBar) : null;
        return firstTool != null ? firstTool : viewBinding.closeButton;
    }

    @Nullable
    private static View firstVisibleChild(ViewGroup group) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child.getVisibility() == View.VISIBLE && child.isFocusable()) {
                return child;
            }
        }
        return null;
    }

    private static boolean isNavigationKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return true;
            default:
                return false;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // e.g. a keyboard on a locked phone, the HUD stays out of reach
        if (locked && isNavigationKey(event.getKeyCode())) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                showLock();
            }
            return true;
        }
        // on a TV the remote steers the camera while the control is on, back ends it
        if (ptzActive && !isPopupShowing() && viewBinding.ptzPadView.handleKey(event)) {
            return true;
        }
        if (event.getAction() == KeyEvent.ACTION_DOWN && isNavigationKey(event.getKeyCode())) {
            // the first key only brings up the HUD, like the first tap
            if (!hudShown) {
                showHudForKeys();
                return true;
            }
            // the HUD stays open while a popup is, until it closes
            if (!isPopupShowing()) {
                extendMenuTimeout();
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public void onBackPressed() {
        // the back gesture would close the stream
        if (locked) {
            showLock();
            return;
        }
        if (dismissToolSettings() || dismissStats()) {
            return;
        }
        // the remote steers the camera, back gives it back to the HUD
        if (ptzActive && SettingsStore.isTv()) {
            setPtzActive(false);
            lastHudFocus = viewBinding.ptzButton;
            showHudForKeys();
            return;
        }
        // with a remote, back hides the HUD first, like the tap on the picture does
        if (hudShown && !viewBinding.getRoot().isInTouchMode()) {
            hideMenuNow();
            return;
        }
        super.onBackPressed();
    }

    private boolean isPopupShowing() {
        return (toolSettingsPopup != null && toolSettingsPopup.isShowing())
                || (statsPopup != null && statsPopup.isShowing());
    }

    private void initializeZebraButton() {
        viewBinding.zebraButton.setOnClickListener(view -> {
            extendMenuTimeout();
            setZebraEnabled(!new SettingsStore().isZebraEnabled());
        });
        viewBinding.zebraButton.setOnLongClickListener(view -> {
            showZebraSettings();
            return true;
        });
    }

    private void setZebraEnabled(boolean enabled) {
        viewBinding.openGLVideoView.setZebraOverlayEnabled(enabled);
        viewBinding.zebraButton.setActivated(enabled);
        new SettingsStore().setZebraEnabled(enabled);
    }

    private void showZebraSettings() {
        SettingsStore settingsStore = new SettingsStore();

        ToolSettingsPopup popup = new ToolSettingsPopup(this, getString(R.string.zebra_settings_title))
                .addSlider(getString(R.string.zebra_settings_threshold), ZEBRA_THRESHOLD_MIN, ZEBRA_THRESHOLD_MAX,
                        settingsStore.getZebraThreshold(), value -> getString(R.string.percent_value, value),
                        value -> {
                            settingsStore.setZebraThreshold(value);
                            viewBinding.openGLVideoView.setZebraThreshold(value);
                            // the stripes show where the threshold lies, so they are needed while setting it
                            if (!settingsStore.isZebraEnabled()) {
                                setZebraEnabled(true);
                            }
                        });
        showToolSettings(popup, viewBinding.zebraButton);
    }

    private void initializeWaveformButton() {
        viewBinding.waveformButton.setOnClickListener(view -> {
            extendMenuTimeout();
            setWaveformEnabled(!new SettingsStore().isWaveformEnabled());
        });
        viewBinding.waveformButton.setOnLongClickListener(view -> {
            showWaveformSettings();
            return true;
        });
        viewBinding.waveformMonitorView.setOnPlacementChangedListener(
                (x, y, widthDp) -> new SettingsStore().setWaveformPlacement(x, y, widthDp));
    }

    private void setWaveformEnabled(boolean enabled) {
        viewBinding.waveformMonitorView.setVisibility(enabled ? View.VISIBLE : View.GONE);
        viewBinding.openGLVideoView.setScopeListening(viewBinding.waveformMonitorView, enabled);
        viewBinding.waveformButton.setActivated(enabled);
        new SettingsStore().setWaveformEnabled(enabled);
    }

    private void showWaveformSettings() {
        SettingsStore settingsStore = new SettingsStore();
        WaveformMode[] modes = WaveformMode.values();

        List<ToolSettingsPopup.Choice> choices = new ArrayList<>();
        for (WaveformMode mode : modes) {
            choices.add(ToolSettingsPopup.Choice.text(getString(mode.getLabel())));
        }

        ToolSettingsPopup popup = new ToolSettingsPopup(this, getString(R.string.waveform_settings_title))
                .addChoices(getString(R.string.waveform_settings_mode), choices,
                        settingsStore.getWaveformMode().ordinal(), index -> {
                            settingsStore.setWaveformMode(modes[index]);
                            viewBinding.waveformMonitorView.setMode(modes[index]);
                            if (!settingsStore.isWaveformEnabled()) {
                                setWaveformEnabled(true);
                            } else {
                                // redraws the waveform of a still picture in the new mode
                                viewBinding.openGLVideoView.requestRender();
                            }
                        });
        showToolSettings(popup, viewBinding.waveformButton);
    }

    private void initializeVectorscopeButton() {
        viewBinding.vectorscopeButton.setOnClickListener(view -> {
            extendMenuTimeout();
            setVectorscopeEnabled(!new SettingsStore().isVectorscopeEnabled());
        });
        viewBinding.vectorscopeButton.setOnLongClickListener(view -> {
            showVectorscopeSettings();
            return true;
        });
        viewBinding.vectorscopeView.setOnPlacementChangedListener(
                (x, y, widthDp) -> new SettingsStore().setVectorscopePlacement(x, y, widthDp));
    }

    private void setVectorscopeEnabled(boolean enabled) {
        viewBinding.vectorscopeView.setVisibility(enabled ? View.VISIBLE : View.GONE);
        viewBinding.openGLVideoView.setScopeListening(viewBinding.vectorscopeView, enabled);
        viewBinding.vectorscopeButton.setActivated(enabled);
        new SettingsStore().setVectorscopeEnabled(enabled);
    }

    private void showVectorscopeSettings() {
        SettingsStore settingsStore = new SettingsStore();
        VectorscopeMode[] modes = VectorscopeMode.values();
        VectorscopeZoom[] zooms = VectorscopeZoom.values();

        List<ToolSettingsPopup.Choice> modeChoices = new ArrayList<>();
        for (VectorscopeMode mode : modes) {
            modeChoices.add(ToolSettingsPopup.Choice.text(getString(mode.getLabel())));
        }
        List<ToolSettingsPopup.Choice> zoomChoices = new ArrayList<>();
        for (VectorscopeZoom zoom : zooms) {
            zoomChoices.add(ToolSettingsPopup.Choice.text(getString(zoom.getLabel())));
        }

        ToolSettingsPopup popup = new ToolSettingsPopup(this, getString(R.string.vectorscope_settings_title))
                .addChoices(getString(R.string.vectorscope_settings_mode), modeChoices,
                        settingsStore.getVectorscopeMode().ordinal(), index -> {
                            settingsStore.setVectorscopeMode(modes[index]);
                            viewBinding.vectorscopeView.setMode(modes[index]);
                            showVectorscopeChange(settingsStore);
                        })
                .addChoices(getString(R.string.vectorscope_settings_zoom), zoomChoices,
                        settingsStore.getVectorscopeZoom().ordinal(), index -> {
                            settingsStore.setVectorscopeZoom(zooms[index]);
                            viewBinding.vectorscopeView.setZoom(zooms[index]);
                            showVectorscopeChange(settingsStore);
                        });
        showToolSettings(popup, viewBinding.vectorscopeButton);
    }

    /**
     * Turns the vectorscope on to show a changed setting, or redraws it for a still picture.
     */
    private void showVectorscopeChange(SettingsStore settingsStore) {
        if (!settingsStore.isVectorscopeEnabled()) {
            setVectorscopeEnabled(true);
        } else {
            viewBinding.openGLVideoView.requestRender();
        }
    }

    private void initializeToggleFocusAssistButton() {
        viewBinding.focusAssistButton.setOnClickListener(view -> {
            extendMenuTimeout();
            setFocusAssistEnabled(!new SettingsStore().isFocusAssistEnabled());
        });
        viewBinding.focusAssistButton.setOnLongClickListener(view -> {
            showFocusPeakingSettings();
            return true;
        });
    }

    private void setFocusAssistEnabled(boolean enabled) {
        viewBinding.openGLVideoView.setFocusAssistEnabled(enabled);
        viewBinding.focusAssistButton.setActivated(enabled);
        new SettingsStore().setFocusAssistEnabled(enabled);
    }

    private void showFocusPeakingSettings() {
        SettingsStore settingsStore = new SettingsStore();
        FocusPeakingColor[] colors = FocusPeakingColor.values();

        List<ToolSettingsPopup.Choice> choices = new ArrayList<>();
        for (FocusPeakingColor color : colors) {
            choices.add(ToolSettingsPopup.Choice.withColor(getString(color.getLabel()), color.getColor()));
        }

        ToolSettingsPopup popup = new ToolSettingsPopup(this, getString(R.string.peaking_settings_title))
                .addChoices(getString(R.string.peaking_settings_color), choices,
                        settingsStore.getFocusPeakingColor().ordinal(), index -> {
                            settingsStore.setFocusPeakingColor(colors[index]);
                            viewBinding.openGLVideoView.setFocusPeakingColor(colors[index].getColor());
                            // the new color is only visible with peaking on
                            if (!settingsStore.isFocusAssistEnabled()) {
                                setFocusAssistEnabled(true);
                            }
                        })
                .addSlider(getString(R.string.peaking_settings_sensitivity), 0, 100,
                        settingsStore.getFocusPeakingSensitivity(), value -> getString(R.string.percent_value, value),
                        value -> {
                            settingsStore.setFocusPeakingSensitivity(value);
                            viewBinding.openGLVideoView.setFocusPeakingSensitivity(value);
                            // the marked edges show the sensitivity, so they are needed while setting it
                            if (!settingsStore.isFocusAssistEnabled()) {
                                setFocusAssistEnabled(true);
                            }
                        })
                .addChoices(getString(R.string.peaking_settings_background),
                        Arrays.asList(ToolSettingsPopup.Choice.text(getString(R.string.peaking_background_color)),
                                ToolSettingsPopup.Choice.text(getString(R.string.peaking_background_mono))),
                        settingsStore.isFocusPeakingMono() ? 1 : 0, index -> {
                            settingsStore.setFocusPeakingMono(index == 1);
                            viewBinding.openGLVideoView.setFocusPeakingMono(index == 1);
                            // like the color, the background is only visible with peaking on
                            if (!settingsStore.isFocusAssistEnabled()) {
                                setFocusAssistEnabled(true);
                            }
                        });
        showToolSettings(popup, viewBinding.focusAssistButton);
    }

    /**
     * Opens a tool's settings above its button. The HUD stays open while they are shown.
     */
    private void showToolSettings(ToolSettingsPopup popup, View toolButton) {
        dismissToolSettings();
        dismissStats();
        menuHandler.removeCallbacks(hideMenuCallback);

        popup.setOnDismissListener(this::extendMenuTimeout);
        toolSettingsPopup = popup;
        popup.showAbove(toolButton);
    }

    /**
     * @return whether tool settings were open
     */
    private boolean dismissToolSettings() {
        ToolSettingsPopup popup = toolSettingsPopup;
        toolSettingsPopup = null;
        if (popup != null && popup.isShowing()) {
            popup.dismiss();
            return true;
        }
        return false;
    }

    private void initializeStatsButton() {
        viewBinding.statsButton.setOnClickListener(view -> {
            // a second tap closes the statistics again
            if (dismissStats()) {
                return;
            }
            dismissToolSettings();
            showStats();
        });
    }

    /**
     * Opens the stream statistics below the stats button. The HUD stays open while they are shown.
     */
    private void showStats() {
        menuHandler.removeCallbacks(hideMenuCallback);

        StreamStatsPopup popup = new StreamStatsPopup(this, stats -> {
            if (runner != null) {
                runner.collectStats(stats);
            }
        });
        popup.setOnDismissListener(() -> {
            viewBinding.statsButton.setActivated(false);
            extendMenuTimeout();
        });
        statsPopup = popup;
        viewBinding.statsButton.setActivated(true);
        popup.showBelow(viewBinding.statsButton);
    }

    /**
     * @return whether the statistics were open
     */
    private boolean dismissStats() {
        StreamStatsPopup popup = statsPopup;
        statsPopup = null;
        if (popup != null && popup.isShowing()) {
            popup.dismiss();
            return true;
        }
        return false;
    }

    private void initializeToggleGridButton() {
        viewBinding.gridButton.setOnClickListener(view -> {
            extendMenuTimeout();
            setFramingHelperEnabled(viewBinding.framingHelperOverlayView.getVisibility() != View.VISIBLE);
        });
        viewBinding.gridButton.setOnLongClickListener(view -> {
            showFramingSettings();
            return true;
        });
    }

    private void setFramingHelperEnabled(boolean enabled) {
        viewBinding.framingHelperOverlayView.setVisibility(enabled ? View.VISIBLE : View.GONE);
        viewBinding.gridButton.setActivated(enabled);
        new SettingsStore().setFramingHelperOverlayEnabled(enabled);
    }

    private void showFramingSettings() {
        SettingsStore settingsStore = new SettingsStore();
        FramingGrid[] grids = FramingGrid.values();
        FrameLines[] frameLines = FrameLines.values();
        SafeArea[] safeAreas = SafeArea.values();
        GuideColor[] colors = GuideColor.values();

        List<ToolSettingsPopup.Choice> colorChoices = new ArrayList<>();
        for (GuideColor color : colors) {
            colorChoices.add(ToolSettingsPopup.Choice.withColor(getString(color.getLabel()), color.getColor()));
        }

        // two columns: four sections on top of each other do not fit above the HUD in landscape
        ToolSettingsPopup popup = new ToolSettingsPopup(this, getString(R.string.framing_settings_title))
                .setColumns(2)
                .addChoices(getString(R.string.framing_settings_grid),
                        iconChoicesOf(grids, FramingGrid::getLabel, FramingGrid::getIcon),
                        settingsStore.getFramingGrid().ordinal(), index -> {
                            settingsStore.setFramingGrid(grids[index]);
                            showFramingGuides(settingsStore);
                        })
                .addChoices(getString(R.string.framing_settings_frame_lines),
                        iconChoicesOf(frameLines, FrameLines::getLabel, FrameLines::getIcon),
                        settingsStore.getFrameLines().ordinal(), index -> {
                            settingsStore.setFrameLines(frameLines[index]);
                            showFramingGuides(settingsStore);
                        })
                .addChoices(getString(R.string.framing_settings_safe_area),
                        iconChoicesOf(safeAreas, SafeArea::getLabel, SafeArea::getIcon),
                        settingsStore.getSafeArea().ordinal(), index -> {
                            settingsStore.setSafeArea(safeAreas[index]);
                            showFramingGuides(settingsStore);
                        })
                .addChoices(getString(R.string.framing_settings_color), colorChoices,
                        settingsStore.getGuideColor().ordinal(), index -> {
                            settingsStore.setGuideColor(colors[index]);
                            showFramingGuides(settingsStore);
                        });
        showToolSettings(popup, viewBinding.gridButton);
    }

    private void applyFramingGuides(SettingsStore settingsStore) {
        viewBinding.framingHelperOverlayView.setGuides(settingsStore.getFramingGrid(), settingsStore.getFrameLines(),
                settingsStore.getSafeArea(), settingsStore.getGuideColor());
    }

    /**
     * Applies changed guides and turns the framing helper on, the guides are only visible with it.
     */
    private void showFramingGuides(SettingsStore settingsStore) {
        applyFramingGuides(settingsStore);
        if (viewBinding.framingHelperOverlayView.getVisibility() != View.VISIBLE) {
            setFramingHelperEnabled(true);
        }
    }

    private <T> List<ToolSettingsPopup.Choice> iconChoicesOf(T[] options, ToIntFunction<T> label,
            ToIntFunction<T> icon) {
        List<ToolSettingsPopup.Choice> choices = new ArrayList<>();
        for (T option : options) {
            choices.add(ToolSettingsPopup.Choice.withIcon(getString(label.applyAsInt(option)), icon.applyAsInt(option)));
        }
        return choices;
    }

    private void initializeTallyButton() {
        // tally is NDI-only
        if (videoSource instanceof UVCSource) {
            viewBinding.tallyButton.setVisibility(View.GONE);
            return;
        }

        viewBinding.tallyButton.setOnClickListener(view -> {
            extendMenuTimeout();
            SettingsStore settingsStore = new SettingsStore();

            boolean enabled = !viewBinding.tallyOverlayView.isTallyEnabled();

            viewBinding.tallyOverlayView.setTallyEnabled(enabled);
            viewBinding.tallyOverlayView.setVisibility(enabled ? View.VISIBLE : View.GONE);
            viewBinding.tallyButton.setActivated(enabled);
            settingsStore.setTallyEnabled(enabled);
        });
    }

    private void initializePtzButton() {
        viewBinding.ptzButton.setOnClickListener(view -> {
            extendMenuTimeout();
            setPtzActive(!ptzActive);
        });
        viewBinding.ptzButton.setOnLongClickListener(view -> {
            showPtzSettings();
            return true;
        });

        viewBinding.ptzPadView.setListener(new PtzPadView.Listener() {

            @Override
            public void onPanTilt(float pan, float tilt) {
                float speed = ptzSpeed();
                PtzControl control = ptzControl();
                if (control != null) {
                    control.panTilt(pan * speed, tilt * speed);
                }
            }

            @Override
            public void onZoom(float direction) {
                PtzControl control = ptzControl();
                if (control != null) {
                    control.zoom(direction * ptzSpeed());
                }
            }

            @Override
            public void onFocus(float direction) {
                PtzControl control = ptzControl();
                if (control != null) {
                    control.focus(direction * ptzSpeed());
                }
            }

            @Override
            public void onAutoFocus() {
                PtzControl control = ptzControl();
                if (control != null) {
                    control.autoFocus();
                }
            }
        });

        SettingsStore settingsStore = new SettingsStore();
        // a TV has no touch, its remote steers with the pad
        viewBinding.ptzPadView.setKeyMode(SettingsStore.isTv());
        viewBinding.ptzPadView.setPlacement(settingsStore.getPtzPadX(), settingsStore.getPtzPadY());
        viewBinding.ptzPadView.setOnPlacementChangedListener(
                (x, y) -> new SettingsStore().setPtzPadPlacement(x, y));

        viewBinding.ptzGestureView.setListener(new PtzGestureView.Listener() {

            @Override
            public void onPanTilt(float pan, float tilt) {
                float speed = ptzSpeed();
                PtzControl control = ptzControl();
                if (control != null) {
                    control.panTilt(pan * speed, tilt * speed);
                }
            }

            @Override
            public void onZoom(float speed) {
                PtzControl control = ptzControl();
                if (control != null) {
                    control.zoom(speed * ptzSpeed());
                }
            }

            @Override
            public void onAutoFocus() {
                PtzControl control = ptzControl();
                if (control != null) {
                    control.autoFocus();
                }
            }

            @Override
            public void onTap() {
                onScreenTapped();
            }
        });
    }

    @Nullable
    private PtzControl ptzControl() {
        return runner != null ? runner.getPtzControl() : null;
    }

    /** The top speed set by the user, 0..1. */
    private float ptzSpeed() {
        return new SettingsStore().getPtzSpeed() / 100f;
    }

    /**
     * Turns camera control on or off, in the mode chosen in its settings.
     */
    private void setPtzActive(boolean active) {
        if (!active) {
            // a move held while switching off would go on
            viewBinding.ptzPadView.release();
            viewBinding.ptzGestureView.release();
            PtzControl control = ptzControl();
            if (control != null) {
                control.stop();
            }
        }
        ptzActive = active;
        viewBinding.ptzButton.setActivated(active);
        PtzMode mode = new SettingsStore().getPtzMode();
        viewBinding.ptzPadView.setVisibility(active && mode == PtzMode.PAD ? View.VISIBLE : View.GONE);
        viewBinding.ptzGestureView.setVisibility(active && mode == PtzMode.GESTURES ? View.VISIBLE : View.GONE);
        if (active && SettingsStore.isTv() && hudShown) {
            // the keys steer now, the HUD would only cover the picture
            hideMenuNow();
        }
    }

    private void showPtzSettings() {
        SettingsStore settingsStore = new SettingsStore();
        PtzMode[] modes = PtzMode.values();

        List<ToolSettingsPopup.Choice> choices = new ArrayList<>();
        for (PtzMode mode : modes) {
            choices.add(ToolSettingsPopup.Choice.text(getString(mode.getLabel())));
        }

        ToolSettingsPopup popup = new ToolSettingsPopup(this, getString(R.string.ptz_settings_title));
        // a TV has no touch for gestures, its remote always steers with the pad
        if (!SettingsStore.isTv()) {
            popup.addChoices(getString(R.string.ptz_settings_mode), choices, settingsStore.getPtzMode().ordinal(),
                    index -> {
                        settingsStore.setPtzMode(modes[index]);
                        // switching the mode means using it
                        setPtzActive(false);
                        setPtzActive(true);
                    });
        }
        popup.addSlider(getString(R.string.ptz_settings_speed), 10, 100, settingsStore.getPtzSpeed(),
                value -> getString(R.string.percent_value, value), settingsStore::setPtzSpeed);
        showToolSettings(popup, viewBinding.ptzButton);
    }

    /**
     * Called on the main thread when the source tells whether it can be steered.
     */
    public void onPtzSupported(boolean supported) {
        if (viewerMode) {
            return;
        }
        viewBinding.ptzButton.setVisibility(supported ? View.VISIBLE : View.GONE);
        if (!supported && ptzActive) {
            setPtzActive(false);
        }
    }

    private void initializeAudioButton() {
        SettingsStore store = new SettingsStore();
        audioMeterMode = store.getAudioMeterMode();
        audioMeterAlwaysShown = store.isAudioMeterAlwaysShown();
        viewBinding.audioMeterView.setMode(audioMeterMode);
        viewBinding.audioMeterView.setVuReference(store.getAudioMeterVuReference());
        audioMeterMovable = !SettingsStore.isTv()
                && getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN);
        audioMeterFloating = audioMeterMovable && store.isAudioMeterFloating();
        AudioMeterView meterView = viewBinding.audioMeterView;
        meterView.setPlacement(store.getAudioMeterX(), store.getAudioMeterY());
        meterView.setVertical(store.isAudioMeterVertical());
        meterView.setMovable(audioMeterMovable);
        meterView.setFloating(audioMeterFloating);
        meterView.setOnPlacementChangedListener(new AudioMeterView.OnPlacementChangedListener() {

            @Override
            public void onDragStarted(boolean fromBar) {
                // the HUD, and a meter shown with it, should not fade away under the finger
                menuHandler.removeCallbacks(hideMenuCallback);
                if (fromBar) {
                    audioMeterFloating = true;
                    new SettingsStore().setAudioMeterFloating(true);
                    updateAudioMeter();
                }
            }

            @Override
            public void onPlacementChanged(float xFraction, float yFraction) {
                new SettingsStore().setAudioMeterPlacement(xFraction, yFraction);
                if (hudShown) {
                    extendMenuTimeout();
                }
            }
        });
        // on the bar a tap keeps the HUD open like a tap on the bar, over the picture it counts as a tap on that
        meterView.setOnClickListener(view -> {
            if (isAudioMeterOnBar()) {
                extendMenuTimeout();
            } else {
                onScreenTapped();
            }
        });
        showAudioEnabled(store.isAudioEnabled());
        viewBinding.audioButton.setOnClickListener(view -> {
            extendMenuTimeout();
            SettingsStore settingsStore = new SettingsStore();

            boolean enabled = !settingsStore.isAudioEnabled();
            settingsStore.setAudioEnabled(enabled);
            showAudioEnabled(enabled);
            if (runner != null) {
                runner.setAudioEnabled(enabled);
            }
        });
        viewBinding.audioButton.setOnLongClickListener(view -> {
            // a USB source's audio has no NDI level, and the viewer mode has no meter
            if (videoSource instanceof UVCSource && viewerMode) {
                return false;
            }
            showAudioSettings();
            return true;
        });
    }

    /**
     * Lets the user pick how loud the current NDI source is played, the level is kept for this source, and how the
     * audio meter looks.
     */
    private void showAudioSettings() {
        boolean ndi = !(videoSource instanceof UVCSource);
        ToolSettingsPopup popup = new ToolSettingsPopup(this, getString(R.string.audio_settings_title));
        // the level on its own line, the meter's settings below it side by side
        if (ndi) {
            addNdiAudioLevelSettings(popup);
        }
        if (!viewerMode) {
            popup.startRow();
            addAudioMeterSettings(popup);
        }
        audioSettingsPopup = popup;
        showToolSettings(popup, viewBinding.audioButton);
    }

    private void addNdiAudioLevelSettings(ToolSettingsPopup popup) {
        SettingsStore settingsStore = new SettingsStore();
        NdiAudioLevel[] levels = NdiAudioLevel.values();
        String sourceName = videoSource.getSourceName();

        List<ToolSettingsPopup.Choice> choices = new ArrayList<>();
        for (NdiAudioLevel level : levels) {
            choices.add(ToolSettingsPopup.Choice.text(getString(level.getLabel())));
        }

        popup.addChoices(getString(R.string.audio_settings_ndi_level), choices,
                settingsStore.getNdiAudioLevel(sourceName).ordinal(), index -> {
                    settingsStore.setNdiAudioLevel(sourceName, levels[index]);
                    if (runner != null) {
                        runner.setNdiAudioLevel(levels[index]);
                    }
                });
    }

    private void showAudioEnabled(boolean enabled) {
        viewBinding.audioButton.setActivated(enabled);
        audioEnabled = enabled;
        updateAudioMeter();
    }

    private void addAudioMeterSettings(ToolSettingsPopup popup) {
        SettingsStore settingsStore = new SettingsStore();
        AudioMeterMode[] modes = AudioMeterMode.values();

        List<ToolSettingsPopup.Choice> modeChoices = new ArrayList<>();
        for (AudioMeterMode mode : modes) {
            modeChoices.add(ToolSettingsPopup.Choice.text(getString(mode.getLabel())));
        }
        List<ToolSettingsPopup.Choice> shownChoices = Arrays.asList(
                ToolSettingsPopup.Choice.text(getString(R.string.audio_meter_shown_with_controls)),
                ToolSettingsPopup.Choice.text(getString(R.string.audio_meter_shown_always)));
        List<ToolSettingsPopup.Choice> referenceChoices = new ArrayList<>();
        int selectedReference = 0;
        for (int i = 0; i < VU_REFERENCES_DBFS.length; i++) {
            referenceChoices.add(ToolSettingsPopup.Choice.text(
                    getString(R.string.audio_meter_vu_reference_value, -VU_REFERENCES_DBFS[i])));
            if (VU_REFERENCES_DBFS[i] == settingsStore.getAudioMeterVuReference()) {
                selectedReference = i;
            }
        }

        List<ToolSettingsPopup.Choice> placeChoices = Arrays.asList(
                ToolSettingsPopup.Choice.text(getString(R.string.audio_meter_place_bar)),
                ToolSettingsPopup.Choice.text(getString(R.string.audio_meter_place_free)));
        List<ToolSettingsPopup.Choice> orientationChoices = Arrays.asList(
                ToolSettingsPopup.Choice.text(getString(R.string.audio_meter_horizontal)),
                ToolSettingsPopup.Choice.text(getString(R.string.audio_meter_vertical)));

        int firstSection = popup.getSectionCount();
        popup.addChoices(getString(R.string.audio_meter_settings_mode), modeChoices, audioMeterMode.ordinal(),
                        index -> {
                            audioMeterMode = modes[index];
                            settingsStore.setAudioMeterMode(audioMeterMode);
                            viewBinding.audioMeterView.setMode(audioMeterMode);
                            updateAudioMeter();
                            enableAudioMeterSettings(popup, firstSection);
                        })
                .addChoices(getString(R.string.audio_meter_settings_shown), shownChoices,
                        audioMeterAlwaysShown ? 1 : 0, index -> {
                            audioMeterAlwaysShown = index == 1;
                            settingsStore.setAudioMeterAlwaysShown(audioMeterAlwaysShown);
                            updateAudioMeter();
                        })
                .addChoices(getString(R.string.audio_meter_settings_vu_reference), referenceChoices,
                        selectedReference, index -> {
                            settingsStore.setAudioMeterVuReference(VU_REFERENCES_DBFS[index]);
                            viewBinding.audioMeterView.setVuReference(VU_REFERENCES_DBFS[index]);
                        });
        if (!audioMeterMovable) {
            enableAudioMeterSettings(popup, firstSection);
            return;
        }
        // where it is in a row of its own, the first one is full
        popup.startRow()
                .addChoices(getString(R.string.audio_meter_settings_place), placeChoices, audioMeterFloating ? 1 : 0,
                        index -> {
                            audioMeterFloating = index == 1;
                            settingsStore.setAudioMeterFloating(audioMeterFloating);
                            updateAudioMeter();
                            enableAudioMeterSettings(popup, firstSection);
                        })
                .addChoices(getString(R.string.audio_meter_settings_orientation), orientationChoices,
                        settingsStore.isAudioMeterVertical() ? 1 : 0, index -> {
                            settingsStore.setAudioMeterVertical(index == 1);
                            viewBinding.audioMeterView.setVertical(index == 1);
                        });
        enableAudioMeterSettings(popup, firstSection);
    }

    /**
     * Dims what has no effect with the current meter: when and where it is shown without a meter, the 0 VU level
     * without VU, and the orientation on the bar, where the meter always lies. Where the meter cannot be moved, the
     * popup has no place and orientation.
     *
     * @param firstSection the meter's own section, the others follow it
     */
    private void enableAudioMeterSettings(ToolSettingsPopup popup, int firstSection) {
        boolean meter = audioMeterMode != AudioMeterMode.OFF;
        popup.setSectionEnabled(firstSection + 1, meter);
        popup.setSectionEnabled(firstSection + 2, audioMeterMode == AudioMeterMode.VU);
        if (audioMeterMovable) {
            popup.setSectionEnabled(firstSection + 3, meter);
            popup.setSectionEnabled(firstSection + 4, meter && audioMeterFloating);
        }
    }

    /**
     * Shows the audio meter with the HUD, on the bottom bar or where it floats, and also while the HUD hides when it
     * is to be shown always. Over the picture it has a backdrop.
     */
    private void updateAudioMeter() {
        if (viewerMode) {
            return;
        }
        AudioMeterView meterView = viewBinding.audioMeterView;
        meterView.setFloating(audioMeterFloating);
        boolean onBar = isAudioMeterOnBar();
        // without audio there are no levels to show
        boolean shown = audioMeterMode != AudioMeterMode.OFF && audioEnabled && !isInPictureInPictureModeCompat()
                && (onBar || (audioMeterFloating && hudShown) || audioMeterAlwaysShown);

        // without a meter on the bar the tools may take its place
        viewBinding.audioMeterSpace.setVisibility(
                audioMeterMode != AudioMeterMode.OFF && !audioMeterFloating ? View.VISIBLE : View.GONE);
        meterView.setBackdropShown(!onBar);
        if (shown) {
            fadeIn(meterView);
        } else if (meterView.getVisibility() == View.VISIBLE) {
            fadeOut(meterView);
        }
    }

    /**
     * Whether the meter is shown on the bottom bar, which is there while the HUD is, but not in a low window.
     */
    private boolean isAudioMeterOnBar() {
        return !audioMeterFloating && hudShown && viewBinding.bottomBar.getVisibility() == View.VISIBLE;
    }

    private void initHud() {
        boolean isUvc = videoSource instanceof UVCSource;

        viewBinding.sourceTypeBadge.setText(isUvc ? R.string.badge_usb : R.string.badge_ndi);
        viewBinding.sourceTypeBadge.setBackgroundResource(isUvc ? R.drawable.bg_badge_usb : R.drawable.bg_badge_ndi);
        viewBinding.sourceNameText.setText(videoSource != null ? videoSource.getSourceName() : null);

        // tally only exists for NDI sources
        viewBinding.tallyChip.setVisibility(isUvc ? View.GONE : View.VISIBLE);
        viewBinding.lowBandwidthChip.setVisibility(
                !isUvc && new SettingsStore().isLowBandwidthModeEnabled() ? View.VISIBLE : View.GONE);

        if (isUvc) {
            viewBinding.resolutionChip.setOnClickListener(view -> {
                extendMenuTimeout();
                showResolutionPicker();
            });
        }
    }

    /**
     * Called on the main thread by the stream runner for every rendered frame.
     *
     * @param frameRate nominal or measured frames per second, or 0 if unknown
     */
    public void onVideoFormat(int width, int height, float frameRate, String format) {
        videoReceived = true;
        if (width != lastVideoWidth || height != lastVideoHeight) {
            lastVideoWidth = width;
            lastVideoHeight = height;
            // the floating window takes the shape of the picture
            updatePictureInPictureParams();
            if (viewerMode) {
                return;
            }
            viewBinding.resolutionChip.setText(String.format(Locale.US, "%d×%d", width, height));
        }
        if (viewerMode) {
            return;
        }
        if (frameRate != lastFrameRate) {
            lastFrameRate = frameRate;
            setChip(viewBinding.fpsChip, frameRate > 0 ? formatFrameRate(frameRate) : null);
        }
        if (!format.equals(lastFormat)) {
            lastFormat = format;
            setChip(viewBinding.formatChip, format);
        }
    }

    private static String formatFrameRate(float frameRate) {
        if (Math.abs(frameRate - Math.round(frameRate)) < 0.01f) {
            return String.format(Locale.US, "%d fps", Math.round(frameRate));
        }
        return String.format(Locale.US, "%.2f fps", frameRate);
    }

    private static void setChip(TextView chip, String text) {
        chip.setText(text);
        chip.setVisibility(text != null ? View.VISIBLE : View.GONE);
    }

    /**
     * Called on the main thread whenever the NDI tally state is received.
     */
    public void onTallyState(boolean onProgram, boolean onPreview) {
        TextView chip = viewBinding.tallyChip;
        if (onProgram) {
            chip.setText(R.string.hud_tally_program);
            chip.setBackgroundResource(R.drawable.bg_tally_program);
            chip.setTextColor(getColor(R.color.white));
        } else if (onPreview) {
            chip.setText(R.string.hud_tally_preview);
            chip.setBackgroundResource(R.drawable.bg_tally_preview);
            chip.setTextColor(getColor(R.color.white));
        } else {
            chip.setText(R.string.hud_tally_idle);
            chip.setBackgroundResource(R.drawable.bg_hud_chip);
            chip.setTextColor(getColor(R.color.fw_text_secondary));
        }
    }

    /**
     * Called on the main thread once per display frame or audio buffer with the linear peak levels and the mean square
     * of the samples since the last call, all 0..1.
     *
     * @param receiving whether audio of the source has arrived
     */
    public void onAudioLevels(float peakLeft, float peakRight, float meanSquareLeft, float meanSquareRight,
            boolean receiving) {
        audioReceived = receiving;
        if (viewBinding.audioMeterView.getVisibility() == View.VISIBLE) {
            viewBinding.audioMeterView.setLevels(peakLeft, peakRight, meanSquareLeft, meanSquareRight);
        }
        // until the first video frame the resolution chip says there is no signal, audio is a signal too
        if (receiving && !audioOnlyShown && lastVideoWidth == 0 && !viewerMode) {
            audioOnlyShown = true;
            viewBinding.resolutionChip.setText(R.string.hud_audio_only);
        }
    }

    private static final int[] RESOLUTION_HEIGHTS = {480, 576, 720, 1080};

    // 0 VU after EBU R 68 and SMPTE RP 155
    private static final int[] VU_REFERENCES_DBFS = {-18, -20};

    private void showResolutionPicker() {
        SettingsStore settingsStore = new SettingsStore();
        int current = settingsStore.getUvcResolutionHeight();

        List<ToolSettingsPopup.Choice> choices = new ArrayList<>();
        int selected = 0;
        for (int i = 0; i < RESOLUTION_HEIGHTS.length; i++) {
            choices.add(ToolSettingsPopup.Choice.text(getString(R.string.resolution_choice, RESOLUTION_HEIGHTS[i])));
            if (RESOLUTION_HEIGHTS[i] == current) {
                selected = i;
            }
        }

        ToolSettingsPopup popup = new ToolSettingsPopup(this, getString(R.string.resolution_settings_title))
                .addChoices(getString(R.string.resolution_settings_choice), choices, selected, index -> {
                    int height = RESOLUTION_HEIGHTS[index];
                    if (height != settingsStore.getUvcResolutionHeight()) {
                        settingsStore.setUvcResolutionHeight(height);
                        // the camera has to be reopened with the new frame size
                        restartStream();
                    }
                });
        showToolSettingsBelow(popup, viewBinding.resolutionChip);
    }

    /**
     * Opens a tool's settings below its button, for buttons in the top bar. The HUD stays open while they are shown.
     */
    private void showToolSettingsBelow(ToolSettingsPopup popup, View toolButton) {
        dismissToolSettings();
        dismissStats();
        menuHandler.removeCallbacks(hideMenuCallback);

        popup.setOnDismissListener(this::extendMenuTimeout);
        toolSettingsPopup = popup;
        popup.showBelow(toolButton);
    }

    private void initializeCloseButton() {
        viewBinding.closeButton.setOnClickListener(view -> closeVideoActivity());
    }

    private void closeVideoActivity() {
        closing = true;
        // leaving now must not shrink a closing stream into the floating window
        updatePictureInPictureParams();
        if (runner != null) {
            runner.shutdown();
        } else {
            finish();
        }
    }

    private void setFullScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            //noinspection deprecation
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        }
    }

    @Override
    protected void onStart() {
        super.onStart();

        // MainActivity releases its multicast lock once it is hidden. Holding our own keeps mDNS
        // discovery alive, so the NDI finder still knows the sources when the stream ends.
        if (videoSource instanceof NdiSource) {
            if (ndiDiscoveryManager == null) {
                ndiDiscoveryManager = new NdiDiscoveryManager(getApplicationContext());
            }
            ndiDiscoveryManager.startDiscovery();
        }
        // The floating window is shown again, e.g. after the screen was off, without being resumed.
        if (isInPictureInPictureModeCompat()) {
            resumeStream();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();

        if (ndiDiscoveryManager != null) {
            ndiDiscoveryManager.stopDiscovery();
        }
        // kept running in onPause while the window was still visible, e.g. next to another app
        if (!playingInBackground) {
            pauseStream();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumeStream();
    }

    /**
     * Shows the stream again once it is on screen.
     */
    private void resumeStream() {
        if (playingInBackground) {
            // the stream kept playing while the screen was off
            playingInBackground = false;
            AudioPlaybackService.stop(this);
            return;
        }

        if (videoSource == null) {
            finish();
            return;
        }

        // still running when it was only paused next to another app
        if (runner == null) {
            startStream();
        }
    }

    private void startStream() {
        if (videoSource instanceof NdiSource) {
            runner = new StreamNDIVideoRunner((NdiSource) videoSource, viewBinding, this);
            runner.start();
        } else if (videoSource instanceof UVCSource) {
            runner = new StreamUvcVideoRunner((UVCSource) videoSource, viewBinding, this);
            runner.start();
        } else {
            finish();
        }
        updatePictureInPictureParams();
    }

    /**
     * Reopens the stream, e.g. after the preferred UVC resolution changed.
     */
    private void restartStream() {
        if (runner != null) {
            runner.stopStream();
            runner = null;
        }
        startStream();
    }

    @Override
    protected void onPause() {
        super.onPause();
        dismissToolSettings();
        dismissStats();
        // the camera must not keep moving once the stream is gone
        setPtzActive(false);

        // In the floating window, or next to another app that has the focus, the stream stays on screen.
        // Should the window go away, onStop stops it. A stream that can float keeps running too: when the app is
        // left, Android pauses it before it reports the floating window (seen on a Samsung M31 with Android 12).
        if (isInMultiWindowMode() || isInPictureInPictureModeCompat() || (pipAvailable && canFloat())) {
            return;
        }
        pauseStream();
    }

    /**
     * Stops the stream once it is out of sight, apart from audio playing with the screen off.
     */
    private void pauseStream() {
        // A source without video keeps playing while the screen is off, there is nothing to watch anyway
        if (runner != null && playsAudioOnlyWithScreenOff()) {
            playingInBackground = true;
            AudioPlaybackService.start(this, videoSource.getSourceName());
            return;
        }

        // The screen going off pauses the activity too. It stays open and onResume connects again.
        if (runner != null) {
            runner.stopStream();
            runner = null;
            updatePictureInPictureParams();
        }
    }

    private void initPictureInPicture() {
        pipAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && getPackageManager().hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
                && getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE);
        updatePictureInPictureParams();
    }

    private void updatePictureInPictureParams() {
        if (!pipAvailable || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        try {
            setPictureInPictureParams(buildPictureInPictureParams());
        } catch (IllegalStateException | IllegalArgumentException e) {
            Log.w(TAG, "Picture-in-picture parameters rejected", e);
        }
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private PictureInPictureParams buildPictureInPictureParams() {
        PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder()
                .setAspectRatio(pictureAspectRatio());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Android 12 shrinks the stream into the window by itself when it is left, a smooth transition
            builder.setAutoEnterEnabled(canFloat());
            // video looks better faded than stretched while the window is resized
            builder.setSeamlessResizeEnabled(false);
        }
        return builder.build();
    }

    /**
     * @return true while there is a stream to show in the floating window
     */
    private boolean canFloat() {
        return runner != null && !closing && !isFinishing();
    }

    /**
     * The picture's shape, 16:9 until the first frame, within the range Android allows for the floating window.
     */
    private Rational pictureAspectRatio() {
        if (lastVideoWidth <= 0 || lastVideoHeight <= 0) {
            return new Rational(16, 9);
        }
        float ratio = (float) lastVideoWidth / lastVideoHeight;
        if (ratio > 2.39f) {
            return new Rational(239, 100);
        }
        if (ratio < 1 / 2.39f) {
            return new Rational(100, 239);
        }
        return new Rational(lastVideoWidth, lastVideoHeight);
    }

    @Override
    protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        // before Android 12 the window has to be asked for when the app is left, e.g. with the home button
        if (pipAvailable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.S
                && canFloat() && !isInMultiWindowMode()) {
            try {
                enterPictureInPictureMode(buildPictureInPictureParams());
            } catch (IllegalStateException | IllegalArgumentException e) {
                Log.w(TAG, "Picture-in-picture not entered", e);
            }
        }
    }

    private boolean isInPictureInPictureModeCompat() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && isInPictureInPictureMode();
    }

    /**
     * Leaves only the top bar in a window too low for both bars. The tools come back with a larger window.
     * Follows the laid out height, as resizing a split screen or pop-up window does not always report a new
     * configuration.
     */
    private void initCompactHud() {
        View root = viewBinding.getRoot();
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom - top != oldBottom - oldTop) {
                // not while the layout pass is still running
                view.post(this::applyCompactHud);
            }
        });
    }

    private void applyCompactHud() {
        View root = viewBinding.getRoot();
        float heightDp = (root.getHeight() - root.getPaddingTop() - root.getPaddingBottom())
                / getResources().getDisplayMetrics().density;
        boolean compact = root.getHeight() > 0 && heightDp < COMPACT_HUD_MAX_HEIGHT_DP;
        int visibility = compact ? View.GONE : View.VISIBLE;
        if (viewBinding.bottomBar.getVisibility() != visibility) {
            viewBinding.bottomBar.setVisibility(visibility);
            updateAudioMeter();
        }
    }

    /**
     * The only variant Android 7.1 calls; from Android 8 the one with the configuration calls this one.
     */
    @Override
    @SuppressWarnings("deprecation")
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);
        applyOrientationLock();
    }

    /**
     * Keeps the full screen in landscape, but lets a split screen or pop-up window take any shape. With the lock
     * One UI stopped the split screen divider where the stream's window became a square.
     */
    private void applyOrientationLock() {
        int orientation = isInMultiWindowMode() ? ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                : ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE;
        if (getRequestedOrientation() != orientation) {
            setRequestedOrientation(orientation);
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        if (isInPictureInPictureMode) {
            enterPictureOnly();
            return;
        }
        leavePictureOnly();
        // closed with the window's own close button rather than expanded: the stream stopped in onStop already
        if (!getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
            // audio may still play from the screen being off, onDestroy only releases a stream that is not finished
            if (playingInBackground) {
                playingInBackground = false;
                AudioPlaybackService.stop(this);
            }
            if (runner != null) {
                runner.stopStream();
                runner = null;
            }
            finish();
        }
    }

    /**
     * Hides everything but the picture and the tally, the floating window is too small for controls and scopes.
     */
    private void enterPictureOnly() {
        dismissToolSettings();
        dismissStats();
        // the window takes no touches, the camera must not keep moving
        setPtzActive(false);
        menuHandler.removeCallbacks(hideMenuCallback);
        if (hideLockCallback != null) {
            menuHandler.removeCallbacks(hideLockCallback);
        }
        hudShown = false;
        View[] views = {viewBinding.hudLayout, viewBinding.lockBar, viewBinding.audioMeterView,
                viewBinding.waveformMonitorView, viewBinding.vectorscopeView};
        pipHiddenViews.clear();
        pipHiddenVisibilities.clear();
        for (View view : views) {
            view.animate().cancel();
            pipHiddenViews.add(view);
            pipHiddenVisibilities.add(view.getVisibility());
            view.setVisibility(View.GONE);
        }
    }

    private void leavePictureOnly() {
        for (int i = 0; i < pipHiddenViews.size(); i++) {
            View view = pipHiddenViews.get(i);
            // the HUD, the lock and the meter come back with their own fade
            if (view == viewBinding.hudLayout || view == viewBinding.lockBar || view == viewBinding.audioMeterView) {
                continue;
            }
            view.setVisibility(pipHiddenVisibilities.get(i));
        }
        pipHiddenViews.clear();
        pipHiddenVisibilities.clear();
        viewBinding.hudLayout.setAlpha(1f);
        viewBinding.lockBar.setAlpha(1f);
        if (getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED)) {
            showMenuAndScheduleHide();
        } else {
            updateAudioMeter();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        RemoteSourceHandler.clearStreamActivity(this);

        if (playingInBackground) {
            playingInBackground = false;
            AudioPlaybackService.stop(this);
            // Destroyed with the stream still playing, e.g. recreated for the lock screen's orientation: the next
            // instance starts its own. A runner that closed the activity itself has released everything already.
            if (runner != null && !isFinishing()) {
                runner.stopStream();
                runner = null;
            }
        }
    }

    /**
     * @return true while the stream is on screen, or plays its audio with the screen off
     */
    boolean isShowingStream() {
        return playingInBackground || getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.STARTED);
    }

    /**
     * Called on the main thread when a controller connected the advertised NDI receiver to another source, or with
     * null when it disconnected it.
     */
    void onRemoteSource(@Nullable String sourceName) {
        if (sourceName == null) {
            // a USB source does not use the receiver
            if (videoSource instanceof NdiSource) {
                closeVideoActivity();
            }
            return;
        }
        NdiSource source = new NdiSource(sourceName, null);
        if (!(videoSource instanceof NdiSource)) {
            // the NDI source replaces the USB one
            finish();
            MainActivity.openRemoteSource(this, source);
            return;
        }
        if (sourceName.equals(videoSource.getSourceName())) {
            return;
        }
        switchNdiSource(source);
    }

    /**
     * Shows another NDI source in place of the current one, keeping the screen and its tools.
     */
    private void switchNdiSource(NdiSource source) {
        String sourceName = source.getSourceName();
        videoSource = source;
        // a new runner, e.g. after the screen was off, connects to it as well
        MainActivity.selectVideoSource(source);
        viewBinding.sourceNameText.setText(sourceName);
        showNoSignal();
        // the level shown there is the previous source's
        if (toolSettingsPopup != null && toolSettingsPopup == audioSettingsPopup) {
            dismissToolSettings();
        }
        // shows which source is on now, as when a stream opens
        if (!isPopupShowing()) {
            showMenuAndScheduleHide();
        }
        onTallyState(false, false);
        if (runner instanceof StreamNDIVideoRunner) {
            ((StreamNDIVideoRunner) runner).switchSource(source);
        }
        if (playingInBackground) {
            AudioPlaybackService.start(this, sourceName);
        }
    }

    /**
     * Forgets the previous source's format, until the new one sends a picture or audio.
     */
    private void showNoSignal() {
        videoReceived = false;
        audioReceived = false;
        audioOnlyShown = false;
        lastVideoWidth = 0;
        lastVideoHeight = 0;
        lastFrameRate = -1f;
        lastFormat = null;
        if (viewerMode) {
            return;
        }
        viewBinding.resolutionChip.setText(R.string.hud_waiting);
        setChip(viewBinding.fpsChip, null);
        setChip(viewBinding.formatChip, null);
    }

    private boolean playsAudioOnlyWithScreenOff() {
        PowerManager powerManager = getSystemService(PowerManager.class);
        return videoSource instanceof NdiSource && audioReceived && !videoReceived
                && new SettingsStore().isAudioEnabled() && !powerManager.isInteractive();
    }
}
