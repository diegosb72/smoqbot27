#!/usr/bin/env python3
"""Prueba básica de UI en un emulador limpio; no automatiza el juego."""
import re
import subprocess
import sys
import traceback
import time
import xml.etree.ElementTree as ET

def report_error(exc_type, exc, tb):
    traceback.print_exception(exc_type, exc, tb)
    print(f"::error title=Prueba Android::{exc_type.__name__}: {str(exc).replace(chr(10), '%0A')}", flush=True)


sys.excepthook = report_error

PACKAGE = "com.arena.packopener"


def adb(*args):
    return subprocess.check_output(["adb", *args], text=True).strip()


def dump():
    adb("shell", "uiautomator", "dump", "/sdcard/window.xml")
    return ET.fromstring(adb("exec-out", "cat", "/sdcard/window.xml"))


def find(resource_id):
    return next((node for node in dump().iter("node")
                 if node.get("resource-id") == f"{PACKAGE}:id/{resource_id}"), None)


def scroll(direction):
    match = re.search(r"(\d+)x(\d+)", adb("shell", "wm", "size"))
    if not match:
        raise AssertionError("No se pudo determinar el tamaño de la pantalla")
    width, height = map(int, match.groups())
    x = width // 2
    start, end = (int(height * .75), int(height * .3))
    if direction == "up":
        start, end = end, start
    adb("shell", "input", "swipe", str(x), str(start), str(x), str(end), "400")
    time.sleep(.5)


def seek(resource_id):
    # Vuelve al principio y recorre la pantalla hasta encontrar el control.
    for _ in range(6):
        scroll("up")
    snapshots = []
    for _ in range(10):
        root = dump()
        nodes = list(root.iter("node"))
        node = next((n for n in nodes if n.get("resource-id") == f"{PACKAGE}:id/{resource_id}"), None)
        if node is not None:
            return node
        snapshots.append(",".join(n.get("resource-id", "").split("/")[-1] for n in nodes if n.get("resource-id")))
        scroll("down")
    raise AssertionError(f"No se encontró {resource_id}; IDs visibles: {snapshots}")


def click(node):
    coords = re.findall(r"\d+", node.attrib["bounds"])
    x1, y1, x2, y2 = map(int, coords)
    adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
    time.sleep(.5)



# Exercise the actual capture service and accessibility gestures against a
# controllable screenshot-based fake game; no third-party game is automated.
adb("shell", "wm", "size", "720x1600")
adb("shell", "wm", "density", "320")
adb("shell", "pm", "clear", PACKAGE)
adb("logcat", "-c")
adb("shell", "appops", "set", PACKAGE, "SYSTEM_ALERT_WINDOW", "allow")
adb("shell", "pm", "grant", PACKAGE, "android.permission.POST_NOTIFICATIONS")
adb("shell", "settings", "put", "secure", "enabled_accessibility_services", f"{PACKAGE}/.TapService")
adb("shell", "settings", "put", "secure", "accessibility_enabled", "1")
for _ in range(30):
    if "Accessibility connected" in adb("logcat", "-d", "-s", "PackGesture:I"):
        break
    time.sleep(1)
else:
    raise AssertionError("El servicio de accesibilidad no se conectó en el emulador")
adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
time.sleep(3)
if seek("swAutoPick").get("checked") != "true": click(seek("swAutoPick"))
if seek("swPickSafe").get("checked") == "true": click(seek("swPickSafe"))
assert seek("swAutoPick").get("checked") == "true", "AutoPick no activado"
assert seek("swPickSafe").get("checked") == "false", "Modo solo aviso sigue activo"
click(seek("btnStartStop"))
time.sleep(2)
# Android asks for a screen-capture permission. Select entire-screen capture
# if the system offers an app/screen picker, then grant it.
for _ in range(8):
    nodes = list(dump().iter("node"))
    all_text = " | ".join(n.get("text", "") for n in nodes)
    full = next((n for n in nodes if n.get("text", "").lower() in ("entire screen", "pantalla completa", "toda la pantalla")), None)
    if full is not None:
        click(full)
        continue
    button = next((n for n in nodes if n.get("text", "").lower() in ("start now", "comenzar ahora", "start sharing", "iniciar ahora", "share")), None)
    if button is not None:
        click(button)
        break
    spinner = next((n for n in nodes if "single app" in n.get("text", "").lower() or "una aplicación" in n.get("text", "").lower()), None)
    if spinner is not None:
        click(spinner)
        continue
    time.sleep(1)
else:
    raise AssertionError(f"No se pudo conceder captura de pantalla: {all_text}")
time.sleep(2)
launch = adb("shell", "am", "start", "-W", "-n", "com.arena.packopener.test/com.arena.packopener.FakeGameActivity")
assert "Error" not in launch, launch
# Move the floating handle down over the first card: the bot must still capture
# and touch the card, not its own panel.
time.sleep(2)
adb("shell", "input", "swipe", "120", "30", "120", "350", "600")
deadline = time.monotonic() + 150
while time.monotonic() < deadline:
    log = adb("logcat", "-d", "-s", "FakeGame:I")
    if "step=5" in log:
        break
    time.sleep(2)
else:
    log = adb("logcat", "-d", "-s", "FakeGame:I")
    detailed = adb("logcat", "-d", "-s", "PackCapture:I", "PackGesture:I", "FakeGame:I", "AndroidRuntime:E")
    nodes = list(dump().iter("node"))
    visible = " | ".join(n.get("text", "") for n in nodes if n.get("text", ""))
    raise AssertionError("No avanzó por pick y sobre. Pantalla: " + visible + "\nRegistros: " + detailed[-7000:])
assert all(f"step={step}" in log for step in range(1, 6)), log
print("OK: captura real, OCR, gestos y panel superpuesto avanzan por pick y sobre")
adb("shell", "am", "force-stop", PACKAGE)
