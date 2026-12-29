package io.github.aiexile.flykit;

import android.content.Context;
import android.graphics.Insets;
import android.graphics.Rect;
import android.graphics.Region;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import java.util.List;

/** Shared hit testing and gesture recognition. Only the second DOWN can request a claim. */
final class OutsideTap {
    enum Result { NONE, CLAIM, CLOSE }

    private final int slop, doubleSlop;
    private final boolean twice;
    private boolean tracking, second;
    private float downX, downY;
    private int device;
    private long firstUp = -1;

    OutsideTap(Context context, boolean twice) {
        this.twice = twice;
        ViewConfiguration config = ViewConfiguration.get(context);
        slop = config.getScaledTouchSlop();
        doubleSlop = config.getScaledDoubleTapSlop();
    }

    static Insets exclusions(WindowInsets value) {
        return value.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()
                | WindowInsets.Type.ime());
    }

    static Region outsideRegion(int width, int height, int x, int y, Insets insets, List<Rect> windows,
                                float density) {
        Region region = new Region(x + insets.left, y + insets.top,
                x + width - insets.right, y + height - insets.bottom);
        // PLZ110's caption extends beyond VisualBounds at the handle and bottom corners.
        int handle = Math.round(60 * density), top = Math.round(12 * density);
        int corner = Math.round(20 * density), heightOfGrip = Math.round(80 * density);
        for (Rect bounds : windows) {
            region.op(bounds, Region.Op.DIFFERENCE);
            region.op(new Rect(bounds.centerX() - handle, bounds.top - top,
                    bounds.centerX() + handle, bounds.top), Region.Op.DIFFERENCE);
            region.op(new Rect(bounds.left - corner, bounds.bottom - heightOfGrip,
                    bounds.right + corner, bounds.bottom + corner), Region.Op.DIFFERENCE);
        }
        region.translate(-x, -y);
        return region;
    }

    void reset() {
        tracking = false;
        firstUp = -1;
    }

    private boolean near(float x, float y, int radius) {
        float dx = x - downX, dy = y - downY;
        return dx * dx + dy * dy <= radius * radius;
    }

    Result accept(MotionEvent e, Region touchable) {
        int action = e.getActionMasked();
        // ACTION_OUTSIDE comes from a tap in a hole, e.g. inside the small window.
        if ((action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE
                && action != MotionEvent.ACTION_UP) || e.getPointerCount() != 1
                || e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER
                || (e.getFlags() & MotionEvent.FLAG_CANCELED) != 0
                || touchable == null || !touchable.contains((int)e.getX(), (int)e.getY())) {
            reset();
            return Result.NONE;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            long gap = e.getEventTime() - firstUp;
            second = firstUp >= 0 && gap > 0 && gap <= ViewConfiguration.getDoubleTapTimeout()
                    && device == e.getDeviceId() && near(e.getX(), e.getY(), doubleSlop);
            firstUp = -1;
            tracking = true;
            device = e.getDeviceId();
            downX = e.getX();
            downY = e.getY();
            return second ? Result.CLAIM : Result.NONE;
        }
        if (!tracking) return Result.NONE;
        for (int i = 0; i < e.getHistorySize(); i++) {
            if (!near(e.getHistoricalX(i), e.getHistoricalY(i), slop)) tracking = false;
        }
        if (!near(e.getX(), e.getY(), slop) || device != e.getDeviceId()
                || e.getEventTime() - e.getDownTime() >= ViewConfiguration.getLongPressTimeout()) {
            tracking = false;
        }
        if (tracking && action == MotionEvent.ACTION_UP) {
            tracking = false;
            if (twice && !second) firstUp = e.getEventTime();
            else return Result.CLOSE;
        }
        return Result.NONE;
    }
}
