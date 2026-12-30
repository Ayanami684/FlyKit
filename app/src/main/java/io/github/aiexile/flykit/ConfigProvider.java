package io.github.aiexile.flykit;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import java.util.HashSet;

/** SystemUI can read settings and replace the ordered shortcuts. No launch endpoint. */
public final class ConfigProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".settings/selection");
    static final Uri PROBE = Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".settings/probe");
    static final String REPORT = "reportScope";
    static final String SAVE = "saveShortcuts";
    static final String RELOAD_BY_CALLER = "reloadByCaller";
    static final String STORE = "selection";
    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String token, Bundle extras) {
        getContext().enforceCallingPermission("android.permission.INTERNAL_SYSTEM_WINDOW", "FlyKit system callers only");
        if (token == null || extras == null) throw new IllegalArgumentException("Missing request");
        String caller = getCallingPackage();
        if (REPORT.equals(method) && Binder.getCallingUid() == android.os.Process.SYSTEM_UID
                && "android".equals(caller)) {
            ScopeDiagnostics.report(token, true, extras);
            return Bundle.EMPTY;
        }
        if (!Zoom.HOST.equals(caller)) throw new SecurityException("SystemUI only");
        if (SAVE.equals(method)) return saveShortcuts(token, extras.getStringArray("items"),
                extras.getBoolean(RELOAD_BY_CALLER));
        if (!REPORT.equals(method)) throw new IllegalArgumentException("Unknown FlyKit request");
        ScopeDiagnostics.report(token, false, extras);
        return Bundle.EMPTY;
    }

    private Bundle saveShortcuts(String previous, String[] items, boolean reloadByCaller) {
        if (items == null || items.length == 0 || items.length > Swipe.MAX) return Bundle.EMPTY;
        var unique = new HashSet<String>();
        for (String id : items) {
            if (id == null || !unique.add(id) || Zoom.HOST.equals(id) || BuildConfig.APPLICATION_ID.equals(id))
                return Bundle.EMPTY;
            if (SidebarTool.find(id) == null && !id.matches("[a-zA-Z][a-zA-Z0-9_.]*")) return Bundle.EMPTY;
        }
        var context = getContext();
        var store = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        // A settings page may have changed the order while the popup was open.
        synchronized (store) {
            if (!store.getBoolean("enabled", false) || !previous.equals(store.getString("apps", "")))
                return Bundle.EMPTY;
            store.edit().putString("apps", String.join(",", items)).apply();
        }
        // Older SystemUI processes rely on this notification. Current menus reload
        // inline to avoid being dismissed by the observer for external changes.
        if (!reloadByCaller) context.getContentResolver().notifyChange(URI, null, 0);
        Bundle reply = new Bundle();
        reply.putBoolean("saved", true);
        return reply;
    }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String sort) {
        if (!URI.equals(uri) || !"com.android.systemui".equals(getCallingPackage()))
            throw new SecurityException("SystemUI only");
        SharedPreferences p = getContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
        MatrixCursor result = new MatrixCursor(new String[]{"side", "delay", "apps", "excluded",
                "portraitOnly", "closeOnRelease", WheelStyle.KEY});
        if (p.getBoolean("enabled", false)) {
            result.addRow(new Object[]{p.getInt("side", 0), 260, p.getString("apps", ""),
                    p.getString("excluded",""), p.getBoolean("portraitOnly",false) ? 1 : 0,
                    p.getBoolean("closeOnRelease",false) ? 1 : 0,
                    p.getString(WheelStyle.KEY, WheelStyle.DEFAULT.name())});
        }
        return result;
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String w, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String w, String[] a) { throw new UnsupportedOperationException(); }
}
