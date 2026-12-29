package io.github.aiexile.flykit;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Region;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager.LayoutParams;
import java.util.List;
import java.util.function.Consumer;

/** Single-tap mode owns the entire outside stream, including drags and long presses. */
@SuppressLint("ViewConstructor")
final class OutsideTapView extends View {
    private final Consumer<OutsideTapView> dismiss;
    private final OutsideTap taps;
    private Region touchable;
    private List<Rect> windows;
    private Insets insets = Insets.NONE;

    OutsideTapView(Context context, List<Rect> windows, Consumer<OutsideTapView> dismiss) {
        super(context);
        this.windows = windows;
        this.dismiss = dismiss;
        taps = new OutsideTap(context, false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    static LayoutParams params() {
        int flags = LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL
                | LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH | LayoutParams.FLAG_LAYOUT_IN_SCREEN;
        LayoutParams p = new LayoutParams(-1, -1, LayoutParams.TYPE_APPLICATION_OVERLAY,
                flags, PixelFormat.TRANSLUCENT);
        p.setTitle("FlyKit.Outside");
        p.gravity = Gravity.TOP | Gravity.START;
        p.setFitInsetsTypes(0);
        p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        // The empty View already draws transparent pixels. ColorOS removes a zero-alpha
        // layer from input dispatch (NOT_VISIBLE), even with a valid touchable region.
        return p;
    }

    void update(List<Rect> bounds) {
        if (windows.equals(bounds)) return;
        windows = bounds;
        taps.reset();
        updateRegion();
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets value) {
        insets = OutsideTap.exclusions(value);
        updateRegion();
        return value;
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        updateRegion();
    }

    private void updateRegion() {
        if (!isAttachedToWindow() || getWidth() == 0 || getHeight() == 0) return;
        int[] origin = new int[2];
        getLocationOnScreen(origin);
        Region next = OutsideTap.outsideRegion(getWidth(), getHeight(), origin[0], origin[1], insets, windows,
                getResources().getDisplayMetrics().density);
        if (next.equals(touchable)) return;
        taps.reset();
        touchable = next;
        getRootSurfaceControl().setTouchableRegion(next);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (taps.accept(e, touchable) == OutsideTap.Result.CLOSE) dismiss.accept(this);
        return true;
    }
}
