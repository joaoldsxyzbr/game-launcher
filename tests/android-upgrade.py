"""Exercise the installed APK and capture the real Android UI using only synthetic games."""
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial, output, before, after, foreign = sys.argv[1:]
out = Path(output)
out.mkdir(parents=True, exist_ok=True)
APP = "br.com.limalabs.jogoteca.stable"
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
    return f"Abrir {name}. Toque prolongado para op\u00e7\u00f5es."


def verify_game(name):
    return find(game_action(name), "content-desc")


def screenshot(name):
    data = adb("exec-out", "screencap", "-p", binary=True)
    assert data.startswith(b"\x89PNG\r\n\x1a\n"), "Captura Android inválida."
    (out / name).write_bytes(data)



def start_stable():
    adb("shell", "am", "start", "-W", "-n", APP + "/" + ACTIVITY)
    find("Jogoteca")

def version(code):
    assert re.search(r"versionCode=" + str(code) + r"(?:\s|$)", adb("shell", "dumpsys", "package", APP))

assert "Success" in adb("install", before)
version(6)
start_stable()
tap("Favoritar: Orbital Drift", "content-desc")
tap("Abrir ações da biblioteca", "content-desc")
tap("Adicionar jogo", "content-desc")
tap("android.widget.EditText", "class")
adb("shell", "input", "text", "retro")
tap("Retrô de teste")
tap("Adicionar 1 jogo")
tap(game_action("Orbital Drift"), "content-desc")
find("Jogo fictício aberto")
adb("shell", "input", "keyevent", "4")
# The old stable release no longer has a Recents tab. Its stored play history
# is checked after updating, via the featured game, rather than an obsolete tab.
assert not any(n.get("text") == "Recentes" for n in tree())
verify_game("Orbital Drift")

bad = subprocess.run(["adb", "-s", serial, "install", "-r", foreign], text=True,
                     capture_output=True, timeout=45)
assert bad.returncode != 0 and "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in (bad.stdout + bad.stderr), bad
version(6)
assert "Success" in adb("install", "-r", after)
version(7)
start_stable()
verify_game("Retrô de teste")
tap("Favoritos")
verify_game("Orbital Drift")
screenshot("Jogoteca-favoritos-apos-atualizar.png")
assert not any(n.get("text") == "Recentes" for n in tree())
tap("Todos")
tap("Abrir a\u00e7\u00f5es da biblioteca", "content-desc")
tap("Mais op\u00e7\u00f5es", "content-desc")
tap("Mostrar destaque")
find("Jogar em destaque: Orbital Drift", "content-desc")
print("Edição estável: Android recusou assinatura diferente; atualização 0.2.4 -> 0.2.5 manteve favoritos, jogos manuais e recentes.")
