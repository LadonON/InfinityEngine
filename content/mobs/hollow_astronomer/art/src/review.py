"""Review pictures of a clip: python review.py <name> <version> [--gif] [--yaw a,b] [--n frames]. Sheet rows are times, one row per yaw."""
import argparse
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import anims
import model as M
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from render import points, save_gif, shot

OUT = Path(__file__).resolve().parents[2] / "review"
BG = (112, 114, 122)
FONT = ImageFont.load_default(16)


def frame(job):
    name, i, yaw, size, view = job
    P = anims.poses(name)
    parts = M.build_parts(P[i % len(P)])
    if name == "death":
        view = {**view, "foot": (0, 4), "radius": 22}
    im = shot(parts, yaw, size, view, bg=BG)
    ImageDraw.Draw(im).text((6, 4), f"{i / 50:.2f} s", fill=(255, 255, 255), font=FONT)
    return im


def view_of(name, size):
    P = anims.poses(name)
    pts = np.concatenate([points(M.build_parts(p)) for p in P[::8]])
    lo, hi = pts.min(0), pts.max(0)
    reach = max(np.hypot(*np.abs(pts[:, [0, 2]]).T).max() * 2 / size[0], (hi[1] - lo[1]) * 1.08 / size[1])
    return {"pitch": 8, "scale": 0.94 / reach, "target": (0, (lo[1] + hi[1]) / 2, 0), "ground": min(0.0, lo[1]), "radius": 9, "foot": (0, 0), "shadow": 1}


if __name__ == "__main__":
    ap = argparse.ArgumentParser()
    ap.add_argument("name"); ap.add_argument("version")
    ap.add_argument("--gif", action="store_true"); ap.add_argument("--yaw", default="-30,60"); ap.add_argument("--n", type=int, default=10)
    a = ap.parse_args()
    OUT.mkdir(exist_ok=True)
    total = len(anims.poses(a.name))
    yaws = [float(y) for y in a.yaw.split(",")]
    with ProcessPoolExecutor(8) as pool:
        size = (300, 340)
        view = view_of(a.name, size)
        at = [round(k * (total - 1) / (a.n - 1)) for k in range(a.n)]
        shots = list(pool.map(frame, [(a.name, i, y, size, view) for y in yaws for i in at]))
        cols = (a.n + 1) // 2
        sheet = Image.new("RGB", (size[0] * cols, size[1] * 2 * len(yaws)), BG)
        for k, im in enumerate(shots):
            row, col = divmod(k % a.n, cols)
            sheet.paste(im, (col * size[0], (row + 2 * (k // a.n)) * size[1]))
        sheet.save(OUT / f"{a.name}_{a.version}_sheet.png")
        if a.gif:
            size = (480, 540)
            view = view_of(a.name, size)
            ids = list(range(0, total, 2))  # 25 frames a second, real speed
            hold = [ids[-1]] * (0 if anims.CLIPS[a.name][2] == "loop" else 20)
            save_gif(list(pool.map(frame, [(a.name, i, yaws[0], size, view) for i in ids + hold])), OUT / f"{a.name}_{a.version}.gif", 40)
    print(a.name, total, "frames")
