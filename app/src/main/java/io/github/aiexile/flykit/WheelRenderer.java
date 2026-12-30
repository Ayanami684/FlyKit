package io.github.aiexile.flykit;

import android.graphics.*;
import android.view.animation.PathInterpolator;
import java.util.List;

/** Shared by SystemUI and the settings demo. Positions are in dp, times in animation ms. */
final class WheelRenderer {
    static final int CLASSIC_IN = 380, CLASSIC_OUT = 200;
    static final PathInterpolator FADE = curve(.33f,0,.67f,1);
    private static final PathInterpolator PRESS = curve(.33f,0,.66f,1);
    private static final PathInterpolator[] IN = {
        curve(.24f,.17f,.53f,.82f),curve(.24f,.74f,.53f,.92f),curve(.24f,.55f,.53f,.8f),
        curve(.19f,-7.6f,.48f,1),curve(.19f,.31f,.48f,1),curve(.19f,1.23f,.67f,1)
    };
    private static final PathInterpolator[] OUT = {
        curve(.17f,0,.53f,-6.56f),curve(.17f,0,.53f,.7f),curve(.33f,0,.53f,-.22f),
        curve(.19f,-.06f,.32f,1),curve(.19f,0,.32f,1),curve(.19f,.06f,.32f,1)
    };

