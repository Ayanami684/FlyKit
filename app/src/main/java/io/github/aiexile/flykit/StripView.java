package io.github.aiexile.flykit;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.util.ArrayList;

/** Flyme arc. Touch is enabled only for a second selection after an empty release. */
@android.annotation.SuppressLint("ViewConstructor")
final class StripView extends View {
    static final int PANEL = 2024;
    private final WindowManager wm;
    private final WheelRenderer renderer;
    private final boolean fluid, closeOnRelease;
    private final Swipe swipe;
    private final Swipe.Arc arc;
    private final GestureTrace trace;
    private long lastDraw;
    private int frames;
    private final float density, slop;
    private final float durationScale = ValueAnimator.areAnimatorsEnabled() ? ValueAnimator.getDurationScale() : 0;
    private long start, lastSample;
    private ValueAnimator retraction;
    private int menuIndex;
    private float classicExitAt = Float.POSITIVE_INFINITY;
    private boolean frozen, exiting;
    private final Runnable removeWheel = this::close;
    private Runnable afterClose;
    private boolean closed;
    private java.util.function.IntConsumer tapListener;
    private int tapStart=-1;
    private OnBackInvokedDispatcher dispatcher;
    private final OnBackInvokedCallback back=this::cancelTap;
    int selected = -1;

    StripView(Context window, Zoom.Config config, Swipe swipe, float x, float y, float density, GestureTrace trace) {
        super(window);
        this.swipe = swipe;
        this.trace = trace;
        this.density = density;
        slop = ViewConfiguration.get(window).getScaledTouchSlop()/density;
        wm = window.getSystemService(WindowManager.class);
        fluid = config.wheelStyle() == WheelStyle.FLUID;
        closeOnRelease = config.closeOnRelease();
        arc = new Swipe.Arc(swipe, config.apps().size());
        var images = new ArrayList<Bitmap>(arc.count);
        for (Zoom.Entry entry : config.apps()) images.add(entry.icon());
        renderer = new WheelRenderer(arc, config.wheelStyle(), images, density, x, y);
        update(x, y);
    }

    void show() {
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(-1,-1,PANEL,flags,PixelFormat.TRANSLUCENT);
        p.setTitle("FlyKit");
        p.setFitInsetsTypes(0);
        p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.gravity = Gravity.TOP | Gravity.START;
        start=SystemClock.uptimeMillis();
        wm.addView(this,p);
        post(() -> performHapticFeedback(HapticFeedbackConstants.LONG_PRESS));
    }

    private void releaseTap() {
        tapListener=null;
        if (dispatcher!=null) {
            dispatcher.unregisterOnBackInvokedCallback(back);
            dispatcher=null;
        }
    }

    void close() {
        if (closed) return;
        closed=true;
        if (retraction!=null) retraction.cancel();
        removeCallbacks(removeWheel);
        releaseTap();
        if (getParent()!=null) {
            trace.mark("wheel remove frames=" + frames);
            try { wm.removeViewImmediate(this); }
            catch (RuntimeException error) { android.util.Log.w(Zoom.TAG,"Panel close",error); }
        }
        if (afterClose!=null) afterClose.run();
    }

    // During the original drag SystemUI must never take keyboard focus. The
    // second-tap popup owns Back only until a selection, dismissal or timeout.
    boolean waitForTap(java.util.function.IntConsumer callback) {
        if (selected>=0 || closeOnRelease || renderer.folded()) return false;
        tapListener=callback;
        renderer.rest(elapsed(SystemClock.uptimeMillis()));
        invalidate();
        WindowManager.LayoutParams lp=(WindowManager.LayoutParams)getLayoutParams();
        lp.flags &= ~(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        lp.flags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        wm.updateViewLayout(this,lp);
        dispatcher=findOnBackInvokedDispatcher();
        if (dispatcher!=null) dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY,back);
        return true;
    }

