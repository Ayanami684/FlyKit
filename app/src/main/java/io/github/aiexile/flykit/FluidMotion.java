package io.github.aiexile.flykit;

/** Animation in dp and animation milliseconds. The hit targets always belong to Swipe.Arc. */
final class FluidMotion {
    enum Exit {
        CANCEL(168), RETREAT(148), COMMIT(156), MENU(144);

        final int duration;
        Exit(int duration) { this.duration = duration; }
    }
    private static final float OPEN = 320;
    private final Swipe.Arc arc;
    private final float origin, side, firstDistance, openedAt;
    private final Spring pull = new Spring(), retreat = new Spring(), lead = new Spring(), tuck = new Spring();
    private boolean folded, hidden;
    private float furthest;
    private float direction, lastFrame = -1;
    private int choice;
    private Exit exit;
    final Slot[] slots;
    float dim;

    // The solution of the critically damped spring at the sample timestamp.
    // Intervening frames don't change the trajectory, even after a reversal.
    private static final class Spring {
        private static final float RATE = .049f;
        private float start = -1000, from, velocity, target;

        boolean moving(float time) { return time - start < 220; }

        float value(float time) {
            if (!moving(time)) return target;
            float t = Math.max(0, time-start);
            float delta = from-target;
            return target + (delta + (velocity + RATE*delta)*t)*(float)Math.exp(-RATE*t);
        }

        boolean aim(float next, float time) {
            if (next == target) return false;
            float t = Math.max(0, time-start);
            float slope = velocity + RATE*(from-target);
            from = value(time);
            velocity = moving(time) ? (velocity - RATE*slope*t)*(float)Math.exp(-RATE*t) : 0;
            start = time;
            target = next;
            return true;
        }
    }

    static final class Slot {
        final float angle, delay, fold;
        private final Spring focus = new Spring(), proximity = new Spring(), offset = new Spring();
        float x, y, scale, alpha, selected;
        private float vx, vy, vs, fitted;
        private float fromX, fromY, fromScale, fromAlpha, fromSelected;

        Slot(float angle, float direction) {
            this.angle = angle;
            fold = (direction-angle)*.62f;
            delay = Math.min(76, Math.abs(direction-angle)*68);
        }

        void place(float x, float y, float dt) {
            if (dt > 0 && dt < 48) {
                vx = (x-this.x)/dt;
                vy = (y-this.y)/dt;
            } else if (dt != 0) {
                vx = vy = vs = 0;
            }
            this.x = x;
            this.y = y;
        }

        void fit(Slot next, float radius) {
            float gap = (float)Math.hypot(x-next.x,y-next.y) - radius*(fitted+next.fitted);
            if (gap >= 3) return;
            // Keep some daylight between glyphs even when all seven slots are
            // used. The less prominent neighbor absorbs more of the squeeze.
            float squeeze = (3-gap)/radius * ease(Math.min(alpha,next.alpha)/.55f);
            float share = .5f + .32f*(next.selected-selected);
            fitted -= squeeze*share;
            next.fitted -= squeeze*(1-share);
        }

        void capture() {
            fromX = x;
            fromY = y;
            fromScale = scale;
            fromAlpha = alpha;
            fromSelected = selected;
        }
    }

    FluidMotion(Swipe.Arc arc, float x, float y) {
        this(arc, x, y, 0);
    }

    private FluidMotion(Swipe.Arc arc, float x, float y, float time) {
        this.arc = arc;
        openedAt = time;
        side = arc.left ? 1 : -1;
        origin = arc.left ? 0 : arc.width;
        direction = direction(x,y);
        furthest = firstDistance = Math.min(arc.radius,(float)Math.hypot(x-origin,arc.height-y));
        slots = new Slot[arc.count];
        for (int i=0; i<slots.length; i++)
            slots[i] = new Slot((float)Math.toRadians(arc.degrees(i)), direction);
    }

