package io.github.aiexile.flykit;

import android.graphics.Rect;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Log;
import java.util.WeakHashMap;
import java.util.function.Consumer;
import io.github.aiexile.flykit.MiniNative.*;

/** Main-thread state. Keep the original size, never a second surface or an input window. */
final class MiniResize {
    private record Size(Frame base, int enlargedWidth) {}
    private record Change(Target target, Size size, Rect dest, boolean growing, Run run, long deadline) {}
    private final WeakHashMap<Object, Size> sizes = new WeakHashMap<>();
    private final MiniNative api;
    private final Handler handler;
    private final Consumer<Target> failure;
    private Change pending;
    private final Runnable poll = this::check;

    MiniResize(MiniNative api, Handler handler, Consumer<Target> failure) {
        this.api = api;
        this.handler = handler;
        this.failure = failure;
    }

    static Rect destination(Rect current, Rect area, Rect base) {
        float ratio = Math.min(1.35f, Math.min((float) area.width() / current.width(),
                (float) area.height() / current.height()));
        int w = base == null ? Math.round(current.width() * ratio) : base.width();
        int h = base == null ? Math.round(current.height() * ratio) : base.height();
        if (w <= 0 || h <= 0 || w > area.width() || h > area.height()
                || (base == null && w <= current.width() + 4)) return null;
        int x = current.centerX() < area.centerX() ? current.left : current.right - w;
        int y = current.centerY() < area.centerY() ? current.top : current.bottom - h;
        x = Math.clamp(x, area.left, area.right - w);
        y = Math.clamp(y, area.top, area.bottom - h);
        return new Rect(x, y, x + w, y + h);
    }

    boolean enlarged(Target t, Frame frame) {
        Size saved = sizes.get(t.owner());
        if (saved == null) return false;
        if (frame.rotation() == saved.base.rotation() && frame.width() == saved.base.width()
                && Math.abs(frame.rect().width() - saved.enlargedWidth) <= 4) return true;
        sizes.remove(t.owner());
        return false;
    }

    boolean busy() { return pending != null; }

    boolean toggle(Target t, Frame current, Rect area) throws ReflectiveOperationException {
        if (busy()) return false;
        boolean grow = !enlarged(t, current);
        Size saved = sizes.get(t.owner());
        Rect to = destination(current.rect(), area, grow ? null : saved.base.rect());
        if (to == null) return false;
        Run run = api.start(t, current, to);
        if (run == null) return false;
        pending = new Change(t, grow ? new Size(current, to.width()) : saved, to, grow, run,
                SystemClock.uptimeMillis() + 3000);
        handler.postDelayed(poll, 32);
        return true;
    }

    static boolean matches(Frame actual, Rect target) {
        Rect r = actual.rect();
        return Math.abs(r.left - target.left) <= 4 && Math.abs(r.top - target.top) <= 4
                && Math.abs(r.width() - target.width()) <= 4 && Math.abs(r.height() - target.height()) <= 4
                && Math.abs(actual.scale() - (float) target.width() / actual.width()) <= .005f;
    }

    private void check() {
        Change c = pending;
        if (c == null) return;
        try {
            Object active = c.run.active().get(c.target.id());
            if (active == c.run.handle() && SystemClock.uptimeMillis() < c.deadline) {
                handler.postDelayed(poll, 32);
                return;
            }
            pending = null;
            Frame frame = api.frame(c.target);
            if (frame == null || frame.rotation() != c.size.base.rotation()
                    || frame.width() != c.size.base.width()) {
                sizes.remove(c.target.owner());
                return;
            }
            if (active == null && matches(frame, c.dest)) {
                if (c.growing) sizes.put(c.target.owner(), c.size);
                else sizes.remove(c.target.owner());
                api.commit(c.target, frame, c.run);
                Log.d(Zoom.TAG, "Mini native resize complete " + frame.rect());
                return;
            }
            Log.w(Zoom.TAG, "Mini spring interrupted or missed target " + c.dest);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            pending = null;
            Log.w(Zoom.TAG, "Cannot verify mini resize", error);
        }
        failure.accept(c.target);
    }

    void forget(Object owner) {
        sizes.remove(owner);
        if (pending != null && pending.target.owner() == owner) {
            handler.removeCallbacks(poll);
            pending = null;
        }
    }
}
