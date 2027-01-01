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
import java.text.Collator;
import java.util.*;

/** Adapter for the ZoomWindow calls observed in ColorOS SystemUI 17.99.02.1020. */
final class Zoom {
    static final String TAG = "FlyKit";
    static final String HOST = "com.android.systemui";
    static final String OPEN_SETTINGS = "menu:settings";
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
        supported = RomAccess.method(cls, boolean.class, "isSupportZoomMode", String.class, int.class, String.class, Bundle.class);
        start = RomAccess.method(cls, int.class, "startZoomWindow", Intent.class, Bundle.class, int.class, String.class);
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
    record Config(int side, List<Entry> apps, Set<String> excluded, boolean portraitOnly,
                  boolean closeOnRelease, WheelStyle wheelStyle, String stored) {}
    volatile Config config;
    volatile MenuCache menuCache = new MenuCache(this);
    private static final long[] RETRY_MS = {1000, 3000, 8000, 16000};
    private int retries;
    private volatile long lastLoad;
    private volatile boolean selectionDisabled;

    void refreshIfMissing() {
        if (config == null && !selectionDisabled && SystemClock.uptimeMillis() - lastLoad >= 3000
                && !worker.hasCallbacks(retry) && unlocked()) refresh();
    }

    void refresh() {
        lastLoad = SystemClock.uptimeMillis();
        worker.removeCallbacks(load);
        worker.post(load);
    }
    private final Runnable load = () -> {
        retries = 0;
        loadConfig();
    };
    private final Runnable retry = this::loadConfig;

