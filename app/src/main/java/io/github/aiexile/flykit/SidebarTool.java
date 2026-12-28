package io.github.aiexile.flykit;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import java.util.UUID;

/** Fixed ColorOS 17 tool targets. Never interpret a stored value as an Intent. */
public enum SidebarTool {
    SHOT("screen_shot", "截屏"),
    AREA_SHOT("screen_shot_area", "区域截屏"),
    RECORD("screen_record", "屏幕录制"),
    AREA_RECORD("screen_record_area", "区域录制"),
    IDENTIFY("breeno_screen_identify_new", "小布识屏"),
    TRANSLATE("global_translation", "屏幕翻译"),
    MUSIC("recognize_bgm", "识别背景音乐"),
    NOTE("quick_notes_os13", "便签速记"),
    VOICE("smart_voice", "AI 语音摘记"),
    SOUND("sound_record", "录音"),
    READ("read_article_new", "朗读文章"),
    SUMMARY("ai_summary", "文章摘要"),
    CLEAN("clean_storage", "清理存储"),
    WECHAT_SCAN("wechat_scan", "微信扫一扫"),
    ALIPAY_SCAN("alipay_scan", "支付宝扫一扫"),
    WECHAT_PAY("wechat_paycode", "微信付款码"),
    ALIPAY_PAY("alipay_paycode", "支付宝付款码");

    static final String SIDEBAR = "com.coloros.smartsidebar";
    private final String drawable;
    final String id, title;

    SidebarTool(String key, String title) {
        id = "tool:" + key;
        drawable = "coloros_ep_tool_" + key;
        this.title = title;
    }

    public static SidebarTool find(String id) {
        for (SidebarTool tool : values()) if (tool.id.equals(id)) return tool;
        return null;
    }

    @android.annotation.SuppressLint("DiscouragedApi")
    Bitmap icon(PackageManager pm, int size) {
        try {
            var res = pm.getResourcesForApplication(SIDEBAR);
            int resource = res.getIdentifier(drawable, "drawable", SIDEBAR);
            if (resource != 0) return Zoom.fullIcon(res.getDrawable(resource, null), size);
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { }
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(0xff126dff);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(size * .36f);
        canvas.drawText(title.substring(0, 2), size / 2f, (size - p.ascent() - p.descent()) / 2, p);
        return bitmap;
    }

    private boolean service() {
        return switch (this) {
            case IDENTIFY, TRANSLATE, MUSIC, READ, SUMMARY, VOICE -> true;
            default -> false;
        };
    }

    private Intent target() {
        return switch (this) {
            case SHOT, AREA_SHOT -> null;
            case RECORD, AREA_RECORD -> new Intent().setClassName("com.oplus.screenrecorder",
                    "com.oplus.screenrecorder.MainActivity")
                    .putExtra("recorder_entrance", "SystemUIScreenAssistant")
                    .putExtra("use_area_record", this == AREA_RECORD);
            case IDENTIFY, MUSIC, READ, SUMMARY -> {
                String function = switch (this) {
                    case IDENTIFY -> "full_screen_ocr";
                    case MUSIC -> "recognize_bgm";
                    case READ -> "read_article";
                    default -> "article_summary";
                };
                yield new Intent("oplus.intent.action.DIRECT_SIDEBAR_SERVICE")
                        .setPackage("com.coloros.colordirectservice")
                        .putExtra("extra_entrance_function", function)
                        .putExtra(this == IDENTIFY ? "triggered_app" : "from_package", Zoom.HOST);
            }
            case TRANSLATE -> new Intent("oplus.intent.action.GLOBAL_TRANSLATION")
                    .setPackage("com.coloros.translate").putExtra("extra_from_package", Zoom.HOST);
            case VOICE -> new Intent("action.oplus.accessibilityassistant.subtitle.video")
                    .setPackage("com.coloros.accessibilityassistant");
            case SOUND -> new Intent("com.oplus.soundrecorder.open_quick_recording")
                    .setPackage("com.coloros.soundrecorder");
            case NOTE -> new Intent("action.nearme.note.quicknote").setPackage("com.coloros.note")
                    .putExtra("path", Zoom.HOST).putExtra("caller", Zoom.HOST).putExtra("touchToolType", 1);
            case CLEAN -> new Intent("oplus.intent.action.CLEAR_MAIN_ACTIVITY")
                    .setPackage("com.coloros.phonemanager").putExtra("from_package", Zoom.HOST);
            case WECHAT_SCAN -> new Intent("com.tencent.mm.action.BIZSHORTCUT").setPackage("com.tencent.mm")
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("LauncherUI.From.Scaner.Shortcut", true);
            case WECHAT_PAY -> new Intent("com.tencent.mm.ui.ShortCutDispatchAction").setPackage("com.tencent.mm")
                    .putExtra("LauncherUI.Shortcut.LaunchType", "launch_type_offline_wallet");
            case ALIPAY_SCAN, ALIPAY_PAY -> new Intent(Intent.ACTION_VIEW, Uri.parse(
                    "alipays://platformapi/startapp?appId=" + (this == ALIPAY_SCAN ? "10000007" : "20000056")))
                    .setPackage("com.eg.android.AlipayGphone");
        };
    }

    boolean available(PackageManager pm) {
        try {
            Intent intent = target();
            if (intent == null) return pm.getApplicationInfo("com.oplus.screenshot", 0).enabled;
            var resolved = service() ? pm.resolveService(intent, 0)
                    : pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            if (resolved == null) return false;
            var component = service() ? resolved.serviceInfo : resolved.activityInfo;
            String pkg = intent.getComponent() != null ? intent.getComponent().getPackageName() : intent.getPackage();
            return component != null && component.exported && component.enabled && pkg.equals(component.packageName);
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) { return false; }
    }

    void run(Context context) throws ReflectiveOperationException {
        Intent intent = target();
        if (intent == null) {
            Bundle args = new Bundle();
            args.putString("screenshot_source", this == SHOT ? "EdgePanel" : "AreaScreenshot_smartsidebar");
            args.putString("screenshot_relation_id", UUID.randomUUID().toString().replace("-", ""));
            args.putLong("screenshot_start_time", System.currentTimeMillis());
            args.putBoolean("screenshot_orientation",
                    context.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE);
            args.putBoolean("statusbar_visible", false);
            args.putBoolean("navigationbar_visible", false);
            args.putBoolean("global_action_visible", false);
            Class<?> utils = Class.forName("com.oplus.screenshot.OplusLongshotUtils", false, context.getClassLoader());
            Object manager = utils.getMethod("getScreenshotManager", Context.class).invoke(null, context);
            manager.getClass().getMethod("takeScreenshot", Bundle.class).invoke(manager, args);
        } else if (service()) {
            if (context.startForegroundService(intent) == null) throw new IllegalStateException("Tool service unavailable");
        } else {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
}
