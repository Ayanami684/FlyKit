"""Replay diagonal swipes on a PLZ110. Defaults to FlyKit's own settings page."""
import argparse
import os
import re
import subprocess
import time
from pathlib import Path


# Release inside the new arc, away from every selection even at the smallest radius.
TRACES = [
    (1160, 2620, 946, 2360, 200), (45, 2607, 270, 2360, 270),
    (4, 2530, 270, 2360, 180), (1211, 2480, 946, 2360, 160),
    (135, 2630, 270, 2360, 175), (1075, 2630, 946, 2360, 255),
    (22, 2622, 270, 2360, 110), (1190, 2607, 946, 2360, 400),
    (68, 2490, 270, 2360, 190), (1110, 2510, 946, 2360, 200),
]


def check_hongguo(shell, side):
    # The app excludes full-width bands from Back. Probe the interior, side and
    # bottom channels inside a band, then the gap that already worked in 0.7.3.
    for right in (True, False):
        if side != "both" and right != (side == "right"):
            continue
        for dx, y, excluded in [(70, 2500, True), (18, 2513, True),
                                (85, 2593, True), (70, 2454, False)]:
            x, tx = (1216-dx, 900) if right else (dx, 316)
            state = shell("dumpsys window displays | grep -E 'mCurrentFocus=|mSystemGestureExclusion=|cur='")
            if ("u0 com.kylin.read/com.dragon.read.pages.main.MainFragmentActivity}" not in state
                    or "cur=1216x2640" not in state
                    or "showing=false" not in shell("dumpsys window policy | grep showing=")):
                raise SystemExit("Keep the phone unlocked on the Hongguo main page")
            rects = re.findall(r"\((\d+),(\d+),(\d+),(\d+)\)", state)
            if any(int(l) <= x < int(r) and int(t) <= y < int(b) for l, t, r, b in rects) != excluded:
                raise SystemExit("Gesture exclusion bands changed. Recheck trace coordinates.")
            shell(f"input swipe {x} {y} {tx} 2290 230")
            time.sleep(.4)
            # The last point is outside the new 171 px radius on PLZ110.
            expected = dx**2 + (2640-y)**2 <= 171**2
            shown = "u0 FlyKit}" in shell("dumpsys window displays | grep mCurrentFocus=")
            if shown != expected:
                raise SystemExit(f"Unexpected chooser state at ({x}, {y}): shown={shown}")
            print(f"({x}, {y}) Back exclusion={excluded} shown={shown}", flush=True)
            if shown:
                time.sleep(5.3)
    return 0


