package io.github.aiexile.flykit;

import android.content.*;
import android.database.ContentObserver;
import android.graphics.Point;
import android.graphics.Region;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.util.Log;
import android.view.*;
import java.lang.reflect.*;
import java.util.*;
import io.github.libxposed.api.*;
import io.github.libxposed.api.XposedInterface.Invoker;

/** Restricted to the ColorOS primary SystemUI process. */
public final class EdgeModule extends XposedModule {
    private static final String DETECTOR =
            "com.oplus.systemui.navigationbar.gesture.sidegesture.SideGestureDetector";
    private boolean host, installed;
    private volatile boolean disabled;
    private Field context, displaySize;
    private Method shouldRespond, displayId;
    private Field backEnabled, quickstepDisabled, excluded, pip, monitorCompat, inputMonitor;
    private Method claimPointers;
    private Field gestureConfig;
    private Method leftWidth, rightWidth, bottomHeight;
    private Invoker<?, Method> original;
    private ClassLoader loader;
    private Controller controller;
    private record Claim(int device, long time) {}
    private volatile Claim cornerClaim;

    @Override public void onModuleLoaded(ModuleLoadedParam p) {
        host = !p.isSystemServer() && Zoom.HOST.equals(p.getProcessName());
    }

    @Override public void onPackageReady(PackageReadyParam p) {
        if (!host || installed || !Zoom.HOST.equals(p.getPackageName()) || Build.VERSION.SDK_INT != 37) return;
        try {
            loader = p.getClassLoader();
            Class<?> type = Class.forName(DETECTOR, false, loader);
            context = field(type, "mContext");
            displaySize = field(type, "mDisplaySize");
            shouldRespond = type.getDeclaredMethod("shouldRespondToGesture");
            shouldRespond.setAccessible(true);
            displayId = MotionEvent.class.getMethod("getDisplayId");
            try {
                backEnabled = field(type, "mIsBackGestureAllowed");
                quickstepDisabled = field(type, "mDisabledForQuickstep");
                excluded = field(type, "mExcludeRegion");
                pip = field(type, "mPipExcludedBounds");
                Class<?> handler = Class.forName(
                        "com.android.systemui.navigationbar.gestural.DisplayBackGestureHandlerImpl",false,loader);
                monitorCompat = field(handler,"inputMonitorCompat");
                inputMonitor = field(monitorCompat.getType(),"mInputMonitor");
                claimPointers = inputMonitor.getType().getMethod("pilferPointers");
                gestureConfig=field(type,"mSideGestureConfiguration");
                Class<?> zones=gestureConfig.getType();
                leftWidth=zones.getMethod("getSideGestureAreaWidthLeft");
                rightWidth=zones.getMethod("getSideGestureAreaWidthRight");
                bottomHeight=zones.getMethod("getBottomGestureAreaHeight");
            } catch (ReflectiveOperationException e) {
                log(Log.WARN, Zoom.TAG, "Limited corner gesture support", e);
            }
            Method method = type.getDeclaredMethod("onMotionEventImpl", MotionEvent.class, Map.class);
            if (method.getReturnType() != void.class) return;
            method.setAccessible(true);
            original = getInvoker(method).setType(new Invoker.Type.Origin());
            hook(method).intercept(this::interceptMotion);
            installed = true;
            prepareOnNavigationReady(type);
            handleHomeCancellation();
            log(Log.INFO, Zoom.TAG, "SideGestureDetector hook installed corners="+(claimPointers!=null));
        } catch (Throwable t) {
            log(Log.WARN, Zoom.TAG, "Unsupported SystemUI. No gesture hook.", t);
        }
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
            Field thread=field(type,"mGestureUIHandler"), display=field(type,"mDisplayId");
            hook(type.getDeclaredMethod("setIsBackGestureAllowed",boolean.class)).intercept(chain -> {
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
        if (controller==null) controller=new Controller((Context)context.get(target));
        if (controller.handler.getLooper()!=Looper.myLooper()) return;
        controller.primary=target;
        controller.syncCorners();
    }

    private static Field field(Class<?> c, String name) throws ReflectiveOperationException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private Object interceptMotion(XposedInterface.Chain chain) throws Throwable {
        if (disabled || !(chain.getArg(0) instanceof MotionEvent e)) return chain.proceed();
        Object target = chain.getThisObject();
        if (controller != null && controller.replay(target, e)) return null;
        // After sending CANCEL to the detector, keep the remainder of this one stream local.
        if (controller != null && controller.owns(target, e)) {
            try { controller.consume(e); } catch (Throwable t) { fail(t); }
            return null;
        }
        // Unclaimed events pass through once, before reading ColorOS's own gesture decision.
        Object result = chain.proceed();
        try {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN && Looper.myLooper() != null
                    && (Integer)displayId.invoke(e)==Display.DEFAULT_DISPLAY && (controller==null || controller.primary!=target)) {
                prepare(target);
            }
            if (controller != null && controller.handler.getLooper() == Looper.myLooper()) {
                controller.observe(target, e, (Map<?, ?>) chain.getArg(1));
            }
        } catch (Throwable t) { fail(t); }
        return result;
    }

    private void fail(Throwable t) {
        disabled = true;
        if (controller != null) controller.suspend();
        Log.w(Zoom.TAG, "Gesture extension disabled until SystemUI restarts", t);
    }

    private final class Controller {
        final Handler handler = new Handler(Looper.myLooper());
        final Zoom zoom;
        final Context app;
        private Object primary, detector;
        private CornerInput corners;
        private boolean interior, unavailable;
        private Zoom.Config snapshot;
        private Swipe swipe;
        private StripView panel;
        private MoreMenu menu;
        private Context window;
        private float density, downX, downY;
        private int pointerId, deviceId;
        private long downTime, replayTime = -1;
        private final GesturePolicy policy;
        private boolean claimed, waiting;
        private final Runnable timeout = this::clear;
        private final Runnable retryCorners = this::syncCorners;

        Controller(Context c) throws ReflectiveOperationException {
            app = c.getApplicationContext();
            policy = new GesturePolicy(app,loader);
            zoom = new Zoom(app, loader, () -> handler.post(this::syncCorners));
            app.getContentResolver().registerContentObserver(ConfigProvider.URI, false, new ContentObserver(handler) {
                @Override public void onChange(boolean self) { suspend(); zoom.config = null; zoom.refresh(); }
            });
            registerDiagnostics();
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
                        if (waiting || menu != null) clear();
                        return;
                    }
                    if (Intent.ACTION_USER_PRESENT.equals(i.getAction()) || Intent.ACTION_SCREEN_ON.equals(i.getAction())) {
                        if (zoom.config==null) zoom.refresh();
                        syncCorners();
                        // Keyguard may stay locked for a few frames after USER_PRESENT.
                        handler.removeCallbacks(retryCorners);
                        handler.postDelayed(retryCorners,700);
                        return;
                    }
                    suspend();
                    if (!Intent.ACTION_SCREEN_OFF.equals(i.getAction())) {
                        window = null;
                        zoom.refresh();
                    }
                }
            }, filter, null, handler, Context.RECEIVER_NOT_EXPORTED);
            if (app.getSystemService(UserManager.class).isUserUnlocked()) {
                zoom.refresh();
                // During SystemUI startup a provider may not be ready on the first attempt.
                handler.postDelayed(() -> {
                    if (!disabled && zoom.config==null && zoom.unlocked()) zoom.refresh();
                },2500);
            }
        }

        // Keep the probe independent of selection updates and off the gesture thread.
        private void registerDiagnostics() {
            try {
                ContentResolver resolver = app.getContentResolver();
                resolver.registerContentObserver(ConfigProvider.PROBE, true, new ContentObserver(zoom.worker) {
                    @Override public void onChange(boolean self, android.net.Uri uri) {
                        if (uri == null || uri.getPathSegments().size() != 2) return;
                        try {
                            Bundle reply = new Bundle();
                            reply.putString("framework", getFrameworkName() + " " + getFrameworkVersion());
                            reply.putInt("api", getApiVersion());
                            reply.putString("module", BuildConfig.VERSION_NAME);
                            reply.putBoolean("ready", !disabled && claimPointers != null);
                            Zoom.Config config = zoom.config;
                            int slots = 0;
                            if (config != null) for (Zoom.Entry app : config.apps())
                                if (!BuildConfig.APPLICATION_ID.equals(app.pkg())) slots++;
                            reply.putInt("slots", slots);
                            resolver.call(ConfigProvider.PROBE, ConfigProvider.REPORT, uri.getLastPathSegment(), reply);
                        } catch (RuntimeException e) { Log.w(Zoom.TAG, "Scope probe unavailable", e); }
                    }
                });
            } catch (RuntimeException e) { Log.w(Zoom.TAG, "Scope observer unavailable", e); }
        }

        void suspend() {
            handler.removeCallbacks(retryCorners);
            clear();
            if (corners!=null) corners.close();
            corners=null;
        }

        void syncCorners() {
            if (disabled || primary==null || bottomHeight==null || unavailable) return;
            try {
                if (zoom.config==null || !backEnabled.getBoolean(primary) || !zoom.unlocked() || zoom.currentUserId()!=0) {
                    if (corners!=null) suspend();
                } else if (corners==null) {
                    corners=new CornerInput(monitorCompat.getType(),this::onInterior);
                    Log.i(Zoom.TAG,"Inner corners ready");
                }
            } catch (Throwable t) { noInterior(t); }
        }

        private void noInterior(Throwable t) {
            unavailable=true;
            if (interior) clear();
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
                    if (size==null || size.y-y>Swipe.CORNER*d
                            || Math.hypot(Math.min(x,size.x-x),size.y-y)>Swipe.CORNER*d) return;
                    Object zones=gestureConfig.get(primary);
                    if (Swipe.insideNavigation(x,y,size.x,size.y,(Integer)leftWidth.invoke(zones),
                            (Integer)rightWidth.invoke(zones),(Integer)bottomHeight.invoke(zones))) return;
                    if (Swipe.isReplayDown(downTime,e.getDownTime(),e.getEventTime())) return;
                    observe(primary,e,null);
                } else if (interior && e.getDeviceId()==deviceId && e.getDownTime()==downTime) {
                    if (claimed) consume(e);
                    else observe(primary,e,null);
                }
            } catch (Throwable t) { noInterior(t); }
        }

        // ColorOS replays a canceled Home gesture with the original event time, but
        // subtracts 1 ms from downTime. Its CANCEL belongs to the copy only.
        boolean replay(Object target, MotionEvent e) {
            if (target != detector || e.getDeviceId()!=deviceId || handler.getLooper()!=Looper.myLooper()
                    || !claimed || interior || swipe==null) return false;
            if (e.getActionMasked()==MotionEvent.ACTION_DOWN
                    && Swipe.isReplayDown(downTime,e.getDownTime(),e.getEventTime())) {
                replayTime=e.getDownTime();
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
                Log.d(Zoom.TAG,"Navigation dismissed chooser");
                finishSelection(-1);
            }
        }

        void observe(Object target, MotionEvent e, Map<?, ?> map) throws ReflectiveOperationException {
            if (menu!=null) return;
            int action = e.getActionMasked();
            if (waiting) { if (target==primary) observeNavigation(e); return; }
            if (map!=null && interior && e.getDownTime()==downTime) return;
            if (action == MotionEvent.ACTION_DOWN) {
                clear();
                if (!e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                        || e.getToolType(0) != MotionEvent.TOOL_TYPE_FINGER
                        || (Integer) displayId.invoke(e) != Display.DEFAULT_DISPLAY
                        || (map!=null && !map.containsKey(Display.DEFAULT_DISPLAY))) return;
                if (corners==null && zoom.config!=null && target==primary && !unavailable) syncCorners();
                snapshot = zoom.config;
                if (snapshot == null && SystemClock.uptimeMillis() - zoom.lastLoad > 3000) zoom.refresh();
                Point size = (Point) displaySize.get(target);
                if (size == null) return;
                density = app.getResources().getDisplayMetrics().density;
                detector = target;
                downTime = e.getDownTime();
                pointerId = e.getPointerId(0);
                deviceId = e.getDeviceId();
                downX = e.getX()/density;
                downY = e.getY()/density;
                swipe = Swipe.begin(downX, downY, size.x/density, size.y/density,
                        snapshot == null ? Swipe.BOTH : snapshot.side());
                if (swipe == null) { clear(); return; }
                interior=map==null;
                if (!zoom.unlocked() || !Boolean.TRUE.equals(shouldRespond.invoke(target))
                        || claimPointers==null || !backEnabled.getBoolean(target) || quickstepDisabled.getBoolean(target)
                        || (!interior && !monitorCompat.getDeclaringClass().isInstance(map.get(0)))) { clear(); return; }
                Region region=(Region)excluded.get(target);
                Rect pipRect=(Rect)pip.get(target);
                int x=(int)e.getX(), y=(int)e.getY();
                if ((region!=null && region.contains(x,y)) || (pipRect!=null && pipRect.contains(x,y))
                        || (snapshot!=null && policy.blocked(snapshot,swipe))) { clear(); return; }
                Log.d(Zoom.TAG,interior ? "Inner corner down" : "Corner down");
                return;
            }
            if (swipe == null) return;
            if (target != detector || deviceId != e.getDeviceId() || pointerId != e.getPointerId(0) || action != MotionEvent.ACTION_MOVE
                    || e.getPointerCount() != 1) { clear(); return; }
            if (snapshot == null) {
                snapshot = zoom.config;
                if (snapshot == null) return;
                swipe = Swipe.begin(downX, downY, swipe.width, swipe.height, snapshot.side());
                if (swipe == null || policy.blocked(snapshot,swipe)) { clear(); return; }
            }
            float x=e.getX()/density, y=e.getY()/density;
            if (swipe.straight(x,y)) { clear(); return; }
            if (!swipe.diagonal(x,y) || snapshot != zoom.config) return;
            // Only the channel that received DOWN may claim this pointer.
            Object compat=interior ? corners.monitorCompat() : monitorCompat.get(map.get(Display.DEFAULT_DISPLAY));
            Object monitor=inputMonitor.get(compat);
            if (monitor==null || !zoom.unlocked() || zoom.currentUserId()!=0) { clear(); return; }
            if (!interior) cornerClaim=new Claim(deviceId,downTime);
            claimPointers.invoke(monitor);
            claimed = true;
            if (!interior) cancelBack(e,map);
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
            if (window == null) {
                Display display = app.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
                window = panelContext(display);
            }
            panel = new StripView(window,snapshot,swipe,e.getX()/density,e.getY()/density,density);
            panel.show();
            handler.removeCallbacks(timeout);
            handler.postDelayed(timeout,8000);
            Log.i(Zoom.TAG,"Chooser shown");
        }

        void consume(MotionEvent e) {
            int action = e.getActionMasked();
            if ((action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP)
                    || e.getPointerCount() != 1 || pointerId != e.getPointerId(0) || (e.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                Log.d(Zoom.TAG,"Interrupted action="+action+" delta="+(e.getDownTime()-downTime));
                clear(); return;
            }
            float x=e.getX()/density, y=e.getY()/density;
            if (panel==null) {
                if (swipe.traveled(x,y) && swipe.inward(x)>0) showPanel(e);
                else { if (action==MotionEvent.ACTION_UP) clear(); return; }
            }
            panel.update(x,y);
            if (action == MotionEvent.ACTION_UP) {
                if (panel.selected>=0 || swipe.retreated(x,y)) { finishSelection(panel.selected); return; }
                waiting=true;
                handler.removeCallbacks(timeout);
                handler.postDelayed(timeout,5000);
                panel.waitForTap(this::finishSelection);
                Log.i(Zoom.TAG,"Waiting for tap");
            }
        }

        void finishSelection(int index) {
            if (panel==null) return;
            try {
                Zoom.Config config=snapshot;
                Swipe origin=swipe;
                boolean launch=index>=0 && config==zoom.config && !policy.blocked(config,swipe);
                String id=launch ? config.apps().get(index).pkg() : null;
                if (BuildConfig.APPLICATION_ID.equals(id) || SidebarTool.find(id)!=null) panel.close();
                else panel.dismiss();
                panel=null;
                clear();
                Log.i(Zoom.TAG,"Selected slot="+index);
                if (BuildConfig.APPLICATION_ID.equals(id)) {
                    if (!zoom.unlocked() || zoom.currentUserId()!=0) return;
                    try {
                        menu=new MoreMenu(window,zoom,config,choice -> {
                            clear();
                            if (choice!=null && config==zoom.config && !policy.blocked(config,origin))
                                zoom.launch(config,choice);
                        });
                        menu.show();
                    } catch (Throwable e) {
                        clear();
                        Log.w(Zoom.TAG,"Unable to show menu",e);
                    }
                } else if (launch) zoom.launch(config,id);
            } catch (Throwable error) { fail(error); }
        }

        void clear() {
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
            claimed=false; waiting=false; interior=false; replayTime=-1;
            panel = null; detector = null; swipe = null; snapshot = null;
        }
    }
}
