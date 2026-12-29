package io.github.aiexile.flykit;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.util.Log;
import android.view.accessibility.AccessibilityManager;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/** Check before claiming a pointer. No polling or storage of foreground app history. */
final class GesturePolicy {
    // QuickStepContract bits on ColorOS 17. The shade can be visible before it is expanded.
    private static final long NOTIFICATION_PANEL_EXPANDED=0x4L, QUICK_SETTINGS_EXPANDED=0x800L,
            NOTIFICATION_PANEL_VISIBLE=0x40000000L;
    private static final int ACTIVITY_TYPE_HOME=2, ACTIVITY_TYPE_RECENTS=3;
    private final ActivityManager activity;
    private final AccessibilityManager accessibility;
    private final PackageManager packages;
    private Object observer;
    private Field inGame;
    private Field topActivityType;
    private Object splitManager;
    private Method inSplitScreen;

    GesturePolicy(Context c,ClassLoader loader) {
        activity=c.getSystemService(ActivityManager.class);
        accessibility=c.getSystemService(AccessibilityManager.class);
        packages=c.getPackageManager();
        try {
            topActivityType=ActivityManager.RunningTaskInfo.class.getField("topActivityType");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(Zoom.TAG,"Using launcher package and home intent only",e);
        }
        try {
            Class<?> type=Class.forName("com.oplus.splitscreen.OplusSplitScreenManager",false,loader);
            splitManager=type.getMethod("getInstance").invoke(null);
            inSplitScreen=type.getMethod("isInSplitScreenMode");
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(Zoom.TAG,"ColorOS split screen state unavailable",e);
        }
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

    static boolean panelVisible(long flags) {
        return (flags & (NOTIFICATION_PANEL_EXPANDED | QUICK_SETTINGS_EXPANDED | NOTIFICATION_PANEL_VISIBLE))!=0;
    }

    private boolean splitScreen() {
        // Generic multi-window checks would also block ColorOS floating windows.
        try {
            return inSplitScreen!=null && Boolean.TRUE.equals(inSplitScreen.invoke(splitManager));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }

    private boolean homeOrRecents(ActivityManager.RunningTaskInfo task) {
        try {
            if (topActivityType!=null) {
                int type=topActivityType.getInt(task);
                if (type==ACTIVITY_TYPE_HOME || type==ACTIVITY_TYPE_RECENTS) return true;
            }
        } catch (IllegalAccessException | RuntimeException e) {
            topActivityType=null;
        }
        // ColorOS uses the same Launcher activity for both views, sometimes with an undefined type.
        ComponentName top=task.topActivity;
        if (top!=null && "com.android.launcher".equals(top.getPackageName())) return true;
        if (task.baseIntent==null || !task.baseIntent.hasCategory(Intent.CATEGORY_HOME)) return false;
        // A different app can be on top of a task originally started as Home.
        ComponentName home=task.baseActivity!=null ? task.baseActivity : task.baseIntent.getComponent();
        return home==null || top==null || home.getPackageName().equals(top.getPackageName());
    }

    @SuppressWarnings("deprecation")
    boolean blocked(Zoom.Config config,Swipe swipe,long flags) {
        if (panelVisible(flags) || (config.portraitOnly() && swipe.width>swipe.height)) return true;
        if (splitScreen()) return true;
        try {
            if (inGame!=null && inGame.getBoolean(observer)) {
                Log.d(Zoom.TAG,"ColorOS game mode active");
                return true;
            }
            if (accessibility.isTouchExplorationEnabled()
                    || activity.getLockTaskModeState()!=ActivityManager.LOCK_TASK_MODE_NONE) return true;
            List<ActivityManager.RunningTaskInfo> tasks=activity.getRunningTasks(1);
            if (tasks.isEmpty()) return !config.excluded().isEmpty();
            ActivityManager.RunningTaskInfo task=tasks.get(0);
            if (homeOrRecents(task)) return true;
            ComponentName top=task.topActivity;
            if (top==null) return !config.excluded().isEmpty();
            String pkg=top.getPackageName();
            if ("com.android.incallui".equals(pkg)) return true;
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