    private float direction(float x, float y) {
        return (float)Math.atan2(Math.abs(x-origin), Math.max(0,arc.height-y));
    }

    private static float unit(float v) { return Math.min(1,Math.max(0,v)); }

    private static float ease(float v) {
        v = unit(v);
        return v*v*(3-2*v);
    }

    boolean folded() { return folded; }

    void fold(float time) {
        folded = true;
        tuck.aim(1, time);
        for (Slot s : slots) s.focus.aim(0, time);
    }

    FluidMotion reopen(float x, float y, float time) {
        // A hidden wheel can start a new directional fan. While still visible
        // redirect the same springs without changing any displayed property.
        if (hidden) return new FluidMotion(arc, x, y, time);
        folded = false;
        furthest = 0;
        tuck.aim(0, time);
        return this;
    }

    boolean point(float x, float y, int index, float time) {
        direction = direction(x,y);
        float distance = (float)Math.hypot(x-origin,arc.height-y);
        float over = distance - arc.radius;
        boolean changed = pull.aim(10*over/(56+Math.abs(over)),time);
        // A fast swipe can reach a slot before its entrance has settled. Let
        // the thumb advance the fan, never wind its clock backwards.
        furthest = Math.max(furthest,Math.min(distance,arc.radius));
        if (time-openedAt < 125) changed |= lead.aim(48*ease((furthest-firstDistance)/115),time);
        // Deliberate inward travel draws the fan in with the finger. Starting
        // close to the corner, resting and tiny reversals must not collapse it.
        float back = ease((furthest-distance-12)/72) * ease((-over-32)/(arc.radius-85));
        changed |= retreat.aim(back,time);
        float near = ease((distance-34)/(arc.radius-65)) * ease((92-over)/65);
        // One moving area of influence. It leads the thumb on approach, then
        // parts the neighboring icons as the finger travels along the arc.
        float width = Math.min(.39f, (float)Math.toRadians(84.0/arc.count));
        for (int i=0; i<slots.length; i++) {
            Slot s = slots[i];
            float d = (s.angle-direction)/width;
            float weight = near * ease(1-Math.abs(d)/1.85f);
            float push = Math.signum(d) * near * ease(Math.abs(d)/.85f) * ease((2.35f-Math.abs(d))/1.4f);
            float drift = i == index ? -Math.max(-4,Math.min(4, d*8)) : 0;
            changed |= s.proximity.aim(weight,time);
            float fold = (direction-s.angle)*arc.radius*.22f*back;
            changed |= s.offset.aim(i == index ? drift : 7*push+fold,time);
            changed |= s.focus.aim(i == index ? 1 : 0,time);
        }
        return changed;
    }

    void rest(float time) {
        pull.aim(0,time);
        retreat.aim(0,time);
        for (Slot s : slots) {
            s.proximity.aim(0,time);
            s.focus.aim(0,time);
            s.offset.aim(0,time);
        }
    }

    // The radius leads the spread, and size catches up just after the peak.
    // The three responses start at rest and end without a visible second bounce.
    private static float spring(float t, float damping, float frequency) {
        if (t <= 0) return 0;
        if (t >= OPEN) return 1;
        return 1 - (float)(Math.exp(-damping*t) * (Math.cos(frequency*t)
                + damping/frequency*Math.sin(frequency*t)));
    }

