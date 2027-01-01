package io.github.aiexile.flykit;

import android.app.KeyguardManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.graphics.Point;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.util.Log;
import android.view.*;
import java.lang.reflect.*;
import java.util.*;
import io.github.libxposed.api.*;
import io.github.libxposed.api.XposedInterface.Invoker;

/** The navigation hooks run only in primary SystemUI. Window resizing lives in system_server. */
public final class EdgeModule extends XposedModule {
    private static final String DETECTOR =
            "com.oplus.systemui.navigationbar.gesture.sidegesture.SideGestureDetector";
    private final HookReport report = new HookReport();
    private boolean host, started, installed;
    private volatile boolean disabled;
    private Field context, displaySize, sysUiFlags;
    private Method shouldRespond, displayId;
    private Field backEnabled, quickstepDisabled, pip, monitorCompat, inputMonitor;
    private Method claimPointers;
    private Field gestureConfig;
    private Method leftWidth, rightWidth, bottomHeight;
    private Invoker<?, Method> original;
    private ClassLoader loader;
    private volatile Controller controller;
    private int preparationFailures;
    private long nextPreparation;
    private record Claim(int device, long time, GestureTrace trace) {}
    private volatile Claim cornerClaim;

    @Override public void onModuleLoaded(ModuleLoadedParam p) {
        host = !p.isSystemServer() && Zoom.HOST.equals(p.getProcessName());
    }

    @Override public void onSystemServerStarting(SystemServerStartingParam p) {
        if (Build.VERSION.SDK_INT != 37) return;
        try {
            MiniController.install(this, p.getClassLoader(), report);
        } catch (Throwable t) {
            report.status(HookReport.MENU, false);
            report.status(HookReport.AUDIO, false);
            report.status(HookReport.RESIZE, false);
            log(Log.WARN, Zoom.TAG, "Mini caption hook unavailable", t);
        }
        try {
            SideResize.install(this, p.getClassLoader());
            report.status(HookReport.SIDE, true);
        } catch (Throwable t) {
            report.status(HookReport.SIDE, false);
            log(Log.WARN, Zoom.TAG, "Side resize control unavailable", t);
        }
        HookReport.listen(true, report::snapshot);
    }

    private Bundle uiReport() {
        Bundle reply = report.snapshot();
        reply.putString("framework", getFrameworkName() + " " + getFrameworkVersion());
        reply.putInt("api", getApiVersion());
        boolean ready = installed && !disabled && claimPointers != null;
        reply.putBoolean("ready", ready);
        reply.putBoolean(HookReport.GESTURE, ready);
        Controller state = controller;
        reply.putBoolean("initialized", state != null);
        reply.putBoolean("interior", bottomHeight != null && (state == null || !state.unavailable));
        Zoom.Config config = state == null ? null : state.zoom.config;
        int slots = 0;
        if (config != null) for (Zoom.Entry entry : config.apps())
            if (!BuildConfig.APPLICATION_ID.equals(entry.pkg())) slots++;
        reply.putInt("slots", slots);
        return reply;
    }

