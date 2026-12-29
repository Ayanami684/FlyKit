package io.github.aiexile.flykit;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.util.Log;
import android.view.*;
import android.widget.Toast;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

/** One main-thread input monitor shared by visible, primary-user ColorOS mini tasks. */
final class MiniController {
    private record Task(int id, String pkg, Rect bounds, Rect real, float scale, SurfaceControl surface) {}
    private final Map<Integer, Task> tasks = new HashMap<>();
    private final Map<Integer, Rect> previous = new HashMap<>();
    private final Handler main;
    private final ClassLoader loader;
    private final int miniState;
    private final Method realBounds, scale;
    private Context context;
    private WindowManager wm;
    private CornerInput input;
    private MiniMenu menu;
    private MiniPreview preview;
    private Rect largeBounds;
    private MiniAudio audio;
    private int holding = -1, selected = -1, enlarged = -1, muted = -1;
    private float x, y;
    private int slop;
    private final Runnable longPress = this::show;

    MiniController(Class<?> utils, ClassLoader loader, Handler main) throws ReflectiveOperationException {
        this.main = main;
        this.loader = loader;
        miniState = utils.getField("FLEXIBLE_MINI_STATE").getInt(null);
        realBounds = utils.getMethod("getFlexibleTaskRealBounds", RunningTaskInfo.class);
        scale = utils.getMethod("getFlexibleTaskScale", RunningTaskInfo.class);
    }

    void update(RunningTaskInfo info, int kind, Rect bounds, SurfaceControl surface) {
        int id = info.taskId;
        Task old = tasks.get(id);
        try {
            if (kind != miniState || bounds == null || bounds.isEmpty() || info.topActivity == null) {
                forget(id);
                if (kind == 1 && bounds != null && !bounds.isEmpty()) previous.put(id, new Rect(bounds));
                else previous.remove(id);
                return;
            }
            String pkg = info.topActivity.getPackageName();
            if (old != null && !pkg.equals(old.pkg)) forget(id);
            if (surface == null && old != null) surface = old.surface;
            Rect real = (Rect) realBounds.invoke(null, info);
            float factor = (float) scale.invoke(null, info);
            if (real == null || real.isEmpty() || !(factor > 0)) { forget(id); return; }
            Task task = new Task(id, pkg, new Rect(bounds), new Rect(real), factor, surface);
            tasks.put(id, task);
            if (old == null || !samePosition(old.bounds, bounds)) {
                if (holding == id) cancelPress();
                if (selected == id) hideMenu();
                if (enlarged == id) { shrink(); expand(task); }
                Log.d(Zoom.TAG, "Mini task " + id + " bounds=" + bounds + " real=" + real
                        + " scale=" + factor + " surface=" + (surface != null && surface.isValid()));
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            forget(id);
            Log.w(Zoom.TAG, "Mini task unavailable", error);
        }
    }

    // ColorOS may round each edge by one or two pixels after the long press claims input.
    static boolean samePosition(Rect a, Rect b) {
        return Math.abs(a.left - b.left) <= 3 && Math.abs(a.top - b.top) <= 3
                && Math.abs(a.right - b.right) <= 3 && Math.abs(a.bottom - b.bottom) <= 3;
    }

    private void forget(int id) {
        tasks.remove(id);
        if (holding == id) cancelPress();
        if (selected == id) hideMenu();
        if (enlarged == id) shrink();
        if (muted == id) unmute();
    }

    boolean hasTask() { return !tasks.isEmpty(); }

    Rect visibleBounds(int id, Rect original) { return enlarged == id ? largeBounds : original; }

    void start(Context context) throws ReflectiveOperationException {
        if (input != null) return;
        this.context = context;
        wm = context.getSystemService(WindowManager.class);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        Class<?> type = Class.forName("com.android.systemui.shared.system.InputMonitorCompat", false, loader);
        input = new CornerInput(type, "FlyKit.MiniHold", this::motion);
        input.prepareClaim();
        Log.d(Zoom.TAG, "Mini monitor ready");
    }

    private void motion(MotionEvent e) {
        if (input == null || menu != null) return;
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) cancelPress();
        if ((action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE)
                || e.getPointerCount() != 1 || e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER
                || (e.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
            cancelPress();
            return;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            x = e.getX();
            y = e.getY();
            for (Task task : tasks.values()) {
                Rect r = visibleBounds(task.id, task.bounds);
                if (!r.contains((int)x, (int)y)) continue;
                if (holding != -1) { cancelPress(); return; }
                holding = task.id;
            }
            if (holding != -1) main.postAtTime(longPress, e.getDownTime() + ViewConfiguration.getLongPressTimeout());
        } else if (holding != -1) {
            if (Math.hypot(e.getX() - x, e.getY() - y) > slop) cancelPress();
            for (int i = 0; i < e.getHistorySize(); i++) {
                if (Math.hypot(e.getHistoricalX(i) - x, e.getHistoricalY(i) - y) > slop) cancelPress();
            }
        }
    }

    private void cancelPress() {
        if (holding != -1) main.removeCallbacks(longPress);
        holding = -1;
    }

    private void show() {
        Task task = tasks.get(holding);
        holding = -1;
        if (task == null || input == null || menu != null) return;
        try {
            if (context.getSystemService(KeyguardManager.class).isKeyguardLocked() || !input.claim()) return;
            selected = task.id;
            menu = new MiniMenu(context, muted == task.id, enlarged == task.id, this::choose);
            Rect rect = visibleBounds(task.id, task.bounds);
            wm.addView(menu, MiniMenu.params(rect, "FlyKit.MiniMenu"));
            Log.d(Zoom.TAG, "Mini menu shown, large=" + (enlarged == task.id));
        } catch (RuntimeException | LinkageError error) {
            hideMenu();
            Log.w(Zoom.TAG, "Cannot show mini menu", error);
        }
    }

    private void choose(MiniMenu.Action action) {
        Task task = tasks.get(selected);
        hideMenu();
        if (task == null || action == MiniMenu.Action.DISMISS) return;
        if (action == MiniMenu.Action.SOUND) {
            boolean wasMuted = muted == task.id;
            unmute();
            if (wasMuted) return;
            try {
                int uid = context.getPackageManager().getPackageUid(task.pkg, 0);
                audio = new MiniAudio(context);
                muted = task.id;
                audio.mute(uid, main);
            } catch (ReflectiveOperationException | PackageManager.NameNotFoundException
                    | RuntimeException | LinkageError error) {
                unmute();
                Log.w(Zoom.TAG, "Cannot mute mini task", error);
                Toast.makeText(context, "此应用暂不支持静音", Toast.LENGTH_SHORT).show();
            }
        } else if (enlarged == task.id) {
            MiniPreview current = preview;
            current.animateSize(false, () -> { if (current == preview) shrink(); });
        } else {
            shrink();
            expand(task);
        }
    }

    private void expand(Task task) {
        try {
            if (task.surface == null || !task.surface.isValid()) throw new IllegalStateException("No task surface");
            Rect screen = screen();
            largeBounds = MiniPreview.enlarged(task.bounds, screen);
            enlarged = task.id;
            preview = new MiniPreview(context, task.surface, task.scale, task.bounds, largeBounds, new MiniPreview.Listener() {
                @Override public void restore() {
                    if (enlarged == task.id) adjust(tasks.get(task.id), true, 0, 0);
                }
                @Override public void move(int dx, int dy) {
                    if (enlarged == task.id) adjust(tasks.get(task.id), false, dx, dy);
                }
                @Override public void failed() { if (enlarged == task.id) shrink(); }
            });
            wm.addView(preview, MiniMenu.params(largeBounds, "FlyKit.MiniPreview"));
            Log.d(Zoom.TAG, "Mini enlarged " + largeBounds);
        } catch (RuntimeException | LinkageError error) {
            shrink();
            Log.w(Zoom.TAG, "Mini resize unavailable", error);
            Toast.makeText(context, "暂时无法放大迷你窗", Toast.LENGTH_SHORT).show();
        }
    }

    private Rect screen() {
        WindowMetrics metrics = wm.getCurrentWindowMetrics();
        Rect area = new Rect(metrics.getBounds());
        area.inset(metrics.getWindowInsets().getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout()));
        return area;
    }

