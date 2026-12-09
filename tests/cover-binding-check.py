"""Source wiring checks; the Android fixture still verifies actual rendering."""
from pathlib import Path
import sys

root = Path(sys.argv[1])
main = (root / "MainActivity.kt").read_text()
covers = (root / "LocalCovers.kt").read_text()
bind = main.split("fun bind(row: LibraryModel.Entry)", 1)[1]

assert "kind != Layout.CONSOLE || !covers.show(row.id, icon)" in bind, (
    "A ready cover must not schedule or paint a placeholder app icon."
)
assert bind.index("coverInset") < bind.index("loadGameIcon(row.id, icon)"), (
    "The fallback icon must be centered inside an inset before it draws."
)
assert "if (showing[target] == id) return" in covers, (
    "A recycled binding to the same cover should not redraw the same bitmap."
)
assert "target.setPadding(0, 0, 0, 0)" in covers
assert "bindings[target] == id" in covers
assert "image.prepareToDraw()" in covers
print("Cover binding checks passed.")
