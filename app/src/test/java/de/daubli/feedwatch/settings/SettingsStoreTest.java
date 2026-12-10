package de.daubli.feedwatch.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import androidx.test.core.app.ApplicationProvider;
import de.daubli.feedwatch.ndi.NdiAudioLevel;
import de.daubli.feedwatch.view.overlays.focusassist.FocusPeakingColor;
import de.daubli.feedwatch.view.overlays.framehelper.FrameLines;
import de.daubli.feedwatch.view.overlays.framehelper.FramingGrid;
import de.daubli.feedwatch.view.overlays.framehelper.GuideColor;
import de.daubli.feedwatch.view.overlays.framehelper.SafeArea;
import de.daubli.feedwatch.view.overlays.vectorscope.VectorscopeMode;
import de.daubli.feedwatch.view.overlays.vectorscope.VectorscopeView;
import de.daubli.feedwatch.view.overlays.vectorscope.VectorscopeZoom;
import de.daubli.feedwatch.view.overlays.waveform.WaveformMode;
import de.daubli.feedwatch.view.overlays.waveform.WaveformMonitorView;

@RunWith(RobolectricTestRunner.class)
public class SettingsStoreTest {

    private final SettingsStore store = new SettingsStore();

    @Test
    public void defaultsOfAFreshInstall() {
        assertNull(store.getAdditionalSources());
        assertTrue(store.getAdditionalSourceList().isEmpty());
        assertNull(store.getDiscoveryServers());
        assertTrue(store.isReceiverAdvertisingAllowed());
        assertTrue(store.isReceiverControlAllowed());

        assertFalse(store.isFramingHelperOverlayEnabled());
        assertEquals(FramingGrid.THIRDS, store.getFramingGrid());
        assertEquals(FrameLines.NONE, store.getFrameLines());
        assertEquals(SafeArea.NONE, store.getSafeArea());
        assertEquals(GuideColor.WHITE, store.getGuideColor());

        assertFalse(store.isFocusAssistEnabled());
        assertEquals(FocusPeakingColor.RED, store.getFocusPeakingColor());
        assertEquals(50, store.getFocusPeakingSensitivity());
        assertFalse(store.isFocusPeakingMono());
        assertFalse(store.isZebraEnabled());
        assertEquals(95, store.getZebraThreshold());
        assertEquals(NdiAudioLevel.PLUS_20_DB, store.getNdiAudioLevel("STUDIO (Avid)"));

        assertFalse(store.isWaveformEnabled());
        assertEquals(WaveformMode.LUMA, store.getWaveformMode());
        assertEquals(WaveformMonitorView.DEFAULT_X_FRACTION, store.getWaveformX(), 0f);
        assertEquals(WaveformMonitorView.DEFAULT_Y_FRACTION, store.getWaveformY(), 0f);
        assertEquals(WaveformMonitorView.DEFAULT_WIDTH_DP, store.getWaveformWidthDp(), 0f);

        assertFalse(store.isVectorscopeEnabled());
        assertEquals(VectorscopeMode.COLOR, store.getVectorscopeMode());
        assertEquals(VectorscopeZoom.NORMAL, store.getVectorscopeZoom());
        assertEquals(VectorscopeView.DEFAULT_X_FRACTION, store.getVectorscopeX(), 0f);
        assertEquals(VectorscopeView.DEFAULT_Y_FRACTION, store.getVectorscopeY(), 0f);
        assertEquals(VectorscopeView.DEFAULT_WIDTH_DP, store.getVectorscopeWidthDp(), 0f);

        assertFalse(store.isTallyEnabled());
        assertFalse(store.isLowBandwidthModeEnabled());
        assertTrue(store.isAudioEnabled());
        assertFalse(store.isViewerModeEnabled());
        assertNull(store.getDefaultSourceKey());
        assertNull(store.getDefaultSourceLabel());
    }

    @Test
    public void viewerModeIsOnByDefaultOnATv() {
        Context context = ApplicationProvider.getApplicationContext();
        shadowOf(context.getPackageManager()).setSystemFeature(PackageManager.FEATURE_LEANBACK, true);

        assertTrue(store.isViewerModeEnabled());

        // turned off in the settings, it stays off
        store.setViewerModeEnabled(false);
        assertFalse(store.isViewerModeEnabled());
    }

    @Test
    public void additionalSourcesDropWhitespace() {
        store.setAdditionalSources(" 192.168.1.10 , 10.0.0.2\n");

        assertEquals("192.168.1.10,10.0.0.2", store.getAdditionalSources());
        assertEquals(Arrays.asList("192.168.1.10", "10.0.0.2"), store.getAdditionalSourceList());
    }

