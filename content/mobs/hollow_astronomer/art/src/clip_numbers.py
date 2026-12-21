"""Per-clip numbers from 3Dixel section 13: arm stretch, lowest point, fastest part per frame, loop seam."""
import sys
import anims
import model as M
import numpy as np
from render import corners
for name in sys.argv[1:] or anims.CLIPS:
    P = anims.poses(name)
    gap = {s: max((p["gaps"][s], i / 50) for i, p in enumerate(P)) for s in ("right", "left")}
    boxes = [{b: np.array([c for q in parts for c in corners(q)]) for b, parts in M.build_bones(p, lit=False).items() if parts} for p in P]
    low = min((v[:, 1].min(), b, i / 50) for i, f in enumerate(boxes) for b, v in f.items())
    if anims.CLIPS[name][2] == "loop":
        boxes = boxes + boxes[:1]
    fast = max((np.abs(np.linalg.norm(boxes[i + 1][b] - boxes[i][b], axis=1)).max(), b, i / 50)
               for i in range(len(boxes) - 1) for b in boxes[i] if b in boxes[i + 1])
    seam = max(np.linalg.norm(boxes[-1][b] - boxes[-2][b], axis=1).max() for b in boxes[-1] if b in boxes[-2])
    print(f"{name:12s} stretch R {gap['right'][0]:.2f} at {gap['right'][1]:.2f}  L {gap['left'][0]:.2f} at {gap['left'][1]:.2f} | lowest {low[0]:.1f} {low[1]} at {low[2]:.2f} | fastest {fast[0]:.1f} {fast[1]} at {fast[2]:.2f} | last step {seam:.2f}")
