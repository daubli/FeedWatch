package de.daubli.feedwatch.ndi;

import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.Choreographer;
import android.view.View;
import android.widget.Toast;
import de.daubli.feedwatch.R;
import de.daubli.feedwatch.StreamVideoActivity;
import de.daubli.feedwatch.StreamVideoRunner;
import de.daubli.feedwatch.databinding.StreamVideoActivityBinding;
import de.daubli.feedwatch.ptz.PtzControl;
import de.daubli.feedwatch.settings.SettingsStore;
import de.daubli.feedwatch.stats.RateMeter;
import de.daubli.feedwatch.stats.StreamStats;
import de.daubli.feedwatch.view.base.OpenGLVideoView;
import de.daubli.feedwatch.view.overlays.framehelper.FramingHelperOverlayView;
import de.daubli.feedwatch.view.overlays.tally.TallyOverlayView;

public class StreamNDIVideoRunner extends Thread implements StreamVideoRunner {

    private static final String TAG = "StreamNDI";

    // Frames wait in pendingFrames until their audio is heard: enough for ~550 ms of delay at 50 fps (the audio jitter
    // buffer at its limit plus the output latency), plus the frames in flight to GL. They are only wrappers, the
    // buffers belong to the frame sync and are only held while a frame waits.
    private static final int VIDEO_FRAME_POOL_SIZE = 32;

    // From the Choreographer frame time to the frame being on screen: GL draws it in this frame and SurfaceFlinger
    // shows it with the next composition. Measured with a flash/beep source on an SM-M315F.
    private static final int VIDEO_OUTPUT_LATENCY_FRAMES = 2;

    // smoothing of the measured audio latency, in display frames
    private static final int AUDIO_LATENCY_AVERAGE_FRAMES = 32;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    // a controller may switch it, see switchSource
    private volatile NdiSource ndiSource;

    private final StreamVideoActivity activity;

    private final OpenGLVideoView videoView;

    private final FramingHelperOverlayView framingHelperOverlayView;

    private final TallyOverlayView tallyOverlayView;

    // read by the statistics on the main thread
    private volatile NdiReceiver receiver;

    // the receiver advertised to an NDI Discovery Server, handed back instead of closed; null for one of our own
    private NdiRemoteReceiver remoteReceiver;

    // hands the receiver and frame sync over between run() and their release
    private final Object receiverLock = new Object();

    private volatile boolean lowBandwidth;

    // the source can be steered, learned a moment after connecting
    private volatile boolean ptzSupported;

    // when the receiver connected, 0 before
    private volatile long connectedAtMillis;

    // statistics, only touched on the main thread
    private long shownFrames;

    // frames replaced by a newer one before they were due
    private long skippedFrames;

    private final RateMeter receivedRate = new RateMeter();

    private final RateMeter shownRate = new RateMeter();

    private final long[] performance = new long[4];

    private final long[] audioBuffer = new long[4];

    private NdiFrameSync frameSync;

    // only touched on the main thread
    private NdiAudioPlayer audioPlayer;

    private boolean audioEnabled;

    // time from audio arriving to hearing it, -1 while unknown
    private long audioLatencyNanos = -1;

    private final float[] audioLevels = new float[4];

    private Choreographer choreographer;

    private volatile boolean running = true;

    // set by stopStream(): the activity stays open and a failure afterwards must not close it
    private volatile boolean stopped;

    private boolean firstFramePending = true;

    private Thread videoCaptureThread;

    private Thread tallyCaptureThread;

    // captured frames in order, waiting until their audio is due
    private final ConcurrentLinkedQueue<PendingFrame> pendingFrames = new ConcurrentLinkedQueue<>();

    // Frames are only reused once the GL thread has uploaded them
    private final ArrayBlockingQueue<NdiVideoFrame> freeFrames = new ArrayBlockingQueue<>(VIDEO_FRAME_POOL_SIZE);

    private volatile boolean videoFramesReleased = false;