    @Test
    public void additionalSourceListSkipsEmptyEntries() {
        store.setAdditionalSources(",192.168.1.10,,10.0.0.2,");

        assertEquals(Arrays.asList("192.168.1.10", "10.0.0.2"), store.getAdditionalSourceList());
    }

    @Test
    public void additionalSourceListRoundTrip() {
        store.setAdditionalSourceList(Arrays.asList("192.168.1.10", "10.0.0.2"));

        assertEquals("192.168.1.10,10.0.0.2", store.getAdditionalSources());
        assertEquals(Arrays.asList("192.168.1.10", "10.0.0.2"), new SettingsStore().getAdditionalSourceList());
    }

    @Test
    public void emptyAdditionalSourcesAreNone() {
        store.setAdditionalSourceList(Arrays.asList("192.168.1.10"));
        store.setAdditionalSourceList(Collections.emptyList());

        assertNull(store.getAdditionalSources());
        assertTrue(store.getAdditionalSourceList().isEmpty());
    }

    @Test
    public void switchesAreStored() {
        store.setFramingHelperOverlayEnabled(true);
        store.setFocusAssistEnabled(true);
        store.setFocusPeakingMono(true);
        store.setZebraEnabled(true);
        store.setWaveformEnabled(true);
        store.setVectorscopeEnabled(true);
        store.setTallyEnabled(true);
        store.setLowBandwidthModeEnabled(true);
        store.setAudioEnabled(false);
        store.setViewerModeEnabled(true);
        store.setReceiverAdvertisingAllowed(false);
        store.setReceiverControlAllowed(false);

        SettingsStore reloaded = new SettingsStore();
        assertFalse(reloaded.isReceiverAdvertisingAllowed());
        assertFalse(reloaded.isReceiverControlAllowed());
        assertTrue(reloaded.isFramingHelperOverlayEnabled());
        assertTrue(reloaded.isFocusAssistEnabled());
        assertTrue(reloaded.isFocusPeakingMono());
        assertTrue(reloaded.isZebraEnabled());
        assertTrue(reloaded.isWaveformEnabled());
        assertTrue(reloaded.isVectorscopeEnabled());
        assertTrue(reloaded.isTallyEnabled());
        assertTrue(reloaded.isLowBandwidthModeEnabled());
        assertFalse(reloaded.isAudioEnabled());
        assertTrue(reloaded.isViewerModeEnabled());
    }

    @Test
    public void choicesAreStored() {
        store.setFramingGrid(FramingGrid.CENTER);
        store.setFrameLines(FrameLines.SCOPE);
        store.setSafeArea(SafeArea.TITLE);
        store.setGuideColor(GuideColor.YELLOW);
        store.setFocusPeakingColor(FocusPeakingColor.GREEN);
        store.setFocusPeakingSensitivity(80);
        store.setZebraThreshold(70);
        store.setWaveformMode(WaveformMode.RGB);
        store.setVectorscopeMode(VectorscopeMode.WHITE);
        store.setVectorscopeZoom(VectorscopeZoom.DOUBLE);

        SettingsStore reloaded = new SettingsStore();
        assertEquals(FramingGrid.CENTER, reloaded.getFramingGrid());
        assertEquals(FrameLines.SCOPE, reloaded.getFrameLines());
        assertEquals(SafeArea.TITLE, reloaded.getSafeArea());
        assertEquals(GuideColor.YELLOW, reloaded.getGuideColor());
        assertEquals(FocusPeakingColor.GREEN, reloaded.getFocusPeakingColor());
        assertEquals(80, reloaded.getFocusPeakingSensitivity());
        assertEquals(70, reloaded.getZebraThreshold());
        assertEquals(WaveformMode.RGB, reloaded.getWaveformMode());
        assertEquals(VectorscopeMode.WHITE, reloaded.getVectorscopeMode());
        assertEquals(VectorscopeZoom.DOUBLE, reloaded.getVectorscopeZoom());
    }

    @Test
    public void ndiAudioLevelIsKeptPerSource() {
        store.setNdiAudioLevel("STUDIO (Avid)", NdiAudioLevel.SMPTE);
        store.setNdiAudioLevel("STUDIO (Camera)", NdiAudioLevel.EBU);

        SettingsStore reloaded = new SettingsStore();
        assertEquals(NdiAudioLevel.SMPTE, reloaded.getNdiAudioLevel("STUDIO (Avid)"));
        assertEquals(NdiAudioLevel.EBU, reloaded.getNdiAudioLevel("STUDIO (Camera)"));
        assertEquals(NdiAudioLevel.PLUS_20_DB, reloaded.getNdiAudioLevel("MACBOOK (macOS AV Output)"));
    }

