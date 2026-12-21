"""Prints what 3Dixel's rules ask for: sizes, mixels, cube and bone counts, and the rotation helper's round trip."""
import numpy as np

import model as M
from kit import mixels
from render import points, rot_matrix

parts = M.build_parts()
pts = points(parts)
print("bounds", pts.min(0).round(1), pts.max(0).round(1), "cubes", sum(map(len, M.REST.values())),
      "bones with cubes", sum(bool(v) for v in M.REST.values()))
print("mixels", mixels([p for v in M.REST.values() for p in v]) or "none")
for b, v in M.REST.items():
    if v:
        q = points(v)
        print(f"  {b:13s} {len(v):2d} cubes  {q.min(0).round(1)} {q.max(0).round(1)}")
rng = np.random.default_rng(1)
err = max(np.abs(rot_matrix(*M.euler(R)) - R).max() for R in (rot_matrix(*rng.uniform(-180, 180, 3)) for _ in range(200)))
locked = rot_matrix(20, 90, 35)
print("euler round trip", err, np.abs(rot_matrix(*M.euler(locked)) - locked).max())
