package io.github.aiexile.flykit;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.view.RoundedCorner;

/** Logical bottom corners of the display used by both gesture channels and the previews. */
public record CornerRadii(float left, float right) {
    public static CornerRadii read(Context context) {
        try {
            Display display = context.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
            float density = context.getResources().getDisplayMetrics().density;
            return new CornerRadii(radius(display, RoundedCorner.POSITION_BOTTOM_LEFT, density),
                    radius(display, RoundedCorner.POSITION_BOTTOM_RIGHT, density));
        } catch (RuntimeException unavailable) {
            return new CornerRadii(Swipe.DEFAULT_CORNER, Swipe.DEFAULT_CORNER);
        }
    }

    private static float radius(Display display, int position, float density) {
        RoundedCorner corner = display.getRoundedCorner(position);
        return corner == null ? Swipe.DEFAULT_CORNER : Swipe.cornerRadius(corner.getRadius() / density);
    }

    public float forSide(boolean isLeft) { return isLeft ? left : right; }
}
