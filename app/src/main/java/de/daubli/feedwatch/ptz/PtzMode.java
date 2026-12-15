package de.daubli.feedwatch.ptz;

import androidx.annotation.StringRes;
import de.daubli.feedwatch.R;

/**
 * How the camera is steered while PTZ control is on.
 */
public enum PtzMode {

    /** Arrow buttons for pan and tilt, plus zoom and focus. */
    PAD(R.string.ptz_mode_pad),

    /** Dragging on the picture pans and tilts, pinching zooms. */
    GESTURES(R.string.ptz_mode_gestures);

    @StringRes
    private final int label;

    PtzMode(@StringRes int label) {
        this.label = label;
    }

    @StringRes
    public int getLabel() {
        return label;
    }
}
