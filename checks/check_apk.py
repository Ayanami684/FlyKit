"""Read-only build and firmware sanity check. Python 3, no third-party dependencies."""
import hashlib
import re
import struct
import sys
from zipfile import ZipFile


def inspect(apk, extra=()):
    classes, methods, fields, strings = set(), set(), set(), set()
    names = set(extra) | METHODS.keys() | FIELDS.keys()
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
                if s[u(u(92)+8*i+4)] in names:
                    methods.add(signature(i))
            for p in range(u(84), u(84)+u(80)*8, 8):
                if s[u(p+4)] in names:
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
    if len(sys.argv) not in (3, 4, 5):
        raise SystemExit("Usage: python checks/check_apk.py module.apk SystemUI.apk [oplus-services.jar [services.jar]]")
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
    check("Lio/github/aiexile/flykit/MiniPreview;" not in classes and "FlyKit.MiniPreview" not in strings,
          "no mirror preview window")
    for value in ("miniLongPress", "FlyKit.MiniMenu", "startBottomHandleReboundTaskSpringAnim",
                  "mTaskIdToReboundSet", "markVisibleBoundsManuallyChanged", "updateTaskExtraInfo"):
        check(value in strings, value)
    for name in ("RomAccess", "HookReport", "MiniNative", "MiniResize"):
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
    errors = []

    def group(title, available, required, optional=False):
        """A tuple denotes alternative signatures. Report all gaps in one invocation."""
        missing = []
        for item in required:
            candidates = (item,) if isinstance(item, str) else item
            if not any(value in available for value in candidates):
                missing.append(" | ".join(candidates))
        label = "WARN" if optional else "MISSING"
        print(f"[{label if missing else 'OK'}] {title}")
        for item in missing:
            print("  "+item)
        if missing and not optional:
            errors.append(title)

    classes, methods, fields, strings = inspect(sys.argv[2])
    ui = classes | methods | fields | strings

    def refs(method_names, field_names):
        return ([METHODS[name] for name in method_names.split()] +
                [OWNERS.get(name, DETECTOR)+"."+name+":"+FIELDS[name] for name in field_names.split()])

    group("SystemUI / corner gesture", ui, [DETECTOR, HANDLER, COMPAT] + refs(
        "onMotionEventImpl shouldRespondToGesture pilferPointers",
        "mContext mDisplaySize mIsBackGestureAllowed mDisabledForQuickstep mPipExcludedBounds "
        "inputMonitorCompat mInputMonitor"))
    group("SystemUI / zoom launch", ui, ["extra_window_mode"] +
          refs("getInstance startZoomWindow isSupportZoomMode getCurrentUser", ""))
    group("SystemUI / outside tap", ui, [FLEX_TASK, FLEX_UTILS, "notify_event_async",
          FLEX_TASK+".mContext:Landroid/content/Context;"] + refs(
        "onFlexibleTaskAppeared onFlexibleTaskChanged onFlexibleTaskVanished getFlexibleTaskScaleBounds "
        "getFlexibleTaskState notifyFlexibleTaskEvent getCurrentUser",
        "userId isFocused displayId FLEXIBLE_DEFAULT_STATE FLEXIBLE_TASK_CLOSE_EVENT"))
    group("SystemUI / double tap and inner corner monitor", ui, [COMPAT, LISTENER, RECEIVER,
          RECEIVER+".dispose()V"] + refs("getInputReceiver onInputEvent <init> dispose", ""))
    group("SystemUI / optional navigation and policy helpers", ui, [ZONES, INJECTOR, GAME, GAME_BASE,
          SPLIT+".getInstance()"+SPLIT] + refs(
        "getSideGestureAreaWidthLeft getSideGestureAreaWidthRight getBottomGestureAreaHeight "
        "setBatchingEnabled setIsBackGestureAllowed notifyInjectEvent isInSplitScreenMode",
        "mSideGestureConfiguration mDisplayId mGestureUIHandler mSysUiFlags topActivityType INSTANCE isInGameMode"),
        optional=True)

    if len(sys.argv) >= 4:
        task, ext, wrapper = (WM+n+";" for n in ("Task", "ITaskExt", "ITaskWrapper"))
        controller, animator, manager = (WM+n+";" for n in
            ("FlexibleTaskController", "FlexibleWindowAnimator", "IOplusFlexibleInfoManager"))
        rect = "Landroid/graphics/Rect;"
        names = SIDE_FIELDS | set("""
            updateTouchRegionInFlexible mTask dispatchTouchEvent isMiniZoomState releaseFlexibleTaskCaptionView
            mFlexibleTaskController getAnimator getInOrientationChanging getFlexibleInfoManager updateTaskExtraInfo
            markVisibleBoundsManuallyChanged startBottomHandleReboundTaskSpringAnim mTaskIdToReboundSet
            getScale getCurrentScale getAdjustedScale mScale mCurrentScale mAdjustedScale getFlexibleZoomState
            mFlexibleZoomState getExtImpl getWrapper getBounds isVisible getDisplayId mUserId mTaskId
            effectiveUid getEffectiveUid
        """.split())
        classes, methods, fields, _ = inspect(sys.argv[3], names)
        server = classes | methods | fields
        group("system_server / side resize", server, [CAPTION, REGIONS, TASK_CAPTION,
              REGIONS+".updateTouchRegionInFlexible(IIZF"+CAPTION+"Z)V"] +
              [REGIONS+"."+field+":"+rect for field in sorted(SIDE_FIELDS)])
        group("system_server / caption release (optional)", server, [
            (CAPTION+".releaseFlexibleTaskCaptionView("+task+")V",
             CAPTION+".releaseFlexibleTaskCaptionView("+task+"Ljava/lang/String;)V")], optional=True)
        group("system_server / native mini resize", server, [controller, animator, manager,
            CAPTION+".mFlexibleTaskController:"+controller,
            controller+".getAnimator()"+animator,
            controller+".getInOrientationChanging()Z",
            controller+".getFlexibleInfoManager("+task+")"+manager,
            controller+".updateTaskExtraInfo("+task+"I"+rect+rect+"F)V",
            manager+".markVisibleBoundsManuallyChanged(Z)V",
            animator+".startBottomHandleReboundTaskSpringAnim("+rect+rect+task+"FII)Z",
            tuple(animator+".mTaskIdToReboundSet:Ljava/util/"+name+";" for name in
                  ("concurrent/ConcurrentHashMap", "concurrent/ConcurrentMap", "Map", "HashMap"))])
        if len(sys.argv) == 5:
            classes, methods, fields, _ = inspect(sys.argv[4], names)
            server.update(classes | methods | fields)
        else:
            print("[NOTE] No services.jar. Task checks use vendor references only.")
        group("system_server / mini long press", server, [CAPTION, CAPTION+".mTask:"+task,
            CAPTION+".dispatchTouchEvent(Landroid/view/MotionEvent;)Z",
            (CAPTION+".isMiniZoomState()Z", ext+".getFlexibleZoomState()I", ext+".mFlexibleZoomState:I"),
            task+".mTaskId:I", task+".mUserId:I", task+".getWrapper()"+wrapper, wrapper+".getExtImpl()"+ext,
            tuple(ext+"."+name for name in ("getScale()F", "getCurrentScale()F", "getAdjustedScale()F",
                                            "mScale:F", "mCurrentScale:F", "mAdjustedScale:F")),
            *[tuple(WM+owner+";."+name for owner in
                    ("Task", "TaskFragment", "WindowContainer", "ConfigurationContainer"))
              for name in ("getBounds()"+rect, "isVisible()Z", "getDisplayId()I")]])
        group("system_server / mini audio target (player API requires runtime check)", server,
              [(task+".effectiveUid:I", task+".getEffectiveUid()I")])
    else:
        print("[SKIP] system_server requires oplus-services.jar from the same firmware.")
    print("Static references only. Device permissions, hook installation and behavior require runtime checks.")
    if errors:
        raise SystemExit("Missing required references in: " + ", ".join(errors))
