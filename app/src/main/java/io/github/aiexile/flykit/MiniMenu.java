package io.github.aiexile.flykit;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.*;
import android.view.*;
import android.view.WindowManager.LayoutParams;
import android.view.animation.PathInterpolator;
import java.util.function.Consumer;

/** Flyme 12.7 uses a dim scrim and two circular actions, centred on the long axis. */
@SuppressLint("ViewConstructor")
final class MiniMenu extends View {
    enum Action { DISMISS, SOUND, SIZE }
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final boolean muted, large, soundEnabled, sizeEnabled;
    private final Consumer<Action> callback;
    private Action down;
    private float radius, gap;
    private boolean vertical;

    MiniMenu(Context context, boolean muted, boolean large, boolean soundEnabled, boolean sizeEnabled,
             Consumer<Action> callback) {
        super(context);
        this.muted = muted;
        this.large = large;
        this.callback = callback;
        this.soundEnabled = soundEnabled;
        this.sizeEnabled = sizeEnabled;
        String sound = muted ? "取消静音" : "静音";
        String size = large ? "缩小迷你窗" : "放大迷你窗";
        setContentDescription(!soundEnabled ? size : !sizeEnabled ? sound : sound + "，" + size);
    }

    // ColorOS system_server panel, limited to the task rectangle while the menu is showing.
    static final int PANEL_TYPE = 2024;

    @SuppressLint("RtlHardcoded") // Absolute display coordinates, including on RTL devices.
    static LayoutParams params(Rect bounds) {
        LayoutParams p = new LayoutParams(bounds.width(), bounds.height(), PANEL_TYPE,
                LayoutParams.FLAG_NOT_FOCUSABLE | LayoutParams.FLAG_NOT_TOUCH_MODAL
                | LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH | LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = bounds.left;
        p.y = bounds.top;
        p.setFitInsetsTypes(0);
        p.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setTitle("FlyKit.MiniMenu");
        return p;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        setAlpha(0f);
        setScaleX(.94f);
        setScaleY(.94f);
        animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(185)
                .setInterpolator(new PathInterpolator(.2f, .8f, .2f, 1f)).start();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        vertical = h >= w;
        float shortSide = Math.min(w, h);
        radius = Math.min(shortSide * (large ? .176f : .192f), Math.max(w, h) * .19f);
        gap = !soundEnabled || !sizeEnabled ? 0 : Math.min(Math.max(w, h) * .245f, shortSide * (large ? .258f : .302f));
    }

    @Override protected void onDraw(Canvas canvas) {
        float corner = Math.min(getWidth(), getHeight()) * .065f;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0x33000000);
        canvas.drawRoundRect(0, 0, getWidth(), getHeight(), corner, corner, paint);
        canvas.translate(getWidth() * .5f, getHeight() * .5f);
        if (soundEnabled) button(canvas, Action.SOUND, -gap);
        if (sizeEnabled) button(canvas, Action.SIZE, gap);
    }

    private void button(Canvas c, Action action, float offset) {
        c.save();
        c.translate(vertical ? 0 : offset, vertical ? offset : 0);
        float scale = radius / 32f * (down == action ? .91f : 1f);
        c.scale(scale, scale);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xe8ffffff);
        c.drawCircle(0, 0, 32, paint);
        paint.setColor(Color.BLACK);
        if (action == Action.SOUND) {
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3f);
            path.rewind();
            path.moveTo(-12,-5); path.lineTo(-8,-5); path.lineTo(-1,-10);
            path.lineTo(-1,10); path.lineTo(-8,5); path.lineTo(-12,5); path.close();
            c.drawPath(path, paint);
            if (muted) {
                c.drawArc(-6,-7,7,7,-47,94,false,paint);
                c.drawArc(-11,-12,13,12,-48,96,false,paint);
            } else {
                c.drawLine(5,-3.5f,12,3.5f,paint);
                c.drawLine(5,3.5f,12,-3.5f,paint);
            }
        } else {
            c.rotate(45f);
            for (int i = 0; i < 2; i++) {
                if (large) { c.save(); c.translate(19, 0); c.scale(-1, 1); }
                path.rewind();
                path.moveTo(19,0); path.lineTo(10,-5.4f); path.lineTo(10,5.4f); path.close();
                c.drawPath(path, paint);
                c.drawRect(2,-1.55f,12,1.55f,paint);
                if (large) c.restore();
                c.rotate(180f);
            }
        }
        c.restore();
    }

    private Action hit(float x, float y) {
        float dx = x - getWidth() * .5f, dy = y - getHeight() * .5f;
        float along = vertical ? dy : dx, across = vertical ? dx : dy;
        if (Math.hypot(Math.abs(along) - gap, across) > radius * 1.12f) return Action.DISMISS;
        if (!sizeEnabled) return Action.SOUND;
        if (!soundEnabled) return Action.SIZE;
        return along < 0 ? Action.SOUND : Action.SIZE;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_OUTSIDE -> callback.accept(Action.DISMISS);
            case MotionEvent.ACTION_DOWN -> down = hit(e.getX(), e.getY());
            case MotionEvent.ACTION_UP -> {
                Action action = down;
                down = null;
                if (action != null && action == hit(e.getX(), e.getY())) callback.accept(action);
            }
            case MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> down = null;
        }
        invalidate();
        return true;
    }
}