    @Override public void onPackageReady(PackageReadyParam p) {
        if (!host || started || !Zoom.HOST.equals(p.getPackageName()) || Build.VERSION.SDK_INT != 37) return;
        started = true;
        try {
            OutsideDismiss.install(this, p.getClassLoader());
            report.status(HookReport.OUTSIDE, true);
        } catch (Throwable t) {
            report.status(HookReport.OUTSIDE, false);
            log(Log.WARN, Zoom.TAG, "Outside tap control unavailable", t);
        }
        try {
            loader = p.getClassLoader();
            Class<?> type = Class.forName(DETECTOR, false, loader);
            context = RomAccess.field(type, Context.class, "mContext");
            displaySize = RomAccess.field(type, Point.class, "mDisplaySize");
            try {
                sysUiFlags = RomAccess.field(type, long.class, "mSysUiFlags");
            } catch (ReflectiveOperationException | RuntimeException e) {
                log(Log.WARN, Zoom.TAG, "Notification panel state unavailable", e);
            }
            shouldRespond = RomAccess.method(type, boolean.class, "shouldRespondToGesture");
            displayId = MotionEvent.class.getMethod("getDisplayId");
            try {
                backEnabled = RomAccess.field(type, boolean.class, "mIsBackGestureAllowed");
                quickstepDisabled = RomAccess.field(type, boolean.class, "mDisabledForQuickstep");
                pip = RomAccess.field(type, Rect.class, "mPipExcludedBounds");
                Class<?> handler = Class.forName(
                        "com.android.systemui.navigationbar.gestural.DisplayBackGestureHandlerImpl",false,loader);
                monitorCompat = RomAccess.field(handler, Object.class, "inputMonitorCompat");
                inputMonitor = RomAccess.field(monitorCompat.getType(), Object.class, "mInputMonitor");
                claimPointers = RomAccess.method(inputMonitor.getType(), void.class, "pilferPointers");
                gestureConfig=RomAccess.field(type, Object.class, "mSideGestureConfiguration");
                Class<?> zones=gestureConfig.getType();
                leftWidth=RomAccess.method(zones, int.class, "getSideGestureAreaWidthLeft");
                rightWidth=RomAccess.method(zones, int.class, "getSideGestureAreaWidthRight");
                bottomHeight=RomAccess.method(zones, int.class, "getBottomGestureAreaHeight");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                log(Log.WARN, Zoom.TAG, "Limited corner gesture support", e);
            }
            Method method = RomAccess.hook(type, void.class, "onMotionEventImpl", MotionEvent.class, Map.class);
            original = getInvoker(method).setType(new Invoker.Type.Origin());
            hook(method).intercept(this::interceptMotion);
            installed = true;
            prepareOnNavigationReady(type);
            handleHomeCancellation();
            traceRecents();
            log(Log.INFO, Zoom.TAG, "SideGestureDetector hook installed corners="+(claimPointers!=null));
        } catch (Throwable t) {
            log(Log.WARN, Zoom.TAG, "Unsupported SystemUI. No gesture hook.", t);
        } finally {
            HookReport.listen(false, this::uiReport);
        }
    }

    // Observe Shell directly: the main log buffer can roll over before a report.
    // Never alter arguments, animation state, exceptions or results.
    private void traceRecents() {
        String handler = "com.android.wm.shell.recents.RecentsTransitionHandler";
        try {
            for (String name : new String[]{handler, handler + "$RecentsController"}) {
                for (Method method : Class.forName(name, false, loader).getDeclaredMethods()) {
                    String event = method.getName();
                    int count = method.getParameterCount();
                    boolean watch = name.equals(handler) ? event.equals("startRecentsTransition")
                            : (event.equals("start") && count==4) || (event.equals("cancel") && count==3)
                            || (event.equals("finishInner") && count==6);
                    if (!watch) continue;
                    hook(method).intercept(chain -> {
                        if (event.equals("finishInner")) {
                            GestureTrace.recents("finish toHome=" + Boolean.TRUE.equals(chain.getArg(0)));
                        } else GestureTrace.recents(event);
                        return chain.proceed();
                    });
                    GestureTrace.recentsHooks++;
                }
            }
        } catch (Throwable error) { log(Log.WARN, Zoom.TAG, "Partial recents diagnostics", error); }
    }

