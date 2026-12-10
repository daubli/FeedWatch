package de.daubli.feedwatch.view.hud;

import androidx.annotation.StringRes;
import de.daubli.feedwatch.R;

/**
 * What the audio meter in the stream HUD shows.
 */
public enum AudioMeterMode {

    /**
     * No meter.
     */
    OFF(R.string.audio_meter_off),

    /**
     * Sample peaks in dBFS with peak hold, for headroom and clipping.
     */
    PEAK(R.string.audio_meter_peak),

    /**
     * The average level with the slow needle of a VU meter, for loudness, 0 VU at the chosen reference level.
     */
    VU(R.string.audio_meter_vu);

    @StringRes
    private final int label;

    AudioMeterMode(@StringRes int label) {
        this.label = label;
    }

    @StringRes
    public int getLabel() {
        return label;
    }
}
