package io.github.aiexile.flykit;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.util.Log;
import android.view.accessibility.AccessibilityManager;
import java.lang.reflect.Field;
import java.util.List;

/** Check before claiming a pointer. No polling or storage of foreground app history. */
final class GesturePolicy {
    private final ActivityManager activity;
    private final AccessibilityManager accessibility;
    private final PackageManager packages;
    private Object observer;
    private Field inGame;

    GesturePolicy(Context c,ClassLoader loader) {
        activity=c.getSystemService(ActivityManager.class);
        accessibility=c.getSystemService(AccessibilityManager.class);
        packages=c.getPackageManager();
        try {
            Class<?> type=Class.forName("com.oplus.systemui.navigationbar.observer.OplusGameModeObserver",false,loader);
            Field instance=type.getDeclaredField("INSTANCE");
            instance.setAccessible(true);
            observer=instance.get(null);
            Field field=Class.forName("com.oplus.systemui.statusbar.observer.GameModeObserver",false,loader)
                    .getDeclaredField("isInGameMode");
            field.setAccessible(true);
            if (observer!=null) {
                field.getBoolean(observer);
                inGame=field;
                Log.i(Zoom.TAG,"ColorOS game observer ready");
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(Zoom.TAG,"Using Android game category only",e);
        }
    }

    @SuppressWarnings("deprecation")
    boolean blocked(Zoom.Config config,Swipe swipe) {
        if (config.portraitOnly() && swipe.width>swipe.height) return true;
        try {
            if (inGame!=null && inGame.getBoolean(observer)) {
                Log.d(Zoom.TAG,"ColorOS game mode active");
                return true;
            }
            if (accessibility.isTouchExplorationEnabled()
                    || activity.getLockTaskModeState()!=ActivityManager.LOCK_TASK_MODE_NONE) return true;
            List<ActivityManager.RunningTaskInfo> tasks=activity.getRunningTasks(1);
            ComponentName top=tasks.isEmpty()?null:tasks.get(0).topActivity;
            if (top==null) return !config.excluded().isEmpty();
            String pkg=top.getPackageName();
            if (config.excluded().contains(pkg)) {
                Log.d(Zoom.TAG,"Foreground excluded");
                return true;
            }
            if (packages.getApplicationInfo(pkg,0).category==ApplicationInfo.CATEGORY_GAME) {
                Log.d(Zoom.TAG,"Game category active");
                return true;
            }
            return false;
        } catch (IllegalAccessException | PackageManager.NameNotFoundException | RuntimeException e) {
            return !config.excluded().isEmpty();
        }
    }
}
