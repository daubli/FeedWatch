package de.daubli.feedwatch.settings;

import static de.daubli.feedwatch.FeedWatchApplication.getAppContext;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import de.daubli.feedwatch.ptz.PtzMode;
import de.daubli.feedwatch.ndi.NdiAudioLevel;
import de.daubli.feedwatch.view.hud.AudioMeterMode;
import de.daubli.feedwatch.view.hud.AudioMeterView;
import de.daubli.feedwatch.view.overlays.focusassist.FocusAssistOverlay;
import de.daubli.feedwatch.view.overlays.focusassist.FocusPeakingColor;
import de.daubli.feedwatch.view.overlays.ptz.PtzPadView;
import de.daubli.feedwatch.view.overlays.framehelper.FrameLines;
import de.daubli.feedwatch.view.overlays.framehelper.FramingGrid;
import de.daubli.feedwatch.view.overlays.framehelper.GuideColor;
import de.daubli.feedwatch.view.overlays.framehelper.SafeArea;
import de.daubli.feedwatch.view.overlays.vectorscope.VectorscopeMode;
import de.daubli.feedwatch.view.overlays.vectorscope.VectorscopeView;
import de.daubli.feedwatch.view.overlays.vectorscope.VectorscopeZoom;
import de.daubli.feedwatch.view.overlays.waveform.WaveformMode;
import de.daubli.feedwatch.view.overlays.waveform.WaveformMonitorView;
import de.daubli.feedwatch.view.overlays.zebra.ZebraOverlay;
import androidx.annotation.Nullable;

public class SettingsStore {

    private final SharedPreferences sharedPreferences;

    private static final String ADDITIONAL_SOURCES_KEY = "de.daubli.feedwatch.additionalsources";

    private static final String DISCOVERY_SERVERS_KEY = "de.daubli.feedwatch.ndi.discoveryservers";

    private static final String RECEIVER_ADVERTISING_KEY = "de.daubli.feedwatch.ndi.receiver.advertising";

    private static final String RECEIVER_CONTROL_KEY = "de.daubli.feedwatch.ndi.receiver.control";

    private static final String FRAMING_HELPER_ENABLED_KEY = "de.daubli.feedwatch.view.overlays.framing-helper.enabled";

    private static final String FRAMING_GRID_KEY = "de.daubli.feedwatch.view.overlays.framing-helper.grid";

    private static final String FRAME_LINES_KEY = "de.daubli.feedwatch.view.overlays.framing-helper.frame-lines";

    private static final String SAFE_AREA_KEY = "de.daubli.feedwatch.view.overlays.framing-helper.safe-area";

    private static final String GUIDE_COLOR_KEY = "de.daubli.feedwatch.view.overlays.framing-helper.color";

    private static final String FOCUS_ASSIST_ENABLED_KEY = "de.daubli.feedwatch.view.overlays.focusassist.enabled";

    private static final String FOCUS_PEAKING_COLOR_KEY = "de.daubli.feedwatch.view.overlays.focusassist.color";

    private static final String FOCUS_PEAKING_SENSITIVITY_KEY =
            "de.daubli.feedwatch.view.overlays.focusassist.sensitivity";

    private static final String FOCUS_PEAKING_MONO_KEY = "de.daubli.feedwatch.view.overlays.focusassist.mono";

    private static final String ZEBRA_ENABLED_KEY = "de.daubli.feedwatch.view.overlays.zebra.enabled";

    private static final String ZEBRA_THRESHOLD_KEY = "de.daubli.feedwatch.view.overlays.zebra.threshold";

    private static final String WAVEFORM_ENABLED_KEY = "de.daubli.feedwatch.view.overlays.waveform.enabled";

    private static final String WAVEFORM_MODE_KEY = "de.daubli.feedwatch.view.overlays.waveform.mode";

    private static final String WAVEFORM_X_KEY = "de.daubli.feedwatch.view.overlays.waveform.x";

