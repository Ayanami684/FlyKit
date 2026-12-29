package io.github.aiexile.flykit;

import android.app.ActivityManager.RunningTaskInfo;
import android.app.KeyguardManager;
import android.content.*;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceControl;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityManager;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Map;
import java.util.TreeMap;

/** ColorOS 17 SystemUI owns the native small-window menu and its task callbacks. */
public final class OutsideDismiss implements SharedPreferences.OnSharedPreferenceChangeListener {
    public static final String KEY = "outsideDismiss";
    public static final String MINI_MENU = "miniLongPress";
    private static final String FLEX = "com.oplus.flexibletask.";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final SharedPreferences prefs;
    private final ClassLoader loader;
    private final Field context, user, display, focused;
    private final Method state, bounds, notifyEvent, currentUser;
    private final int normal, close;
    private final Map<Integer, Window> windows = new TreeMap<>();
    private record Window(Rect bounds, boolean eligible, boolean focused) {}
    private Context app, windowContext;
    private WindowManager wm;
    private OutsideTapView view;
    private OutsideDoubleTap monitor;
    private MiniController mini;
    private int target = -1, mode;

    static void install(XposedInterface module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> manager = Class.forName(FLEX + "FlexibleTaskManager", false, loader);
        OutsideDismiss control = new OutsideDismiss(manager, loader, module.getRemotePreferences(SideResize.GROUP));
        Method appeared = manager.getDeclaredMethod("onFlexibleTaskAppeared", RunningTaskInfo.class, SurfaceControl.class);
        Method changed = manager.getDeclaredMethod("onFlexibleTaskChanged", RunningTaskInfo.class, SurfaceControl.class);
        Method vanished = manager.getDeclaredMethod("onFlexibleTaskVanished", RunningTaskInfo.class);
        // Install teardown first. Never run WindowManager calls under ColorOS's mManagersLock.
        for (Method callback : new Method[]{vanished, changed, appeared}) {
            module.hook(callback).intercept(chain -> {
                Object result = chain.proceed();
                if (chain.getArg(0) instanceof RunningTaskInfo info) {
                    Object owner = chain.getThisObject();
                    SurfaceControl surface = callback == vanished ? null : (SurfaceControl) chain.getArg(1);
                    control.main.post(() -> control.update(owner, info, callback == vanished, surface));
                }
                return result;
            });
        }
        module.log(Log.INFO, Zoom.TAG, "Outside tap hook installed");
        Log.i(Zoom.TAG, "Outside tap hook ready, mode=" + control.prefs.getInt(KEY, 0));
    }

    OutsideDismiss(Class<?> manager, ClassLoader loader, SharedPreferences prefs)
            throws ReflectiveOperationException {
        this.prefs = prefs;
        this.loader = loader;
        context = manager.getDeclaredField("mContext");
        context.setAccessible(true);
        user = RunningTaskInfo.class.getField("userId");
        display = RunningTaskInfo.class.getField("displayId");
        focused = RunningTaskInfo.class.getField("isFocused");
        currentUser = Class.forName("com.oplus.wrapper.app.ActivityManager", false, loader)
                .getMethod("getCurrentUser");
        Class<?> utils = Class.forName(FLEX + "utils.FlexibleUtils", false, loader);
        bounds = utils.getMethod("getFlexibleTaskScaleBounds", RunningTaskInfo.class);
        state = utils.getMethod("getFlexibleTaskState", RunningTaskInfo.class);
        normal = utils.getField("FLEXIBLE_DEFAULT_STATE").getInt(null);
        close = utils.getField("FLEXIBLE_TASK_CLOSE_EVENT").getInt(null);
        notifyEvent = utils.getMethod("notifyFlexibleTaskEvent", int.class, int.class, Bundle.class);
        try {
            mini = new MiniController(utils, loader, main);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.w(Zoom.TAG, "Mini menu unavailable", error);
        }
        prefs.registerOnSharedPreferenceChangeListener(this);
    }

