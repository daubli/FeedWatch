package de.daubli.feedwatch.view;

import android.graphics.Point;
import android.os.Build;
import android.view.RoundedCorner;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Since Android 15 apps targeting API 35 are drawn behind the system bars and into the display cutout. These pad a
 * screen's root view so it stays where older versions put it.
 */
public final class SystemInsets {

    private SystemInsets() {
    }

    /**
     * Keeps a screen with a toolbar clear of the status bar, the navigation bar and the keyboard.
     */
    public static void padForSystemBars(View root) {
        pad(root, WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout()
                | WindowInsetsCompat.Type.ime());
    }

    /**
     * Keeps a fullscreen screen out of the display cutout; the hidden bars only show on top of it when swiped in.
     */
    public static void padForDisplayCutout(View root) {
        pad(root, WindowInsetsCompat.Type.displayCutout());
    }

    /**
     * How far a round view in the top right of the window has to stay from the window's right edge so the display's
     * rounded corner does not cut it off.
     *
     * @param top how far the view's top is below the window's top
     * @param size the view's diameter
     * @return the distance in pixels, 0 before Android 12 or on a display with square corners
     */
    public static int topRightCornerClearance(View view, WindowInsetsCompat insets, int top, int size) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return 0;
        }
        WindowInsets platformInsets = insets.toWindowInsets();
        RoundedCorner corner = platformInsets != null
                ? platformInsets.getRoundedCorner(RoundedCorner.POSITION_TOP_RIGHT) : null;
        if (corner == null) {
            return 0;
        }
        Point center = corner.getCenter();
        double viewRadius = size / 2.0;
        // the view fits when its center lies within the corner's curve brought in by its own radius
        double innerRadius = corner.getRadius() - viewRadius;
        double above = center.y - (top + viewRadius);
        if (above <= 0) {
            // below the curve
            return 0;
        }
        double centerRight = center.x;
        if (innerRadius > above) {
            centerRight += Math.sqrt(innerRadius * innerRadius - above * above);
        }
        int windowWidth = view.getContext().getSystemService(WindowManager.class).getCurrentWindowMetrics()
                .getBounds().width();
        return Math.max(0, (int) Math.ceil(windowWidth - centerRight - viewRadius));
    }

    private static void pad(View root, int types) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            // the window still keeps the content clear of bars and cutout
            return;
        }
        int left = root.getPaddingLeft();
        int top = root.getPaddingTop();
        int right = root.getPaddingRight();
        int bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, windowInsets) -> {
            Insets insets = windowInsets.getInsets(types);
            view.setPadding(left + insets.left, top + insets.top, right + insets.right, bottom + insets.bottom);
            return windowInsets;
        });
    }
}