    private static final String WAVEFORM_Y_KEY = "de.daubli.feedwatch.view.overlays.waveform.y";

    private static final String WAVEFORM_WIDTH_KEY = "de.daubli.feedwatch.view.overlays.waveform.width";

    private static final String VECTORSCOPE_ENABLED_KEY = "de.daubli.feedwatch.view.overlays.vectorscope.enabled";

    private static final String VECTORSCOPE_MODE_KEY = "de.daubli.feedwatch.view.overlays.vectorscope.mode";

    private static final String VECTORSCOPE_ZOOM_KEY = "de.daubli.feedwatch.view.overlays.vectorscope.zoom";

    private static final String VECTORSCOPE_X_KEY = "de.daubli.feedwatch.view.overlays.vectorscope.x";

    private static final String VECTORSCOPE_Y_KEY = "de.daubli.feedwatch.view.overlays.vectorscope.y";

    private static final String VECTORSCOPE_WIDTH_KEY = "de.daubli.feedwatch.view.overlays.vectorscope.width";

    private static final String TALLY_ENABLED_KEY = "de.daubli.feedwatch.view.overlays.tally.enabled";

    private static final String PTZ_MODE_KEY = "de.daubli.feedwatch.ptz.mode";

    private static final String PTZ_SPEED_KEY = "de.daubli.feedwatch.ptz.speed";

    public static final int PTZ_SPEED_DEFAULT = 50;

    private static final String PTZ_PAD_X_KEY = "de.daubli.feedwatch.ptz.pad.x";

    private static final String PTZ_PAD_Y_KEY = "de.daubli.feedwatch.ptz.pad.y";

    private static final String LOW_BANDWIDTH_MODE_ENABLED_KEY = "de.daubli.feedwatch.ndi.lowbandwidthmode.enabled";

    private static final String AUDIO_ENABLED_KEY = "de.daubli.feedwatch.ndi.audio.enabled";

    // followed by the source's NDI name
    private static final String NDI_AUDIO_LEVEL_KEY_PREFIX = "de.daubli.feedwatch.ndi.audio.level.";

    private static final String AUDIO_METER_MODE_KEY = "de.daubli.feedwatch.view.hud.audiometer.mode";

    private static final String AUDIO_METER_ALWAYS_SHOWN_KEY = "de.daubli.feedwatch.view.hud.audiometer.always-shown";

    private static final String AUDIO_METER_VU_REFERENCE_KEY = "de.daubli.feedwatch.view.hud.audiometer.vu-reference";

    private static final String AUDIO_METER_FLOATING_KEY = "de.daubli.feedwatch.view.hud.audiometer.floating";

    private static final String AUDIO_METER_X_KEY = "de.daubli.feedwatch.view.hud.audiometer.x";

    private static final String AUDIO_METER_Y_KEY = "de.daubli.feedwatch.view.hud.audiometer.y";

    private static final String AUDIO_METER_VERTICAL_KEY = "de.daubli.feedwatch.view.hud.audiometer.vertical";

    private static final String VIEWER_MODE_ENABLED_KEY = "de.daubli.feedwatch.view.viewermode.enabled";

    private static final String UVC_RESOLUTION_HEIGHT_KEY = "de.daubli.feedwatch.uvc.resolution.height";

    private static final String DEFAULT_SOURCE_KEY = "de.daubli.feedwatch.sources.default.key";

    private static final String DEFAULT_SOURCE_LABEL_KEY = "de.daubli.feedwatch.sources.default.label";

    public SettingsStore() {
        sharedPreferences = getAppContext().getSharedPreferences("de.daubli.feedwatch_preferences",
                Context.MODE_PRIVATE);
    }

    @Nullable
    public String getAdditionalSources() {
        if (sharedPreferences.contains(ADDITIONAL_SOURCES_KEY)) {
            String sources = sharedPreferences.getString(ADDITIONAL_SOURCES_KEY, null);
            if (sources.isEmpty()) {
                return null;
            }
            return sources;
        }

        return null;
    }

