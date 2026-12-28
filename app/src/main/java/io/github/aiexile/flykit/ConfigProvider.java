package io.github.aiexile.flykit;

import android.content.*;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

/** Read-only configuration for SystemUI. No callable launch endpoint. */
public final class ConfigProvider extends ContentProvider {
    static final Uri URI = Uri.parse("content://" + BuildConfig.APPLICATION_ID + ".settings/selection");
    static final String STORE = "selection";
    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] columns, String where, String[] args, String sort) {
        if (!URI.equals(uri) || !"com.android.systemui".equals(getCallingPackage()))
            throw new SecurityException("SystemUI only");
        SharedPreferences p = getContext().getSharedPreferences(STORE, Context.MODE_PRIVATE);
        MatrixCursor result = new MatrixCursor(new String[]{"side", "delay", "apps", "excluded", "portraitOnly"});
        if (p.getBoolean("enabled", false)) {
            result.addRow(new Object[]{p.getInt("side", 0), 260, p.getString("apps", ""),
                    p.getString("excluded",""), p.getBoolean("portraitOnly",false) ? 1 : 0});
        }
        return result;
    }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String w, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String w, String[] a) { throw new UnsupportedOperationException(); }
}
