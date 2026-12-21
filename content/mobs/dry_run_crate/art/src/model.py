"""Supply crate, 16 x 16 x 16 units (1 block). Bones: body, lid."""
import sys
from pathlib import Path

import numpy as np

SKILL_CORE = Path(__file__).resolve().parents[5] / ".claude/skills/mobs-3dixel/core"
sys.dont_write_bytecode = True  # the skill folder is read-only
sys.path.insert(0, str(SKILL_CORE))
from kit import FACES, face_size, hexc, part, rgba, to_rgb

# Dark plum-brown shadows to warm tan light.
WOOD = [hexc(c) for c in ("#2a1a20", "#3d2626", "#54352c", "#6d4733", "#87593b", "#a06d45", "#b78352", "#cb9a63")]

# name: (parent, pivot)
BONES = {
    "body": (None, (0, 0, 0)),
    "lid": ("body", (0, 13, 0)),
}
REST = {"lid": {"pos": (0, 0, 0), "rot": (0, 0, 0)}}

PLANK, FRAME = 5, 3  # base tones: the frame is the darker edge
FACE_TONE = {"top": 1, "front": 0, "left": 0, "right": 0, "back": -1, "bottom": -2}


def planks(h, w, base, seed, width=4):
    """Boards running left to right: lit top edge, short grain streaks, dark seam."""
    rng = np.random.default_rng(seed)
    idx = np.full((h, w), base)
    for top in range(0, h, width):
        rows = range(top, min(top + width, h))
        for y in rows:
            x = int(rng.integers(0, 4))
            while x < w:
                run = int(rng.integers(3, 7))
                idx[y, x:x + run] -= 1
                x += run + int(rng.integers(3, 7))
        idx[top] = np.maximum(idx[top], base) + (np.arange(w) % 7 < 5)
        if len(rows) == width:
            idx[rows[-1]] = base - 3
            joint = int(rng.integers(3, w - 3))
            idx[rows[0]:rows[-1], joint] = base - 2
    return idx


def beam(h, w, base, seed):
    """A frame timber with grain along its longer side, light on one edge and dark ends."""
    if h > w:
        return beam(w, h, base, seed).T
    rng = np.random.default_rng(seed)
    idx = np.full((h, w), base)
    for y in range(h):
        x = int(rng.integers(0, 3))
        while x < w:
            run = int(rng.integers(2, 5))
            idx[y, x:x + run] += 1 if y == 0 else -1
            x += run + int(rng.integers(2, 5))
    idx[:, [0, -1]] = base - 1
    return idx


def textured(f, t, base, seed, draw):
    return {
        face: draw(*face_size(f, t, face), base + FACE_TONE[face], seed + i)
        for i, face in enumerate(FACES)
    }


def painted(idx):
    return {face: to_rgb(v, WOOD) for face, v in idx.items()}


def body_parts():
    f, t = (-7, 1, -7), (7, 13, 7)
    idx = textured(f, t, PLANK, 10, planks)
    for face in ("front", "back", "left", "right"):
        idx[face][0] = PLANK - 4  # shadow under the lid
        for row in (2, 5, 9):
            idx[face][row, [2, -3]] = 0  # nails
    idx["top"] -= 4  # the dark inside, seen when the lid lifts
    tex = painted(idx)
    # The corner texels sit inside the posts, level with their tops: cut them so nothing flickers.
    tex["top"] = rgba(tex["top"])
    tex["top"][[0, 0, -1, -1], [0, -1, 0, -1], 3] = 0
    parts = [part(f, t, tex)]
    for k, (x, z) in enumerate(((-8, 6), (6, 6), (-8, -8), (6, -8))):
        f, t = (x, 0, z), (x + 2, 13, z + 2)
        idx = textured(f, t, FRAME, 40 + 10 * k, beam)
        for face in ("top", "bottom"):
            idx[face] += [[1, 0], [0, -1]]  # end grain
        parts.append(part(f, t, painted(idx)))
    return parts


def lid_parts():
    f, t = (-8, 13, -8), (8, 15, 8)
    idx = textured(f, t, FRAME, 90, beam)
    top = planks(16, 16, PLANK + 1, 97)
    top[[0, -1]] = FRAME
    top[:, [0, -1]] = FRAME
    top[[0, 0, -1, -1], [0, -1, 0, -1]] = FRAME - 1
    idx["top"] = top
    idx["bottom"] = planks(16, 16, FRAME, 98)
    parts = [part(f, t, painted(idx))]
    for k, x in enumerate((-6, 3)):
        f, t = (x, 15, -7), (x + 3, 16, 7)
        idx = textured(f, t, FRAME, 110 + 10 * k, beam)
        for z in (2, 6, 10):
            idx["top"][z, 1] = 0  # nails, one per board
        parts.append(part(f, t, painted(idx)))
    return parts


def posed(parts, pivot, pos, rot):
    """Turn a bone's parts about its pivot, then move them. `pos` is in units."""
    move = lambda p: tuple(float(a + b) for a, b in zip(p, pos))
    for p in parts:
        p["tr"] = [(move(pv), r) for pv, r in [*p["tr"], (pivot, rot)]]
        p["from"], p["to"] = move(p["from"]), move(p["to"])
    return parts


def build_bones(pose=None):
    """Parts by bone name, posed."""
    lid = (pose or REST)["lid"]
    return {
        "body": body_parts(),
        "lid": posed(lid_parts(), BONES["lid"][1], lid["pos"], lid["rot"]),
    }


def build_parts(pose=None):
    return [p for parts in build_bones(pose).values() for p in parts]
