"""Replay ten diagonal swipes on the module's own settings page on a PLZ110."""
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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial", help="serial from adb devices")
    parser.add_argument("--navigation", action="store_true",
                        help="also check Back, Home and both former side triggers")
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