    // Released once per display frame. The frame sync always returns a frame immediately, so capture is paced to
    // the display instead of spinning.
    private final Semaphore captureRequest = new Semaphore(0);

    private NdiVideoFrame captureFrame;

    // Ensure we fail only once and don't spam UI/logs
    private final AtomicBoolean renderFailed = new AtomicBoolean(false);

    public StreamNDIVideoRunner(NdiSource ndiSource, StreamVideoActivityBinding binding, StreamVideoActivity activity) {
        this.ndiSource = ndiSource;
        this.activity = activity;
        this.videoView = binding.openGLVideoView;
        this.framingHelperOverlayView = binding.framingHelperOverlayView;
        this.tallyOverlayView = binding.tallyOverlayView;
        videoView.setOnVideoRectChangedListener(videoRect -> {
            framingHelperOverlayView.setFramingRect(videoRect);
            tallyOverlayView.setVideoRect(videoRect);
        });
    }

    @Override
    public void run() {
        try {
            SettingsStore settingsStore = new SettingsStore();
            lowBandwidth = settingsStore.isLowBandwidthModeEnabled();
            NdiRemoteReceiver remote = NdiRemoteReceiver.getInstance();
            // waits for the previous stream to hand it back
            NdiReceiver receiver = remote != null ? remote.acquire(ndiSource, lowBandwidth) : null;
            if (receiver == null) {
                remote = null;
                receiver = new NdiReceiver(lowBandwidth);
                receiver.connect(ndiSource);
            }
            synchronized (receiverLock) {
                if (!running) {
                    // released while waiting for the receiver
                    closeReceiver(receiver, remote);
                    return;
                }
                this.receiver = receiver;
                this.remoteReceiver = remote;
                frameSync = new NdiFrameSync(receiver);
            }
            connectedAtMillis = SystemClock.elapsedRealtime();

            for (int i = 0; i < VIDEO_FRAME_POOL_SIZE; i++) {
                freeFrames.offer(new NdiVideoFrame());
            }
            captureFrame = freeFrames.poll();

            startVideoCaptureThread();
            startTallyCaptureThread();

            mainHandler.post(() -> {
                if (!running) {
                    return;
                }
                audioPlayer = new NdiAudioPlayer(ndiSource);
                // read now: the HUD may have changed them while the stream was starting
                audioPlayer.setGain(new SettingsStore().getNdiAudioLevel(ndiSource.getSourceName()).getGain());
                setAudioEnabled(new SettingsStore().isAudioEnabled());
                choreographer = Choreographer.getInstance();
                choreographer.postFrameCallback(frameCallback);
            });
        } catch (Throwable t) {
            Log.e(TAG, "Fatal error starting stream", t);
            failWithMessage("Failed to start stream.");
        }
    }

    @Override
    public void shutdown() {
        release(true);
    }

    @Override
    public void stopStream() {
        stopped = true;
        release(false);
    }

