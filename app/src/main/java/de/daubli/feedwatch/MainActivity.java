package de.daubli.feedwatch;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.google.android.material.snackbar.Snackbar;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.AdapterView;
import android.widget.ListView;
import android.widget.TextView;
import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import com.google.android.material.appbar.MaterialToolbar;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import de.daubli.feedwatch.ndi.Ndi;
import de.daubli.feedwatch.ndi.NdiDiscoveryManager;
import de.daubli.feedwatch.ndi.NdiFinder;
import de.daubli.feedwatch.ndi.NdiRemoteReceiver;
import de.daubli.feedwatch.ndi.NdiSource;
import de.daubli.feedwatch.settings.SettingsStore;
import de.daubli.feedwatch.sources.SourceListAdapter;
import de.daubli.feedwatch.sources.VideoSource;
import de.daubli.feedwatch.usb.UsbDevicePermissionHandler;
import de.daubli.feedwatch.uvc.UVCSource;
import de.daubli.feedwatch.uvc.UVCSourceFinder;
import de.daubli.feedwatch.view.SystemInsets;

public class MainActivity extends AppCompatActivity {

    private static final int SCAN_TIMEOUT_MS = 2000;

    private static final long SCAN_PERIOD_MS = 2000;

    // time to cancel opening the default source before it starts
    private static final long AUTO_START_DELAY_MS = 3000;

    private NdiFinder finder;

    private UVCSourceFinder uvcSourceFinder;

    private NdiDiscoveryManager ndiDiscoveryManager;

    private ListView sourceListView;

    private View emptyState;

    private TextView sourceCount;

    private SwipeRefreshLayout swipeRefreshLayout;

    private final List<VideoSource> currentSources = new ArrayList<>();

    private SourceListAdapter adapter;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ScheduledExecutorService scheduler;

    private ExecutorService scanExecutor;

    private final AtomicBoolean scanInProgress = new AtomicBoolean(false);

    private static volatile VideoSource selectedSource;

    // the default source opens once per app start; set when it did, or when the user opened or cancelled a source first
    private static boolean autoStartConsumed;

    private SettingsStore settingsStore;

    @Nullable
    private Runnable pendingAutoStart;

    @Nullable
    private Snackbar autoStartSnackbar;

    @Nullable
    private ValueAnimator autoStartProgress;

    // one instance, so a request waiting for the runtime permission dialog can continue
    private UsbDevicePermissionHandler usbPermissionHandler;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        usbPermissionHandler = new UsbDevicePermissionHandler(this);
        SystemInsets.padForSystemBars(findViewById(android.R.id.content));

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        sourceListView = findViewById(R.id.sourceListView);
        emptyState = findViewById(R.id.emptyState);
        sourceCount = findViewById(R.id.sourceCount);
        swipeRefreshLayout = findViewById(R.id.swipeToRefresh);

        Ndi.initialize(getApplicationContext());

        settingsStore = new SettingsStore();
        String discoveryServers = settingsStore.getDiscoveryServers();
        if (discoveryServers != null) {
            // controllers find the app there as a receiver and can tell it which source to show
            NdiRemoteReceiver.start(getApplication(), discoveryServers, new RemoteSourceHandler(this));
        }
        ndiDiscoveryManager = new NdiDiscoveryManager(getApplicationContext());

        finder = new NdiFinder(false, null, settingsStore.getAdditionalSources());
        uvcSourceFinder = new UVCSourceFinder(this);

        adapter = new SourceListAdapter(this, currentSources);
        sourceListView.setAdapter(adapter);

        sourceListView.setOnItemClickListener(this::onSourceClicked);
        sourceListView.setOnItemLongClickListener(this::onSourceLongClicked);

        swipeRefreshLayout.setColorSchemeResources(R.color.fw_accent);
        swipeRefreshLayout.setProgressBackgroundColorSchemeResource(R.color.fw_surface_raised);
        swipeRefreshLayout.setOnRefreshListener(this::triggerManualRefresh);

