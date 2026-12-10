package de.daubli.feedwatch.ndi;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class NdiAudioLevelTest {

    @Test
    public void eachLevelPlaysNdisReferenceAtItsDbBelowFullScale() {
        // NDI's 1.0 comes out at full scale, -10, -14, -18 and -20 dBFS
        assertEquals(1.0f, NdiAudioLevel.PLUS_20_DB.getGain(), 1e-6f);
        assertEquals(0.3162f, NdiAudioLevel.PLUS_10_DB.getGain(), 1e-4f);
        assertEquals(0.1995f, NdiAudioLevel.EBU.getGain(), 1e-4f);
        assertEquals(0.1259f, NdiAudioLevel.EBU_R68.getGain(), 1e-4f);
        assertEquals(0.1f, NdiAudioLevel.SMPTE.getGain(), 1e-6f);
    }
}