    @Test
    public void scopePlacementsAreStoredSeparately() {
        store.setWaveformPlacement(0.1f, 0.2f, 300f);
        store.setVectorscopePlacement(0.7f, 0.8f, 180f);

        SettingsStore reloaded = new SettingsStore();
        assertEquals(0.1f, reloaded.getWaveformX(), 0f);
        assertEquals(0.2f, reloaded.getWaveformY(), 0f);
        assertEquals(300f, reloaded.getWaveformWidthDp(), 0f);
        assertEquals(0.7f, reloaded.getVectorscopeX(), 0f);
        assertEquals(0.8f, reloaded.getVectorscopeY(), 0f);
        assertEquals(180f, reloaded.getVectorscopeWidthDp(), 0f);
    }

    @Test
    public void unknownChoicesFallBackToTheirDefault() {
        // values a newer version of the app could have written
        preferences().edit()
                .putString("de.daubli.feedwatch.view.overlays.framing-helper.grid", "GOLDEN_RATIO")
                .putString("de.daubli.feedwatch.view.overlays.framing-helper.frame-lines", "CINEMA")
                .putString("de.daubli.feedwatch.view.overlays.focusassist.color", "MAGENTA")
                .putString("de.daubli.feedwatch.view.overlays.waveform.mode", "PARADE")
                .putString("de.daubli.feedwatch.view.overlays.vectorscope.zoom", "QUADRUPLE")
                .putString("de.daubli.feedwatch.ndi.audio.level.STUDIO (Avid)", "PLUS_30_DB")
                .commit();

        assertEquals(FramingGrid.THIRDS, store.getFramingGrid());
        assertEquals(FrameLines.NONE, store.getFrameLines());
        assertEquals(FocusPeakingColor.RED, store.getFocusPeakingColor());
        assertEquals(WaveformMode.LUMA, store.getWaveformMode());
        assertEquals(VectorscopeZoom.NORMAL, store.getVectorscopeZoom());
        assertEquals(NdiAudioLevel.PLUS_20_DB, store.getNdiAudioLevel("STUDIO (Avid)"));
    }

    @Test
    public void settingsOfEarlierVersionsAreRead() {
        // the keys are persisted on the devices, renaming one would lose the setting on update
        preferences().edit()
                .putString("de.daubli.feedwatch.additionalsources", "192.168.1.10")
                .putBoolean("de.daubli.feedwatch.view.overlays.framing-helper.enabled", true)
                .putBoolean("de.daubli.feedwatch.view.overlays.focusassist.enabled", true)
                .putBoolean("de.daubli.feedwatch.view.overlays.zebra.enabled", true)
                .putInt("de.daubli.feedwatch.view.overlays.zebra.threshold", 80)
                .putBoolean("de.daubli.feedwatch.view.overlays.tally.enabled", true)
                .putBoolean("de.daubli.feedwatch.ndi.lowbandwidthmode.enabled", true)
                .putString("de.daubli.feedwatch.sources.default.key", "ndi:STUDIO (Cam 1)")
                .commit();

        assertEquals("192.168.1.10", store.getAdditionalSources());
        assertTrue(store.isFramingHelperOverlayEnabled());
        assertTrue(store.isFocusAssistEnabled());
        assertTrue(store.isZebraEnabled());
        assertEquals(80, store.getZebraThreshold());
        assertTrue(store.isTallyEnabled());
        assertTrue(store.isLowBandwidthModeEnabled());
        assertEquals("ndi:STUDIO (Cam 1)", store.getDefaultSourceKey());
    }

    @Test
    public void defaultSourceCanBeSetAndCleared() {
        store.setDefaultSource("uvc:1133:2085", "HD Pro Webcam C920");

        assertEquals("uvc:1133:2085", store.getDefaultSourceKey());
        assertEquals("HD Pro Webcam C920", store.getDefaultSourceLabel());

        store.clearDefaultSource();

        assertNull(store.getDefaultSourceKey());
        assertNull(store.getDefaultSourceLabel());
    }

    private static SharedPreferences preferences() {
        return ApplicationProvider.getApplicationContext()
                .getSharedPreferences("de.daubli.feedwatch_preferences", Context.MODE_PRIVATE);
    }

    @Test
    public void storesTheDiscoveryServersWithoutBlanks() {
        store.setDiscoveryServers(" 192.168.1.10, ndi-server:5960 ");
        assertEquals("192.168.1.10,ndi-server:5960", store.getDiscoveryServers());
    }

    @Test
    public void clearsTheDiscoveryServers() {
        store.setDiscoveryServers("192.168.1.10");
        store.setDiscoveryServers("");
        assertNull(store.getDiscoveryServers());

        store.setDiscoveryServers("192.168.1.10");
        store.setDiscoveryServers(null);
        assertNull(store.getDiscoveryServers());
    }
}