    public void setAdditionalSources(String additionalSources) {
        String additionalSourcesValue = trimAndFormatAdditionalSourcesValue(additionalSources);
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putString(ADDITIONAL_SOURCES_KEY, additionalSourcesValue);
        editor.apply();
    }

    /**
     * The additional sources as a list, one IP address per entry.
     */
    public List<String> getAdditionalSourceList() {
        List<String> sources = new ArrayList<>();
        String value = getAdditionalSources();
        if (value != null) {
            for (String source : value.split(",")) {
                if (!source.isEmpty()) {
                    sources.add(source);
                }
            }
        }
        return sources;
    }

    public void setAdditionalSourceList(List<String> sources) {
        setAdditionalSources(String.join(",", sources));
    }

    /**
     * @return the NDI Discovery Servers, comma-separated, each with an optional port, or null for none
     */
    @Nullable
    public String getDiscoveryServers() {
        String servers = sharedPreferences.getString(DISCOVERY_SERVERS_KEY, null);
        return servers == null || servers.isEmpty() ? null : servers;
    }

    public void setDiscoveryServers(@Nullable String discoveryServers) {
        String value = discoveryServers != null ? StringUtils.deleteWhitespace(discoveryServers) : "";
        sharedPreferences.edit().putString(DISCOVERY_SERVERS_KEY, value).apply();
    }

    /**
     * Whether the app registers as a receiver with the NDI Discovery Servers, where controllers see which source it
     * shows; on by default.
     */
    public boolean isReceiverAdvertisingAllowed() {
        return sharedPreferences.getBoolean(RECEIVER_ADVERTISING_KEY, true);
    }

    public void setReceiverAdvertisingAllowed(boolean allowed) {
        sharedPreferences.edit().putBoolean(RECEIVER_ADVERTISING_KEY, allowed).apply();
    }

    /**
     * Whether controllers may connect the advertised receiver to another source or disconnect it; on by default.
     * Only applies while the receiver is advertised.
     */
    public boolean isReceiverControlAllowed() {
        return sharedPreferences.getBoolean(RECEIVER_CONTROL_KEY, true);
    }

    public void setReceiverControlAllowed(boolean allowed) {
        sharedPreferences.edit().putBoolean(RECEIVER_CONTROL_KEY, allowed).apply();
    }

    private String trimAndFormatAdditionalSourcesValue(String additionalSources) {
        return StringUtils.deleteWhitespace(additionalSources);
    }

    public boolean isFramingHelperOverlayEnabled() {
        if (sharedPreferences.contains(FRAMING_HELPER_ENABLED_KEY)) {
            return sharedPreferences.getBoolean(FRAMING_HELPER_ENABLED_KEY, false);
        }
        return false;
    }

