"""Read-only build and firmware sanity check. Python 3, no third-party dependencies."""
import hashlib
import re
import struct
import sys
from zipfile import ZipFile


def inspect(apk):
    classes, methods, fields, strings = set(), set(), set(), set()
    with ZipFile(apk) as z:
        for name in z.namelist():
            if not re.fullmatch(r"classes\d*\.dex", name):
                continue
            d = z.read(name)
            def u(offset):
                return struct.unpack_from("<I", d, offset)[0]
            def h(offset):
                return struct.unpack_from("<H", d, offset)[0]
            def string(offset):
                while d[offset] >= 128:
                    offset += 1
                return d[offset+1:d.index(0,offset+1)].decode("utf8","replace")
            s = [string(u(i)) for i in range(u(60), u(60)+u(56)*4, 4)]
            t = [s[u(i)] for i in range(u(68), u(68)+u(64)*4, 4)]
            strings.update(s)
            classes.update(t[u(i)] for i in range(u(100), u(100)+u(96)*32, 32))
            def signature(i):
                p = u(92)+i*8
                proto = u(76)+12*h(p+2)
                args = u(proto+8)
                params = "".join(t[h(args+4+2*j)] for j in range(u(args))) if args else ""
                return t[h(p)]+"."+s[u(p+4)]+"("+params+")"+t[u(proto+4)]
            for i in range(u(88)):
                if s[u(u(92)+8*i+4)] in METHODS:
                    methods.add(signature(i))
            for p in range(u(84), u(84)+u(80)*8, 8):
                if s[u(p+4)] in FIELDS:
                    fields.add(t[h(p)]+"."+s[u(p+4)]+":"+t[h(p+2)])
    return classes, methods, fields, strings


DETECTOR = "Lcom/oplus/systemui/navigationbar/gesture/sidegesture/SideGestureDetector;"
ZOOM = "Lcom/oplus/zoomwindow/OplusZoomWindowManager;"
SPLIT = "Lcom/oplus/splitscreen/OplusSplitScreenManager;"
HANDLER = "Lcom/android/systemui/navigationbar/gestural/DisplayBackGestureHandlerImpl;"
ZONES = "Lcom/android/systemui/navigationbar/SideGestureConfigurationEx;"
SHARED = "Lcom/android/systemui/shared/system/"
COMPAT = SHARED+"InputMonitorCompat;"
LISTENER = SHARED+"InputChannelCompat$InputEventListener;"
RECEIVER = SHARED+"InputChannelCompat$InputEventReceiver;"
INJECTOR = "Lcom/oplus/systemui/navigationbar/gesture/OplusInputInjector;"
GAME = "Lcom/oplus/systemui/navigationbar/observer/OplusGameModeObserver;"
GAME_BASE = "Lcom/oplus/systemui/statusbar/observer/GameModeObserver;"
WM = "Lcom/android/server/wm/"
CAPTION = WM+"FlexibleCaptionView;"
REGIONS = WM+"FlexibleCaptionViewTouchRegionMgr;"
TASK_CAPTION = WM+"FlexibleTaskCaptionView;"
FLEX_TASK = "Lcom/oplus/flexibletask/FlexibleTaskManager;"
FLEX_UTILS = "Lcom/oplus/flexibletask/utils/FlexibleUtils;"
TASK = "Landroid/app/ActivityManager$RunningTaskInfo;"
SIDE_FIELDS = {f"m{side}Edge{area}ScaleBoundRegion" for side in ("Left", "Right")
               for area in ("", "Inside", "Outside")}