    private static PathInterpolator curve(float a,float b,float c,float d) {
        return new PathInterpolator(a,b,c,d);
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path clip = new Path();
    private final RectF bounds;
    private final Swipe.Arc arc;
    private final float density, origin;
    private final Icon[] icons;
    private FluidMotion motion;
    private final Paint shade;
    private float dim, rotation;

    private static final class Icon {
        final Bitmap image;
        final BitmapShader shader;
        final float x, y;
        float cx, cy, scale = 1, start = -1000, from, target, emphasis;

        Icon(Bitmap image, Swipe.Arc arc, int index, RectF bounds, boolean fluid) {
            this.image = image;
            cx = x = arc.x(index);
            cy = y = arc.y(index);
            if (fluid) {
                shader = new BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                Matrix matrix = new Matrix();
                matrix.setRectToRect(new RectF(0,0,image.getWidth(),image.getHeight()),bounds,Matrix.ScaleToFit.FILL);
                shader.setLocalMatrix(matrix);
            } else shader = null;
        }

        boolean press(float next, float time) {
            if (next == target) return false;
            from = emphasis;
            target = next;
            start = time;
            return true;
        }
    }

    WheelRenderer(Swipe.Arc arc, WheelStyle style, List<Bitmap> images, float density, float x, float y) {
        this.arc = arc;
        this.density = density;
        origin = arc.left ? 0 : arc.width;
        boolean fluid = style == WheelStyle.FLUID;
        motion = fluid ? new FluidMotion(arc,x,y) : null;
        shade = fluid ? new Paint(Paint.ANTI_ALIAS_FLAG) : null;
        if (fluid) shade.setShader(new RadialGradient(0,0,1,
                new int[]{0x380c182b,0x290c182b,0x000c182b},new float[]{0,.62f,1},Shader.TileMode.CLAMP));
        float r = arc.iconRadius;
        bounds = new RectF(-r,-r,r,r);
        clip.addCircle(0,0,r,Path.Direction.CW);
        icons = new Icon[arc.count];
        for (int i=0; i<arc.count; i++) icons[i] = new Icon(images.get(i),arc,i,bounds,fluid);
    }

    boolean point(float x, float y, int index, float time) {
        if (motion != null) return motion.point(x,y,index,time);
        boolean changed = false;
        for (int i=0; i<icons.length; i++) changed |= icons[i].press(i == index ? 1 : 0,time);
        return changed;
    }

    void rest(float time) {
        if (motion != null) motion.rest(time);
        else for (Icon icon : icons) icon.press(0,time);
    }

    boolean folded() { return motion != null && motion.folded(); }

    void fold(float time) { motion.fold(time); }

    void reopen(float x, float y, float time) { motion = motion.reopen(x,y,time); }

    void beginExit(FluidMotion.Exit reason, int index) {
        motion.beginExit(reason,index);
    }

    void retract(float progress) {
        motion.retract(progress);
    }

    MenuAnchor anchor(int index, int left, int top) {
        // A very fast flick may finish before the first visible frame.
        if (motion != null && motion.slots[index].alpha > 0) {
            FluidMotion.Slot s = motion.slots[index];
            return new MenuAnchor(left + s.x*density, top + s.y*density, 2*arc.iconRadius*s.scale*density);
        }
        Icon icon = icons[index];
        return new MenuAnchor(left + icon.cx*density, top + icon.cy*density, 2*arc.iconRadius*icon.scale*density);
    }

    boolean frame(float time, float classicExitAt) {
        if (motion != null) return motion.frame(time);
        boolean exit = time >= classicExitAt;
        float elapsed = exit ? time - classicExitAt : time;
        boolean first = elapsed < (exit ? 100 : 130);
        float t = Math.min(1, exit ? (first ? elapsed/100 : (elapsed-100)/100)
                : (first ? elapsed/130 : (elapsed-130)/250));
        PathInterpolator[] path = exit ? OUT : IN;
        int k = first ? 0 : 3;
        float rot = path[k].getInterpolation(t), size = path[k+1].getInterpolation(t), move = path[k+2].getInterpolation(t);
        dim = exit ? (first ? 1-FADE.getInterpolation(t) : 0) : (first ? FADE.getInterpolation(t) : 1);
        rotation = exit ? (first ? 5*rot : 5-275*rot) : (first ? -270+275*rot : 5-5*rot);
        float scale = exit ? (first ? 1+.05f*size : 1.05f-.25f*size) : (first ? .8f+.25f*size : 1.05f-.05f*size);
        float reach = exit ? (first ? 1 : 1-move) : (first ? move : 1);
        float shift = (arc.left ? 18 : -18) * (first ? move : 1-move) / density;
        boolean moving = elapsed < (exit ? CLASSIC_OUT : CLASSIC_IN);
        for (Icon icon : icons) {
            float f = Math.min(1, (time-icon.start)/130f);
            icon.emphasis = icon.from + (icon.target-icon.from)*PRESS.getInterpolation(f);
            moving |= f < 1;
            icon.cx = origin + (icon.x-origin)*reach + shift;
            icon.cy = arc.height + (icon.y-arc.height)*reach;
            icon.scale = scale;
        }
        return moving;
    }

    void draw(Canvas canvas, float opacity) {
        if (motion != null) {
            canvas.drawColor(Color.argb(Math.round(motion.dim * opacity * 68),0,0,0));
            drawFluid(canvas, opacity);
            return;
        }
        canvas.drawColor(Color.argb(Math.round(dim * 62),0,0,0));
        if (dim <= 0) return;
        for (Icon icon : icons) {
            canvas.save();
            canvas.translate(icon.cx, icon.cy);
            canvas.rotate(rotation);
            canvas.scale(icon.scale, icon.scale);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            paint.setAlpha(Math.round(255*dim));
            canvas.save();
            canvas.clipPath(clip);
            canvas.drawBitmap(icon.image,null,bounds,paint);
            canvas.restore();
            float ring = arc.ring*icon.emphasis;
            if (ring > 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setAlpha(Math.round(64*dim));
                paint.setStrokeWidth(ring);
                canvas.drawCircle(0,0,arc.iconRadius+ring/2,paint);
            }
            canvas.restore();
        }
    }

    // Shadows sit behind all glyphs. Keep the original thin ring attached to
    // each icon, including during a rapid change of selection.
    private void drawFluid(Canvas canvas, float opacity) {
        for (FluidMotion.Slot s : motion.slots) {
            if (s.alpha <= 0) continue;
            float r = arc.iconRadius*s.scale;
            canvas.save();
            canvas.translate(s.x,s.y + r*.12f);
            canvas.scale(r*1.36f,r*1.36f);
            shade.setAlpha(Math.round(s.alpha*opacity*172));
            canvas.drawCircle(0,0,1,shade);
            canvas.restore();
        }
        for (int i=0; i<icons.length; i++) {
            FluidMotion.Slot s = motion.slots[i];
            if (s.alpha <= 0) continue;
            float alpha = s.alpha*opacity;
            canvas.save();
            canvas.translate(s.x,s.y);
            canvas.scale(s.scale,s.scale);
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(icons[i].shader);
            paint.setAlpha(Math.round(255*alpha));
            canvas.drawCircle(0,0,arc.iconRadius,paint);
            float ring = arc.ring*s.selected;
            if (ring > 0) {
                paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(Color.WHITE);
                paint.setAlpha(Math.round(116*alpha));
                paint.setStrokeWidth(ring);
                canvas.drawCircle(0,0,arc.iconRadius+ring/2,paint);
            }
            canvas.restore();
        }
    }
}
