"""Hollow Astronomer to Blockbench, through mobtool's shared 3Dixel exporter (mobtool/dixel.py).

python export_bbmodel.py     writes ../blockbench/hollow_astronomer.bbmodel and star_bolt.bbmodel (its projectile)
"""
import sys
import uuid
from pathlib import Path

import anims
import model as M
import numpy as np
from render import apply_transforms

sys.path.insert(0, str(Path(__file__).resolve().parents[5] / "modules/mobs/tools/mobtool"))
from mobtool.dixel import FPS, Exporter, FlipBook

OUT = Path(__file__).resolve().parent.parent / "blockbench"
NS = uuid.UUID("7d0c1a52-95f1-4e0e-9a1c-3f6f2d1b8a44")

TURNING = ("head", "upper_right", "fore_right", "drape_right", "hand_right", "upper_left", "fore_left", "drape_left", "hand_left", "fingers_left", "ring_right", "ring_left")


def hit_bones():
    """Hitbox bones of their own for the head, arms and staff: {name: (bone followed, centre, size)} in rest pixels.

    BetterModel 3.8.0 puts the box of a bone that turns a lot up to 3 blocks from the body (tests/live_boxes.py). These
    bones sit on the middle of their box, follow the part and never turn, which its boxes don't do anyway."""
    out = {}
    for b in TURNING:
        pts = np.array([apply_transforms(np.array([(p["from"], p["to"])[k >> i & 1][i] for i in range(3)], float), p["tr"]) for p in M.REST[b] for k in range(8)])
        lo, hi = pts.min(0), pts.max(0)
        out["box_" + b] = (b, (lo + hi) / 2, np.maximum(hi - lo, 4))
    # The shaft is a row of short boxes, so the row lies along the staff however it is held.
    for i, y in enumerate((6, 17, 28, 39, 50)):
        out[f"box_staff_{'abcde'[i]}"] = ("staff_low" if y < 33 else "staff_top", np.array((M.STAFF_X, y, M.STAFF_Z), float), np.array((5, 11, 5), float))
    return out


def with_boxes(poses, boxes):
    out = []
    for pose in poses:
        W = M.world(pose)
        Rf, tf = W["figure"]
        out.append({**pose, **{n: {"pos": Rf.T @ (W[b][0] @ c + W[b][1] - tf) - c} for n, (b, c, _) in boxes.items()}})
    return out


def main():
    boxes = hit_bones()
    poses = {n: with_boxes(anims.poses(n), boxes) for n in anims.CLIPS}
    rest = {**M.REST, **{n: [{"from": tuple(c - size / 2), "to": tuple(c + size / 2), "tr": [], "tex": {}}]
                         for n, (_, c, size) in boxes.items()}}
    body = Exporter("hollow_astronomer", {**M.BONES, **{n: ("figure", tuple(c)) for n, (_, c, _) in boxes.items()}}, NS)
    clips = [body.animation(n, poses[n], s, mode, anims.ONLY.get(n)) for n, (_, s, mode) in anims.CLIPS.items()]
    star = lambda parts: {"star_lit": FlipBook(parts, M.STAR_FRAMES, M.STAR_FRAME_TICKS)}
    body.write(OUT / "hollow_astronomer.bbmodel", rest, clips, star(lambda k: M.star_parts(M.CYAN, True, k)))

    bolt = Exporter("star_bolt", M.BOLT_BONES, NS)
    n = round(0.8 * FPS)
    spin = [{"star_lit": {"rot": (0, 0, 360 * i / n)}} for i in range(n + 1)]
    bolt.write(OUT / "star_bolt.bbmodel", {"bolt": [], "star_lit": M.bolt_parts()}, [bolt.animation("fly", spin, 0.8, "loop")],
               star(M.bolt_parts))


if __name__ == "__main__":
    main()