    private void prepare(Context app) {
        IntentFilter events = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        events.addAction("android.intent.action.USER_SWITCHED");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) { clear(); }
        }, events, null, main, Context.RECEIVER_NOT_EXPORTED);
        app.getSystemService(AccessibilityManager.class).addTouchExplorationStateChangeListener(
                enabled -> { if (enabled) clear(); }, main);
    }

    private boolean allowed() throws ReflectiveOperationException {
        return (int)currentUser.invoke(null) == 0
                && app.getSystemService(PowerManager.class).isInteractive()
                && !app.getSystemService(KeyguardManager.class).isKeyguardLocked()
                && !app.getSystemService(AccessibilityManager.class).isTouchExplorationEnabled();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences ignored, String key) {
        if (key == null || KEY.equals(key) || MINI_MENU.equals(key)) main.post(() -> {
            Log.i(Zoom.TAG, "Outside tap mode=" + prefs.getInt(KEY, 0));
            refreshMini();
            refresh();
        });
    }

    void update(Object owner, RunningTaskInfo info, boolean removed) {
        update(owner, info, removed, null);
    }

    private void update(Object owner, RunningTaskInfo info, boolean removed, SurfaceControl surface) {
        try {
            windows.remove(info.taskId);
            int kind = removed || !info.isVisible() || display.getInt(info) != Display.DEFAULT_DISPLAY
                    ? 0 : (int)state.invoke(null, info);
            if (prefs.getInt(KEY, 0) != 0) {
                Log.d(Zoom.TAG, "Outside task removed=" + removed + " visible=" + info.isVisible()
                        + " state=" + kind + " focused=" + focused.getBoolean(info));
            }
            if (kind != 0) {
                Rect visual = (Rect)bounds.invoke(null, info);
                boolean eligible = user.getInt(info) == 0 && kind == normal;
                windows.put(info.taskId, new Window(visual == null ? new Rect() : new Rect(visual),
                        eligible, focused.getBoolean(info)));
                if (app == null) {
                    app = ((Context)context.get(owner)).getApplicationContext();
                    prepare(app);
                }
            }
            if (mini != null) {
                Window window = windows.get(info.taskId);
                mini.update(info, user.getInt(info) == 0 ? kind : 0,
                        window == null ? null : window.bounds, surface);
                refreshMini();
            }
            refresh();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            clear();
            Log.w(Zoom.TAG, "Cannot track small window", error);
        }
    }

    private void prepareWindow() {
        if (windowContext != null) return;
        Display screen = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        windowContext = app.createWindowContext(screen, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null);
        wm = windowContext.getSystemService(WindowManager.class);
    }

    private void refreshMini() {
        if (mini == null) return;
        try {
            if (!mini.hasTask() || !prefs.getBoolean(MINI_MENU, false) || !allowed()) {
                mini.stop();
                return;
            }
            prepareWindow();
            mini.start(windowContext);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            mini.stop();
            Log.w(Zoom.TAG, "Cannot enable mini menu", error);
        }
    }

    private void refresh() {
        try {
            int setting = prefs.getInt(KEY, 0);
            if (setting != 1 && setting != 2) { hide(); return; }
            int next = -1;
            ArrayList<Rect> holes = new ArrayList<>();
            for (var entry : windows.entrySet()) {
                Window window = entry.getValue();
                // Never cover a second small window or guess between conflicting focus updates.
                if (window.bounds.isEmpty()) { hide(); return; }
                holes.add(mini == null ? window.bounds : mini.visibleBounds(entry.getKey(), window.bounds));
                if (window.focused) {
                    if (!window.eligible || next != -1) { hide(); return; }
                    next = entry.getKey();
                }
            }
            // Passing DOWN to the underlying app can cost the task focus before the first UP.
            // Retain only the already tracked, still visible normal task in double-tap mode.
            if (next == -1 && setting == 2 && monitor != null) {
                Window previous = windows.get(target);
                if (previous != null && previous.eligible) next = target;
            }
            if (next == -1 || !allowed()) { hide(); return; }
            if (next == target && mode == setting) {
                if (view != null) view.update(holes);
                if (monitor != null) monitor.update(holes);
                return;
            }
            hide();
            prepareWindow();
            target = next;
            mode = setting;
            if (mode == 2) {
                // Finish dispatch before disposing the receiver that delivered UP.
                monitor = new OutsideDoubleTap(windowContext, loader, holes, source ->
                        main.post(() -> { if (source == monitor) dismiss(); }));
                Log.d(Zoom.TAG, "Outside double tap monitor ready");
            } else {
                view = new OutsideTapView(windowContext, holes, source -> {
                    if (source == view) dismiss();
                });
                wm.addView(view, OutsideTapView.params());
                Log.d(Zoom.TAG, "Outside tap window added, mode=" + mode);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            clear();
            Log.w(Zoom.TAG, "Cannot enable outside taps", error);
        }
    }

    private void dismiss() {
        int id = target;
        hide();
        try {
            if (id < 0 || prefs.getInt(KEY, 0) != mode || !allowed()) return;
            windows.remove(id);
            Bundle extras = new Bundle();
            extras.putBoolean("notify_event_async", true);
            notifyEvent.invoke(null, id, close, extras);
            Log.d(Zoom.TAG, "Outside tap requested native close");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.w(Zoom.TAG, "Cannot close small window", error);
        }
    }

    private void clear() {
        if (mini != null) mini.clear();
        windows.clear();
        hide();
    }

    private void hide() {
        target = -1;
        if (monitor != null) {
            monitor.close();
            monitor = null;
        }
        if (view == null) return;
        try {
            if (view.getParent() != null) wm.removeView(view);
        } catch (RuntimeException error) {
            Log.w(Zoom.TAG, "Cannot remove outside tap window", error);
        }
        view = null;
    }
}