        handleUsbIntent(getIntent());
    }

    private void handleUsbIntent(Intent intent) {
        if (intent == null) return;

        if (!UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(intent.getAction())) {
            return;
        }

        UsbDevice device;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            device = intent.getParcelableExtra(
                    UsbManager.EXTRA_DEVICE,
                    UsbDevice.class
            );
        } else {
            device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
        }

        if (device == null) {
            Log.e("MainActivity", "USB attach intent without device");
            return;
        }

        autoStartConsumed = true;

        Log.d("MainActivity", "USB attached: "
                + device.getDeviceName()
                + ", vendorId=" + device.getVendorId()
                + ", productId=" + device.getProductId());

        usbPermissionHandler.requestPermission(device, new UsbDevicePermissionHandler.Callback() {
            @Override
            public void onPermissionGranted(UsbDevice grantedDevice) {
                // Add it to your source list, or directly open StreamVideoActivity.
                Intent streamIntent = new Intent(MainActivity.this, StreamVideoActivity.class);
                streamIntent.putExtra(UsbManager.EXTRA_DEVICE, grantedDevice);
                startActivity(streamIntent);
            }

            @Override
            public void onPermissionDenied(UsbDevice deniedDevice) {
                Log.w("MainActivity", "USB permission denied: "
                        + deniedDevice.getDeviceName());
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        startBackgroundScanning();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // the default may have been removed in the settings
        adapter.setDefaultSourceKey(settingsStore.getDefaultSourceKey());
        maybeAutoStartDefault();
    }

    @Override
    protected void onStop() {
        super.onStop();
        cancelPendingAutoStart();
        stopBackgroundScanning();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopBackgroundScanning();

        if (ndiDiscoveryManager != null) {
            ndiDiscoveryManager.stopDiscovery();
        }
        if (finder != null) {
            finder.close();
        }
    }

    private void startBackgroundScanning() {
        if (scheduler != null && !scheduler.isShutdown()) {
            return;
        }

        scanExecutor = Executors.newSingleThreadExecutor();
        scheduler = Executors.newSingleThreadScheduledExecutor();
        // shutdownNow() in stopBackgroundScanning() drops a queued scan before its finally block runs
        scanInProgress.set(false);

        ndiDiscoveryManager.startDiscovery();

        scheduler.scheduleWithFixedDelay(() -> submitScan(false), 0, SCAN_PERIOD_MS, TimeUnit.MILLISECONDS);
    }

    private void stopBackgroundScanning() {
        ndiDiscoveryManager.stopDiscovery();

        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        if (scanExecutor != null) {
            scanExecutor.shutdownNow();
            scanExecutor = null;
        }
    }

    private void triggerManualRefresh() {
        // Show spinner immediately, then run a scan now (does not wait for next periodic tick)
        swipeRefreshLayout.setRefreshing(true);
        submitScan(true);
    }

    private void submitScan(boolean isManual) {
        if (scanExecutor == null) {
            return;
        }

        if (!scanInProgress.compareAndSet(false, true)) {
            if (isManual) {
                mainHandler.post(() -> swipeRefreshLayout.setRefreshing(false));
            }
            return;
        }

        scanExecutor.submit(() -> {
            try {
                scanOnceAndPublish(isManual);
            } finally {
                scanInProgress.set(false);
            }
        });
    }

    private void scanOnceAndPublish(boolean isManual) {
        // picks up additional sources changed in the settings, without restarting the app
        finder.setExtraIps(settingsStore.getAdditionalSources());
        finder.waitForSources(SCAN_TIMEOUT_MS);

        VideoSource[] ndiSources = finder.getCurrentSources();
        UVCSource[] uvcSources = uvcSourceFinder.getUvcSources();

        Map<String, VideoSource> nextByKey = new LinkedHashMap<>();

        for (VideoSource s : ndiSources) {
            nextByKey.put(s.getStableKey(), s);
        }
        for (VideoSource s : uvcSources) {
            nextByKey.put(s.getStableKey(), s);
        }

        List<VideoSource> nextList = new ArrayList<>(nextByKey.values());

        boolean changed = sourcesChanged(currentSources, nextList);
        if (!changed && !isManual) {
            return;
        }

        mainHandler.post(() -> {
            applyNewSources(nextList);
            swipeRefreshLayout.setRefreshing(false);
        });
    }

    private boolean sourcesChanged(List<VideoSource> oldList, List<VideoSource> newList) {
        if (oldList.size() != newList.size()) {
            return true;
        }

        for (int i = 0; i < oldList.size(); i++) {
            VideoSource a = oldList.get(i);
            VideoSource b = newList.get(i);
            if (!Objects.equals(a.getClass(), b.getClass())) {
                return true;
            }
            if (!Objects.equals(a.getSourceName(), b.getSourceName())) {
                return true;
            }
        }
        return false;
    }

    @MainThread
    private void applyNewSources(List<VideoSource> nextList) {
        boolean wasEmpty = currentSources.isEmpty();
        currentSources.clear();
        currentSources.addAll(nextList);

        adapter.notifyDataSetChanged();
        // the list can only take the focus once it has sources, a TV remote starts on the first one
        if (wasEmpty && !currentSources.isEmpty() && !sourceListView.isInTouchMode()) {
            sourceListView.requestFocus();
        }

        sourceCount.setText(String.valueOf(currentSources.size()));
        emptyState.setVisibility(currentSources.isEmpty() ? View.VISIBLE : View.GONE);

        maybeAutoStartDefault();
    }

    @MainThread
    private void maybeAutoStartDefault() {
        if (autoStartConsumed || pendingAutoStart != null
                || !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
            return;
        }
        // a stream already open in a window of its own, e.g. a pop-up, would be switched to the default source
        StreamVideoActivity stream = RemoteSourceHandler.getStreamActivity();
        if (stream != null && !stream.isFinishing()) {
            autoStartConsumed = true;
            return;
        }

        VideoSource defaultSource = findDefaultSource();
        if (defaultSource == null) {
            return;
        }

        pendingAutoStart = () -> {
            // the snackbar is indefinite, it has to be dismissed here
            cancelPendingAutoStart();
            // it may have disappeared during the delay, then the next scan that finds it tries again
            VideoSource stillAvailable = findDefaultSource();
            if (stillAvailable != null) {
                openSource(stillAvailable);
            }
        };

        autoStartSnackbar = Snackbar.make(sourceListView,
                        getString(R.string.default_source_opening, sourceLabel(defaultSource)),
                        Snackbar.LENGTH_INDEFINITE)
                .setAction(R.string.default_source_cancel, v -> {
                    cancelPendingAutoStart();
                    autoStartConsumed = true;
                })
                .setTextColor(ContextCompat.getColor(this, R.color.fw_text_primary))
                .setActionTextColor(ContextCompat.getColor(this, R.color.fw_accent));
        View snackbarView = autoStartSnackbar.getView();
        ProgressBackground progress = new ProgressBackground(
                ContextCompat.getColor(this, R.color.fw_surface_raised),
                ContextCompat.getColor(this, R.color.fw_accent_dim),
                4 * getResources().getDisplayMetrics().density);
        snackbarView.setBackground(progress);
        // the theme tints the snackbar background, which would hide the progress
        snackbarView.setBackgroundTintList(null);
        autoStartSnackbar.show();

        // fills up until the source opens
        autoStartProgress = ValueAnimator.ofFloat(0f, 1f).setDuration(AUTO_START_DELAY_MS);
        autoStartProgress.setInterpolator(new LinearInterpolator());
        autoStartProgress.addUpdateListener(animation -> progress.setProgress((float) animation.getAnimatedValue()));
        autoStartProgress.start();
        mainHandler.postDelayed(pendingAutoStart, AUTO_START_DELAY_MS);
    }

    /**
     * Snackbar background that works as a progress bar: a rounded track, filled from the left up to the progress.
     */
    private static class ProgressBackground extends Drawable {

        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final int trackColor;

        private final int fillColor;

        private final float cornerRadius;

        private final RectF shape = new RectF();

        private int alpha = 255;

        private float progress;

        ProgressBackground(int trackColor, int fillColor, float cornerRadius) {
            this.trackColor = trackColor;
            this.fillColor = fillColor;
            this.cornerRadius = cornerRadius;
        }

        void setProgress(float progress) {
            this.progress = progress;
            invalidateSelf();
        }

        @Override
        public void draw(@NonNull Canvas canvas) {
            Rect bounds = getBounds();
            shape.set(bounds);
            trackPaint.setColor(withAlpha(trackColor));
            fillPaint.setColor(withAlpha(fillColor));
            canvas.drawRoundRect(shape, cornerRadius, cornerRadius, trackPaint);

            canvas.save();
            canvas.clipRect(bounds.left, bounds.top, bounds.left + bounds.width() * progress, bounds.bottom);
            canvas.drawRoundRect(shape, cornerRadius, cornerRadius, fillPaint);
            canvas.restore();
        }

        // the drawable alpha scales the colors' own alpha, the fill is translucent by itself
        private int withAlpha(int color) {
            return (color & 0x00FFFFFF) | (Color.alpha(color) * alpha / 255) << 24;
        }

        @Override
        public void setAlpha(int alpha) {
            this.alpha = alpha;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(@Nullable ColorFilter colorFilter) {
            trackPaint.setColorFilter(colorFilter);
            fillPaint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    private void cancelPendingAutoStart() {
        if (pendingAutoStart != null) {
            mainHandler.removeCallbacks(pendingAutoStart);
            pendingAutoStart = null;
        }
        if (autoStartSnackbar != null) {
            autoStartSnackbar.dismiss();
            autoStartSnackbar = null;
        }
        if (autoStartProgress != null) {
            autoStartProgress.cancel();
            autoStartProgress = null;
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        // the snackbar's cancel button is out of reach of a TV remote, any key cancels instead
        if (pendingAutoStart != null && event.getAction() == KeyEvent.ACTION_DOWN && isRemoteKey(event)) {
            cancelPendingAutoStart();
            autoStartConsumed = true;
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean isRemoteKey(KeyEvent event) {
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                return true;
            case KeyEvent.KEYCODE_BACK:
                // on a phone back still leaves the app, the snackbar has the cancel button
                return !sourceListView.isInTouchMode();
            default:
                return false;
        }
    }

    @Nullable
    private VideoSource findDefaultSource() {
        String defaultKey = settingsStore.getDefaultSourceKey();
        if (defaultKey == null) {
            return null;
        }
        for (VideoSource source : currentSources) {
            if (defaultKey.equals(source.getStableKey())) {
                return source;
            }
        }
        return null;
    }

    private String sourceLabel(VideoSource source) {
        String name = source.getSourceName();
        return name != null && !name.isEmpty() ? name : getString(R.string.badge_usb);
    }

    private void onSourceClicked(AdapterView<?> parent, View view, int position, long id) {
        if (position < 0 || position >= currentSources.size()) {
            return;
        }

        openSource(currentSources.get(position));
    }

    private boolean onSourceLongClicked(AdapterView<?> parent, View view, int position, long id) {
        if (position < 0 || position >= currentSources.size()) {
            return false;
        }

        VideoSource source = currentSources.get(position);
        boolean isDefault = source.getStableKey().equals(settingsStore.getDefaultSourceKey());

        PopupMenu menu = new PopupMenu(new ContextThemeWrapper(this, R.style.ThemeOverlay_FeedWatch_ContextMenu), view,
                Gravity.END);
        menu.getMenu().add(isDefault ? R.string.default_source_clear : R.string.default_source_set);
        menu.setOnMenuItemClickListener(item -> {
            if (isDefault) {
                settingsStore.clearDefaultSource();
            } else {
                settingsStore.setDefaultSource(source.getStableKey(), sourceLabel(source));
                // the user is choosing right now, so do not jump into the stream
                cancelPendingAutoStart();
                autoStartConsumed = true;
            }
            adapter.setDefaultSourceKey(settingsStore.getDefaultSourceKey());
            return true;
        });
        menu.show();
        return true;
    }

    private void openSource(VideoSource chosen) {
        cancelPendingAutoStart();
        autoStartConsumed = true;

        if (chosen instanceof NdiSource) {
            try {
                // Re-resolve from queried sources to ensure it is still valid in the finder
                VideoSource resolved = finder.getFromQueriedSources(chosen.getSourceName());
                selectVideoSource(resolved);
                beginStreaming();
            } catch (IllegalArgumentException ex) {
                Snackbar.make(sourceListView, R.string.source_unavailable, Snackbar.LENGTH_LONG).show();
            }
            return;
        }

        selectVideoSource(chosen);

        usbPermissionHandler.requestPermission(((UVCSource) chosen).getUsbDevice(),
                new UsbDevicePermissionHandler.Callback() {

                    @Override
                    public void onPermissionGranted(UsbDevice device) {
                        selectVideoSource(new UVCSource(device));
                        beginStreaming();
                    }

                    @Override
                    public void onPermissionDenied(UsbDevice device) {
                        Snackbar.make(sourceListView, R.string.usb_permission_denied, Snackbar.LENGTH_LONG).show();
                    }
                });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
            @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        usbPermissionHandler.onRequestPermissionsResult(requestCode);
    }

    public void beginStreaming() {
        StreamVideoActivity stream = RemoteSourceHandler.getStreamActivity();
        if (stream != null && stream.showSourceWhileFloating()) {
            return;
        }
        // an open stream, e.g. in a pop-up window next to this list, takes the source instead of a second one
        Intent streamingIntent = new Intent(this, StreamVideoActivity.class);
        startActivity(streamingIntent);
    }

    /**
     * Opens a stream for the source a controller connected the advertised NDI receiver to.
     */
    static void openRemoteSource(Context context, NdiSource source) {
        // as if the user had opened it: the default source does not open on its own afterwards
        autoStartConsumed = true;
        selectVideoSource(source);
        Intent streamingIntent = new Intent(context, StreamVideoActivity.class);
        if (!(context instanceof Activity)) {
            streamingIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        }
        context.startActivity(streamingIntent);
    }

    public static VideoSource getSource() {
        return selectedSource;
    }

    public static void selectVideoSource(VideoSource videoSource) {
        selectedSource = videoSource;
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.menu_main, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.menu_settings) {
            startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            return true;
        } else if (item.getItemId() == R.id.menu_about) {
            startActivity(new Intent(MainActivity.this, AboutActivity.class));
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
