"""The Android grid must not load package icons synchronously during binding."""
from pathlib import Path

source = Path("app/src/main/kotlin/br/com/limalabs/jogoteca/MainActivity.kt").read_text()
grid = source.split("private inner class GameAdapter", 1)[1]
assert ".loadIcon(" not in grid, "GridView carrega recursos de ícones durante a rolagem"
assert "loadGameIcon(row.id, icon)" in grid
