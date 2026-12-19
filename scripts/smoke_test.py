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
    print(f"::error title=Prueba Android::{exc_type.__name__}: {str(exc)}", flush=True)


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


adb("shell", "pm", "clear", PACKAGE)
adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
time.sleep(3)
root = dump()
texts = " ".join(node.get("text", "") for node in root.iter("node"))
assert any(n.get("resource-id") == f"{PACKAGE}:id/imgCamello" and
           "Rayo Vallecano" in n.get("content-desc", "") for n in root.iter("node")), \
    "La foto de Sergio Camello no aparece en la pantalla inicial"
assert "PACKOPENER" in texts, "No se muestra la cabecera"
adb("shell", "screencap", "-p", "/sdcard/packopener-home.png")
adb("pull", "/sdcard/packopener-home.png", "packopener-home.png")

node = seek("rbSellDupes")
click(node)
assert seek("rbSellDupes").get("checked") == "true", "No se seleccionó vender duplicados"
node = seek("swAutoPick")
if node.get("checked") != "true":
    click(node)
assert seek("swAutoPick").get("checked") == "true", "No se activó AutoPick"
click(seek("etTargetName"))
adb("shell", "input", "text", "Ronaldo")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
click(seek("etTargetRating"))
adb("shell", "input", "text", "94")
adb("shell", "input", "keyevent", "KEYCODE_BACK")
assert seek("btnPermAcc").get("clickable") == "true", "El permiso de accesibilidad no está disponible"
assert seek("btnPermOverlay").get("clickable") == "true", "El permiso de superposición no está disponible"

# Iniciar sin accesibilidad guarda los ajustes y muestra los ajustes del sistema;
# no se pone en marcha el bot ni se conceden permisos automáticamente.
click(seek("btnStartStop"))
time.sleep(2)
# Volver de los ajustes de accesibilidad antes de reiniciar la actividad.
adb("shell", "input", "keyevent", "KEYCODE_BACK")
time.sleep(1)
adb("shell", "am", "force-stop", PACKAGE)
adb("shell", "am", "start", "-W", "-n", f"{PACKAGE}/.MainActivity")
time.sleep(2)
assert seek("rbSellDupes").get("checked") == "true", "No se guardó la acción final"
assert seek("swAutoPick").get("checked") == "true", "No se guardó AutoPick"
assert seek("etTargetName").get("text") == "Ronaldo", "No se guardó el nombre buscado"
assert seek("etTargetRating").get("text") == "94", "No se guardó la media buscada"
print("OK: arranque, imagen y controles visibles; ajustes guardados tras reiniciar")
