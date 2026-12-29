package io.github.aiexile.flykit;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.util.List;

/** Flyme arc. Touch is enabled only for a second selection after an empty release. */
@android.annotation.SuppressLint("ViewConstructor")
final class StripView extends View {
    static final int PANEL = 2024;
    private final WindowManager wm;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final List<Zoom.Entry> apps;
    private final Swipe.Arc arc;
    private final GestureTrace trace;
    private long lastDraw;
    private int frames;
    private final float density, slop;
    private final RectF bounds;
    private final Path clip = new Path();
    private final float[] progress, from;
    private final long[] changed;
    private long start, end;
    private boolean closed;
    private java.util.function.IntConsumer tapListener;
    private int tapStart=-1;
    private OnBackInvokedDispatcher dispatcher;
    private final OnBackInvokedCallback back=this::cancelTap;
    int selected = -1;

    private static PathInterpolator curve(float a,float b,float c,float d) { return new PathInterpolator(a,b,c,d); }
    private static final PathInterpolator FADE=curve(.33f,0,.67f,1), PRESS=curve(.33f,0,.66f,1);
    private static final PathInterpolator[] IN = {
        curve(.24f,.17f,.53f,.82f),curve(.24f,.74f,.53f,.92f),curve(.24f,.55f,.53f,.8f),
        curve(.19f,-7.6f,.48f,1),curve(.19f,.31f,.48f,1),curve(.19f,1.23f,.67f,1)
    };
    private static final PathInterpolator[] OUT = {
        curve(.17f,0,.53f,-6.56f),curve(.17f,0,.53f,.7f),curve(.33f,0,.53f,-.22f),
        curve(.19f,-.06f,.32f,1),curve(.19f,0,.32f,1),curve(.19f,.06f,.32f,1)
    };

    StripView(Context window, Zoom.Config config, Swipe swipe, float x, float y, float density, GestureTrace trace) {
        super(window);
        this.trace = trace;
        this.density = density;
        slop = ViewConfiguration.get(window).getScaledTouchSlop()/density;
        wm = window.getSystemService(WindowManager.class);
        apps = config.apps();
        arc = new Swipe.Arc(swipe,apps.size());
        progress = new float[arc.count]; from = new float[arc.count]; changed = new long[arc.count];
        float r=arc.iconRadius;
        bounds=new RectF(-r,-r,r,r);
        clip.addCircle(0,0,r,Path.Direction.CW);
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
        releaseTap();
        if (!closed && getParent()!=null) {
            closed=true;
            trace.mark("wheel remove frames=" + frames);
            try { wm.removeViewImmediate(this); }
            catch (RuntimeException error) { android.util.Log.w(Zoom.TAG,"Panel close",error); }
        }
    }

    // During the original drag SystemUI must never take keyboard focus. The
    // second-tap popup owns Back only until a selection, dismissal or timeout.
    void waitForTap(java.util.function.IntConsumer callback) {
        tapListener=callback;
        WindowManager.LayoutParams lp=(WindowManager.LayoutParams)getLayoutParams();
        lp.flags &= ~(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        lp.flags |= WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM;
        wm.updateViewLayout(this,lp);
        dispatcher=findOnBackInvokedDispatcher();
        if (dispatcher!=null) dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY,back);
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

    void releaseForMenu() {
        stopInput(true);
        // A stalled SystemUI main thread must never leave the wheel on screen.
        postDelayed(this::close,250);
    }

    void closeForMenu(boolean fade) {
        if (closed) return;
        if (!fade || !isAttachedToWindow()) { close(); return; }
        animate().alpha(0f).setDuration(110).withEndAction(this::close).start();
    }

    void dismiss() {
        trace.mark("wheel dismiss");
        stopInput(false);
        long now = SystemClock.uptimeMillis();
        end = Math.max(now,start+380);
        if (selected >= 0) mark(selected,now);
        postInvalidateOnAnimation();
        postDelayed(this::close,Math.max(0,end-now)+220);
    }

    private void mark(int i,long time) {
        if (i<0) return;
        from[i]=progress[i]; changed[i]=time;
    }
    void update(float x, float y) {
        int next = arc.index(x,y,slop);
        if (next==selected) return;
        long now=SystemClock.uptimeMillis();
        mark(selected,now); mark(next,now);
        selected=next;
        if (next>=0 && isAttachedToWindow()) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        long now=SystemClock.uptimeMillis();
        if (++frames == 1) {
            trace.mark("wheel draw first hw=" + canvas.isHardwareAccelerated());
            if (canvas.isHardwareAccelerated())
                getViewTreeObserver().registerFrameCommitCallback(() -> trace.mark("wheel first frame committed"));
        } else if (frames<=4 || (now-lastDraw>24 && (now-start<400 || end>0 && lastDraw>=end))) {
            trace.mark("wheel draw frame=" + frames + " gapMs=" + (now-lastDraw));
        }
        lastDraw=now;
        boolean exit=end>0 && now>=end;
        float elapsed=now-(exit?end:start);
        boolean first=elapsed<(exit?100:130);
        float t=Math.min(1,exit?(first?elapsed/100:(elapsed-100)/100):(first?elapsed/130:(elapsed-130)/250));
        PathInterpolator[] path=exit?OUT:IN;
        int k=first?0:3;
        float rot=path[k].getInterpolation(t), size=path[k+1].getInterpolation(t), move=path[k+2].getInterpolation(t);
        float alpha=exit?(first?1-FADE.getInterpolation(t):0):(first?FADE.getInterpolation(t):1);
        float degrees=exit?(first?5*rot:5-275*rot):(first?-270+275*rot:5-5*rot);
        float scale=exit?(first?1+.05f*size:1.05f-.25f*size):(first?.8f+.25f*size:1.05f-.05f*size);
        float reach=exit?(first?1:1-move):(first?move:1);
        float offset=first?move:1-move;
        float shift=(arc.left?18:-18)*offset/density;
        float x0=arc.left?0:arc.width;
        boolean redraw=elapsed<(exit?200:380) || (end>0 && !exit);
        // Preserve contrast for the translucent white ring on bright ColorOS surfaces.
        canvas.drawColor(Color.argb(Math.round(alpha*62),0,0,0));
        canvas.scale(density,density);
        for(int i=0;i<arc.count;i++) {
            boolean pressed=selected==i && end==0;
            float f=Math.min(1,(now-changed[i])/130f);
            progress[i]=from[i]+((pressed?1:0)-from[i])*PRESS.getInterpolation(f);
            redraw |= f<1;
            canvas.save();
            canvas.translate(x0+(arc.x(i)-x0)*reach+shift,arc.height+(arc.y(i)-arc.height)*reach);
            canvas.rotate(degrees);
            canvas.scale(scale,scale);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setAlpha(Math.round(255*alpha));
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawBitmap(apps.get(i).icon(),null,bounds,paint);
            canvas.restore();
            float ring=arc.ring*progress[i];
            if(ring>0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setAlpha(Math.round(64*alpha));
                paint.setStrokeWidth(ring);
                canvas.drawCircle(0,0,arc.iconRadius+ring/2,paint);
            }
            canvas.restore();
        }
        if(redraw && !closed) postInvalidateOnAnimation();
    }
}