METHODS = {
    "onFlexibleTaskAppeared": FLEX_TASK+".onFlexibleTaskAppeared("+TASK+"Landroid/view/SurfaceControl;)V",
    "onFlexibleTaskChanged": FLEX_TASK+".onFlexibleTaskChanged("+TASK+"Landroid/view/SurfaceControl;)V",
    "onFlexibleTaskVanished": FLEX_TASK+".onFlexibleTaskVanished("+TASK+")V",
    "getFlexibleTaskScaleBounds": FLEX_UTILS+".getFlexibleTaskScaleBounds("+TASK+")Landroid/graphics/Rect;",
    "getFlexibleTaskState": FLEX_UTILS+".getFlexibleTaskState("+TASK+")I",
    "notifyFlexibleTaskEvent": FLEX_UTILS+".notifyFlexibleTaskEvent(IILandroid/os/Bundle;)V",
    "onMotionEventImpl": DETECTOR+".onMotionEventImpl(Landroid/view/MotionEvent;Ljava/util/Map;)V",
    "shouldRespondToGesture": DETECTOR+".shouldRespondToGesture()Z",
    "getInstance": ZOOM+".getInstance()"+ZOOM,
    "isInSplitScreenMode": SPLIT+".isInSplitScreenMode()Z",
    "startZoomWindow": ZOOM+".startZoomWindow(Landroid/content/Intent;Landroid/os/Bundle;ILjava/lang/String;)I",
    "isSupportZoomMode": ZOOM+".isSupportZoomMode(Ljava/lang/String;ILjava/lang/String;Landroid/os/Bundle;)Z",
    "getCurrentUser": "Lcom/oplus/wrapper/app/ActivityManager;.getCurrentUser()I",
    "setIsBackGestureAllowed": DETECTOR+".setIsBackGestureAllowed(Z)V",
    "pilferPointers": "Landroid/view/InputMonitor;.pilferPointers()V",
    "getInputReceiver": COMPAT+".getInputReceiver(Landroid/os/Looper;Landroid/view/Choreographer;"+LISTENER+")"+RECEIVER,
    "setBatchingEnabled": RECEIVER+".setBatchingEnabled(Z)V",
    "onInputEvent": LISTENER+".onInputEvent(Landroid/view/InputEvent;)V",
    "<init>": COMPAT+".<init>(Ljava/lang/String;I)V",
    "dispose": COMPAT+".dispose()V",
    "getSideGestureAreaWidthLeft": ZONES+".getSideGestureAreaWidthLeft()I",
    "getSideGestureAreaWidthRight": ZONES+".getSideGestureAreaWidthRight()I",
    "getBottomGestureAreaHeight": ZONES+".getBottomGestureAreaHeight()I",
    "notifyInjectEvent": INJECTOR+".notifyInjectEvent(Landroid/view/MotionEvent;Landroid/view/MotionEvent;)V",
}
FIELDS = {"FLEXIBLE_TASK_CLOSE_EVENT":"I", "FLEXIBLE_DEFAULT_STATE":"I", "userId":"I",
          "isFocused":"Z", "displayId":"I",
          "INSTANCE":GAME, "isInGameMode":"Z", "mDisplaySize":"Landroid/graphics/Point;",
          "mContext":"Landroid/content/Context;", "mIsBackGestureAllowed":"Z", "mDisabledForQuickstep":"Z",
          "mPipExcludedBounds":"Landroid/graphics/Rect;", "mSysUiFlags":"J", "topActivityType":"I",
          "mSideGestureConfiguration":ZONES, "mDisplayId":"I", "mGestureUIHandler":"Landroid/os/Handler;",
          "inputMonitorCompat":COMPAT, "mInputMonitor":"Landroid/view/InputMonitor;"}
OWNERS = {"INSTANCE":GAME, "isInGameMode":GAME_BASE, "inputMonitorCompat":HANDLER, "mInputMonitor":COMPAT,
          "topActivityType":TASK, "userId":TASK, "displayId":TASK, "isFocused":TASK,
          "FLEXIBLE_TASK_CLOSE_EVENT":FLEX_UTILS, "FLEXIBLE_DEFAULT_STATE":FLEX_UTILS}


def check(ok, name):
    if not ok:
        raise SystemExit("Missing or mismatched: "+name)


