"""Drives the app through the channel search on an emulator, at each phone's window size, with screenshots.

Usage: check_emulator.py <apk> <output folder> [screen name...]
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

APP = "app.ecoutify"
# name: (size in portrait, density), at 3/4 of the real pixels and density: the same layout, and Android
# silently cuts an emulated display at 1920 pixels
SCREENS = {
    "phone": ("810x1755", 360),
    "fold5-folded": ("678x1737", 315),
    "fold5-open": ("1359x1632", 315),
    "fold8-folded": ("936x1479", 360),
    "fold8-open": ("1386x1836", 315),
}

# where the emulator's keyboard has its search key, as a share of the width and height
SEARCH_KEY = {"phone": (0.92, 0.95), "fold8-folded": (0.92, 0.95), "fold5-folded": (0.92, 0.77)}


def adb(*args: str) -> str:
    return subprocess.run(["adb", "shell", *args], capture_output=True, text=True).stdout


def nodes() -> list[tuple[str, tuple[int, int]]]:
    """(text or description, center) of everything on screen."""
    for _ in range(4):
        adb("uiautomator", "dump", "/sdcard/ui.xml")
        xml = adb("cat", "/sdcard/ui.xml")
        try:
            root = ET.fromstring(xml)
        except ET.ParseError:
            time.sleep(1)
            continue
        found = []
        for n in root.iter("node"):
            x1, y1, x2, y2 = map(int, re.findall(r"-?\d+", n.get("bounds")))
            for label in (n.get("text"), n.get("content-desc")):
                if label:
                    found.append((label, ((x1 + x2) // 2, (y1 + y2) // 2)))
        return found
    return []


def find(pattern: str, timeout: int = 40, last: bool = False, skip: int = 0):
    end = time.time() + timeout
    while time.time() < end:
        hits = [n for n in nodes() if re.search(pattern, n[0])][skip:]
        if hits:
            return hits[-1 if last else 0]
        time.sleep(1)
    raise AssertionError(f"not on screen: {pattern}; seen: {[n[0] for n in nodes()]}")


def tap(pattern: str, **kw) -> None:
    label, (x, y) = find(pattern, **kw)
    print("  tap", label[:60])
    adb("input", "tap", str(x), str(y))
    time.sleep(1.5)


def rotate(sideways: bool) -> None:
    adb("settings", "put", "system", "accelerometer_rotation", "0")
    adb("settings", "put", "system", "user_rotation", "1" if sideways else "0")
    time.sleep(4)


def main() -> int:
    apk, out = sys.argv[1], Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)

    def shot(name: str) -> None:
        time.sleep(2.5)  # images
        (out / f"{name}.png").write_bytes(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)

    subprocess.run(["adb", "install", "-r", "-g", apk], check=True)
    adb("appops", "set", APP, "MANAGE_EXTERNAL_STORAGE", "allow")
    failed = []
    for name in sys.argv[3:] or SCREENS:
        size, density = SCREENS[name]
        print("==", name)
        adb("am", "force-stop", APP)
        rotate(False)
        adb("wm", "size", size)
        adb("wm", "density", str(density))
        time.sleep(3)
        try:
            adb("am", "start", "-W", "-n", f"{APP}/.ui.MainActivity")
            time.sleep(8)
            if any(n[0] == "Plus tard" for n in nodes()):
                tap("^Plus tard$")
            tap("^Recherche$", last=True)
            tap("^Chaînes$")
            tap("^Nom d'une chaîne")
            adb("input", "text", "Hit%sthe%sRoad")
            if name in SEARCH_KEY:  # like a thumb would: the search key of the on-screen keyboard
                w, h = map(int, size.split("x"))
                adb("input", "tap", str(int(w * SEARCH_KEY[name][0])), str(int(h * SEARCH_KEY[name][1])))
            else:
                adb("input", "keyevent", "66")
            find("abonné")
            shot(f"{name}-1-channels")
            tap("^Hit the Road$", timeout=5, skip=1)  # the first match is the search field
            find("^il y a|^Diffusé|· \\d+:\\d\\d")
            shot(f"{name}-2-videos")
            rotate(True)
            find("plus récentes")  # the open channel survives the rotation
            shot(f"{name}-3-videos-sideways")
            tap("^il y a|· \\d+:\\d\\d")
            find("^Lecture/pause$")
            shot(f"{name}-4-playing-sideways")
            tap("^Suivant$", last=True)
            x, y = find("^Suivant$", last=True)[1]
            adb("input", "tap", str(x - 350), str(y))  # the mini player, away from its buttons
            find("^Fermer$")
            shot(f"{name}-5-player-sideways")
            rotate(False)
            shot(f"{name}-6-player")
            tap("^Fermer$")
            tap("^Musique$", timeout=5) if any(n[0] == "Musique" for n in nodes()) else tap("^Retour aux chaînes$")
            shot(f"{name}-7-back")
        except AssertionError as e:
            print("  FAILED", e)
            failed.append(name)
            shot(f"{name}-failed")
    log = subprocess.run(["adb", "logcat", "-d", "-s", "AndroidRuntime:E"], capture_output=True, text=True).stdout
    (out / "crashes.txt").write_text(log)
    print(log[-3000:])
    return 1 if failed or APP in log else 0


if __name__ == "__main__":
    sys.exit(main())
