package io.github.aiexile.flykit;

import android.graphics.Rect;
import android.util.Log;
import android.view.Display;
import android.view.View;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import static io.github.aiexile.flykit.RomAccess.*;

/** ColorOS 17 task geometry and native spring animation. Bound once in system_server. */
final class MiniNative {
    final Field task;
    private final Field user, id;
    private final Reader uid, scale, zoomState;
    private final Method mini, display, visible, bounds, wrapper, extension;
    private final Spring spring;

    MiniNative(Class<?> caption) throws ReflectiveOperationException {
        task = field(caption, Object.class, "mTask");
        Class<?> owner = task.getType();
        user = field(owner, int.class, "mUserId");
        id = field(owner, int.class, "mTaskId");
        Reader taskUid = null;
        try { taskUid = reader(owner, int.class, "effectiveUid", "getEffectiveUid"); }
        catch (NoSuchFieldException ignored) { /* Resize can still work without audio. */ }
        uid = taskUid;
        display = method(owner, int.class, "getDisplayId");
        visible = method(owner, boolean.class, "isVisible");
        bounds = method(owner, Rect.class, "getBounds");
        wrapper = method(owner, Object.class, "getWrapper");
        extension = method(wrapper.getReturnType(), Object.class, "getExtImpl");
        Class<?> ext = extension.getReturnType();
        scale = reader(ext, float.class, "getScale", "getCurrentScale", "getAdjustedScale",
                "mScale", "mCurrentScale", "mAdjustedScale");
        Method state = null;
        try { state = method(caption, boolean.class, "isMiniZoomState"); }
        catch (NoSuchMethodException ignored) { /* Use the task state on older captions. */ }
        mini = state;
        zoomState = mini == null ? reader(ext, int.class, "getFlexibleZoomState", "mFlexibleZoomState") : null;
        Spring available = null;
        try {
            available = new Spring(caption, owner);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(Zoom.TAG, "Mini native resize unavailable", e);
        }
        spring = available;
    }

    boolean canResize() { return spring != null; }
    boolean hasUid() { return uid != null; }

    private Object ext(Object owner) throws ReflectiveOperationException {
        return extension.invoke(wrapper.invoke(owner));
    }

    private boolean isMini(View caption, Object owner) throws ReflectiveOperationException {
        if (mini != null) return (boolean) mini.invoke(caption);
        // Only visible MINI tasks qualify. Do not operate on a docked task.
        return (int) zoomState.read(ext(owner)) == 2;
    }

    record Target(View caption, Object owner, int id, int uid) {}
    record Frame(Rect rect, int width, float scale, int rotation) {}

    Target target(View caption) throws ReflectiveOperationException {
        Object owner = task.get(caption);
        if (owner == null || user.getInt(owner) != 0 || !isMini(caption, owner)
                || (int) display.invoke(owner) != Display.DEFAULT_DISPLAY) return null;
        int appUid = -1;
        if (uid != null) {
            try { appUid = (int) uid.read(owner); }
            catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) { /* Size only. */ }
        }
        return new Target(caption, owner, id.getInt(owner), appUid);
    }

    Frame frame(Target t) throws ReflectiveOperationException {
        if (!t.caption.isAttachedToWindow() || !t.equals(target(t.caption))
                || !(boolean) visible.invoke(t.owner)) return null;
        Rect raw = new Rect((Rect) bounds.invoke(t.owner));
        float factor = (float) scale.read(ext(t.owner));
        if (raw.isEmpty() || !(factor > 0 && factor < 1)) return null;
        int width = raw.width();
        raw.right = raw.left + Math.round(width * factor);
        raw.bottom = raw.top + Math.round(raw.height() * factor);
        return raw.isEmpty() ? null : new Frame(raw, width, factor, t.caption.getDisplay().getRotation());
    }

    /** A handle identifies this particular animation, even when another spring replaces it. */
    record Run(Object controller, Map<?, ?> active, Object handle) {}

    Run start(Target t, Frame from, Rect to) throws ReflectiveOperationException {
        if (spring == null) return null;
        Object control = spring.controller.get(t.caption);
        if ((boolean) spring.rotating.invoke(control)) return null;
        Object animator = spring.animator.invoke(control);
        Map<?, ?> active = (Map<?, ?>) spring.animations.get(animator);
        if (active.get(t.id) != null) return null;
        float ratio = (float) to.width() / from.width;
        if (!(ratio > 0 && ratio < 1) || !(boolean) spring.start.invoke(animator,
                new Rect(from.rect), new Rect(to), t.owner, ratio, 0, 0)) return null;
        Object handle = active.get(t.id);
        return handle == null ? null : new Run(control, active, handle);
    }

    void commit(Target t, Frame actual, Run run) throws ReflectiveOperationException {
        if (spring.controller.get(t.caption) != run.controller || (boolean) spring.rotating.invoke(run.controller))
            throw new IllegalStateException("Mini controller changed");
        // The native animator already resized and relaid out the task. Only sync its MINI metadata.
        spring.update.invoke(run.controller, t.owner, 2, new Rect(actual.rect), new Rect(actual.rect), actual.scale);
        spring.mark.invoke(spring.info.invoke(run.controller, t.owner), true);
    }

    private static final class Spring {
        final Field controller, animations;
        final Method rotating, animator, start, update, info, mark;

        Spring(Class<?> caption, Class<?> task) throws ReflectiveOperationException {
            controller = field(caption, Object.class, "mFlexibleTaskController");
            Class<?> type = controller.getType();
            rotating = method(type, boolean.class, "getInOrientationChanging");
            animator = method(type, Object.class, "getAnimator");
            Class<?> animation = animator.getReturnType();
            animations = field(animation, Map.class, "mTaskIdToReboundSet");
            start = method(animation, boolean.class, "startBottomHandleReboundTaskSpringAnim",
                    Rect.class, Rect.class, task, float.class, int.class, int.class);
            update = method(type, void.class, "updateTaskExtraInfo", task, int.class, Rect.class, Rect.class, float.class);
            info = method(type, Object.class, "getFlexibleInfoManager", task);
            mark = method(info.getReturnType(), void.class, "markVisibleBoundsManuallyChanged", boolean.class);
        }
    }
}
