package io.github.aiexile.flykit;

import android.app.ActivityOptions;
import android.app.KeyguardManager;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.*;
import android.util.Log;
import android.view.Display;
import android.widget.Toast;
import java.lang.reflect.Method;
import java.util.*;

/** Adapter for the ZoomWindow calls observed in ColorOS SystemUI 17.99.02.1020. */
final class Zoom {
    static final String TAG = "FlyKit";
    static final String HOST = "com.android.systemui";
    final Context context;
    private final Object manager;
    private final Method supported, start, currentUser;
    final Handler worker;
    private final Runnable loaded;

    Zoom(Context c, ClassLoader loader, Runnable loaded) throws ReflectiveOperationException {
        context = c;
        this.loaded = loaded;
        Class<?> cls = Class.forName("com.oplus.zoomwindow.OplusZoomWindowManager", false, loader);
        manager = cls.getMethod("getInstance").invoke(null);
        if (manager == null) throw new IllegalStateException("Missing ZoomWindow service");
        supported = cls.getMethod("isSupportZoomMode", String.class, int.class, String.class, Bundle.class);
        start = cls.getMethod("startZoomWindow", Intent.class, Bundle.class, int.class, String.class);
        currentUser = Class.forName("com.oplus.wrapper.app.ActivityManager", false, loader)
                .getMethod("getCurrentUser");
        HandlerThread bg = new HandlerThread("FlyKit.config", android.os.Process.THREAD_PRIORITY_BACKGROUND);
        bg.start();
        worker = new Handler(bg.getLooper());
    }

    int currentUserId() throws ReflectiveOperationException {
        return (Integer) currentUser.invoke(null);
    }

    boolean unlocked() {
        return context.getSystemService(PowerManager.class).isInteractive()
                && !context.getSystemService(KeyguardManager.class).isKeyguardLocked()
                && context.getSystemService(UserManager.class).isUserUnlocked();
    }

    record Entry(String pkg, String title, Bitmap icon) {}
    record Config(int side, List<Entry> apps, Set<String> excluded, boolean portraitOnly) {}
    volatile Config config;
    volatile long lastLoad;

    void refresh() {
        lastLoad = SystemClock.uptimeMillis();
        worker.removeCallbacks(load);
        worker.post(load);
    }
    private final Runnable load = this::loadConfig;

    private void loadConfig() {
        try (var rows = context.getContentResolver().query(ConfigProvider.URI, null, null, null, null)) {
            if (rows == null || !rows.moveToFirst()) { config=null; Log.i(TAG,"No enabled selection"); return; }
            int side = rows.getInt(0);
            if (side < 0 || side > 2) { config=null; return; }
            int blockedColumn=rows.getColumnIndex("excluded");
            int orientation=rows.getColumnIndex("portraitOnly");
            Set<String> blocked=new HashSet<>();
            if (blockedColumn>=0) Collections.addAll(blocked,rows.getString(blockedColumn).split(","));
            blocked.remove("");
            boolean portraitOnly=orientation>=0 && rows.getInt(orientation)!=0;
            PackageManager pm = context.getPackageManager();
            List<Entry> apps = new ArrayList<>();
            for (String pkg : rows.getString(2).split(",", Swipe.MAX + 1)) {
                if (apps.size() >= Swipe.MAX) break;
                try {
                    Intent intent = launcher(pkg);
                    if (intent == null) continue;
                    ActivityInfo info = pm.getActivityInfo(intent.getComponent(), 0);
                    Drawable d = info.loadIcon(pm);
                    int size = Math.min(192, Math.round(46 * context.getResources().getDisplayMetrics().density));
                    Bitmap bitmap = fullIcon(d,size);
                    apps.add(new Entry(pkg, info.loadLabel(pm).toString(), bitmap));
                } catch (Exception ignored) { /* Removed or disabled app. */ }
            }
            Log.i(TAG, "Loaded slots: " + apps.size());
            if (!apps.isEmpty()) {
                try (var in = context.createPackageContext(BuildConfig.APPLICATION_ID,0).getAssets().open("flyme_more.png")) {
                    Bitmap more = BitmapFactory.decodeStream(in);
                    if (more != null) apps.add(new Entry(BuildConfig.APPLICATION_ID,"更多",more));
                } catch (Exception missing) { Log.w(TAG,"More icon unavailable",missing); }
            }
            config = apps.isEmpty() ? null : new Config(side, List.copyOf(apps),Set.copyOf(blocked),portraitOnly);
        } catch (Throwable error) { config=null; Log.w(TAG, "Configuration unavailable", error); }
        finally { loaded.run(); }
    }

    // ColorOS may return a framed, padded drawable even for adaptive icons.
    // Crop only the transparent outer margin around the largest centered opaque disc.
    private static Bitmap fullIcon(Drawable icon,int size) {
        Bitmap raw=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        icon.setBounds(0,0,size,size);
        icon.draw(new Canvas(raw));
        int[] pixels=new int[size*size];
        raw.getPixels(pixels,0,size,0,0,size,size);
        int inset=IconCrop.inset(pixels,size);
        Bitmap result=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(result);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(raw,new Rect(inset,inset,size-inset,size-inset),new Rect(0,0,size,size),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        return result;
    }

    private Intent launcher(String pkg) {
        if (pkg.isBlank() || pkg.equals(HOST) || pkg.equals(BuildConfig.APPLICATION_ID)) return null;
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
        for (ResolveInfo r : context.getPackageManager().queryIntentActivities(query, 0)) {
            ActivityInfo i = r.activityInfo;
            if (i != null && i.exported && i.enabled && i.applicationInfo.enabled
                    && i.permission == null && pkg.equals(i.packageName)
                    && (i.applicationInfo.flags & ApplicationInfo.FLAG_SUSPENDED) == 0) {
                return Intent.makeMainActivity(new ComponentName(pkg, i.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
        }
        return null;
    }

    void launch(Config snapshot, Entry app) {
        worker.post(() -> {
            try {
                if (snapshot != config || !unlocked()) return;
                int user = currentUserId();
                if (user != 0) { note("此版本仅支持主用户"); return; }
                if (app.pkg().equals(BuildConfig.APPLICATION_ID)) {
                    context.startActivity(new Intent().setClassName(BuildConfig.APPLICATION_ID,BuildConfig.APPLICATION_ID + ".SettingsActivity")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    return;
                }
                Intent intent = launcher(app.pkg());
                if (intent == null) { note("应用当前不可用"); refresh(); return; }
                if (!Boolean.TRUE.equals(supported.invoke(manager, app.pkg(), user, HOST, null))) {
                    Log.i(TAG,"Native zoom unsupported"); note("系统不支持该应用以小窗打开"); return;
                }
                Bundle options = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle();
                options.putInt("extra_window_mode", 100);
                if (snapshot != config || !unlocked() || currentUserId() != user) return;
                int result = (Integer) start.invoke(manager, intent, options, user, HOST);
                Log.i(TAG, "startZoomWindow result=" + result);
                if (result < 0) note("启动小窗失败，返回码 " + result);
            } catch (Throwable error) {
                Log.w(TAG, "ZoomWindow request failed", error);
                note("小窗接口调用失败，请检查系统版本");
            }
        });
    }

    private void note(String message) {
        try { Toast.makeText(context, message, Toast.LENGTH_SHORT).show(); }
        catch (RuntimeException ignored) { }
    }
}
