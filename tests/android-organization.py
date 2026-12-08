"""Exercise the installed APK and capture the real Android UI using only synthetic games."""
from pathlib import Path
import re
import hashlib
import struct
import zlib
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial, output = sys.argv[1:]
out = Path(output)
out.mkdir(parents=True, exist_ok=True)
APP = "br.com.limalabs.jogoteca.nexttest"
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
            if (node.get(prop) or "").casefold() == name.casefold():
                return node
    raise AssertionError(f"Elemento ausente: {name}; visíveis: {[n.get('text') for n in last if n.get('text')]}")


def tap(name, prop="text"):
    x0, y0, x1, y1 = map(int, re.findall(r"\d+", find(name, prop).get("bounds")))
    adb("shell", "input", "tap", str((x0+x1)//2), str((y0+y1)//2))
    time.sleep(.25)


def game_action(name):
    return f"Abrir {name}. Toque prolongado para opções."


def verify_game(name):
    return find(game_action(name), "content-desc")


def screenshot(name):
    data = adb("exec-out", "screencap", "-p", binary=True)
    assert data.startswith(b"\x89PNG\r\n\x1a\n"), "Captura Android inválida."
    (out / name).write_bytes(data)



def start():
    adb("shell", "am", "start", "-W", "-n", APP + "/" + ACTIVITY)
    find("Jogoteca")

def item_menu(label):
    item = find(game_action(label), "content-desc")
    x0, y0, x1, y1 = map(int, re.findall(r"\d+", item.get("bounds")))
    x, y = str((x0 + x1) // 2), str((y0 + y1) // 2)
    adb("shell", "input", "swipe", x, y, x, y, "700")

def view(name):
    tap("Mais opções", "content-desc")
    tap("Visualização")
    tap(name)

start()
verify_game("Neon Circuit")
screenshot("Jogoteca-grade-compacta.png")
view("Lista")
tap("Mais opções", "content-desc")
tap("Ordenar por")
tap("Favoritos primeiro")
tap("Favoritar: Orbital Drift", "content-desc")
entries = [n.get("content-desc") for n in tree() if n.get("content-desc", "").startswith("Abrir ")]
assert entries[0] == game_action("Orbital Drift"), entries
adb("shell", "am", "force-stop", APP)
start()
entries = [n.get("content-desc") for n in tree() if n.get("content-desc", "").startswith("Abrir ")]
assert entries[0] == game_action("Orbital Drift"), entries
screenshot("Jogoteca-lista-ordenada.png")

tap("Coleções ▾")
tap("Nova coleção")
tap("android.widget.EditText", "class")
adb("shell", "input", "text", "Offline")
tap("Salvar")
tap("Neon Circuit")
tap("Orbital Drift")
tap("Salvar")
assert not any(n.get("content-desc") == game_action("Pixel Dungeons") for n in tree())
verify_game("Neon Circuit")
verify_game("Orbital Drift")
screenshot("Jogoteca-colecao-offline.png")
tap("Coleção: Offline ▾")
tap("Toda a biblioteca")
verify_game("Pixel Dungeons")
def png_chunk(kind, body):
    return struct.pack(">I", len(body)) + kind + body + struct.pack(">I", zlib.crc32(kind + body))

# Synthetic cover for the system document picker, not a UI mockup.
fixture_name = "Jogoteca-Capa-Teste.png"
cover_path = out.parent / fixture_name
width, height = 360, 200
pixels = b"".join(b"\x00" + bytes(
    value for x in range(width) for value in (
        55 + x * 130 // width, 38 + y * 45 // height, 125 + x * 95 // width)
    ) for y in range(height))
cover_path.write_bytes(b"\x89PNG\r\n\x1a\n" +
    png_chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)) +
    png_chunk(b"IDAT", zlib.compress(pixels)) + png_chunk(b"IEND", b""))
remote_cover = "/sdcard/Download/" + fixture_name
adb("push", str(cover_path), remote_cover)
adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
    "-d", "file://" + remote_cover)
item_menu("Pixel Dungeons")
tap("Escolher capa")
try:
    tap(fixture_name)
except AssertionError:
    try:
        tap("Show roots", "content-desc")
    except AssertionError:
        tap("Open navigation drawer", "content-desc")
    tap("Downloads")
    tap(fixture_name)
find("Jogoteca")
cover_file = "files/covers/" + hashlib.sha256(b"games.fixture.pixel").hexdigest() + ".jpg"
for _ in range(12):
    try:
        assert int(adb("shell", "run-as", APP, "stat", "-c", "%s", cover_file).strip()) > 1000
        break
    except (subprocess.CalledProcessError, AssertionError, ValueError):
        time.sleep(.25)
else:
    raise AssertionError("O seletor do Android não importou a capa para os arquivos privados.")


view("Modo console")
adb("shell", "wm", "user-rotation", "lock", "1")
try:
    verify_game("Neon Circuit")
    adb("shell", "input", "keyevent", "20", "22")
    screenshot("Jogoteca-console.png")
    adb("shell", "input", "keyevent", "96")
    find("Jogo fictício aberto")
    adb("shell", "input", "keyevent", "4")
    find("Jogoteca")
finally:
    adb("shell", "wm", "user-rotation", "free")
print("Biblioteca: grade/lista, ordenação persistente, coleção e navegação por controle verificadas.")