if __name__ == "__main__":
    if len(sys.argv) not in (3, 4):
        raise SystemExit("Usage: python checks/check_apk.py module.apk SystemUI.apk [oplus-services.jar]")
    with ZipFile(sys.argv[1]) as archive:
        def meta(name):
            return archive.read("META-INF/xposed/"+name).decode().strip()
        check(meta("java_init.list") == "io.github.aiexile.flykit.EdgeModule", "entry point")
        props = dict(line.split("=", 1) for line in meta("module.prop").splitlines())
        check(props.get("minApiVersion") == props.get("targetApiVersion") == "102", "libxposed API 102")
        check(props.get("staticScope") == "false" and "META-INF/xposed/scope.list" not in archive.namelist(),
              "dynamic scope")
        check(archive.read("assets/flyme_more.png").startswith(b"\x89PNG\r\n\x1a\n"), "more icon")
        # Optimized resources get short paths. Verify the actual day/night clips instead.
        clips = {hashlib.sha256(archive.read(item)).hexdigest() for item in archive.infolist()
                 if item.filename.endswith(".mp4") and item.compress_type == 0}
        check("b602da805f08eb75f99e5069e23436a10ede557dbda7dfd27481666603602250" in clips, "Flyme day guide")
        check("7c3e719e5c3402307f3bbdd98432f8affd07e978e792db16141fa0f61aa7b556" in clips, "Flyme night guide")
    classes, _, _, strings = inspect(sys.argv[1])
    check("Lio/github/aiexile/flykit/EdgeModule;" in classes, "module class")
    for name in ["SettingsActivity", "ConfigProvider", "MoreMenu", "SidebarTool", "ui/IrisPagesKt",
                 "GestureTrace", "GestureReport", "LogExport", "MenuWindow", "MoreMenuContent",
                 "MenuGrid", "MenuTile"]:
        check("Lio/github/aiexile/flykit/"+name+";" in classes, name)
    check("Landroidx/recyclerview/widget/RecyclerView;" in classes, "menu RecyclerView")
    check("Lio/github/aiexile/flykit/MenuContext;" not in classes, "obsolete menu resource wrapper")
    for value in ["FlyKit.More", "saveShortcuts", "com.coloros.smartsidebar", "com.android.launcher", "com.android.incallui",
                  "content://io.github.aiexile.flykit.settings/selection"]:
        check(value in strings, value)
    check(not any(c.startswith(("Lio/github/iriscore/", "Ldev/xc/edge/",
                                "Lorg/luckypray/dexkit/")) for c in classes), "legacy code")
    check(not any(c.startswith("Lio/github/libxposed/api/") for c in classes), "compileOnly API")
    check("Lio/github/libxposed/service/XposedProvider;" in classes, "remote preference service")
    for value in ("com.android.systemui", "system", "requestScope", "onScopeRequestApproved", "onScopeRequestFailed"):
        check(value in strings, value)
    for name in [*SIDE_FIELDS, "updateTouchRegionInFlexible", "disableSideResize",
                 *(c[1:-1].replace("/", ".") for c in (CAPTION, REGIONS, TASK_CAPTION))]:
        check(name in strings, name)
    for name in [*METHODS, *FIELDS, "outsideDismiss", "notify_event_async", "FlyKit.Outside",
                 "FlyKit.OutsideDouble", COMPAT[1:-1].replace("/","."),
                 FLEX_TASK[1:-1].replace("/","."), FLEX_UTILS[1:-1].replace("/","."),
                 "extra_window_mode", DETECTOR[1:-1].replace("/","."),
                 ZOOM[1:-1].replace("/","."), SPLIT[1:-1].replace("/","."), "com.oplus.wrapper.app.ActivityManager",
                 GAME[1:-1].replace("/","."), GAME_BASE[1:-1].replace("/","."),
                 HANDLER[1:-1].replace("/","."), LISTENER[1:-1].replace("/","."), INJECTOR[1:-1].replace("/",".")]:
        check(name in strings, name)
    print("Module metadata, entry class, scope and reflection names OK")
    classes, methods, fields, strings = inspect(sys.argv[2])
    for cls in (DETECTOR,HANDLER,COMPAT,LISTENER,RECEIVER,ZONES,INJECTOR,GAME,GAME_BASE,FLEX_TASK,FLEX_UTILS):
        check(cls in classes, cls)
    check(FLEX_TASK+".mContext:Landroid/content/Context;" in fields, "FlexibleTaskManager context")
    check("notify_event_async" in strings, "native small-window menu event")
    signatures = [*METHODS.values(), RECEIVER+".dispose()V", SPLIT+".getInstance()"+SPLIT]
    for method in signatures:
        check(method in methods, method)
    for name, ty in FIELDS.items():
        check(OWNERS.get(name,DETECTOR)+"."+name+":"+ty in fields, name)
    check("extra_window_mode" in strings, "extra_window_mode")
    print(f"SystemUI gesture, split and zoom references OK ({len(signatures)} methods, {len(FIELDS)} fields)")
    if len(sys.argv) == 4:
        METHODS["updateTouchRegionInFlexible"] = REGIONS+".updateTouchRegionInFlexible(IIZF"+CAPTION+"Z)V"
        FIELDS.update(dict.fromkeys(SIDE_FIELDS, "Landroid/graphics/Rect;"))
        classes, methods, fields, _ = inspect(sys.argv[3])
        for cls in (CAPTION, REGIONS, TASK_CAPTION):
            check(cls in classes, cls)
        check(METHODS["updateTouchRegionInFlexible"] in methods, "caption region builder")
        for name in SIDE_FIELDS:
            check(REGIONS+"."+name+":"+FIELDS[name] in fields, name)
        print("ColorOS system_server side resize references OK (6 rectangles)")
    print("Static check only. Runtime permissions, gesture dispatch and window creation are untested.")
