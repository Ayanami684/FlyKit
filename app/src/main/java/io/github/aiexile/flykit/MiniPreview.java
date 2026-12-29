package io.github.aiexile.flykit;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Rect;
import android.util.Log;
import android.view.MotionEvent;
import android.view.SurfaceControl;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.PathInterpolator;

/** The task stays in MINI. Only our live mirror grows, never the app's input surface. */
@SuppressLint("ViewConstructor")
final class MiniPreview extends View {
    interface Listener {
        void restore();
        void move(int dx, int dy);
        void failed();
    }
    private final Rect source, destination;
    private final SurfaceControl original;
    private final float sourceScale;
    private final Listener listener;
    private final int slop;
    private SurfaceControl mirror;
    private ValueAnimator animation;
    private float x, y;
    private boolean tracking, dragged;

    MiniPreview(Context context, SurfaceControl original, float sourceScale, Rect source, Rect destination, Listener listener) {
        super(context);
        this.original = original;
        this.sourceScale = sourceScale;
        this.source = new Rect(source);
        this.destination = new Rect(destination);
        this.listener = listener;
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    static Rect enlarged(Rect r, Rect screen) {
        float ratio = Math.min(400f / 302f, Math.min((float) screen.width() / r.width(),
                (float) screen.height() / r.height()));
        int w = Math.round(r.width() * ratio), h = Math.round(r.height() * ratio);
        int left = r.centerX() < screen.centerX() ? r.left : r.right - w;
        int top = r.centerY() < screen.centerY() ? r.top : r.bottom - h;
        left = Math.clamp(left, screen.left, screen.right - w);
        top = Math.clamp(top, screen.top, screen.bottom - h);
        return new Rect(left, top, left + w, top + h);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        if (mirror != null || !isAttachedToWindow()) return;
        try {
            if (!original.isValid()) throw new IllegalStateException("Task gone");
            mirror = (SurfaceControl) SurfaceControl.class.getMethod("mirrorSurface", SurfaceControl.class)
                    .invoke(null, original);
            if (mirror == null || !mirror.isValid()) throw new IllegalStateException("Mirror not available");
            try (SurfaceControl.Transaction tx = getRootSurfaceControl().buildReparentTransaction(mirror)) {
                tx.setLayer(mirror, -1).setVisibility(mirror, true).apply();
            }
            animateSize(true, null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
            Log.w(Zoom.TAG, "Mini preview unavailable", error);
            post(listener::failed);
        }
    }

    void animateSize(boolean expand, Runnable end) {
        if (animation != null) animation.cancel();
        animation = ValueAnimator.ofFloat(expand ? 0f : 1f, expand ? 1f : 0f);
        animation.setDuration(230);
        animation.setInterpolator(new PathInterpolator(.2f, .8f, .2f, 1f));
        animation.addUpdateListener(a -> {
            if (mirror == null || !mirror.isValid()) return;
            float progress = (float) a.getAnimatedValue();
            float scale = 1f + progress * ((float) destination.width() / source.width() - 1f);
            float dx = (source.left - destination.left) * (1f - progress);
            float dy = (source.top - destination.top) * (1f - progress);
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                tx.setScale(mirror, sourceScale * scale, sourceScale * scale).setPosition(mirror, dx, dy).apply();
            } catch (RuntimeException error) {
                a.cancel();
                post(listener::failed);
            }
            if (end != null && progress <= 0f) post(end);
        });
        animation.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (animation != null) animation.cancel();
        if (mirror != null) {
            try (SurfaceControl.Transaction tx = new SurfaceControl.Transaction()) {
                if (mirror.isValid()) tx.reparent(mirror, null).apply();
            } catch (RuntimeException error) {
                Log.w(Zoom.TAG, "Mini mirror detached", error);
            } finally {
                mirror.release();
                mirror = null;
            }
        }
        super.onDetachedFromWindow();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            x = event.getRawX();
            y = event.getRawY();
            dragged = false;
            tracking = event.getToolType(0) == MotionEvent.TOOL_TYPE_FINGER;
        } else if (action == MotionEvent.ACTION_CANCEL || event.getPointerCount() != 1) {
            tracking = false;
        } else if (tracking && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
            float dx = event.getRawX() - x, dy = event.getRawY() - y;
            dragged |= Math.hypot(dx, dy) > slop;
            if (action == MotionEvent.ACTION_UP) {
                tracking = false;
                if (dragged) listener.move(Math.round(dx), Math.round(dy));
                else if (event.getEventTime() - event.getDownTime() < ViewConfiguration.getLongPressTimeout())
                    listener.restore();
            }
        }
        return true;
    }
}
