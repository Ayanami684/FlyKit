package io.github.aiexile.flykit;

import android.content.ContentResolver;
import android.content.Context;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** Register independently of optional hooks. No persisted success flags and no polling after setup. */
final class HookReport {
    static final String GESTURE = "gesture", OUTSIDE = "outside", SIDE = "side",
            MENU = "mini", AUDIO = "mute", RESIZE = "resize";
    static final int PROTOCOL = 1;
    private final Bundle states = new Bundle();

    synchronized void status(String key, boolean present) {
        states.putBoolean(key, present);
    }

    synchronized Bundle snapshot() {
        Bundle result = new Bundle(states);
        result.putString("module", BuildConfig.VERSION_NAME);
        result.putInt("protocol", PROTOCOL);
        return result;
    }

    static void listen(boolean system, Supplier<Bundle> reply) {
        Looper looper = Looper.getMainLooper();
        if (looper == null) {
            Log.w(Zoom.TAG, "No main looper for scope diagnostics");
            return;
        }
        Handler main = new Handler(looper);
        main.post(new Runnable() {
            int attempts;
            @Override public void run() {
                try {
                    Class<?> thread = Class.forName("android.app.ActivityThread");
                    Context app;
                    if (system) {
                        Object current = thread.getMethod("currentActivityThread").invoke(null);
                        app = (Context) thread.getMethod("getSystemContext").invoke(current);
                    } else {
                        app = (Context) thread.getMethod("currentApplication").invoke(null);
                    }
                    ContentResolver resolver = app.getContentResolver();
                    resolver.registerContentObserver(ConfigProvider.PROBE, true, new ContentObserver(main) {
                        @Override public void onChange(boolean self, Uri uri) {
                            if (uri == null || uri.getPathSegments().size() != 2) return;
                            String token = uri.getLastPathSegment();
                            if (token == null || token.length() > 64) return;
                            CompletableFuture.runAsync(() -> {
                                try {
                                    Bundle response = reply.get();
                                    if (!system && token.startsWith("trace-"))
                                        response.putString("trace", GestureTrace.snapshot());
                                    resolver.call(ConfigProvider.PROBE, ConfigProvider.REPORT, token, response);
                                } catch (RuntimeException | LinkageError e) {
                                    Log.w(Zoom.TAG, "Scope probe unavailable", e);
                                }
                            });
                        }
                    });
                } catch (ReflectiveOperationException | RuntimeException | LinkageError error) {
                    if (++attempts < 6) main.postDelayed(this, 2000);
                    else Log.w(Zoom.TAG, "Scope observer unavailable", error);
                }
            }
        });
    }
}
