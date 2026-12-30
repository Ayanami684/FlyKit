package io.github.aiexile.flykit;

import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.view.*;
import android.view.accessibility.AccessibilityManager;
import android.widget.Toast;
import io.github.aiexile.flykit.MiniNative.*;
import io.github.libxposed.api.XposedInterface;
import java.lang.reflect.Method;

/** Observe the real caption. Only the two-button menu owns a window. */
final class MiniController implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final MiniNative api;
    private final boolean soundEnabled;
    private final SharedPreferences prefs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MiniResize resize;
    private final Runnable timer = this::show;
    private final Runnable follow = this::followMenu;
    private final Runnable dismiss = this::hide;
    private final Runnable checkAudio = this::checkAudio;
    private record Press(Target target, long down, float x, float y, int slop) {}
    // Caption dispatch may run on the WM thread. Everything except the hold timer lives on main.
    private Press press;
    private Target selected, muted;
    private MiniMenu menu;
    private Rect menuBounds;
    private WindowManager wm;
    private MiniAudio audio;

    static void install(XposedInterface module, ClassLoader loader, HookReport report) throws ReflectiveOperationException {
        Class<?> caption = Class.forName("com.android.server.wm.FlexibleCaptionView", false, loader);
        MiniNative api = new MiniNative(caption);
        MiniController control = new MiniController(api, module.getRemotePreferences(SideResize.GROUP));
        Method touch = RomAccess.hook(caption, boolean.class, "dispatchTouchEvent", MotionEvent.class);
        // The two overloads can delegate to each other. Cleanup is idempotent and optional.
        for (Class<?>[] params : new Class<?>[][]{{api.task.getType(), String.class}, {api.task.getType()}}) {
            try {
                Method release = RomAccess.hook(caption, void.class, "releaseFlexibleTaskCaptionView", params);
                module.hook(release).intercept(chain -> {
                    Object task = chain.getArg(0);
                    if (task != null) control.main.post(() -> control.release(task));
                    return chain.proceed();
                });
            } catch (NoSuchMethodException ignored) { /* Different ColorOS release callback. */ }
            catch (RuntimeException | LinkageError error) { Log.w(Zoom.TAG, "Mini cleanup hook unavailable", error); }
        }
        module.hook(touch).intercept(chain -> {
            try {
                if (chain.getThisObject() instanceof View v && chain.getArg(0) instanceof MotionEvent event)
                    control.motion(v, event);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                control.cancelPress();
                Log.w(Zoom.TAG, "Mini gesture unavailable", error);
            }
            return chain.proceed();
        });
        report.status(HookReport.MENU, true);
        report.status(HookReport.AUDIO, control.soundEnabled);
        report.status(HookReport.RESIZE, api.canResize());
        module.log(Log.INFO, Zoom.TAG, "Mini caption hook installed");
    }

    MiniController(MiniNative api, SharedPreferences prefs) {
        this.api = api;
        soundEnabled = api.hasUid() && MiniAudio.supported();
        this.prefs = prefs;
        resize = new MiniResize(api, main, this::resizeFailed);
        prefs.registerOnSharedPreferenceChangeListener(this);
    }

    private boolean canMute(Target t) {
        return soundEnabled && t.uid() >= android.os.Process.FIRST_APPLICATION_UID;
    }

    private boolean enabled() { return prefs.getBoolean(OutsideDismiss.MINI_MENU, false); }

    @Override public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (key == null || OutsideDismiss.MINI_MENU.equals(key)) {
            cancelPress();
            main.post(() -> { hide(); unmute(); });
        }
    }

    private static boolean allowed(Context c) {
        return c.getSystemService(PowerManager.class).isInteractive()
                && !c.getSystemService(KeyguardManager.class).isKeyguardLocked()
                && !c.getSystemService(AccessibilityManager.class).isTouchExplorationEnabled();
    }

    private synchronized void cancelPress() {
        if (press != null) main.removeCallbacks(timer);
        press = null;
    }

    synchronized void motion(View caption, MotionEvent e) throws ReflectiveOperationException {
        int action = e.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN && (press == null || press.target.caption() != caption)) return;
        if (action == MotionEvent.ACTION_DOWN) cancelPress();
        if ((action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE)
                || e.getPointerCount() != 1 || e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER
                || (e.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
            cancelPress();
            return;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            if (!enabled()) return;
            Target t = api.target(caption);
            if (t == null || (!canMute(t) && !api.canResize())) return;
            int slop = ViewConfiguration.get(caption.getContext()).getScaledTouchSlop();
            press = new Press(t, e.getDownTime(), e.getRawX(), e.getRawY(), slop);
            main.postAtTime(timer, press.down + ViewConfiguration.getLongPressTimeout());
            return;
        }
        float dx = e.getRawX() - press.x, dy = e.getRawY() - press.y;
        if (e.getDownTime() != press.down || Math.hypot(dx, dy) > press.slop) {
            cancelPress();
            return;
        }
        for (int i = 0; i < e.getHistorySize(); i++) {
            if (Math.hypot(dx + e.getHistoricalX(i) - e.getX(), dy + e.getHistoricalY(i) - e.getY()) > press.slop) {
                cancelPress();
                break;
            }
        }
    }

    // The public SDK's WindowType list omits TYPE_NAVIGATION_BAR_PANEL, available in system_server.
    @SuppressLint("WrongConstant")
    private static Context panelContext(View caption) {
        return caption.getContext().createWindowContext(caption.getDisplay(), MiniMenu.PANEL_TYPE, null);
    }

    private void show() {
        Press p;
        synchronized (this) {
            p = press;
            press = null;
        }
        if (p == null || menu != null || resize.busy()) return;
        Target t = p.target;
        try {
            Frame frame = api.frame(t);
            Context context = t.caption().getContext();
            if (frame == null || !enabled() || !allowed(context)
                    || !frame.rect().contains((int) p.x, (int) p.y)) return;
            Context panel = panelContext(t.caption());
            wm = panel.getSystemService(WindowManager.class);
            selected = t;
            menuBounds = frame.rect();
            menu = new MiniMenu(panel, t.equals(muted), resize.enlarged(t, frame),
                    canMute(t), api.canResize(), action -> choose(t, action));
            wm.addView(menu, MiniMenu.params(menuBounds));
            main.postDelayed(follow, 64);
            main.postDelayed(dismiss, 5000);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hide();
            Log.w(Zoom.TAG, "Cannot show mini menu", error);
        }
    }

    private void followMenu() {
        if (menu == null) return;
        try {
            Frame frame = api.frame(selected);
            if (frame == null || !enabled() || !allowed(menu.getContext())) { hide(); return; }
            if (!menuBounds.equals(frame.rect())) {
                menuBounds = frame.rect();
                wm.updateViewLayout(menu, MiniMenu.params(menuBounds));
            }
            main.postDelayed(follow, 64);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            hide();
            Log.w(Zoom.TAG, "Cannot follow mini task", error);
        }
    }

    private void choose(Target t, MiniMenu.Action action) {
        if (selected != t) return;
        WindowManager manager = wm;
        hide();
        if (action == MiniMenu.Action.DISMISS) return;
        try {
            Frame current = api.frame(t);
            if (current == null || !enabled() || !allowed(t.caption().getContext())) return;
            if (action == MiniMenu.Action.SOUND) {
                boolean restore = t.equals(muted);
                unmute();
                if (restore) return;
                audio = new MiniAudio(t.caption().getContext());
                muted = t;
                audio.mute(t.uid(), main);
                main.postDelayed(checkAudio, 500);
            } else {
                WindowMetrics metrics = manager.getCurrentWindowMetrics();
                Rect area = new Rect(metrics.getBounds());
                area.inset(metrics.getWindowInsets().getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout()));
                if (!resize.toggle(t, current, area)) resizeFailed(t);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.w(Zoom.TAG, "Mini action failed", error);
            if (action == MiniMenu.Action.SIZE) resizeFailed(t);
            else {
                unmute();
                message(t, "此应用暂不支持静音");
            }
        }
    }

    private void resizeFailed(Target t) { message(t, "系统暂时无法缩放迷你窗"); }

    private void message(Target t, String text) {
        try { Toast.makeText(t.caption().getContext(), text, Toast.LENGTH_SHORT).show(); }
        catch (RuntimeException | LinkageError e) { Log.w(Zoom.TAG, text, e); }
    }

    private void hide() {
        main.removeCallbacks(dismiss);
        main.removeCallbacks(follow);
        try { if (menu != null && menu.getParent() != null) wm.removeView(menu); }
        catch (RuntimeException | LinkageError e) { Log.w(Zoom.TAG, "Mini menu cleanup", e); }
        selected = null;
        menu = null;
        wm = null;
    }

    private void checkAudio() {
        if (muted == null) return;
        try {
            if (enabled() && allowed(muted.caption().getContext()) && api.frame(muted) != null) {
                main.postDelayed(checkAudio, 500);
                return;
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(Zoom.TAG, "Cannot track muted task", e);
        }
        unmute();
    }

    private void unmute() {
        main.removeCallbacks(checkAudio);
        try { if (audio != null) audio.close(); }
        catch (RuntimeException | LinkageError e) { Log.w(Zoom.TAG, "Mini audio cleanup", e); }
        audio = null;
        muted = null;
    }

    private void release(Object task) {
        synchronized (this) {
            if (press != null && press.target.owner() == task) cancelPress();
        }
        if (selected != null && selected.owner() == task) hide();
        if (muted != null && muted.owner() == task) unmute();
        resize.forget(task);
    }
}