    private void adjust(Task task, boolean restore, int dx, int dy) {
        try {
            Rect area = screen();
            Rect dest = new Rect(task.real);
            float factor = task.scale;
            if (restore) {
                Rect before = previous.get(task.id);
                float width = before != null ? before.width() : area.width() * .8f;
                factor = Math.min(width / dest.width(), area.height() * .8f / dest.height());
                dest.offsetTo(area.centerX() - Math.round(dest.width() * factor / 2),
                        area.centerY() - Math.round(dest.height() * factor / 2));
            } else {
                Rect b = task.bounds;
                dest.offsetTo(Math.clamp(b.left + dx, area.left, area.right - b.width()),
                        Math.clamp(b.top + dy, area.top, area.bottom - b.height()));
            }
            Bundle options = new Bundle();
            options.putInt("androidx.activity.LaunchFlexibleTaskId", task.id);
            options.putParcelable("androidx.flexible.LaunchBounds", dest);
            options.putFloat("androidx.activity.LaunchScale", factor);
            Class<?> type = Class.forName("com.oplus.flexiblewindow.FlexibleWindowManager", false, loader);
            Object controller = type.getMethod("getInstance").invoke(null);
            boolean ok = (boolean) type.getMethod("adjustFlexibleTask", Bundle.class).invoke(controller, options);
            Log.d(Zoom.TAG, "Mini adjust restore=" + restore + " accepted=" + ok);
            if (restore || !ok) shrink();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            shrink();
            Log.w(Zoom.TAG, "Mini native adjust unavailable", error);
        }
    }

    private void remove(View v) {
        try { if (v != null && v.getParent() != null) wm.removeView(v); }
        catch (RuntimeException error) { Log.w(Zoom.TAG, "Mini cleanup", error); }
    }

    private void hideMenu() {
        remove(menu);
        selected = -1;
        menu = null;
    }

    private void shrink() {
        remove(preview);
        preview = null;
        enlarged = -1;
        largeBounds = null;
    }

    private void unmute() {
        if (audio != null) audio.close();
        audio = null;
        muted = -1;
    }

    void stop() {
        cancelPress();
        hideMenu();
        shrink();
        unmute();
        if (input != null) input.close();
        input = null;
    }

    void clear() {
        stop();
        tasks.clear();
        previous.clear();
    }
}
