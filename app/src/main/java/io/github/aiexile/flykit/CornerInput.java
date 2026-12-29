package io.github.aiexile.flykit;

import android.os.Looper;
import android.util.Log;
import android.view.Choreographer;
import android.view.Display;
import android.view.MotionEvent;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.function.Consumer;

/** One independent SystemUI input channel per gesture listener. */
final class CornerInput {
    private Object compat, receiver;
    private final Method closeMonitor, closeReceiver;
    private Method batching;
    private boolean immediate;
    private Object monitor;
    private Method pilfer;

    CornerInput(Class<?> type, Consumer<MotionEvent> sink) throws ReflectiveOperationException {
        this(type, "FlyKit", sink);
    }

    CornerInput(Class<?> type, String name, Consumer<MotionEvent> sink) throws ReflectiveOperationException {
        ClassLoader loader=type.getClassLoader();
        Class<?> listener=Class.forName("com.android.systemui.shared.system.InputChannelCompat$InputEventListener",
                false,loader);
        Method attach=type.getMethod("getInputReceiver",Looper.class,Choreographer.class,listener);
        closeMonitor=type.getMethod("dispose");
        closeReceiver=attach.getReturnType().getMethod("dispose");
        try { batching=attach.getReturnType().getMethod("setBatchingEnabled",boolean.class); }
        catch (NoSuchMethodException ignored) { /* Keep the firmware default. */ }
        Object callback=Proxy.newProxyInstance(loader,new Class<?>[]{listener},(obj,method,args) -> {
            switch (method.getName()) {
                case "toString": return name;
                case "equals": return obj==args[0];
                case "hashCode": return System.identityHashCode(obj);
                case "onInputEvent":
                    if (args[0] instanceof MotionEvent event) sink.accept(event);
                    break;
            }
            return null;
        });
        compat=type.getConstructor(String.class,int.class).newInstance(name,Display.DEFAULT_DISPLAY);
        try {
            receiver=attach.invoke(compat,Looper.myLooper(),Choreographer.getInstance(),callback);
        } finally {
            if (receiver==null) close();
        }
    }

    Object monitorCompat() { return compat; }

    // Optional. If unavailable, the listener can still observe the double tap.
    void prepareClaim() {
        try {
            Field field = compat.getClass().getDeclaredField("mInputMonitor");
            field.setAccessible(true);
            monitor = field.get(compat);
            if (monitor != null) pilfer = field.getType().getMethod("pilferPointers");
        } catch (ReflectiveOperationException | RuntimeException error) {
            Log.w(Zoom.TAG, "Gesture interception unavailable", error);
        }
    }

    boolean claim() {
        if (pilfer == null) return false;
        try {
            pilfer.invoke(monitor);
            return true;
        } catch (ReflectiveOperationException | RuntimeException error) {
            pilfer = null;
            Log.w(Zoom.TAG, "Cannot intercept gesture", error);
            return false;
        }
    }

    // Match ColorOS Back's unbatched recognition phase, only on our own channel.
    boolean immediate(boolean value) {
        if (batching!=null && receiver!=null && immediate!=value) {
            try {
                batching.invoke(receiver,!value);
                immediate=value;
            } catch (ReflectiveOperationException | RuntimeException error) {
                batching=null;
                Log.w(Zoom.TAG,"Corner motion batching unavailable",error);
            }
        }
        return immediate;
    }

    void close() {
        try { if (receiver!=null) closeReceiver.invoke(receiver); }
        catch (Exception e) { Log.w(Zoom.TAG,"Receiver cleanup",e); }
        try { if (compat!=null) closeMonitor.invoke(compat); }
        catch (Exception e) { Log.w(Zoom.TAG,"Monitor cleanup",e); }
        receiver=null;
        compat=null;
        monitor=null;
        pilfer=null;
    }
}