    private void cancelTap() {
        if (tapListener!=null) {
            trace.mark("cancel tap");
            tapListener.accept(-1);
        }
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (tapListener!=null && event.getKeyCode()==KeyEvent.KEYCODE_BACK) {
            if (event.getAction()==KeyEvent.ACTION_UP && !event.isCanceled()) cancelTap();
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        trace.mark("wheel focus=" + focused);
        if (!focused && tapListener!=null) cancelTap();
    }

    boolean hitsIcon(MotionEvent e) {
        return arc.tap(e.getX()/density,e.getY()/density)>=0;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (tapListener==null || closed) return false;
        int what=event.getActionMasked();
        int index=arc.tap(event.getX()/density,event.getY()/density);
        if (what!=MotionEvent.ACTION_MOVE) trace.mark("tap action=" + what + " index=" + index);
        if (what==MotionEvent.ACTION_DOWN) tapStart=index;
        if (what==MotionEvent.ACTION_CANCEL || event.getPointerCount()!=1 || tapStart<0) {
            tapListener.accept(-1);
        } else if (what==MotionEvent.ACTION_UP) {
            tapListener.accept(index==tapStart ? index : -1);
        } else update(event.getX()/density,event.getY()/density);
        return true;
    }

    private void stopInput(boolean openingMenu) {
        if (tapListener!=null) {
            releaseTap();
            WindowManager.LayoutParams lp=(WindowManager.LayoutParams)getLayoutParams();
            lp.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            // Let the dialog take focus directly from the tap wheel. Otherwise
            // the underlying app briefly regains focus between the two windows.
            if (!openingMenu) {
                lp.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
                lp.flags &= ~WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
            }
            wm.updateViewLayout(this,lp);
        }
    }

    MenuAnchor releaseForMenu(int index) {
        stopInput(true);
        // Hold the last rendered position and size until the dialog commits its first frame.
        frozen = true;
        menuIndex = index;
        int[] location = new int[2];
        getLocationOnScreen(location);
        postDelayed(removeWheel, 250);
        return renderer.anchor(index, location[0], location[1]);
    }

    void closeForMenu(boolean animate) {
        if (closed) return;
        if (!animate || !isAttachedToWindow() || !ValueAnimator.areAnimatorsEnabled()) { close(); return; }
        if (fluid) dismiss(FluidMotion.Exit.MENU,menuIndex,null);
        else animate().alpha(0f).setDuration(110).withEndAction(removeWheel).start();
    }

    void dismiss() {
        dismiss(null);
    }

    void dismiss(Runnable afterClose) {
        dismiss(FluidMotion.Exit.CANCEL,-1,afterClose);
    }

    void dismiss(FluidMotion.Exit reason, int index, Runnable afterClose) {
        if (closed || exiting) return;
        exiting=true;
        trace.mark("wheel dismiss");
        stopInput(false);
        this.afterClose=afterClose;
        if (!isAttachedToWindow() || !isLaidOut() || !ValueAnimator.areAnimatorsEnabled()) {
            close();
            return;
        }
        removeCallbacks(removeWheel);
        if (!fluid) {
            // The Flyme exit follows the complete two-part spin. Capture tools used
            // immediate removal in this mode and must not wait for the full spin.
            if (afterClose != null) { close(); return; }
            float time = elapsed(SystemClock.uptimeMillis());
            renderer.rest(time);
            classicExitAt = Math.max(time, WheelRenderer.CLASSIC_IN);
            postInvalidateOnAnimation();
            postDelayed(removeWheel, Math.round((classicExitAt - time + WheelRenderer.CLASSIC_OUT)*durationScale) + 20);
            return;
        }
        // A held return is already moving toward the corner. Let that same
        // spring finish instead of restarting the exit on finger-up.
        if (renderer.folded()) {
            postDelayed(removeWheel, Math.round(FluidMotion.Exit.RETREAT.duration*durationScale) + 50);
            invalidate();
            return;
        }
        // Stop the entrance clock. A single animator carries every slot from
        // the last displayed frame, including partially revealed icons.
        frozen = true;
        renderer.beginExit(reason,index);
        postDelayed(removeWheel, Math.round(reason.duration*durationScale) + 100);
        retraction = ValueAnimator.ofFloat(0,1).setDuration(reason.duration);
        retraction.setInterpolator(null);
        retraction.addUpdateListener(animation -> {
            float t = animation.getAnimatedFraction();
            renderer.retract(t);
            setAlpha(1-WheelRenderer.FADE.getInterpolation(t));
            invalidate();
        });
        retraction.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                retraction = null;
                close();
            }
        });
        retraction.start();
    }

    // The renderer applies the fade to the scrim, shadows and icons itself.
    // Avoid allocating a full-screen compositing layer during dismissal.
    @Override protected boolean onSetAlpha(int alpha) {
        return fluid || super.onSetAlpha(alpha);
    }

    private float elapsed(long now) {
        return start == 0 || durationScale == 0 ? 0 : Math.max(0,now-start)/durationScale;
    }

    void update(float x, float y) {
        update(x,y,SystemClock.uptimeMillis());
    }

    // Process the actual order of samples. A single batched MOVE can cross
    // both thresholds. A lifted finger cannot reopen a canceled gesture.
    boolean trackCorner(MotionEvent event, java.util.function.BooleanSupplier allowed) {
        if (!fluid) return false;
        boolean changed = false;
        int n = event.getHistorySize();
        for (int i=0; i<=n; i++) {
            float x = (i<n ? event.getHistoricalX(i) : event.getX())/density;
            float y = (i<n ? event.getHistoricalY(i) : event.getY())/density;
            boolean opening = renderer.folded();
            if (opening) {
                if ((i==n && event.getActionMasked()==MotionEvent.ACTION_UP)
                        || !swipe.canReopen(x,y) || !allowed.getAsBoolean()) continue;
            } else if (!swipe.retreated(x,y)) continue;
            long sample = i<n ? event.getHistoricalEventTime(i) : event.getEventTime();
            lastSample = Math.max(Math.max(lastSample,lastDraw),sample);
            if (opening) {
                renderer.reopen(x,y,elapsed(lastSample));
                trace.mark("wheel reopened");
            } else {
                selected = -1;
                renderer.fold(elapsed(lastSample));
                trace.mark("wheel folded");
            }
            changed = true;
        }
        if (changed) invalidate();
        return changed;
    }

    void update(float x, float y, long eventTime) {
        if (renderer.folded()) return;
        int next = arc.index(x,y,slop);
        if (next != selected) {
            selected = next;
            if (next >= 0 && isAttachedToWindow()) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        lastSample = fluid ? Math.max(Math.max(lastSample,lastDraw),eventTime) : SystemClock.uptimeMillis();
        if (renderer.point(x,y,next,elapsed(lastSample))) invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        // Drawing time follows vsync. Do not sample a spring before the input
        // batch which retargeted it, including on high-refresh displays.
        long now = fluid ? Math.max(lastSample,android.view.animation.AnimationUtils.currentAnimationTimeMillis())
                : SystemClock.uptimeMillis();
        if (++frames == 1) {
            trace.mark("wheel draw first hw=" + canvas.isHardwareAccelerated());
            if (canvas.isHardwareAccelerated())
                getViewTreeObserver().registerFrameCommitCallback(() -> trace.mark("wheel first frame committed"));
        } else if (frames<=4 || (now-lastDraw>24 && (now-start<400 || exiting))) {
            trace.mark("wheel draw frame=" + frames + " gapMs=" + (now-lastDraw));
        }
        lastDraw=now;
        boolean redraw = !frozen && renderer.frame(durationScale == 0 ? 1000 : elapsed(now), classicExitAt);
        canvas.scale(density,density);
        renderer.draw(canvas, getAlpha());
        if (redraw && !closed) postInvalidateOnAnimation();
        else if (exiting && renderer.folded() && !closed) post(removeWheel);
    }
}