def check_resize(shell):
    calculator = "com.coloros.calculator/com.android.calculator2.Calculator"

    def frame():
        if calculator not in shell("dumpsys window | grep mCurrentFocus="):
            raise SystemExit("Keep the calculator window focused")
        windows = shell("dumpsys input | grep -E 'name=Embedded[{]FlexibleTaskCaptionView|name=[a-f0-9]+ com.coloros.calculator/'")
        rect = r"\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"
        caption = re.search("FlexibleTaskCaptionView.*?frame=" + rect, windows)
        app = re.search(r"com\.coloros\.calculator/.*?INPUT_FEATURE_ZOOM_WINDOW.*?frame=" + rect, windows)
        if not app or not caption or app.groups() != caption.groups():
            raise SystemExit("Expected a single stable calculator caption")
        bounds = tuple(map(int, app.groups()))
        # A drag can snap back to the same size even if the side is still active.
        line = windows[caption.end():].splitlines()[0]
        boxes = re.findall(rect, line.partition("touchableRegion=")[2].split(", ", 1)[0])
        if not boxes:
            raise SystemExit("Missing caption touch region")
        mid_y = (bounds[1] + bounds[3]) // 2
        for box in boxes:
            left, top, right, bottom = map(int, box)
            if top <= mid_y < bottom and any(left <= x < right for x in (bounds[0], bounds[2]-1)):
                raise SystemExit("Caption still captures the side of the window")
        return bounds

    for corner in (False, True):
        for right in (False, True):
            l, t, r, b = frame()
            x, y = (r - 7 if right else l + 7), (b - 12 if corner else (t + b) // 2)
            if not (40 < x < 1176 and 150 < y < 2450):
                raise SystemExit("Move the calculator away from screen edges")
            # Shrink from the left corner, then grow from the right.
            dx = 105 if corner else (-145 if right else 145)
            dy = (175 if right else -175) if corner else 0
            shell(f"input swipe {x} {y} {x+dx} {y+dy} 410")
            time.sleep(1)
            nl, nt, nr, nb = frame()
            before, after = (r-l, b-t), (nr-nl, nb-nt)
            print("right" if right else "left", "corner" if corner else "edge", before, "->", after)
            if corner and (after[0]-before[0]) * (1 if right else -1) < 20:
                raise SystemExit("Corner resize did not change width as expected")
            if not corner and before != after:
                raise SystemExit("Side drag resized the window")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="serial from adb devices")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--resize", action="store_true",
                      help="drag both sides and lower corners of the calculator zoom window")
    mode.add_argument("--navigation", action="store_true",
                      help="also check Back, Home and both former side triggers")
    mode.add_argument("--hongguo", choices=["left", "right", "both"],
                      help="test the specified enabled corners on the open Hongguo main page")
    args = parser.parse_args()
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    adb = str(Path(sdk, "platform-tools", "adb")) if sdk else "adb"
    if sdk and os.name == "nt":
        adb += ".exe"

    def shell(command):
        return subprocess.run([adb, "-s", args.serial, "shell", command],
                              check=True, timeout=10, encoding="utf-8", errors="replace",
                              stdout=subprocess.PIPE).stdout.strip()

    def panel():
        if "showing=false" not in shell("dumpsys window policy | grep showing="):
            raise SystemExit("Device locked")
        windows = shell("dumpsys window | grep -E 'mCurrentFocus=|Window #.*u0 FlyKit[}]'")
        shown = "u0 FlyKit}" in windows
        if not re.search(r"mCurrentFocus=.*io\.github\.aiexile\.flykit/io\.github\.aiexile\.flykit\.SettingsActivity", windows):
            if not (shown and re.search(r"mCurrentFocus=.*u0 FlyKit}", windows)):
                raise SystemExit("Stopped. Neither settings nor chooser has focus.")
        return shown

    if shell("getprop ro.product.model") != "PLZ110":
        raise SystemExit("These traces are calibrated only for PLZ110")
    if (shell("wm size").split()[-1] != "1216x2640" or shell("wm density").split()[-1] != "560"
            or "1216x2640" not in shell("dumpsys window displays | grep 'cur=1216x2640'")):
        raise SystemExit("Expected portrait 1216x2640 at 560 dpi")
    if "showing=false" not in shell("dumpsys window policy | grep showing="):
        raise SystemExit("Unlock the phone before testing")
    if args.hongguo:
        return check_hongguo(shell, args.hongguo)
    if args.resize:
        return check_resize(shell)
    shell("am start -W -f 0x24000000 -n io.github.aiexile.flykit/.SettingsActivity")
    time.sleep(.9)
    passed = 0
    for x, y, tx, ty, duration in TRACES:
        if panel():
            raise SystemExit("Unexpected existing panel")
        shell(f"input swipe {x} {y} {tx} {ty} {duration}")
        time.sleep(.48)
        shown = panel()
        print(f"({x}, {y}) -> ({tx}, {ty})  {'shown' if shown else 'miss'}", flush=True)
        if shown:
            # Dismiss on an empty location well away from the arc and the enable switch.
            shell("input tap 490 223")
            time.sleep(.5)
            if panel():
                raise SystemExit("Panel did not dismiss")
            passed += 1
    print(f"Shown and dismissed {passed}/{len(TRACES)}")
    if passed != len(TRACES):
        return 1
    if not args.navigation:
        return 0

    def verify_navigation(description, command, with_panel, stay):
        if "showing=false" not in shell("dumpsys window policy | grep showing="):
            raise SystemExit("Device locked")
        shell("am start -W -f 0x24000000 -n io.github.aiexile.flykit/.SettingsActivity")
        time.sleep(.75)
        if panel():
            raise SystemExit("Unexpected panel")
        if with_panel:
            shell("input swipe 1160 2620 946 2360 230")
            time.sleep(.5)
            if not panel():
                raise SystemExit("Chooser missing before "+description)
        shell(command)
        time.sleep(.75)
        windows = shell("dumpsys window | grep -E 'mCurrentFocus=|Window #.*u0 FlyKit[}]'")
        if "u0 FlyKit}" in windows:
            raise SystemExit("Chooser visible after "+description)
        if stay and not re.search(r"mCurrentFocus=.*io\.github\.aiexile\.flykit/io\.github\.aiexile\.flykit\.SettingsActivity", windows):
            raise SystemExit("Unexpected navigation through chooser on "+description)
        if description.startswith("Home") and not re.search(r"mCurrentFocus=.*com\.android\.launcher", windows):
            raise SystemExit("Expected launcher after "+description)
        print(description+" OK",flush=True)

    verify_navigation("Back left", "input swipe 4 1000 515 1000 210", True, True)
    verify_navigation("Back right", "input swipe 1212 1000 755 1000 210", True, True)
    verify_navigation("Back key", "input keyevent KEYCODE_BACK", True, True)
    verify_navigation("Home swipe", "input swipe 608 2620 608 1700 230", True, False)
    verify_navigation("Home key", "input keyevent KEYCODE_HOME", True, False)
    verify_navigation("Former left trigger", "input swipe 4 1000 245 1000 2300", False, False)
    verify_navigation("Former right trigger", "input swipe 1212 1000 971 1000 2300", False, False)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
