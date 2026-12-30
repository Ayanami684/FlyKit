package io.github.aiexile.flykit;

/** All coordinates are in dp, measured from physical screen edges. */
final class Swipe {
    static final int MAX = 6, BOTH = 0, LEFT = 1, RIGHT = 2;
    static final float DEFAULT_CORNER = 48, MAX_CORNER = 56;
    static final float DRAW_DISTANCE = 50;
    static final float MIN_RADIUS = 200;
    final boolean left;
    final float width, height;
    private final float x0, y0;

    static boolean isReplayDown(long original, long down, long event) {
        return event == original && down == original - 1;
    }

    static boolean insideNavigation(float x,float y,float w,float h,int left,int right,int bottom) {
        return x <= left || x >= w-right || y >= h-bottom;
    }

    // The rounded edge cuts (sqrt(2) - 1) * r off the diagonal. Leave about
    // 30 dp of reachable starting area, bounded even for bad vendor metrics.
    static float cornerRadius(float roundDp) {
        if (!Float.isFinite(roundDp) || roundDp < 0) return DEFAULT_CORNER;
        return Math.min(MAX_CORNER, Math.max(40, 30 + .41421356f * roundDp));
    }

    static Swipe begin(float x, float y, float width, float height, int side, float radius) {
        if (Math.min(width,height) < 240 || y < height-radius || y > height || x < 0 || x > width) return null;
        if ((side == LEFT && x > width / 2) || (side == RIGHT && x < width / 2)) return null;
        if (Math.hypot(Math.min(x,width-x),height-y) > radius) return null;
        return new Swipe(x, y, width, height);
    }

    private Swipe(float x, float y, float w, float h) {
        x0=x; y0=y; width=w; height=h; left=x<w/2;
    }

    float edge(float x) { return left ? x : width-x; }
    float inward(float x) { return left ? x-x0 : x0-x; }
    boolean diagonal(float x, float y) {
        float dx = inward(x), up = y0-y;
        // Claim before a scrolling view crosses touch slop. The wheel still
        // needs an inward diagonal at DRAW_DISTANCE before it becomes visible.
        return dx >= 3 && up >= 3 && up >= dx*.30f && dx >= up*.30f;
    }
    boolean straight(float x, float y) {
        float dx=inward(x), up=y0-y;
        return Math.hypot(dx,up) >= 14 && (dx < up*.20f || up < dx*.20f);
    }
    boolean traveled(float x, float y) {
        return Math.hypot(inward(x),y0-y) > DRAW_DISTANCE;
    }
    boolean canShow(float x, float y) {
        return traveled(x,y) && diagonal(x,y);
    }
    boolean retreated(float x, float y) {
        // The original DOWN can be near the outer edge of a rounded corner.
        // Leave room for jitter just after crossing the 50 dp reveal threshold.
        return Math.hypot(edge(x),height-y) < DRAW_DISTANCE || Math.hypot(inward(x),y0-y) < 30;
    }

    // This pointer already belongs to the wheel. Clear both cancellation
    // limits by 12 dp before a return trip, even on rounded corners.
    boolean canReopen(float x, float y) {
        return Math.hypot(edge(x),height-y) >= DRAW_DISTANCE+12 && Math.hypot(inward(x),y0-y) >= 42;
    }

    static final class Arc {
        final float radius, width, height, iconRadius, ring, tapRadius;
        final boolean left;
        final int count;

        Arc(Swipe swipe, int count) {
            this(swipe.width, swipe.height, swipe.left, count);
        }
        Arc(float width, float height, boolean left, int count) {
            this.width=width; this.height=height; this.left=left;
            this.count=count;
            // Keep the chosen minimum on compact phones, cap reach on wide displays.
            radius=Math.max(MIN_RADIUS,Math.min(230,Math.min(width,height)*.52f));
            float chord=(float)(2*Math.sin(Math.toRadians(42.0/count)));
            float spacing=radius*chord;
            iconRadius=Math.min(22,(spacing-6)/2);
            ring=Math.min(3.25f,iconRadius*.15f);
            tapRadius=Math.min(25.25f,spacing/2);
        }
        double degrees(int i) {
            return 3.0 + (i+.5)*84.0/count;
        }
        float x(int i) {
            float inset = (float)(radius * Math.sin(Math.toRadians(degrees(i))));
            return left ? inset : width-inset;
        }
        float y(int i) { return height - (float)(radius*Math.cos(Math.toRadians(degrees(i)))); }
        int index(float x, float y, float slop) {
            float dx = left ? x : width-x, dy = height-y;
            double distance = Math.hypot(dx,dy);
            if (dx < 0 || dy < 0 || distance < radius-25.25 || distance > radius+25.25+slop) return -1;
            double angle = Math.toDegrees(Math.atan2(dx,dy));
            int nearest=(int)Math.round((angle-degrees(0))*count/84.0);
            nearest=Math.max(0,Math.min(count-1,nearest));
            return Math.abs(angle-degrees(nearest))<=45.0/count ? nearest : -1;
        }
        int tap(float x,float y) {
            for (int i=0;i<count;i++) if (Math.hypot(x-x(i),y-y(i)) <= tapRadius) return i;
            return -1;
        }
    }
}