    boolean frame(float time) {
        float back = retreat.value(time), advance = lead.value(time);
        float fold = unit(tuck.value(time));
        hidden = folded && fold >= .98f;
        float entrance = time-openedAt+advance;
        dim = ease(entrance/185)*(1-.32f*back)*(1-ease(fold/.98f));
        float drag = pull.value(time);
        boolean moving = pull.moving(time) || retreat.moving(time) || tuck.moving(time);
        float dt = lastFrame < 0 ? -1 : time-lastFrame;
        lastFrame = time;
        for (Slot s : slots) {
            float t = entrance-s.delay;
            float reach = spring(t,.0175f,.0205f);
            float spread = spring(t,.024f,.016f);
            float size = spring(t-10,.017f,.021f);
            float focus = s.focus.value(time), near = s.proximity.value(time);
            float angle = s.angle + s.fold*(1-spread) + s.offset.value(time)/arc.radius;
            float radius = arc.radius*(.23f+.77f*reach) + (drag + 7*near + 6*focus)*reach;
            float scale = (.18f+.82f*size)*(1 + .13f*near + .19f*focus);
            radius *= (1-.36f*back)*(1-.9f*fold);
            scale *= (1-.39f*back)*(1-.84f*fold);
            float x = radius*(float)Math.sin(angle), y = radius*(float)Math.cos(angle);
            // Preserve edge clearance for the end slots on a full seven-icon arc.
            float margin = arc.iconRadius*scale + 2;
            x = Math.max(margin, x);
            y = Math.max(margin, y);
            s.place(origin+side*x,arc.height-y,dt);
            s.fitted = scale;
            s.alpha = hidden ? 0 : ease(t/88)*(1-ease((fold-.42f)/.56f));
            s.selected = focus;
            moving |= t < OPEN+10 || s.focus.moving(time) || s.proximity.moving(time) || s.offset.moving(time);
        }
        for (int i=1; i<slots.length; i++) slots[i-1].fit(slots[i],arc.iconRadius);
        for (Slot s : slots) {
            if (dt > 0 && dt < 48) s.vs = (s.fitted-s.scale)/dt;
            s.scale = s.fitted;
        }
        return !hidden && moving;
    }

    void beginExit(Exit reason, int index) {
        exit = reason;
        choice = index;
        for (Slot s : slots) s.capture();
    }

    void retract(float progress) {
        float coast = exit == Exit.MENU ? 0 : exit.duration * progress * (float)Math.pow(1-progress, 9);
        for (int i=0; i<slots.length; i++) {
            Slot s = slots[i];
            float delta = direction-s.angle;
            float delay = .16f * unit(Math.abs(delta));
            float t = unit((progress-delay)/(1-delay));
            float fall = t*t*(1.28f-.28f*t);
            // Momentum decays quickly so releasing halfway through the fan
            // never completes the old entrance before heading back.
            float x = s.fromX + s.vx*coast, y = s.fromY + s.vy*coast;
            float scale = s.fromScale + s.vs*coast;
            if (exit == Exit.MENU) {
                Slot anchor = slots[choice];
                float gather = .65f*ease(t);
                x += (anchor.fromX-x)*gather;
                y += (anchor.fromY-y)*gather;
                scale *= 1-gather;
                // The menu has already committed the same icon at this position.
                // Drawing a second copy leaves a blue trail as the menu moves.
                s.alpha = i == choice ? 0 : s.fromAlpha*(1-ease(progress*1.42f));
            } else if (exit == Exit.COMMIT && i == choice) {
                // A short confirmation pulse stays on the chosen target as
                // the rest of the fan folds away. Launch never waits for it.
                scale *= 1-.12f*ease(t/.24f)+.32f*ease((t-.24f)/.65f);
                s.alpha = s.fromAlpha*(1-ease((t-.28f)/.72f));
            } else {
                if (exit == Exit.RETREAT) fall = ease(t);
                float bend = delta*.9f*fall*(1-fall);
                float dx = (x-origin)*side, dy = arc.height-y;
                x = origin+side*(dx+dy*bend)*(1-.9f*fall);
                y = arc.height-(dy-dx*bend)*(1-.9f*fall);
                scale *= 1-.84f*fall;
                s.alpha = s.fromAlpha*(1-ease((t-.46f)/.54f));
            }
            s.x = x;
            s.y = y;
            s.scale = scale;
            s.selected = s.fromSelected*(1-ease(progress*1.7f));
        }
    }
}