    public void setFramingHelperOverlayEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(FRAMING_HELPER_ENABLED_KEY, enabled);
        editor.apply();
    }

    /**
     * Composition grid of the framing helper, the rule of thirds by default.
     */
    public FramingGrid getFramingGrid() {
        return getEnum(FRAMING_GRID_KEY, FramingGrid.class, FramingGrid.THIRDS);
    }

    public void setFramingGrid(FramingGrid grid) {
        putEnum(FRAMING_GRID_KEY, grid);
    }

    public FrameLines getFrameLines() {
        return getEnum(FRAME_LINES_KEY, FrameLines.class, FrameLines.NONE);
    }

    public void setFrameLines(FrameLines frameLines) {
        putEnum(FRAME_LINES_KEY, frameLines);
    }

    public SafeArea getSafeArea() {
        return getEnum(SAFE_AREA_KEY, SafeArea.class, SafeArea.NONE);
    }

    public void setSafeArea(SafeArea safeArea) {
        putEnum(SAFE_AREA_KEY, safeArea);
    }

    public GuideColor getGuideColor() {
        return getEnum(GUIDE_COLOR_KEY, GuideColor.class, GuideColor.WHITE);
    }

    public void setGuideColor(GuideColor color) {
        putEnum(GUIDE_COLOR_KEY, color);
    }

    private <E extends Enum<E>> E getEnum(String key, Class<E> type, E defaultValue) {
        String name = sharedPreferences.getString(key, null);
        if (name != null) {
            try {
                return Enum.valueOf(type, name);
            } catch (IllegalArgumentException e) {
                // a value from a newer version, fall back to the default
            }
        }
        return defaultValue;
    }

    private void putEnum(String key, Enum<?> value) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putString(key, value.name());
        editor.apply();
    }

    public boolean isFocusAssistEnabled() {
        if (sharedPreferences.contains(FOCUS_ASSIST_ENABLED_KEY)) {
            return sharedPreferences.getBoolean(FOCUS_ASSIST_ENABLED_KEY, false);
        }
        return false;
    }

    public void setFocusAssistEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(FOCUS_ASSIST_ENABLED_KEY, enabled);
        editor.apply();
    }

    /**
     * Color of the focus peaking edges, red by default.
     */
    public FocusPeakingColor getFocusPeakingColor() {
        String name = sharedPreferences.getString(FOCUS_PEAKING_COLOR_KEY, null);
        if (name != null) {
            try {
                return FocusPeakingColor.valueOf(name);
            } catch (IllegalArgumentException e) {
                // a color from a newer version, fall back to the default
            }
        }
        return FocusPeakingColor.RED;
    }

    public void setFocusPeakingColor(FocusPeakingColor color) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putString(FOCUS_PEAKING_COLOR_KEY, color.name());
        editor.apply();
    }

    /**
     * How soft an edge may be to still be marked by focus peaking, in percent.
     */
    public int getFocusPeakingSensitivity() {
        return sharedPreferences.getInt(FOCUS_PEAKING_SENSITIVITY_KEY, FocusAssistOverlay.DEFAULT_SENSITIVITY);
    }

    public void setFocusPeakingSensitivity(int percent) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putInt(FOCUS_PEAKING_SENSITIVITY_KEY, percent);
        editor.apply();
    }

    /**
     * Whether focus peaking shows the video in gray behind the edges, off by default.
     */
    public boolean isFocusPeakingMono() {
        return sharedPreferences.getBoolean(FOCUS_PEAKING_MONO_KEY, false);
    }

    public void setFocusPeakingMono(boolean mono) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(FOCUS_PEAKING_MONO_KEY, mono);
        editor.apply();
    }

    public boolean isZebraEnabled() {
        if (sharedPreferences.contains(ZEBRA_ENABLED_KEY)) {
            return sharedPreferences.getBoolean(ZEBRA_ENABLED_KEY, false);
        }
        return false;
    }

    public void setZebraEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(ZEBRA_ENABLED_KEY, enabled);
        editor.apply();
    }

    /**
     * Brightness from which zebra stripes are shown, in percent (IRE).
     */
    public int getZebraThreshold() {
        return sharedPreferences.getInt(ZEBRA_THRESHOLD_KEY, Math.round(ZebraOverlay.DEFAULT_THRESHOLD_IRE));
    }

    public void setZebraThreshold(int percent) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putInt(ZEBRA_THRESHOLD_KEY, percent);
        editor.apply();
    }

    public boolean isWaveformEnabled() {
        return sharedPreferences.getBoolean(WAVEFORM_ENABLED_KEY, false);
    }

    public void setWaveformEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(WAVEFORM_ENABLED_KEY, enabled);
        editor.apply();
    }

    /**
     * What the waveform monitor plots, luma by default.
     */
    public WaveformMode getWaveformMode() {
        return getEnum(WAVEFORM_MODE_KEY, WaveformMode.class, WaveformMode.LUMA);
    }

    public void setWaveformMode(WaveformMode mode) {
        putEnum(WAVEFORM_MODE_KEY, mode);
    }

    /**
     * Horizontal place of the waveform monitor in the free space of the screen, 0 is the left edge.
     */
    public float getWaveformX() {
        return sharedPreferences.getFloat(WAVEFORM_X_KEY, WaveformMonitorView.DEFAULT_X_FRACTION);
    }

    /**
     * Vertical place of the waveform monitor in the free space of the screen, 0 is the top edge.
     */
    public float getWaveformY() {
        return sharedPreferences.getFloat(WAVEFORM_Y_KEY, WaveformMonitorView.DEFAULT_Y_FRACTION);
    }

    public float getWaveformWidthDp() {
        return sharedPreferences.getFloat(WAVEFORM_WIDTH_KEY, WaveformMonitorView.DEFAULT_WIDTH_DP);
    }

    public void setWaveformPlacement(float x, float y, float widthDp) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putFloat(WAVEFORM_X_KEY, x);
        editor.putFloat(WAVEFORM_Y_KEY, y);
        editor.putFloat(WAVEFORM_WIDTH_KEY, widthDp);
        editor.apply();
    }

    public boolean isVectorscopeEnabled() {
        return sharedPreferences.getBoolean(VECTORSCOPE_ENABLED_KEY, false);
    }

    public void setVectorscopeEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(VECTORSCOPE_ENABLED_KEY, enabled);
        editor.apply();
    }

    /**
     * How the vectorscope draws its trace, in color by default.
     */
    public VectorscopeMode getVectorscopeMode() {
        return getEnum(VECTORSCOPE_MODE_KEY, VectorscopeMode.class, VectorscopeMode.COLOR);
    }

    public void setVectorscopeMode(VectorscopeMode mode) {
        putEnum(VECTORSCOPE_MODE_KEY, mode);
    }

    public VectorscopeZoom getVectorscopeZoom() {
        return getEnum(VECTORSCOPE_ZOOM_KEY, VectorscopeZoom.class, VectorscopeZoom.NORMAL);
    }

    public void setVectorscopeZoom(VectorscopeZoom zoom) {
        putEnum(VECTORSCOPE_ZOOM_KEY, zoom);
    }

    /**
     * Horizontal place of the vectorscope in the free space of the screen, 0 is the left edge.
     */
    public float getVectorscopeX() {
        return sharedPreferences.getFloat(VECTORSCOPE_X_KEY, VectorscopeView.DEFAULT_X_FRACTION);
    }

    /**
     * Vertical place of the vectorscope in the free space of the screen, 0 is the top edge.
     */
    public float getVectorscopeY() {
        return sharedPreferences.getFloat(VECTORSCOPE_Y_KEY, VectorscopeView.DEFAULT_Y_FRACTION);
    }

    public float getVectorscopeWidthDp() {
        return sharedPreferences.getFloat(VECTORSCOPE_WIDTH_KEY, VectorscopeView.DEFAULT_WIDTH_DP);
    }

    public void setVectorscopePlacement(float x, float y, float widthDp) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putFloat(VECTORSCOPE_X_KEY, x);
        editor.putFloat(VECTORSCOPE_Y_KEY, y);
        editor.putFloat(VECTORSCOPE_WIDTH_KEY, widthDp);
        editor.apply();
    }

    public boolean isLowBandwidthModeEnabled() {
        if (sharedPreferences.contains(LOW_BANDWIDTH_MODE_ENABLED_KEY)) {
            return sharedPreferences.getBoolean(LOW_BANDWIDTH_MODE_ENABLED_KEY, false);
        }
        return false;
    }

    public void setLowBandwidthModeEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(LOW_BANDWIDTH_MODE_ENABLED_KEY, enabled);
        editor.apply();
    }

    public boolean isTallyEnabled() {
        if (sharedPreferences.contains(TALLY_ENABLED_KEY)) {
            return sharedPreferences.getBoolean(TALLY_ENABLED_KEY, false);
        }
        return false;
    }

    public void setTallyEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(TALLY_ENABLED_KEY, enabled);
        editor.apply();
    }

    /**
     * Audio playback for NDI sources, on by default. Without audio, video is shown with the lowest latency instead
     * of waiting for its audio.
     */
    public boolean isAudioEnabled() {
        return sharedPreferences.getBoolean(AUDIO_ENABLED_KEY, true);
    }

    public void setAudioEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(AUDIO_ENABLED_KEY, enabled);
        editor.apply();
    }

    /**
     * How loud the audio of an NDI source is played. Kept per source, since it depends on the sender. +20 dB for a
     * source not set yet: NDI's 1.0 at full scale, as before there was a choice.
     */
    public NdiAudioLevel getNdiAudioLevel(String sourceName) {
        return getEnum(NDI_AUDIO_LEVEL_KEY_PREFIX + sourceName, NdiAudioLevel.class, NdiAudioLevel.PLUS_20_DB);
    }

    public void setNdiAudioLevel(String sourceName, NdiAudioLevel level) {
        putEnum(NDI_AUDIO_LEVEL_KEY_PREFIX + sourceName, level);
    }

    /**
     * What the audio meter shows, peaks in dBFS by default.
     */
    public AudioMeterMode getAudioMeterMode() {
        return getEnum(AUDIO_METER_MODE_KEY, AudioMeterMode.class, AudioMeterMode.PEAK);
    }

    public void setAudioMeterMode(AudioMeterMode mode) {
        putEnum(AUDIO_METER_MODE_KEY, mode);
    }

    /**
     * Whether the audio meter stays on screen when the controls hide, off by default.
     */
    public boolean isAudioMeterAlwaysShown() {
        return sharedPreferences.getBoolean(AUDIO_METER_ALWAYS_SHOWN_KEY, false);
    }

    public void setAudioMeterAlwaysShown(boolean alwaysShown) {
        sharedPreferences.edit().putBoolean(AUDIO_METER_ALWAYS_SHOWN_KEY, alwaysShown).apply();
    }

    /**
     * The level in dBFS that the VU meter shows as 0 VU, a negative number.
     */
    public int getAudioMeterVuReference() {
        return sharedPreferences.getInt(AUDIO_METER_VU_REFERENCE_KEY, AudioMeterView.DEFAULT_VU_REFERENCE_DBFS);
    }

    public void setAudioMeterVuReference(int dbfs) {
        sharedPreferences.edit().putInt(AUDIO_METER_VU_REFERENCE_KEY, dbfs).apply();
    }

    /**
     * Whether the audio meter floats over the picture rather than sitting on the HUD's bar, on the bar by default.
     */
    public boolean isAudioMeterFloating() {
        return sharedPreferences.getBoolean(AUDIO_METER_FLOATING_KEY, false);
    }

    public void setAudioMeterFloating(boolean floating) {
        sharedPreferences.edit().putBoolean(AUDIO_METER_FLOATING_KEY, floating).apply();
    }

    /**
     * Where the floating audio meter is, as a fraction of the free width: 0 at the left edge, 1 at the right one.
     */
    public float getAudioMeterX() {
        return sharedPreferences.getFloat(AUDIO_METER_X_KEY, AudioMeterView.DEFAULT_X_FRACTION);
    }

    /**
     * Where the floating audio meter is, as a fraction of the free height: 0 at the top edge, 1 at the bottom one.
     */
    public float getAudioMeterY() {
        return sharedPreferences.getFloat(AUDIO_METER_Y_KEY, AudioMeterView.DEFAULT_Y_FRACTION);
    }

    public void setAudioMeterPlacement(float x, float y) {
        sharedPreferences.edit().putFloat(AUDIO_METER_X_KEY, x).putFloat(AUDIO_METER_Y_KEY, y).apply();
    }

    /**
     * Whether the floating audio meter stands upright, it lies by default.
     */
    public boolean isAudioMeterVertical() {
        return sharedPreferences.getBoolean(AUDIO_METER_VERTICAL_KEY, false);
    }

    public void setAudioMeterVertical(boolean vertical) {
        sharedPreferences.edit().putBoolean(AUDIO_METER_VERTICAL_KEY, vertical).apply();
    }

    /**
     * Shows only the picture while streaming: monitoring tools, overlays and stream info are hidden, only the close
     * and audio buttons remain. On by default on a TV, which shows the feed rather than being used to set up the shot.
     */
    public boolean isViewerModeEnabled() {
        return sharedPreferences.getBoolean(VIEWER_MODE_ENABLED_KEY, isTv());
    }

    public static boolean isTv() {
        return getAppContext().getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK);
    }

    public void setViewerModeEnabled(boolean enabled) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putBoolean(VIEWER_MODE_ENABLED_KEY, enabled);
        editor.apply();
    }

    /**
     * Preferred frame height of a UVC source, 720 by default. The capture falls back to the closest
     * height the device actually offers.
     */
    public int getUvcResolutionHeight() {
        return sharedPreferences.getInt(UVC_RESOLUTION_HEIGHT_KEY, 720);
    }

    public void setUvcResolutionHeight(int height) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putInt(UVC_RESOLUTION_HEIGHT_KEY, height);
        editor.apply();
    }

    /**
     * Stable key of the source that is opened automatically once per app start, or null if there is none.
     */
    @Nullable
    public String getDefaultSourceKey() {
        return sharedPreferences.getString(DEFAULT_SOURCE_KEY, null);
    }

    /**
     * Name of the default source, so it can be shown while the source is unavailable.
     */
    @Nullable
    public String getDefaultSourceLabel() {
        return sharedPreferences.getString(DEFAULT_SOURCE_LABEL_KEY, null);
    }

    public void setDefaultSource(String key, String label) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putString(DEFAULT_SOURCE_KEY, key);
        editor.putString(DEFAULT_SOURCE_LABEL_KEY, label);
        editor.apply();
    }

    public void clearDefaultSource() {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.remove(DEFAULT_SOURCE_KEY);
        editor.remove(DEFAULT_SOURCE_LABEL_KEY);
        editor.apply();
    }

    /**
     * @return how the camera is steered; always {@link PtzMode#PAD} on a TV, whose remote steers with the pad
     */
    public PtzMode getPtzMode() {
        if (isTv()) {
            return PtzMode.PAD;
        }
        String name = sharedPreferences.getString(PTZ_MODE_KEY, null);
        if (name != null) {
            try {
                return PtzMode.valueOf(name);
            } catch (IllegalArgumentException e) {
                // a mode from a newer version, fall back to the default
            }
        }
        return PtzMode.PAD;
    }

    public void setPtzMode(PtzMode mode) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putString(PTZ_MODE_KEY, mode.name());
        editor.apply();
    }

    /**
     * @return the top speed of camera moves in percent
     */
    public int getPtzSpeed() {
        return sharedPreferences.getInt(PTZ_SPEED_KEY, PTZ_SPEED_DEFAULT);
    }

    public void setPtzSpeed(int percent) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putInt(PTZ_SPEED_KEY, percent);
        editor.apply();
    }

    /**
     * Horizontal place of the PTZ buttons in the free space of the screen, 0 is the left edge.
     */
    public float getPtzPadX() {
        return sharedPreferences.getFloat(PTZ_PAD_X_KEY, PtzPadView.DEFAULT_X_FRACTION);
    }

    /**
     * Vertical place of the PTZ buttons in the free space of the screen, 0 is the top edge.
     */
    public float getPtzPadY() {
        return sharedPreferences.getFloat(PTZ_PAD_Y_KEY, PtzPadView.DEFAULT_Y_FRACTION);
    }

    public void setPtzPadPlacement(float x, float y) {
        SharedPreferences.Editor editor = sharedPreferences.edit();
        editor.putFloat(PTZ_PAD_X_KEY, x);
        editor.putFloat(PTZ_PAD_Y_KEY, y);
        editor.apply();
    }
}
