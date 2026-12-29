package io.github.aiexile.flykit;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.Region;
import android.util.Log;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.WindowMetrics;
import java.util.List;
import java.util.function.Consumer;

/** Observe a copy of the stream. A first tap or ordinary drag stays with the app beneath. */
final class OutsideDoubleTap {
    private final CornerInput input;
    private final OutsideTap taps;
    private final WindowManager wm;
    private final Consumer<OutsideDoubleTap> dismiss;
    private List<Rect> windows;
    private Region outside;
    private boolean stopped;

    OutsideDoubleTap(Context context, ClassLoader loader, List<Rect> windows,
                     Consumer<OutsideDoubleTap> dismiss) throws ReflectiveOperationException {
        this.windows = windows;
        this.dismiss = dismiss;
        wm = context.getSystemService(WindowManager.class);
        taps = new OutsideTap(context, true);
        Class<?> type = Class.forName("com.android.systemui.shared.system.InputMonitorCompat", false, loader);
        input = new CornerInput(type, "FlyKit.OutsideDouble", this::onMotion);
        input.prepareClaim();
    }

    void update(List<Rect> bounds) {
        if (windows.equals(bounds)) return;
        windows = bounds;
        taps.reset();
    }

    private void onMotion(MotionEvent e) {
        if (stopped) return;
        try {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                // No overlay in double-tap mode. Sample live IME and bar insets once per contact.
                WindowMetrics metrics = wm.getCurrentWindowMetrics();
                Rect screen = metrics.getBounds();
                Region next = OutsideTap.outsideRegion(screen.width(), screen.height(), screen.left,
                        screen.top, OutsideTap.exclusions(metrics.getWindowInsets()), windows, metrics.getDensity());
                next.translate(screen.left, screen.top);
                if (!next.equals(outside)) taps.reset();
                outside = next;
            }
            switch (taps.accept(e, outside)) {
                case CLAIM -> input.claim();
                case CLOSE -> {
                    stopped = true;
                    dismiss.accept(this);
                }
                default -> { }
            }
        } catch (RuntimeException | LinkageError error) {
            taps.reset();
            Log.w(Zoom.TAG, "Cannot observe outside tap", error);
        }
    }

    void close() {
        stopped = true;
        input.close();
    }
}
