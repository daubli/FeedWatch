package de.daubli.feedwatch.ndi;

import androidx.annotation.StringRes;
import de.daubli.feedwatch.R;

/**
 * How loud NDI audio is played. NDI puts its reference level (+4 dBu) at 1.0 in its floating-point samples, but
 * senders differ in which of their own levels they put there: NDI's own audio driver and much other software their
 * full scale, Avid Media Composer, TriCaster and hardware converters their -20 dBFS (SMPTE), -18 dBFS (EBU R68) or
 * -14 dBFS (EBU). The stream does not say which, so the user picks the level that matches the sender. As in NDI
 * Studio Monitor, each level counts the dB above SMPTE: with +20 dB, 1.0 is played at full scale, with 0 dB (SMPTE)
 * at -20 dBFS. +2 dB (EBU R68) is not in Studio Monitor; it matches Avid's -18 dB setting.
 */
public enum NdiAudioLevel {

    PLUS_20_DB(20, R.string.ndi_audio_level_plus_20),
    PLUS_10_DB(10, R.string.ndi_audio_level_plus_10),
    EBU(6, R.string.ndi_audio_level_ebu),
    EBU_R68(2, R.string.ndi_audio_level_ebu_r68),
    SMPTE(0, R.string.ndi_audio_level_smpte);

    private final int db;

    @StringRes
    private final int label;

    NdiAudioLevel(int db, @StringRes int label) {
        this.db = db;
        this.label = label;
    }

    /**
     * @return the factor NDI's samples are multiplied by to play them at this level, 1.0 at +20 dB
     */
    public float getGain() {
        return (float) Math.pow(10, (db - 20) / 20.0);
    }

    @StringRes
    public int getLabel() {
        return label;
    }
}