    private void loadConfig() {
        worker.removeCallbacks(retry);
        lastLoad = SystemClock.uptimeMillis();
        selectionDisabled = false;
        try (var rows = context.getContentResolver().query(ConfigProvider.URI, null, null, null, null)) {
            // A missing provider is transient. An empty cursor is the user's off switch.
            if (rows == null) { config = null; return; }
            if (!rows.moveToFirst()) {
                selectionDisabled = true;
                config = null;
                return;
            }
            int side = rows.getInt(0);
            if (side < 0 || side > 2) { config=null; return; }
            int blockedColumn=rows.getColumnIndex("excluded");
            int orientation=rows.getColumnIndex("portraitOnly");
            int release=rows.getColumnIndex("closeOnRelease");
            int style=rows.getColumnIndex(WheelStyle.KEY);
            Set<String> blocked=new HashSet<>();
            if (blockedColumn>=0) Collections.addAll(blocked,rows.getString(blockedColumn).split(","));
            blocked.remove("");
            boolean portraitOnly=orientation>=0 && rows.getInt(orientation)!=0;
            boolean closeOnRelease=release>=0 && rows.getInt(release)!=0;
            PackageManager pm = context.getPackageManager();
            List<Entry> apps = new ArrayList<>();
            int size = Math.min(192, Math.round(46 * context.getResources().getDisplayMetrics().density));
            String stored = rows.getString(2);
            for (String pkg : stored.split(",", Swipe.MAX + 1)) {
                if (apps.size() >= Swipe.MAX) break;
                try {
                    SidebarTool tool = SidebarTool.find(pkg);
                    if (tool != null) {
                        if (tool.available(pm)) apps.add(new Entry(pkg, tool.title, tool.icon(pm, size)));
                        continue;
                    }
                    Intent intent = launcher(pkg);
                    if (intent == null) continue;
                    ActivityInfo info = pm.getActivityInfo(intent.getComponent(), 0);
                    Drawable d = info.loadIcon(pm);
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
            config = apps.isEmpty() ? null : new Config(side, List.copyOf(apps), Set.copyOf(blocked),
                    portraitOnly, closeOnRelease, WheelStyle.read(style < 0 ? null : rows.getString(style)), stored);
        } catch (Throwable error) { config=null; Log.w(TAG, "Configuration unavailable", error); }
        finally {
            if (config == null) {
                menuCache = new MenuCache(this);
                if (selectionDisabled) GestureTrace.navigation("wheel disabled in settings");
                else if (retries < RETRY_MS.length) {
                    long delay = RETRY_MS[retries++];
                    GestureTrace.navigation("wheel config unavailable retryMs=" + delay);
                    worker.postDelayed(retry, delay);
                } else GestureTrace.navigation("wheel config retries exhausted");
            } else GestureTrace.navigation("wheel config ready retries=" + retries);
            loaded.run();
        }
    }

    // ColorOS may return a framed, padded drawable even for adaptive icons.
    // Crop only the transparent outer margin around the largest centered opaque disc.
    static Bitmap fullIcon(Drawable icon,int size) {
        Bitmap raw=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
        icon.setBounds(0,0,size,size);
        icon.draw(new Canvas(raw));
        return cropIcon(raw);
    }

    static Bitmap cropIcon(Bitmap raw) {
        int size=raw.getWidth();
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

    private static boolean allowed(ActivityInfo i) {
        return i != null && i.exported && i.enabled && i.applicationInfo.enabled && i.permission == null
                && !HOST.equals(i.packageName) && !BuildConfig.APPLICATION_ID.equals(i.packageName)
                && (i.applicationInfo.flags & ApplicationInfo.FLAG_SUSPENDED) == 0;
    }

    record Item(String id, String title, ActivityInfo activity) {
        boolean matches(String term) {
            return title.toLowerCase(Locale.ROOT).contains(term)
                    || (activity != null && id.toLowerCase(Locale.ROOT).contains(term));
        }
    }

    // Called once per menu cache generation, off the UI and gesture threads.
    List<Item> menuApps() {
        PackageManager pm = context.getPackageManager();
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        Map<String, Item> entries = new HashMap<>();
        for (ResolveInfo match : pm.queryIntentActivities(query, 0)) {
            ActivityInfo i = match.activityInfo;
            if (!allowed(i) || entries.containsKey(i.packageName)) continue;
            try {
                entries.put(i.packageName, new Item(i.packageName, i.loadLabel(pm).toString(), i));
            } catch (RuntimeException ignored) { }
        }
        List<Item> result = new ArrayList<>(entries.values());
        Collator collator = Collator.getInstance();
        result.sort((a,b) -> collator.compare(a.title(), b.title()));
        return result;
    }

    private Intent launcher(String pkg) {
        if (pkg.isBlank() || pkg.contains(":")) return null;
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
        for (ResolveInfo r : context.getPackageManager().queryIntentActivities(query, 0)) {
            ActivityInfo i = r.activityInfo;
            if (allowed(i) && pkg.equals(i.packageName)) {
                return Intent.makeMainActivity(new ComponentName(pkg, i.name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            }
        }
        return null;
    }

    void saveShortcuts(Config snapshot, String[] ids, java.util.function.Consumer<Config> complete) {
        worker.post(() -> {
            Config saved = null;
            try {
                if (snapshot != config || !unlocked() || currentUserId()!=0) return;
                Bundle args = new Bundle();
                args.putStringArray("items", ids);
                args.putBoolean(ConfigProvider.RELOAD_BY_CALLER, true);
                Bundle reply = context.getContentResolver().call(ConfigProvider.URI,
                        ConfigProvider.SAVE, snapshot.stored(), args);
                if (reply == null || !reply.getBoolean("saved")) {
                    note("轮盘已更改，请重新打开菜单编辑");
                    return;
                }
                loadConfig();
                saved = config;
            } catch (Exception e) {
                Log.w(TAG, "Cannot update shortcuts", e);
                note("轮盘保存失败，请重试");
            } finally {
                complete.accept(saved);
            }
        });
    }

    void launch(Config snapshot, String id, GestureTrace trace) {
        SidebarTool tool = SidebarTool.find(id);
        worker.postDelayed(() -> {
            try {
                trace.mark("dispatch " + (tool != null ? "tool" : OPEN_SETTINGS.equals(id) ? "settings" : "window"));
                if (snapshot != config || !unlocked()) return;
                int user = currentUserId();
                if (user != 0) { note("此版本仅支持主用户"); return; }
                if (OPEN_SETTINGS.equals(id)) {
                    ComponentName settings = new ComponentName(BuildConfig.APPLICATION_ID,
                            BuildConfig.APPLICATION_ID + ".SettingsActivity");
                    context.startActivity(Intent.makeMainActivity(settings)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
                    return;
                }
                if (tool != null) {
                    if (!tool.available(context.getPackageManager())) { note(tool.title + "暂不可用"); return; }
                    tool.run(context);
                    Log.i(TAG, "Tool dispatched: " + tool.id);
                    return;
                }
                Intent intent = launcher(id);
                if (intent == null) { note("应用当前不可用"); refresh(); return; }
                if (!Boolean.TRUE.equals(supported.invoke(manager, id, user, HOST, null))) {
                    Log.i(TAG,"Native zoom unsupported"); note("系统不支持该应用以小窗打开"); return;
                }
                Bundle options = ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle();
                options.putInt("extra_window_mode", 100);
                if (snapshot != config || !unlocked() || currentUserId() != user) return;
                int result = (Integer) start.invoke(manager, intent, options, user, HOST);
                trace.mark("zoom result=" + result);
                Log.i(TAG, "startZoomWindow result=" + result);
                if (result < 0) note("启动小窗失败，返回码 " + result);
            } catch (Throwable error) {
                trace.mark("dispatch error " + error.getClass().getSimpleName());
                Log.w(TAG, "Shortcut request failed", error);
                if (OPEN_SETTINGS.equals(id)) note("无法打开 FlyKit");
                else note(tool == null ? "小窗接口调用失败，请检查系统版本" : tool.title + "启动失败，请检查系统版本");
            }
        }, tool == null ? 0 : 120); // Let SurfaceFlinger remove the chooser before screen capture.
    }

    private void note(String message) {
        try { Toast.makeText(context, message, Toast.LENGTH_SHORT).show(); }
        catch (RuntimeException ignored) { }
    }
}
