package io.github.aiexile.flykit;

import android.content.SharedPreferences;
import android.graphics.Rect;
import android.util.Log;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import io.github.libxposed.api.XposedInterface;

/** ColorOS 17 builds the caption's input region in system_server. */
public final class SideResize {
    public static final String GROUP = "window";
    public static final String KEY = "disableSideResize";
    private static final String WM = "com.android.server.wm.";

    static void install(XposedInterface module, ClassLoader loader) throws ReflectiveOperationException {
        Class<?> manager = Class.forName(WM + "FlexibleCaptionViewTouchRegionMgr", false, loader);
        Class<?> caption = Class.forName(WM + "FlexibleCaptionView", false, loader);
        Class<?> zoom = Class.forName(WM + "FlexibleTaskCaptionView", false, loader);
        Method rebuild = manager.getDeclaredMethod("updateTouchRegionInFlexible",
                int.class, int.class, boolean.class, float.class, caption, boolean.class);
        if (rebuild.getReturnType() != void.class) throw new NoSuchMethodException(rebuild.toString());
        String[] names = {
                "mLeftEdgeScaleBoundRegion", "mRightEdgeScaleBoundRegion",
                "mLeftEdgeInsideScaleBoundRegion", "mRightEdgeInsideScaleBoundRegion",
                "mLeftEdgeOutsideScaleBoundRegion", "mRightEdgeOutsideScaleBoundRegion"
        };
        Field[] sides = new Field[names.length];
        for (int i = 0; i < names.length; i++) {
            Field field = manager.getDeclaredField(names[i]);
            if (field.getType() != Rect.class) throw new NoSuchFieldException(names[i]);
            field.setAccessible(true);
            sides[i] = field;
        }
        SharedPreferences prefs = module.getRemotePreferences(GROUP);
        // The caller holds mTouchRegionLock and has not yet merged the individual
        // targets. Clear both the normal and expanded side hits before that union.
        module.hook(rebuild).intercept(chain -> {
            Object result = chain.proceed();
            try {
                if (zoom.isInstance(chain.getArg(4)) && prefs.getBoolean(KEY, false)) {
                    for (Field field : sides) {
                        Rect bounds = (Rect) field.get(chain.getThisObject());
                        if (bounds != null) bounds.setEmpty();
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w(Zoom.TAG, "Cannot update resize regions", error);
            }
            return result;
        });
        module.log(Log.INFO, Zoom.TAG, "Side resize hook installed");
    }
}
