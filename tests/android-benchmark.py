"""Compare APKs with an identical library on the isolated CI AVD."""
from collections import defaultdict
from pathlib import Path
from statistics import median
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

serial, baseline, candidate, output = sys.argv[1:]
if serial != "emulator-5554":
    raise SystemExit("Use the isolated CI emulator, not a physical device.")
out = Path(output)
out.mkdir(parents=True, exist_ok=True)
package = "br.com.limalabs.jogoteca.nexttest"
activity = package + "/br.com.limalabs.jogoteca.MainActivity"


def adb(*args):
    return subprocess.check_output(["adb", "-s", serial, *args], text=True, timeout=45)


assert adb("emu", "avd", "name").splitlines()[0] == "jogoteca-ci"
launch = ("shell", "am", "start", "-W", "-n", activity)


def start():
    adb("shell", "am", "force-stop", package)
    timing = adb(*launch)
    match = re.search(r"^TotalTime:\s*(\d+)\s*$", timing, re.M)
    if match is None or int(match[1]) <= 0:
        raise AssertionError(f"No valid cold Activity launch timing: {timing}")
    return int(match[1])


def bounds():
    tree_path = "/sdcard/jogoteca-benchmark.xml"
    texts = []
    for _ in range(5):
        adb("shell", "uiautomator", "dump", tree_path)
        nodes = list(ET.fromstring(adb("shell", "cat", tree_path)).iter("node"))
        grid = next((n for n in nodes if n.get("class") == "android.widget.GridView"), None)
        texts = [n.get("text") for n in nodes if n.get("text")]
        # The organization smoke test clears the two manual entries before importing its cover.
        count = "26 jogos na biblioteca" in texts
        if grid is not None and count:
            return list(map(int, re.findall(r"\d+", grid.attrib["bounds"])))
        time.sleep(.5)
    raise AssertionError(f"Missing expected 26-item library or grid; visible text: {texts[:20]}")


startup = defaultdict(list)
expected = None
for sample in range(5):
    pair = [("baseline", baseline), ("candidate", candidate)]
    if sample % 2:
        pair.reverse()
    for label, apk in pair:
        assert "Success" in adb("install", "-r", apk)
        adb(*launch)  # Warm up installation/code paths, outside measured window.
        time.sleep(.6)
        timing = start()
        startup[label].append(timing)
        x0, y0, x1, y1 = actual = bounds()
        if expected is not None:
            assert actual == expected, (actual, expected)
        expected = actual
        x, top, bottom = (x0 + x1) // 2, y0 + (y1 - y0) // 5, y1 - (y1 - y0) // 5
        commands = [f"input swipe {x} {first} {x} {last} 210; sleep 0.35"
                    for first, last in [(bottom, top)] * 6 + [(top, bottom)] * 6]
        adb("shell", "dumpsys", "gfxinfo", package, "reset")
        adb("shell", "; ".join(commands))
        gfx = adb("shell", "dumpsys", "gfxinfo", package)
        (out / f"{label}-{sample}.txt").write_text(gfx, encoding="utf-8")
        print(f"PAIR {sample + 1} {label}: Android Activity TotalTime {timing} ms", flush=True)

for label, times in startup.items():
    print(f"OPENING {label}: median {median(times)} ms, range {min(times)}–{max(times)} ms")