    // Launcher returns its canceled DOWN/CANCEL pair to SystemUI. Replaying this
    // particular pair would terminate the still active corner pointer in InputDispatcher.
    private void handleHomeCancellation() {
        try {
            Class<?> injector=Class.forName("com.oplus.systemui.navigationbar.gesture.OplusInputInjector",false,loader);
            Method method=injector.getDeclaredMethod("notifyInjectEvent",MotionEvent.class,MotionEvent.class);
            if (method.getReturnType()!=void.class) return;
            hook(method).intercept(chain -> {
                Claim c=cornerClaim;
                if (c!=null && chain.getArg(0) instanceof MotionEvent down
                        && chain.getArg(1) instanceof MotionEvent cancel
                        && down.getActionMasked()==MotionEvent.ACTION_DOWN
                        && cancel.getActionMasked()==MotionEvent.ACTION_CANCEL
                        && down.getDeviceId()==c.device() && cancel.getDeviceId()==c.device()
                        && down.getEventTime()==c.time() && (Integer)displayId.invoke(down)==Display.DEFAULT_DISPLAY) {
                    c.trace().mark("home canceled replay suppressed");
                    Log.d(Zoom.TAG,"Skipped canceled Home copy");
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable error) { log(Log.WARN,Zoom.TAG,"Home replay hook unavailable",error); }
    }

    // Preload icons when SystemUI enables back gestures. Keep lazy setup on DOWN
    // for firmware where this notification is missing.
    private void prepareOnNavigationReady(Class<?> type) {
        try {
            Field thread=RomAccess.field(type, Handler.class, "mGestureUIHandler"), display=RomAccess.field(type, int.class, "mDisplayId");
            hook(RomAccess.hook(type, void.class, "setIsBackGestureAllowed",boolean.class)).intercept(chain -> {
                Object result=chain.proceed();
                try {
                    Object target=chain.getThisObject();
                    Handler h=(Handler)thread.get(target);
                    if (h!=null && display.getInt(target)==Display.DEFAULT_DISPLAY) {
                        h.post(() -> {
                            try {
                                if (!disabled && Boolean.TRUE.equals(backEnabled.get(target))) prepare(target);
                                else if (controller!=null && controller.primary==target) controller.suspend();
                            } catch (Throwable error) { Log.w(Zoom.TAG,"Gesture preparation",error); }
                        });
                    }
                } catch (Throwable error) { Log.w(Zoom.TAG,"Navigation state",error); }
                return result;
            });
        } catch (Throwable error) { log(Log.WARN,Zoom.TAG,"Using lazy gesture setup",error); }
    }

    private void prepare(Object target) throws ReflectiveOperationException {
        if (controller==null) {
            if (SystemClock.uptimeMillis() < nextPreparation) return;
            Controller candidate;
            try {
                candidate = new Controller((Context)context.get(target));
            } catch (RuntimeException | ReflectiveOperationException error) {
                // During a restart the first navigation DOWN may precede the app or Zoom service.
                // Retry only construction, before any receivers or observers have been registered.
                if (++preparationFailures > 3) throw error;
                long delay = 1000L << (preparationFailures - 1);
                nextPreparation = SystemClock.uptimeMillis() + delay;
                GestureTrace.navigation("wheel init retryMs=" + delay + " " + error.getClass().getSimpleName());
                new Handler(Looper.myLooper()).postDelayed(() -> {
                    try {
                        if (!disabled && controller==null && backEnabled!=null && backEnabled.getBoolean(target))
                            prepare(target);
                    } catch (Throwable e) { Log.w(Zoom.TAG, "Gesture preparation", e); }
                }, delay);
                return;
            }
            controller = candidate;
            try {
                candidate.start();
            } catch (RuntimeException | LinkageError error) {
                // A partially registered controller must never be registered again.
                fail(error);
                return;
            }
        }
        if (controller.handler.getLooper()!=Looper.myLooper()) return;
        controller.primary=target;
        controller.syncCorners();
    }

    private Object interceptMotion(XposedInterface.Chain chain) throws Throwable {
        if (disabled || !(chain.getArg(0) instanceof MotionEvent e)) return chain.proceed();
        Object target = chain.getThisObject();
        // ColorOS may turn its replayed DOWN into CANCEL inside proceed(). Until
        // we claim the real stream, let the system handle its copy on its own.
        if (controller != null && controller.replay(target, e)) {
            return controller.claimed ? null : chain.proceed();
        }
        // After sending CANCEL to the detector, keep the remainder of this one stream local.
        if (controller != null && controller.owns(target, e)) {
            try { controller.consume(e); } catch (Throwable t) { fail(t); }
            return null;
        }
        // OplusInputInjector can subtract 1 ms from the original MotionEvent in
        // place when forwarding an excluded edge DOWN. MOVE keeps the original time.
        long streamTime = e.getDownTime();
        Object result = chain.proceed();
        try {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && Looper.myLooper() != null
                    && (Integer)displayId.invoke(e)==Display.DEFAULT_DISPLAY && (controller==null || controller.primary!=target)) {
                prepare(target);
            }
            if (!disabled && controller != null && controller.handler.getLooper() == Looper.myLooper()) {
                controller.observe(target, e, (Map<?, ?>) chain.getArg(1), streamTime);
            }
        } catch (Throwable t) { fail(t); }
        return result;
    }

    private void fail(Throwable t) {
        disabled = true;
        GestureTrace.navigation("gesture disabled " + t.getClass().getSimpleName());
        if (controller != null && controller.trace != null)
            controller.trace.mark("error " + t.getClass().getSimpleName());
        if (controller != null) controller.suspend();
        Log.w(Zoom.TAG, "Gesture extension disabled until SystemUI restarts", t);
    }

    private final class Controller {
        final Handler handler = new Handler(Looper.myLooper());
        final Zoom zoom;
        final Context app;
        private Object primary, detector;
        private CornerInput corners;
        private CornerRadii radii;
        private boolean interior;
        private volatile boolean unavailable;
        private Zoom.Config snapshot;
        private Swipe swipe;
        private GestureTrace trace;
        private StripView panel;
        private MoreMenu menu;
        private Context window;
        private float density, downX, downY;
        private final int touchSlop;
        private int pointerId, deviceId;
        private long downTime, replayTime = -1;
        private final GesturePolicy policy;
        private boolean claimed, waiting, revealBlocked;
        private final java.util.function.BooleanSupplier allowReopen = this::canReopen;
        private final Runnable timeout = () -> {
            if (panel != null) finishSelection(-1);
            else clear("timeout");
        };
        private final Runnable retryCorners = this::syncCorners;
        private int inputFailures;
        private final Runnable retryInput = this::syncCorners;

        Controller(Context c) throws ReflectiveOperationException {
            app = c.getApplicationContext();
            touchSlop = ViewConfiguration.get(app).getScaledTouchSlop();
            radii = CornerRadii.read(app);
            policy = new GesturePolicy(app,loader);
            zoom = new Zoom(app, loader, () -> handler.post(this::syncCorners));
        }

        private void watchConfig(int attempt) {
            if (disabled) return;
            try {
                app.getContentResolver().registerContentObserver(ConfigProvider.URI, false, new ContentObserver(handler) {
                    @Override public void onChange(boolean self) {
                        suspend("config changed");
                        zoom.config = null;
                        zoom.refresh();
                    }
                });
            } catch (RuntimeException error) {
                if (attempt >= 4) { fail(error); return; }
                GestureTrace.navigation("wheel observer unavailable " + error.getClass().getSimpleName());
                handler.postDelayed(() -> watchConfig(attempt + 1), 1000L << attempt);
                return;
            }
            // Re-read changes we may have missed before the observer could attach.
            if (app.getSystemService(UserManager.class).isUserUnlocked()) zoom.refresh();
        }

        void start() {
            IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS);
            filter.addAction(Intent.ACTION_USER_UNLOCKED);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
            filter.addAction("android.intent.action.USER_SWITCHED");
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (Intent.ACTION_CLOSE_SYSTEM_DIALOGS.equals(i.getAction())) {
                        if (waiting || menu != null) clear("close system dialogs");
                        return;
                    }
                    if (Intent.ACTION_USER_PRESENT.equals(i.getAction()) || Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                        zoom.refreshIfMissing();
                        syncCorners();
                        // Keyguard may stay locked for a few frames after USER_PRESENT.
                        handler.removeCallbacks(retryCorners);
                        handler.postDelayed(retryCorners,700);
                        return;
                    }
                    suspend();
                    if (!Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                        window = null;
                        radii = CornerRadii.read(app);
                        zoom.menuCache = new MenuCache(zoom);
                        zoom.refresh();
                    }
                }
            }, filter, null, handler, Context.RECEIVER_NOT_EXPORTED);
            IntentFilter packages = new IntentFilter();
            packages.addAction(Intent.ACTION_PACKAGE_ADDED);
            packages.addAction(Intent.ACTION_PACKAGE_REMOVED);
            packages.addAction(Intent.ACTION_PACKAGE_CHANGED);
            packages.addDataScheme("package");
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    if (disabled || zoom.config == null) return;
                    zoom.menuCache = new MenuCache(zoom);
                    handler.removeCallbacks(retryCorners);
                    handler.postDelayed(retryCorners, 1000);
                }
            }, packages, null, handler, Context.RECEIVER_NOT_EXPORTED);
            watchKeyguard();
            watchConfig(0);
        }

        // A SystemUI restart can keep Keyguard up past the USER_PRESENT retry.
        // Use the host's existing permission and the same looper as the input receiver.
        @android.annotation.SuppressLint("MissingPermission") // Checked on SystemUI, not the settings APK.
        private void watchKeyguard() {
            try {
                if (app.checkSelfPermission(android.Manifest.permission.SUBSCRIBE_TO_KEYGUARD_LOCKED_STATE)
                        != PackageManager.PERMISSION_GRANTED) return;
                app.getSystemService(KeyguardManager.class).addKeyguardLockedStateListener(handler::post, locked -> {
                    if (disabled) return;
                    if (locked) suspend();
                    else {
                        zoom.refreshIfMissing();
                        syncCorners();
                    }
                });
            } catch (RuntimeException e) {
                Log.w(Zoom.TAG,"Using screen broadcasts for corner input",e);
            }
        }

        void suspend() { suspend("suspend"); }

        void suspend(String reason) {
            handler.removeCallbacks(retryCorners);
            handler.removeCallbacks(retryInput);
            inputFailures=0;
            clear(reason);
            if (corners!=null) corners.close();
            corners=null;
        }

        void syncCorners() {
            if (disabled || primary==null || backEnabled==null) return;
            try {
                if (zoom.config==null || !backEnabled.getBoolean(primary) || !zoom.unlocked() || zoom.currentUserId()!=0) {
                    if (corners!=null) suspend();
                    return;
                }
                zoom.menuCache.warm();
                if (corners==null && bottomHeight!=null && !unavailable && !handler.hasCallbacks(retryInput)) {
                    corners=new CornerInput(monitorCompat.getType(),this::onInterior);
                    inputFailures=0;
                    GestureTrace.navigation("inner corners ready");
                    Log.i(Zoom.TAG,"Inner corners ready");
                }
            } catch (Throwable t) {
                if (corners==null && !unavailable && inputFailures < 3) {
                    if (!handler.hasCallbacks(retryInput)) {
                        long delay = 1000L << inputFailures++;
                        GestureTrace.navigation("inner corners retryMs=" + delay + " " + t.getClass().getSimpleName());
                        handler.postDelayed(retryInput, delay);
                    }
                } else noInterior(t);
            }
        }

        private void noInterior(Throwable t) {
            unavailable=true;
            GestureTrace.navigation("inner corners unavailable " + t.getClass().getSimpleName());
            if (interior) clear("interior receiver unavailable");
            handler.post(() -> {
                if (corners!=null) corners.close();
                corners=null;
            });
            Log.w(Zoom.TAG,"Using navigation insets only",t);
        }

        // A ColorOS edge-swipe channel may receive only the navigation insets.
        // Ignore everything outside the unused part of each enabled corner.
        private void onInterior(MotionEvent e) {
            if (disabled || unavailable || corners==null || zoom.config==null || menu!=null) return;
            try {
                if (waiting) { observeNavigation(e); return; }
                if (e.getActionMasked()==MotionEvent.ACTION_DOWN) {
                    if (swipe!=null && e.getDownTime()==downTime) return;
                    Point size=(Point)displaySize.get(primary);
                    float d=app.getResources().getDisplayMetrics().density;
                    float x=e.getX(),y=e.getY();
                    if (size==null || size.y-y>Swipe.MAX_CORNER*d
                            || Math.hypot(Math.min(x,size.x-x),size.y-y)>radii.forSide(x<size.x/2f)*d) return;
                    Object zones=gestureConfig.get(primary);
                    if (Swipe.insideNavigation(x,y,size.x,size.y,(Integer)leftWidth.invoke(zones),
                            (Integer)rightWidth.invoke(zones),(Integer)bottomHeight.invoke(zones))) return;
                    if (Swipe.isReplayDown(downTime,e.getDownTime(),e.getEventTime())) return;
                    observe(primary,e,null,e.getDownTime());
                } else if (interior && e.getDeviceId()==deviceId && e.getDownTime()==downTime) {
                    if (claimed) consume(e);
                    else observe(primary,e,null,e.getDownTime());
                }
            } catch (Throwable t) { noInterior(t); }
        }

        // Excluded Back touches can be replayed before the first MOVE. A canceled
        // Home gesture can be replayed after we claim. Both copies use downTime - 1.
        boolean replay(Object target, MotionEvent e) {
            if (target != detector || e.getDeviceId()!=deviceId || handler.getLooper()!=Looper.myLooper()
                    || interior || swipe==null) return false;
            if (e.getActionMasked()==MotionEvent.ACTION_DOWN
                    && Swipe.isReplayDown(downTime,e.getDownTime(),e.getEventTime())) {
                replayTime=e.getDownTime();
                if (trace != null) trace.mark("replay down claimed=" + claimed);
                Log.d(Zoom.TAG,"Corner replay");
            }
            return e.getDownTime()==replayTime;
        }

        boolean owns(Object target, MotionEvent e) {
            return !waiting && !interior && (claimed || panel != null) && detector == target && handler.getLooper() == Looper.myLooper()
                    && e.getActionMasked() != MotionEvent.ACTION_DOWN && e.getDeviceId() == deviceId && e.getDownTime()==downTime;
        }

        // Navigation touches can be taken by Launcher or ColorOS before the
        // popup view receives DOWN. Never claim those touches during selection.
        private void observeNavigation(MotionEvent e) throws ReflectiveOperationException {
            if (e.getActionMasked()!=MotionEvent.ACTION_DOWN || panel==null || panel.hitsIcon(e)
                    || (Integer)displayId.invoke(e)!=Display.DEFAULT_DISPLAY) return;
            float y=e.getY()/density;
            if (y>=swipe.height-40 || !panel.hasWindowFocus()) {
                trace.mark("navigation dismiss bottom=" + (y>=swipe.height-40));
                Log.d(Zoom.TAG,"Navigation dismissed chooser");
                finishSelection(-1);
            }
        }

        private long systemUiFlags() {
            // The active pointer is already cleared when the More menu returns a choice.
            try {
                return sysUiFlags==null || primary==null ? 0L : sysUiFlags.getLong(primary);
            } catch (IllegalAccessException | RuntimeException e) {
                sysUiFlags=null;
                Log.w(Zoom.TAG,"Notification panel state unavailable",e);
                return 0L;
            }
        }

        private boolean blocked(Zoom.Config config, Swipe origin) {
            return policy.blocked(config,origin,systemUiFlags());
        }

        void observe(Object target, MotionEvent e, Map<?, ?> map, long streamTime) throws ReflectiveOperationException {
            if (menu!=null) return;
            int action = e.getActionMasked();
            if (waiting) { if (target==primary) observeNavigation(e); return; }
            if (map!=null && interior && streamTime==downTime) return;
            if (action == MotionEvent.ACTION_DOWN) {
                clear("new down");
                if (!e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                        || e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER
                        || (Integer) displayId.invoke(e) != Display.DEFAULT_DISPLAY
                        || (map!=null && !map.containsKey(Display.DEFAULT_DISPLAY))) return;
                if (corners==null && zoom.config!=null && target==primary && !unavailable) syncCorners();
                snapshot = zoom.config;
                if (snapshot == null) zoom.refreshIfMissing();
                Point size = (Point) displaySize.get(target);
                if (size == null) return;
                density = app.getResources().getDisplayMetrics().density;
                detector = target;
                downTime = streamTime;
                pointerId = e.getPointerId(0);
                deviceId = e.getDeviceId();
                downX = e.getX()/density;
                downY = e.getY()/density;
                swipe = Swipe.begin(downX, downY, size.x/density, size.y/density,
                        snapshot == null ? Swipe.BOTH : snapshot.side(), radii.forSide(e.getX()<size.x/2f));
                if (swipe == null) { clear(); return; }
                interior=map==null;
                if (!zoom.unlocked()) { clear(); return; }
                if (!Boolean.TRUE.equals(shouldRespond.invoke(target))
                        || claimPointers==null || !backEnabled.getBoolean(target) || quickstepDisabled.getBoolean(target)
                        || (!interior && !monitorCompat.getDeclaringClass().isInstance(map.get(0)))) {
                    GestureTrace.navigation("corner skipped navigation unavailable");
                    clear(); return;
                }
                // mExcludeRegion is for system Back. Apps can put their entire bottom
                // bar there. Keep the corner candidate until MOVE confirms a diagonal.
                Rect pipRect=(Rect)pip.get(target);
                int x=(int)e.getX(), y=(int)e.getY();
                if (pipRect!=null && pipRect.contains(x,y)) {
                    GestureTrace.navigation("corner skipped pip");
                    clear(); return;
                }
                if (snapshot!=null && blocked(snapshot,swipe)) {
                    GestureTrace.navigation("corner skipped policy");
                    clear(); return;
                }
                trace = new GestureTrace(downTime);
                boolean unbatched=interior && corners.immediate(true);
                trace.mark("begin " + (interior ? "inner" : "navigation") + (swipe.left ? " left" : " right")
                        + " size=" + size.x + "x" + size.y + " density=" + density + " slopPx=" + touchSlop
                        + " radiusDp=" + radii.forSide(swipe.left) + " config=" + (snapshot != null)
                        + " delivery=" + (interior ? (unbatched ? "immediate" : "batched") : "system")
                        + " downOffset=" + (e.getDownTime()-downTime));
                trace.motion(e);
                Log.d(Zoom.TAG,interior ? "Inner corner down" : "Corner down");
                return;
            }
            if (swipe == null) return;
            if (streamTime != downTime || target != detector || deviceId != e.getDeviceId()
                    || pointerId != e.getPointerId(0)) { clear("stream changed"); return; }
            trace.motion(e);
            if (action != MotionEvent.ACTION_MOVE || e.getPointerCount() != 1) {
                clear("ended before claim"); return;
            }
            if (snapshot == null) {
                snapshot = zoom.config;
                if (snapshot == null) return;
                swipe = Swipe.begin(downX, downY, swipe.width, swipe.height, snapshot.side(), radii.forSide(swipe.left));
                if (swipe == null || blocked(snapshot,swipe)) { clear("policy"); return; }
            }
            float x=e.getX()/density, y=e.getY()/density;
            if (swipe.straight(x,y)) { clear("straight"); return; }
            if (!swipe.diagonal(x,y) || snapshot != zoom.config) return;
            if (GesturePolicy.panelVisible(systemUiFlags())) { clear("policy"); return; }
            // Only the channel that received DOWN may claim this pointer.
            Object compat=interior ? corners.monitorCompat() : monitorCompat.get(map.get(Display.DEFAULT_DISPLAY));
            Object monitor=inputMonitor.get(compat);
            if (monitor==null || !zoom.unlocked() || zoom.currentUserId()!=0) { clear("monitor or user unavailable"); return; }
            if (!interior) cornerClaim=new Claim(deviceId,downTime,trace);
            trace.mark("pilfer begin");
            claimPointers.invoke(monitor);
            claimed = true;
            trace.mark("pilfer returned");
            if (interior) corners.immediate(false);
            else {
                cancelBack(e,map);
                trace.mark("back cancel sent");
            }
            Log.d(Zoom.TAG,"Corner claimed");
            handler.postDelayed(timeout,8000);
            if (swipe.traveled(x,y)) showPanel(e);
        }

        // ColorOS SideGestureViewManager.getSideViewLayoutParams uses this SystemUI-only type (2024).
        @android.annotation.SuppressLint("WrongConstant")
        private Context panelContext(Display display) {
            return app.createWindowContext(display, StripView.PANEL, null);
        }

        private void cancelBack(MotionEvent e, Map<?,?> handlers) throws ReflectiveOperationException {
            MotionEvent cancel = MotionEvent.obtainNoHistory(e);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            try { original.invoke(detector, cancel, handlers); }
            finally { cancel.recycle(); }
        }

        private void showPanel(MotionEvent e) {
            if (blocked(snapshot,swipe)) {
                // Back has already received CANCEL. Keep this stream local until UP.
                revealBlocked=true;
                trace.mark("wheel skipped policy");
                return;
            }
            trace.mark("wheel requested cold=" + (window == null));
            if (window == null) {
                Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
                window = panelContext(display);
            }
            panel = new StripView(window,snapshot,swipe,e.getX()/density,e.getY()/density,density,trace);
            panel.show();
            trace.mark("wheel added");
            handler.removeCallbacks(timeout);
            handler.postDelayed(timeout,8000);
            Log.i(Zoom.TAG,"Chooser shown");
        }

        private boolean canReopen() {
            if (revealBlocked) return false;
            try {
                revealBlocked = snapshot != zoom.config || !zoom.unlocked()
                        || zoom.currentUserId()!=0 || blocked(snapshot,swipe);
            } catch (ReflectiveOperationException unavailable) {
                revealBlocked = true;
            }
            return !revealBlocked;
        }

        private boolean returnedToCorner(MotionEvent e, float x, float y) {
            if (swipe.retreated(x,y)) return true;
            for (int i=0; i<e.getHistorySize(); i++) {
                if (swipe.retreated(e.getHistoricalX(i)/density,e.getHistoricalY(i)/density)) return true;
            }
            return false;
        }

        void consume(MotionEvent e) {
            trace.motion(e);
            int action = e.getActionMasked();
            if ((action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP)
                    || e.getPointerCount() != 1 || pointerId != e.getPointerId(0) || (e.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                Log.d(Zoom.TAG,"Interrupted action="+action+" delta="+(e.getDownTime()-downTime));
                clear("interrupted"); return;
            }
            float x=e.getX()/density, y=e.getY()/density;
            if (panel!=null && snapshot.wheelStyle()==WheelStyle.FLUID) {
                if (panel.trackCorner(e,allowReopen)) {
                    handler.removeCallbacks(timeout);
                    handler.postDelayed(timeout,8000);
                }
            } else if (panel!=null && returnedToCorner(e,x,y)) {
                // A return is final for the classic gesture.
                trace.mark("wheel retreated");
                panel.dismiss(FluidMotion.Exit.RETREAT,-1,null);
                panel=null;
                revealBlocked=true;
            }
            if (panel==null) {
                // A small diagonal at the start can still turn into a Home swipe.
                if (!revealBlocked && swipe.canShow(x,y)) showPanel(e);
                if (panel==null) {
                    if (action==MotionEvent.ACTION_UP) clear("released before reveal");
                    return;
                }
            }
            panel.update(x,y,e.getEventTime());
            if (action == MotionEvent.ACTION_UP) {
                if (!panel.waitForTap(this::finishSelection)) { finishSelection(panel.selected); return; }
                waiting=true;
                trace.mark("wait for tap");
                handler.removeCallbacks(timeout);
                handler.postDelayed(timeout,5000);
                Log.i(Zoom.TAG,"Waiting for tap");
            }
        }

        void finishSelection(int index) {
            if (panel==null) return;
            try {
                Zoom.Config config=snapshot;
                Swipe origin=swipe;
                boolean launch=index>=0 && config==zoom.config && !blocked(config,swipe);
                String id=launch ? config.apps().get(index).pkg() : null;
                GestureTrace session=trace;
                session.mark("selection index=" + index + " launch=" + launch + " waiting=" + waiting);
                boolean more=BuildConfig.APPLICATION_ID.equals(id);
                boolean tool=SidebarTool.find(id)!=null;
                StripView wheel=panel;
                long selectedAt=SystemClock.uptimeMillis();
                MenuAnchor anchor=more ? wheel.releaseForMenu(index) : null;
                // Capture tools must never see the closing wheel.
                if (!more) {
                    if (launch) wheel.dismiss(FluidMotion.Exit.COMMIT,index,
                            tool ? () -> zoom.launch(config,id,session) : null);
                    else wheel.dismiss();
                }
                panel=null;
                clear("selection");
                Log.i(Zoom.TAG,"Selected slot="+index);
                if (more) {
                    if (!zoom.unlocked() || zoom.currentUserId()!=0) { wheel.close(); return; }
                    try {
                        menu=new MoreMenu(window,zoom,config,anchor,session,selectedAt,wheel::closeForMenu,choice -> {
                            clear();
                            // Saving shortcuts refreshes the wheel while this menu stays open.
                            Zoom.Config current=zoom.config;
                            if (choice!=null && current!=null && !blocked(current,origin))
                                zoom.launch(current,choice,session);
                        });
                        menu.show();
                    } catch (Throwable e) {
                        wheel.close();
                        clear();
                        Log.w(Zoom.TAG,"Unable to show menu",e);
                    }
                } else if (launch && !tool) zoom.launch(config,id,session);
            } catch (Throwable error) { fail(error); }
        }

        void clear() { clear("suspend"); }

        void clear(String reason) {
            if (interior && corners!=null) corners.immediate(false);
            if (trace != null) {
                trace.mark("end " + reason + " claimed=" + claimed + " wheel=" + (panel != null));
                trace=null;
            }
            handler.removeCallbacks(timeout);
            if (menu!=null) {
                MoreMenu old=menu;
                menu=null;
                old.close();
            }
            if (panel != null) {
                try { panel.close(); } catch (Throwable t) { Log.w(Zoom.TAG, "Panel cleanup", t); }
            }
            cornerClaim=null;
            claimed=false; waiting=false; revealBlocked=false; interior=false; replayTime=-1;
            panel = null; detector = null; swipe = null; snapshot = null;
        }
    }
}
