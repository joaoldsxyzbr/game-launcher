"""Exercise the installed APK on a longer, synthetic Android game library."""
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial, output = sys.argv[1:]
out = Path(output)
out.mkdir(parents=True, exist_ok=True)
APP = "br.com.limalabs.jogoteca.scrolltest"
ACTIVITY = "br.com.limalabs.jogoteca.MainActivity"
LABELS = ("Neon Circuit", "Orbital Drift", "Pixel Dungeons")


def adb(*args, binary=False):
    return subprocess.check_output(["adb", "-s", serial, *args], timeout=28,
                                   text=not binary)


def tree():
    adb("shell", "uiautomator", "dump", "/sdcard/jogoteca-ui.xml")
    return list(ET.fromstring(adb("shell", "cat", "/sdcard/jogoteca-ui.xml")).iter("node"))


def find(name, prop="text"):
    last = []
    for _ in range(7):
        try:
            last = tree()
        except (ET.ParseError, subprocess.SubprocessError):
            continue
        for node in last:
            if node.get(prop) == name:
                return node
    raise AssertionError(f"Elemento ausente: {name}; visíveis: {[n.get('text') for n in last if n.get('text')]}")


def tap(name, prop="text"):
    x0, y0, x1, y1 = map(int, re.findall(r"\d+", find(name, prop).get("bounds")))
    adb("shell", "input", "tap", str((x0+x1)//2), str((y0+y1)//2))
    time.sleep(.25)


def game_action(name):
    return f"Abrir {name}. Toque prolongado para remover da biblioteca."


def verify_game(name):
    return find(game_action(name), "content-desc")


def screenshot(name):
    data = adb("exec-out", "screencap", "-p", binary=True)
    assert data.startswith(b"\x89PNG\r\n\x1a\n"), "Captura Android inválida."
    (out / name).write_bytes(data)



adb("shell", "am", "start", "-W", "-n", APP + "/" + ACTIVITY)
find("28 jogos na biblioteca")
verify_game("Neon Circuit")
grid = find("android.widget.GridView", "class")
x0, y0, x1, y1 = map(int, re.findall(r"\d+", grid.get("bounds")))
x = str((x0+x1)//2)
top, bottom = str(y0+(y1-y0)//5), str(y1-(y1-y0)//5)

def swipe(start, end):
    adb("shell", "input", "swipe", x, start, x, end, "210")
    time.sleep(.35)

adb("shell", "dumpsys", "gfxinfo", APP, "reset")
for _ in range(6):
    swipe(bottom, top)
verify_game("ZZ Jogo 24")
screenshot("Jogoteca-lista-rolada.png")
for _ in range(6):
    swipe(top, bottom)
verify_game("Neon Circuit")
metrics = adb("shell", "dumpsys", "gfxinfo", APP)
(out / "rolagem-gfxinfo.txt").write_text(metrics, encoding="utf-8")
assert int(re.search(r"Total frames rendered:\s*(\d+)", metrics)[1]) > 0
print("Rolagem real no Android: 28 jogos, ida e volta verificadas; dados de quadros coletados.")
