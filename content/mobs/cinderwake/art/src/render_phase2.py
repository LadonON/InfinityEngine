"""Render phase 2 preview and views with the bright orange glow using 3Dixel's renderer."""
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import model as M  # noqa: E402
import render  # noqa: E402

OUT = HERE.parents[1] / "review"
OUT.mkdir(parents=True, exist_ok=True)
M.REST_CACHE.clear()
M.set_phase(2)
parts = M.build_parts()
render.preview(parts, str(OUT), "phase2", False, 24, 0.85)
print("wrote", OUT / "phase2_preview.png", "and phase2_views.png")
