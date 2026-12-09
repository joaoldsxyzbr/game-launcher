"""Exercise the installed APK and capture the real Android UI using only synthetic games."""
from pathlib import Path
import re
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
            if node.get(prop) == name:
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


adb("shell", "am", "start", "-W", "-n", APP + "/" + ACTIVITY)
find("Jogoteca")
tap("Abrir a\u00e7\u00f5es da biblioteca", "content-desc")
tap("Mais opções", "content-desc")
tap("Mostrar destaque")
find("EM DESTAQUE")
for label in LABELS:
    verify_game(label)
screenshot("Jogoteca-detectados.png")
tap("Favoritar: Orbital Drift", "content-desc")
tap("Favoritos")
assert not any(n.get("text") == "EM DESTAQUE" for n in tree())
verify_game("Orbital Drift")
assert not any(n.get("content-desc") == game_action("Neon Circuit") for n in tree())
screenshot("Jogoteca-favoritos.png")
tap(game_action("Orbital Drift"), "content-desc")
find("Jogo fictício aberto")
adb("shell", "input", "keyevent", "4")
assert not any(n.get("text") == "Recentes" for n in tree())
tap("Todos")
find("CONTINUAR JOGANDO")
find("Jogar em destaque: Orbital Drift", "content-desc")
tap("Abrir a\u00e7\u00f5es da biblioteca", "content-desc")
tap("Adicionar jogo", "content-desc")
find("Ver todos os apps")
assert not any(n.get("text") == "Retrô de teste" for n in tree())
tap("android.widget.EditText", "class")
adb("shell", "input", "text", "teste")
tap("Retrô de teste")
tap("Simulador de teste")
find("Adicionar 2 jogos")
screenshot("Jogoteca-adicionar.png")
tap("Adicionar 2 jogos")
verify_game("Retrô de teste")
verify_game("Simulador de teste")
find("5 jogos na biblioteca")
find("CONTINUAR JOGANDO")
screenshot("Jogoteca-biblioteca.png")
print("Android real: descoberta, favoritos, abertura, recentes e inclusão manual aprovados.")

tap("Abrir a\u00e7\u00f5es da biblioteca", "content-desc")
tap("Mais opções", "content-desc")
tap("Verificar atualização")
find("Canal de teste")
tap("OK")
print("A prévia não consulta releases nem solicita permissão de instalação.")
