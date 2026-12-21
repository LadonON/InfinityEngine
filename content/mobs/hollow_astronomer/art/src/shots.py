"""Review pictures: python shots.py <name> [x,y,z,r,yaw ...]. The first is the whole model large, then each close-up."""
import sys
from pathlib import Path
import model as M
from render import fit, shot, strip
OUT = Path(__file__).resolve().parent.parent
BG = (112, 114, 122)  # light enough to show a near-black silhouette
def closeup(parts, spec, size=(420, 420)):
    x, y, z, r, yaw = map(float, spec.split(","))
    return shot(parts, yaw, size, {"pitch": 8, "scale": min(size) / (2.2 * r), "target": (x, y, z)}, shadow=False, bg=BG)
if __name__ == "__main__":
    name, specs = sys.argv[1], sys.argv[2:]
    parts = M.build_parts({"lit": True} if "lit" in name else None)
    size = (560, 700)
    view = dict(fit(parts, size, 8), shadow=0.6)
    strip([shot(parts, y, size, view, bg=BG) for y in (-25, 60, 165)]).save(OUT / f"{name}.png")
    if specs:
        strip([closeup(parts, s) for s in specs]).save(OUT / f"{name}_close.png")
