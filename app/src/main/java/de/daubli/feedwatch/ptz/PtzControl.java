package de.daubli.feedwatch.ptz;

/**
 * Steers a PTZ camera. Each movement goes on at the given speed until it is set to 0. Called on the main thread.
 */
public interface PtzControl {

    /**
     * @param panSpeed  -1 (left) to 1 (right)
     * @param tiltSpeed -1 (down) to 1 (up)
     */
    void panTilt(float panSpeed, float tiltSpeed);

    /**
     * @param speed -1 (out) to 1 (in)
     */
    void zoom(float speed);

    /**
     * @param speed -1 (further away) to 1 (closer)
     */
    void focus(float speed);

    void autoFocus();

    /**
     * Stops every movement.
     */
    default void stop() {
        panTilt(0, 0);
        zoom(0);
        focus(0);
    }
}