    private void release(boolean finishActivity) {
        // idempotent stop
        running = false;

        // Interrupt threads so they can exit quickly (especially if sleeping)
        interruptThread(videoCaptureThread);
        interruptThread(tallyCaptureThread);

        // Stop UI rendering first
        mainHandler.post(() -> {
            if (choreographer != null) {
                choreographer.removeFrameCallback(frameCallback);
            }
        });

        // Wait for all threads using the native receiver to exit before destroying it
        new Thread(() -> {
            joinThread(tallyCaptureThread);
            joinThread(videoCaptureThread);

            // A frame not drawn yet would be drawn from freed memory once the surface is back, e.g. after the
            // screen was off. Handed back, it is released with the others.
            try {
                videoView.discardPendingFrame(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }

            mainHandler.post(() -> {
                // the frames use the frame sync, so they go first
                safeCloseAudioPlayer();
                safeReleaseVideoFrames();
                safeCloseFrameSync();
                safeCloseReceiver();
                if (finishActivity) {
                    activity.finish();
                }
            });
        }, "NDI-Shutdown").start();
    }

    /**
     * Shows another source of the same receiver, after a controller connected it there; the video follows through
     * the frame sync. The audio has a receiver of its own, which is connected anew. Must be called on the main
     * thread.
     */
    public void switchSource(NdiSource source) {
        ndiSource = source;
        synchronized (receiverLock) {
            // The advertised receiver is already there when a controller switched it, but not for a source picked
            // in the source list. A receiver of our own, taken when the advertised one was not handed back in time,
            // is not the one the controller switched; it follows the controller too.
            if (receiver != null && remoteReceiver != null) {
                remoteReceiver.switchSource(receiver, source);
            } else if (receiver != null) {
                receiver.connect(source);
            }
        }
        connectedAtMillis = SystemClock.elapsedRealtime();
        tallyOverlayView.updateTally(false, false);

        // black until the new source's first picture, like at the start; frames still waiting are the old source's
        videoView.setVisibility(View.INVISIBLE);
        firstFramePending = true;
        PendingFrame pending;
        while ((pending = pendingFrames.poll()) != null) {
            recycleFrame(pending.frame);
        }

        if (audioPlayer == null) {
            // not started yet, run() creates it for the new source
            return;
        }
        safeCloseAudioPlayer();
        audioPlayer = new NdiAudioPlayer(source);
        audioPlayer.setGain(new SettingsStore().getNdiAudioLevel(source.getSourceName()).getGain());
        setAudioEnabled(audioEnabled);
    }

    /**
     * Switches audio playback on or off. With audio on, video is held back until the matching audio is heard;
     * with audio off, every frame is shown as soon as possible. Must be called on the main thread.
     */
    @Override
    public void setAudioEnabled(boolean enabled) {
        audioEnabled = enabled;
        if (audioPlayer == null) {
            // not started yet, run() applies the setting
            return;
        }
        audioLatencyNanos = -1;
        if (enabled) {
            if (!audioPlayer.start()) {
                Toast.makeText(activity, "Audio output not available.", Toast.LENGTH_LONG).show();
            }
        } else {
            audioPlayer.stop();
        }
    }

    @Override
    public PtzControl getPtzControl() {
        return ptzSupported ? ptzControl : null;
    }

    // the receiver is closed on the main thread too, so it stays valid during each call
    private final PtzControl ptzControl = new PtzControl() {

        @Override
        public void panTilt(float panSpeed, float tiltSpeed) {
            NdiReceiver r = receiver;
            if (r != null) {
                r.ptzPanTiltSpeed(panSpeed, tiltSpeed);
            }
        }

        @Override
        public void zoom(float speed) {
            NdiReceiver r = receiver;
            if (r != null) {
                r.ptzZoomSpeed(speed);
            }
        }

        @Override
        public void focus(float speed) {
            NdiReceiver r = receiver;
            if (r != null) {
                r.ptzFocusSpeed(speed);
            }
        }

        @Override
        public void autoFocus() {
            NdiReceiver r = receiver;
            if (r != null) {
                r.ptzAutoFocus();
            }
        }
    };

    @Override
    public void setNdiAudioLevel(NdiAudioLevel level) {
        if (audioPlayer != null) {
            audioPlayer.setGain(level.getGain());
        }
    }

    @Override
    public void collectStats(StreamStats stats) {
        long connectedAt = connectedAtMillis;
        stats.add(R.string.stats_duration,
                connectedAt > 0 ? StreamStats.duration(SystemClock.elapsedRealtime() - connectedAt) : StreamStats.UNKNOWN);
        stats.add(R.string.stats_bandwidth,
                activity.getString(lowBandwidth ? R.string.stats_bandwidth_low : R.string.stats_bandwidth_high));

        // the receiver is closed on the main thread too, so it stays valid while it is read here
        NdiReceiver receiver = this.receiver;
        if (receiver != null) {
            receiver.getPerformance(performance);
            stats.add(R.string.stats_connections, String.valueOf(receiver.getConnectionCount()));
            stats.add(R.string.stats_received, StreamStats.frameRate(receivedRate.update(performance[0])));
        }
        stats.add(R.string.stats_shown, StreamStats.frameRate(shownRate.update(shownFrames)));
        if (receiver != null) {
            stats.add(R.string.stats_frames, StreamStats.count(performance[0]));
            stats.add(R.string.stats_dropped, StreamStats.countOf(performance[1], performance[0]));
        }
        stats.add(R.string.stats_skipped, StreamStats.count(skippedFrames));

        if (audioEnabled) {
            stats.add(R.string.stats_audio_delay,
                    audioLatencyNanos >= 0 ? StreamStats.millis(audioLatencyNanos / 1e6f) : StreamStats.UNKNOWN);
            // the player is created once the stream started
            if (audioPlayer != null) {
                audioPlayer.getBufferStats(audioBuffer);
                stats.add(R.string.stats_audio_buffer,
                        activity.getString(R.string.stats_audio_buffer_value, audioBuffer[1], audioBuffer[0]));
                stats.add(R.string.stats_audio_underruns, StreamStats.count(audioBuffer[2]));
                stats.add(R.string.stats_audio_dropped, StreamStats.count(audioBuffer[3]));
            }
        } else {
            stats.add(R.string.stats_audio_delay, activity.getString(R.string.stats_audio_off));
        }
    }

    private void startVideoCaptureThread() {
        videoCaptureThread = new Thread(() -> {
            long lastTimestamp = NdiVideoFrame.TIMESTAMP_UNDEFINED;
            try {
                while (running && !Thread.currentThread().isInterrupted()) {
                    try {
                        captureRequest.acquire();
                        // display frames missed while waiting for a free frame are not caught up
                        captureRequest.drainPermits();

                        if (frameSync != null && frameSync.captureVideo(captureFrame)) {
                            // The frame sync repeats the last frame until a new one arrives (60 Hz display, 25 fps
                            // source). A repeat is not handed to GL, uploading it again would only cost CPU; the
                            // frame is kept as captureFrame and its buffer freed by the next capture. Without a
                            // sender timestamp every frame is shown.
                            long timestamp = captureFrame.getTimestamp();
                            if (timestamp != NdiVideoFrame.TIMESTAMP_UNDEFINED && timestamp == lastTimestamp) {
                                continue;
                            }
                            lastTimestamp = timestamp;

                            // the audio arriving now belongs to this frame
                            pendingFrames.offer(new PendingFrame(captureFrame, System.nanoTime()));
                            // blocks until a frame is handed back
                            captureFrame = freeFrames.take();
                        }
                    } catch (InterruptedException ie) {
                        break;
                    } catch (Throwable t) {
                        Log.e(TAG, "Video capture failed", t);
                        failWithMessage("Video capture failed.");
                        return;
                    }
                }
            } finally {
                // nothing special
            }
        }, "NDI-Video-Capture");

        videoCaptureThread.start();
    }

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {

        @Override
        public void doFrame(long frameTimeNanos) {
            if (!running) {
                return;
            }

            long delayNanos = 0;
            if (audioEnabled) {
                audioPlayer.takeLevels(audioLevels);
                activity.onAudioLevels(audioLevels[0], audioLevels[1], audioLevels[2], audioLevels[3],
                        audioPlayer.isReceiving());
                delayNanos = updateAudioLatency();
            }

            final NdiVideoFrame frame = takeDueFrame(frameTimeNanos, delayNanos);
            if (frame != null) {
                if (firstFramePending) {
                    videoView.setVisibility(View.VISIBLE);
                    firstFramePending = false;
                    // only a few frames can wait for their audio
                    if (audioPlayer != null) {
                        audioPlayer.limitBufferForVideo();
                    }
                }

                try {
                    if (!isFrameRenderable(frame)) {
                        recycleFrame(frame);
                        // skip bad frames quietly
                        reschedule();
                        return;
                    }

                    // read everything up front, the frame may be recycled as soon as it is handed to GL
                    int width = frame.getXResolution();
                    int height = frame.getYResolution();
                    int lineStride = frame.getLineStrideInBytes();
                    FourCCType fourCCType = frame.getFourCCType();
                    float frameRate = frameRate(frame);

                    videoView.updateFrame(frame.getData(), width, height, lineStride, fourCCType,
                            () -> recycleFrame(frame));
                    shownFrames++;
                    activity.onVideoFormat(width, height, frameRate, fourCCType.name());

                } catch (UnsupportedOperationException e) {
                    recycleFrame(frame);
                    failUnsupportedFormat(frame.getFourCCTypeId(), e);
                    return;
                } catch (Throwable t) {
                    recycleFrame(frame);
                    Log.e(TAG, "Rendering failed", t);
                    failWithMessage("Rendering failed.");
                    return;
                }
            }

            reschedule();
        }

        /**
         * Returns the newest frame that should be on screen when this display frame is, recycling the older ones
         * it replaces. A frame is due once its audio is heard, {@code delayNanos} after it was captured.
         */
        private NdiVideoFrame takeDueFrame(long frameTimeNanos, long delayNanos) {
            long period = choreographerPeriodNanos();
            // shown about VIDEO_OUTPUT_LATENCY_FRAMES after this frame time; round to the nearest display frame
            long shownAt = frameTimeNanos + VIDEO_OUTPUT_LATENCY_FRAMES * period + period / 2;

            NdiVideoFrame due = null;
            PendingFrame pending;
            while ((pending = pendingFrames.peek()) != null && pending.capturedAt + delayNanos <= shownAt) {
                pendingFrames.poll();
                if (due != null) {
                    recycleFrame(due);
                    skippedFrames++;
                }
                due = pending.frame;
            }
            return due;
        }

        private void reschedule() {
            if (choreographer != null && running) {
                // the frame captured now is shown on the next display frame
                captureRequest.release();
                choreographer.postFrameCallback(this);
            }
        }
    };

    /**
     * @return how long video has to wait for its audio: the audio latency minus the video output latency, which
     *         the frame time already accounts for
     */
    private long updateAudioLatency() {
        long measured = audioPlayer.getOutputLatencyNanos();
        if (measured > 0) {
            audioLatencyNanos = audioLatencyNanos < 0 ? measured
                    : audioLatencyNanos + (measured - audioLatencyNanos) / AUDIO_LATENCY_AVERAGE_FRAMES;
        }
        // until the output reports its latency, frames are shown right away
        return Math.max(0, audioLatencyNanos);
    }

    private long choreographerPeriodNanos() {
        float refreshRate = videoView.getDisplay() != null ? videoView.getDisplay().getRefreshRate() : 60f;
        return (long) (1_000_000_000L / (refreshRate > 0 ? refreshRate : 60f));
    }

    private static final class PendingFrame {

        final NdiVideoFrame frame;

        final long capturedAt;

        PendingFrame(NdiVideoFrame frame, long capturedAt) {
            this.frame = frame;
            this.capturedAt = capturedAt;
        }
    }

    private static float frameRate(NdiVideoFrame frame) {
        int d = frame.getFrameRateD();
        return d > 0 ? (float) frame.getFrameRateN() / d : 0f;
    }

    private boolean isFrameRenderable(NdiVideoFrame frame) {
        int w = frame.getXResolution();
        int h = frame.getYResolution();
        if (w <= 0 || h <= 0) {
            return false;
        }

        ByteBuffer data = frame.getData();
        if (data == null) {
            return false;
        }
        return data.remaining() > 0;
    }

    private void startTallyCaptureThread() {
        tallyCaptureThread = new Thread(() -> {
            while (running && !Thread.currentThread().isInterrupted()) {
                try {
                    if (receiver == null) {
                        Thread.sleep(20);
                    } else {
                        NdiTally tally = receiver.captureTally(500);

                        // the source tells after connecting, so this is polled along with the tally
                        boolean supported = receiver.isPtzSupported();
                        if (supported != ptzSupported) {
                            ptzSupported = supported;
                            mainHandler.post(() -> activity.onPtzSupported(supported));
                        }

                        if (tally != null) {
                            mainHandler.post(() -> {
                                tallyOverlayView.updateTally(tally.onProgram, tally.onPreview);
                                activity.onTallyState(tally.onProgram, tally.onPreview);
                            });
                        }
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Throwable t) {
                    Log.e(TAG, "Tally capture failed", t);

                    try {
                        Thread.sleep(500);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
        }, "NDI-Tally-Capture");

        tallyCaptureThread.start();
    }

    private void failUnsupportedFormat(int fourCC, UnsupportedOperationException e) {
        // stopStream() released everything already, and the view may belong to the next stream
        if (stopped || !renderFailed.compareAndSet(false, true)) {
            return;
        }

        Log.e(TAG, "Unsupported video format: " + FourCCType.fourCCToString(fourCC), e);
        running = false;

        mainHandler.post(() -> {
            if (choreographer != null) {
                choreographer.removeFrameCallback(frameCallback);
            }
            videoView.setVisibility(View.INVISIBLE);

            Toast.makeText(activity,
                    "Can't display video: unsupported format (" + FourCCType.fourCCToString(fourCC) + ")",
                    Toast.LENGTH_LONG).show();

            // clean shutdown
            shutdown();
        });
    }

    private void failWithMessage(String message) {
        // stopStream() released everything already, and the view may belong to the next stream
        if (stopped || !renderFailed.compareAndSet(false, true)) {
            return;
        }

        running = false;
        mainHandler.post(() -> {
            if (choreographer != null) {
                choreographer.removeFrameCallback(frameCallback);
            }
            videoView.setVisibility(View.INVISIBLE);

            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
            shutdown();
        });
    }

    private void interruptThread(Thread t) {
        if (t != null) {
            t.interrupt();
        }
    }

    private void joinThread(Thread t) {
        if (t == null) {
            return;
        }
        try {
            t.join(2000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void recycleFrame(NdiVideoFrame frame) {
        // frames handed back by the GL thread after teardown are dropped
        if (!videoFramesReleased) {
            freeFrames.offer(frame);
        }
    }

    private void safeReleaseVideoFrames() {
        if (videoFramesReleased) {
            return;
        }
        videoFramesReleased = true;

        NdiVideoFrame frame;
        while ((frame = freeFrames.poll()) != null) {
            safeCloseFrame(frame);
        }
        safeCloseFrame(captureFrame);
        captureFrame = null;
        PendingFrame pending;
        while ((pending = pendingFrames.poll()) != null) {
            safeCloseFrame(pending.frame);
        }
    }

    private void safeCloseAudioPlayer() {
        if (audioPlayer == null) {
            return;
        }
        try {
            audioPlayer.close();
        } catch (Throwable ignored) {
        }
        audioPlayer = null;
    }

    private void safeCloseFrame(NdiVideoFrame frame) {
        if (frame == null) {
            return;
        }
        try {
            frame.close();
        } catch (Throwable ignored) {
        }
    }

    private void safeCloseFrameSync() {
        NdiFrameSync frameSync;
        synchronized (receiverLock) {
            frameSync = this.frameSync;
            this.frameSync = null;
        }
        if (frameSync == null) {
            return;
        }
        try {
            frameSync.close();
        } catch (Throwable ignored) {
        }
    }

    private void safeCloseReceiver() {
        NdiReceiver receiver;
        NdiRemoteReceiver remote;
        synchronized (receiverLock) {
            receiver = this.receiver;
            remote = remoteReceiver;
            this.receiver = null;
            remoteReceiver = null;
        }
        if (receiver != null) {
            closeReceiver(receiver, remote);
        }
    }

    private static void closeReceiver(NdiReceiver receiver, NdiRemoteReceiver remote) {
        try {
            if (remote != null) {
                remote.release(receiver);
            } else {
                receiver.close();
            }
        } catch (Throwable ignored) {
        }
    }
}
