"""Hollow Astronomer: a legless robed caster with a bone mask and a star staff. 16 units = 1 block, 1 pixel = 1 unit.

It faces +z, so its right hand is at -x. The ground is y = 0; in game Infinity Engine does the hovering.
PLAIN = True (env ASTRO_PLAIN=1) paints shape-only tones for the first review.
"""
import math
import os
import sys
from pathlib import Path

sys.dont_write_bytecode = True  # the skill folder is read-only
sys.path.insert(0, str(Path(__file__).resolve().parents[5] / ".claude/skills/mobs-3dixel/core"))
import numpy as np
from kit import FACES, face_size, hexc, noise_field, part
from render import rot_matrix

PLAIN = os.environ.get("ASTRO_PLAIN") == "1"


def pal(*c):
    return np.array([hexc(x) for x in c])


ROBE = pal("#050509", "#090a14", "#0f101e", "#15172b", "#1d1f3a", "#272a4b", "#34385f", "#464c76")
BONE = pal("#2b2430", "#473c45", "#6b5c5a", "#908071", "#b4a38a", "#d1c3a5", "#e8ddc2", "#f8f1df")
CYAN = pal("#06303f", "#0a5f73", "#128fa3", "#2fc6d2", "#7ff0ee", "#e4fffb")
DULL = pal("#0d1822", "#142634", "#1d3848", "#2a4d5e", "#3b6777", "#568593", "#7fa9b2")  # the crystal while it sleeps
LIGHT = {"top": 1, "front": 0, "left": 0, "right": -1, "back": -1, "bottom": -2}

# ---------------------------------------------------------------- painters: (h, w, base, seed) -> tone indices


def dither(v):
    h, w = v.shape
    b = np.tile([[0.0, 0.5], [0.75, 0.25]], (h // 2 + 1, w // 2 + 1))[:h, :w]
    return np.floor(v + b).astype(int)


def cloth(h, w, base, seed):
    """Long vertical folds: a lit ridge with a shadow beside it, darker toward the hem."""
    rng = np.random.default_rng(seed)
    y, x = np.mgrid[0:h, 0:w]
    v = base + 0.4 - 1.0 * y / max(h - 1, 1)
    at = rng.uniform(0, 2)
    while at < w:
        lean = rng.uniform(-0.12, 0.12)
        start = rng.uniform(0, h * 0.3)
        grow = np.clip((y - start) / 4 + 0.4, 0, 1)
        d = x - at - lean * y
        v = v + grow * (1.5 * np.exp(-(d / 0.8) ** 2) - 1.3 * np.exp(-((d - 1.6) / 0.8) ** 2))
        at += rng.uniform(3.2, 5.0)
    v = v + 0.9 * (noise_field(h, w, seed + 3, 4, 2) - 0.5)
    return np.round(v).astype(int)


def bone(h, w, base, seed):
    """Old bone: lit from the upper left, with growth lines, pits and a stained lower edge."""
    rng = np.random.default_rng(seed)
    y, x = np.mgrid[0:h, 0:w]
    v = base + 0.9 - 1.5 * y / max(h - 1, 1) - 0.8 * x / max(w - 1, 1)
    v = v + 1.2 * (noise_field(h, w, seed, 3, 3) - 0.5)
    idx = np.round(v).astype(int)
    for _ in range(max(1, h * w // 18)):
        idx[rng.integers(0, h), rng.integers(0, w)] -= 2
    return idx


def along(h, w, base, seed):
    """Bone rods: streaks run the long way, with a dark joint ring every few pixels."""
    rng = np.random.default_rng(seed)
    idx = np.full((h, w), base)
    idx[:, 0] += 1
    if w > 1:
        idx[:, -1] -= 1
    k = int(rng.integers(3, 6))
    while k < h:
        idx[k] -= 2
        if k + 1 < h:
            idx[k + 1] += 1
        k += int(rng.integers(5, 9))
    return idx


def flat(h, w, base, seed):
    return np.full((h, w), base)


def paint(idx, palette, lit=None):
    """Tones to RGBA. `lit` marks texels drawn unlit (alpha 2)."""
    idx = np.clip(idx, 0, len(palette) - 1)
    a = np.ones(idx.shape + (1,))
    if lit is not None:
        a[lit] = 2.0
    return np.concatenate([palette[idx], a], -1)


# ---------------------------------------------------------------- shapes


def box(f, t, painter, palette, base, seed, tr=(), edit=None):
    tex = {}
    for i, face in enumerate(FACES):
        h, w = face_size(f, t, face)
        fn = flat if PLAIN else painter
        tex[face] = paint(fn(h, w, base + LIGHT[face], seed * 31 + i * 7), palette)
    if edit and not PLAIN:
        edit(tex)
    return part(tuple(map(float, f)), tuple(map(float, t)), tex, tr)


def euler(R):
    if abs(R[0, 2]) > 0.999999:
        return tuple(np.degrees((math.atan2(R[2, 1], R[1, 1]), math.copysign(math.pi / 2, R[0, 2]), 0.0)))
    return tuple(np.degrees((math.atan2(-R[1, 2], R[2, 2]), math.asin(np.clip(R[0, 2], -1, 1)), math.atan2(-R[0, 1], R[0, 0]))))


def basis(v, hint):
    """Columns U, V, W with V along `v` and W as close to `hint` as it can be."""
    v = np.asarray(v, float) / np.linalg.norm(v)
    w = np.asarray(hint, float) - np.dot(hint, v) * v
    w = w / np.linalg.norm(w)
    return np.column_stack([np.cross(v, w), v, w])


def rod(p0, p1, sx, sz, painter, palette, base, seed, hint=(0, 0, 1), extra=0, edit=None):
    """A box from p0 to p1. Its `front` face looks along `hint`, its `bottom` is at p0."""
    p0, p1 = np.asarray(p0, float), np.asarray(p1, float)
    R = basis(p1 - p0, hint)
    n = max(1, round(np.linalg.norm(p1 - p0)) + extra)
    o = p0 - R[:, 1] * extra / 2
    return box((o[0] - sx / 2, o[1], o[2] - sz / 2), (o[0] + sx / 2, o[1] + n, o[2] + sz / 2),
               painter, palette, base, seed, [(tuple(o), euler(R))], edit)


def card(o, img, tr=(), back=None, facing="z"):
    """A two-sided sprite hanging from the middle of its top edge at `o`."""
    h, w = img.shape[:2]
    x, y, z = map(float, o)
    back = img[:, ::-1] if back is None else back
    if facing == "z":
        p = part((x - w / 2, y - h, z), (x + w / 2, y, z), {"front": img, "back": back}, tr)
    else:
        p = part((x, y - h, z - w / 2), (x, y, z + w / 2), {"right": img, "left": back}, tr)
    p["tex"] = {f: p["tex"].get(f) for f in FACES}
    p["double"] = True
    return p


def lifted(p, dy):
    up = lambda v: (v[0], v[1] + dy, v[2])
    return {**p, "from": up(p["from"]), "to": up(p["to"]), "tr": [(up(pv), r) for pv, r in p["tr"]]}


def torn(h, w, base, seed, depth, hem=0):
    """A cloth sprite with long torn points along its lower edge."""
    rng = np.random.default_rng(seed)
    idx = flat(h, w, base, seed) if PLAIN else cloth(h, w, base, seed)
    cut = np.zeros(w, int)
    x = 0
    while x < w:
        n = int(rng.integers(3, 6))
        peak, low = rng.uniform(0, 0.3) * depth, rng.uniform(0.6, 1.0) * depth
        for k in range(n):
            if x + k < w:
                cut[x + k] = round(peak + (low - peak) * abs(k - (n - 1) / 2) / max((n - 1) / 2, 1))
        x += n
    img = paint(idx, ROBE)
    for x in range(w):
        end = h - cut[x]
        img[end:, x, 3] = 0
        if not PLAIN:
            img[max(0, end - 1):end, x, :3] = ROBE[0]
            img[max(0, end - 3):max(0, end - 1), x, :3] *= 0.8
    if not PLAIN:
        for _ in range(w // 5):  # moth holes
            y, x = int(rng.integers(h // 2, h - depth)) if h // 2 < h - depth else h // 2, int(rng.integers(1, w - 1))
            img[y, x, 3] = 0
            img[y - 1, x, :3] = ROBE[0]
    return img


# ---------------------------------------------------------------- the skeleton

SHOULDER_R, SHOULDER_L = np.array((-10.0, 43.0, 0.0)), np.array((10.0, 43.0, 0.0))
ARM = 12.0  # both arm segments
GRIP = np.array((-20.0, 33.0, 9.0))  # where the right hand holds the staff
REST_L = np.array((17.0, 33.0, 10.0))  # the left wrist
STAFF_X, STAFF_Z = GRIP[0], GRIP[2]
STAR_Y = 64.0
ELBOW_R_POLE, ELBOW_L_POLE = (-1.0, -0.4, -0.9), (1.0, -0.4, -0.9)


def two_bone(a, c, pole):
    """Elbow position between shoulder `a` and wrist `c`; the reach is clamped just short of straight."""
    a, c = np.asarray(a, float), np.asarray(c, float)
    d = c - a
    n = np.linalg.norm(d)
    reach = min(n, 2 * ARM - 0.05)
    u = d / n
    side = np.asarray(pole, float) - np.dot(pole, u) * u
    side /= np.linalg.norm(side)
    return a + u * reach / 2 + side * math.sqrt(ARM ** 2 - (reach / 2) ** 2)


ELBOW_R = two_bone(SHOULDER_R, GRIP + (0, 0, -3.0), ELBOW_R_POLE)
ELBOW_L = two_bone(SHOULDER_L, REST_L, ELBOW_L_POLE)
WRIST_R = GRIP + (0, 0, -3.0)

BONES = {
    "figure": (None, (0, 36, 0)),
    "torso": ("figure", (0, 32, 0)),
    "head": ("torso", (0, 47, 0)),
    "robe_one": ("figure", (0, 32, 0)),
    "robe_two": ("robe_one", (0, 21, -1)),
    "robe_three": ("robe_two", (0, 11, -2)),
    "panel_front": ("robe_one", (0, 31, 5)),
    "panel_back": ("robe_one", (0, 31, -5)),
    "panel_right": ("robe_one", (-6, 31, 0)),
    "panel_left": ("robe_one", (6, 31, 0)),
    "upper_right": ("torso", tuple(SHOULDER_R)),
    "fore_right": ("upper_right", tuple(ELBOW_R)),
    "drape_right": ("fore_right", tuple(ELBOW_R * 0.35 + WRIST_R * 0.65)),
    "hand_right": ("fore_right", tuple(WRIST_R)),
    "upper_left": ("torso", tuple(SHOULDER_L)),
    "fore_left": ("upper_left", tuple(ELBOW_L)),
    "drape_left": ("fore_left", tuple(ELBOW_L * 0.35 + REST_L * 0.65)),
    "hand_left": ("fore_left", tuple(REST_L)),
    "fingers_left": ("hand_left", (17.0, 33.0, 13.0)),
    "staff": ("figure", tuple(GRIP)),
    "staff_low": ("staff", tuple(GRIP)),
    "staff_top": ("staff", (STAFF_X, 48, STAFF_Z)),
    "ring_right": ("staff_top", (STAFF_X, STAR_Y, STAFF_Z)),  # two halves, so each gets a hitbox that fits
    "ring_left": ("staff_top", (STAFF_X, STAR_Y, STAFF_Z)),
    "star_dim": ("staff_top", (STAFF_X, STAR_Y, STAFF_Z)),
    "star_lit": ("staff_top", (STAFF_X, STAR_Y, STAFF_Z)),
}

# ---------------------------------------------------------------- parts, bone by bone


def mask_face(tex):
    """Deep slanted sockets with a lit core, a nose ridge and a crack that runs down from the brow."""
    img = tex["front"]  # 8 wide, 7 tall
    for y, x in ((2, 0), (2, 1), (3, 0), (3, 1), (3, 2), (4, 1), (4, 2), (5, 2), (2, 7), (2, 6), (3, 7), (3, 6), (3, 5), (4, 6), (4, 5), (5, 5)):
        img[y, x, :3] = ROBE[0]
    for y, x, c in ((3, 1, 3), (3, 2, 5), (4, 2, 4), (3, 6, 3), (3, 5, 5), (4, 5, 4)):
        img[y, x, :3] = CYAN[c]
        img[y, x, 3] = 2.0
    for y, (l, r) in enumerate(((7, 5), (7, 5), (6, 4)), 4):
        img[y, 3, :3], img[y, 4, :3] = BONE[l], BONE[r]
    for y, x in ((0, 5), (1, 5), (1, 4), (2, 4)):
        img[y, x, :3] = BONE[1]
    for y, x in ((1, 1), (1, 2), (1, 6)):  # the lit edge of the brow
        img[y, x, :3] = BONE[7]


def cheek_face(tex):
    img = tex["front"]  # 6 wide, 4 tall
    img[0, 2, :3], img[0, 3, :3] = BONE[1], BONE[1]  # nostrils joined to one slit
    for y, x in ((1, 0), (2, 0), (1, 5), (2, 5), (3, 1), (3, 4)):
        img[y, x, :3] = BONE[2]
    for x in range(1, 5):
        img[2, x, :3] = BONE[6 if x % 2 else 1]  # stitched mouth


def head_parts():
    out = [box((-4, 47, -4), (4, 59, 3), cloth, ROBE, 1, 11)]                              # the dark inside the hood
    out.append(box((-4, 52, 3), (4, 59, 5), bone, BONE, 6, 12, edit=mask_face))            # mask, cheeks, chin
    out.append(box((-3, 48, 3), (3, 52, 5), bone, BONE, 5, 13, [((0, 52, 4), (4, 0, 0))], cheek_face))
    out.append(box((-2, 45, 3), (2, 48, 5), bone, BONE, 5, 22, [((0, 52, 4), (7, 0, 0))]))
    for s, seed in ((-1, 14), (1, 15)):                                                    # hood cheeks, splayed at the bottom
        f = (-6, 45, -5) if s < 0 else (4, 45, -5)
        out.append(box(f, (f[0] + 2, 60, 6), cloth, ROBE, 4, seed, [((s * 5, 60, 0), (0, 0, s * 9))]))
    for s, seed in ((-1, 16), (1, 17)):                                                    # roof slabs meeting in a ridge
        f = (-8, 62, -6) if s < 0 else (0, 62, -6)
        out.append(box(f, (f[0] + 8, 64, 8), cloth, ROBE, 5, seed, [((0, 64, 0), (4, 0, -s * 36))]))
    out.append(box((-5, 46, -7), (5, 60, -4), cloth, ROBE, 3, 18, [((0, 60, -6), (8, 0, 0))]))
    out.append(rod((0, 59, -4), (0, 56, -11), 8, 7, cloth, ROBE, 4, 19, hint=(0, 1, 0)))   # the hood's tail, three shrinking links
    out.append(rod((0, 57, -9), (0, 48, -14), 6, 5, cloth, ROBE, 4, 20, hint=(0, 1, 1)))
    out.append(rod((0, 49, -13), (0, 38, -15), 4, 3, cloth, ROBE, 3, 21, hint=(0, 0, 1)))
    out.append(box((-3, 44, -3), (3, 48, 3), cloth, ROBE, 1, 23))                          # neck
    return [lifted(p, 3) for p in out]


def torso_parts():
    out = [box((-6, 36, -4), (6, 46, 4), cloth, ROBE, 3, 30),
           box((-5, 30, -3), (5, 36, 3), cloth, ROBE, 2, 31)]
    for s, seed in ((-1, 32), (1, 34)):                                                    # breast plates of cloth turned to a ridge
        f = (-7, 34, 3) if s < 0 else (0, 34, 3)
        out.append(box(f, (f[0] + 7, 46, 5), cloth, ROBE, 4, seed, [((0, 40, 5), (0, -s * -16, 0))]))
    for s, seed in ((-1, 36), (1, 38)):                                                    # mantle: two sloping layers a side
        f = (-14, 44, -6) if s < 0 else (2, 44, -6)
        out.append(box(f, (f[0] + 12, 46, 6), cloth, ROBE, 5, seed, [((s * 3, 46, 0), (0, 0, -s * 24))]))
        f = (-16, 40, -7) if s < 0 else (3, 40, -7)
        hem = torn(9, 15, 4, seed + 1, 5)
        for z, tilt in ((7, -12), (-7, 12)):
            out.append(card((s * 9, 43, z), hem, [((s * 9, 43, z), (tilt, 0, 0)), ((s * 3, 46, 0), (0, 0, -s * 18))]))
        out.append(card((s * 15, 42, 0), torn(9, 13, 4, seed + 5, 5), [((s * 15, 42, 0), (0, 0, s * 14))], facing="x"))
    out.append(box((-5, 44, -5), (5, 48, 5), cloth, ROBE, 3, 40))                          # collar
    out.append(box((-2, 43, 7), (2, 47, 8), bone, BONE, 5, 42, [((0, 45, 7), (0, 0, 45)), ((0, 45, 7), (-14, 0, 0))]))  # brooch
    out.append(box((-6, 31, -4), (6, 33, 4), bone, BONE, 3, 46))                           # belt
    return out


def robe_parts():
    return {
        "robe_one": [box((-6, 20, -4), (6, 32, 4), cloth, ROBE, 2, 50)],
        "robe_two": [box((-5, 10, -4), (5, 22, 2), cloth, ROBE, 2, 51)],
        "robe_three": [box((-3, 3, -4), (3, 12, 0), cloth, ROBE, 1, 52),
                       card((0, 6, -1), torn(6, 6, 1, 53, 4)), card((0, 7, -2), torn(7, 5, 1, 54, 4), facing="x")],
        "panel_front": [card((0, 31, 5), constellation(torn(27, 14, 4, 55, 10)), [((0, 31, 5), (-9, 0, 0))])],
        "panel_back": [card((0, 31, -5), torn(31, 15, 3, 56, 12), [((0, 31, -5), (13, 0, 0))])],
        "panel_right": [card((-6, 31, 0), torn(29, 12, 4, 57, 11), [((-6, 31, 0), (0, 0, -11))], facing="x")],
        "panel_left": [card((6, 31, 0), torn(28, 12, 4, 58, 11), [((6, 31, 0), (0, 0, 11))], facing="x")],
    }


def constellation(img):
    """Seven stars stitched in bone thread, joined by faint lines."""
    if PLAIN:
        return img
    stars = [(3, 3), (6, 6), (5, 10), (9, 12), (11, 8), (8, 16), (4, 17)]
    joins = [(0, 1), (1, 2), (2, 3), (3, 4), (2, 6), (3, 5)]
    for a, b in joins:
        (x0, y0), (x1, y1) = stars[a], stars[b]
        n = max(abs(x1 - x0), abs(y1 - y0))
        for k in range(1, n):
            if k % 2:
                img[round(y0 + (y1 - y0) * k / n), round(x0 + (x1 - x0) * k / n), :3] = ROBE[6]
    for k, (x, y) in enumerate(stars):
        img[y, x, :3] = BONE[6 if k % 2 == 0 else 4]
    return img


def sleeve(a, b, w0, seed, tone):
    return rod(a, b, w0, w0, cloth, ROBE, tone, seed, extra=2)


def finger(points, seed):
    out = []
    for k, (a, b) in enumerate(zip(points, points[1:])):
        out.append(rod(a, b, 1, 1, along, BONE, 5 - k % 2, seed + k))
    return out


def arm_parts(side):
    """Sleeve, bell cuff and the cloth that hangs from it."""
    right = side == "right"
    S, E, W = (SHOULDER_R, ELBOW_R, WRIST_R) if right else (SHOULDER_L, ELBOW_L, REST_L)
    k = 60 if right else 70
    u = (W - E) / np.linalg.norm(W - E)
    drop = E * 0.35 + W * 0.65
    R = basis(u, (0, 1, 0))
    yaw = math.degrees(math.atan2(u[0], u[2]))
    cuff = torn(13, 10, 4, k + 4, 6)
    return {
        f"upper_{side}": [sleeve(E, S, 6, k, 4)],
        f"fore_{side}": [sleeve(E, W - u * 2, 6, k + 1, 4), rod(W - u * 8, W - u * 1, 8, 8, cloth, ROBE, 5, k + 2, hint=(0, 1, 0)),
                         rod(W - u * 3, W + u * 1, 3, 3, along, BONE, 3, k + 3, hint=(0, 1, 0))],
        f"drape_{side}": [card(drop + (0, -2, 0), cuff, [(tuple(drop), (0, yaw, 0))], facing="x")],
    }


def hand_parts():
    g = GRIP
    right = [box((g[0] - 1, g[1] - 2, g[2] - 4), (g[0] + 1, g[1] + 2, g[2] - 1), bone, BONE, 5, 80)]
    for i, y in enumerate((-2, -1, 0, 1)):  # four fingers wrap the shaft from the outside
        yy = g[1] + y + 0.5
        right += finger([(g[0] - 1.5, yy, g[2] - 3), (g[0] - 2.5, yy, g[2] + 1), (g[0] - 0.5, yy - 0.3, g[2] + 2.5), (g[0] + 2, yy - 0.6, g[2] + 2)], 81 + i * 4)
    right += finger([(g[0] + 1.5, g[1] + 1.5, g[2] - 3), (g[0] + 2, g[1] + 2.5, g[2] + 1)], 98)
    w = REST_L
    left = [box((w[0] - 2, w[1] - 1, w[2]), (w[0] + 2, w[1] + 1, w[2] + 4), bone, BONE, 5, 100)]
    left += finger([(w[0] - 2, w[1], w[2] + 1), (w[0] - 4, w[1] + 1, w[2] + 3), (w[0] - 4, w[1] + 4, w[2] + 5)], 101)
    tips = []
    for i, x in enumerate((-1.5, -0.5, 0.5, 1.5)):  # long fingers, spread and curling up
        s = x * 1.1
        n = (4, 5, 5, 4)[i]
        tips += finger([(w[0] + x, w[1], w[2] + 3.5), (w[0] + x + s, w[1] - 0.5, w[2] + 3.5 + n), (w[0] + x + 1.6 * s, w[1] + 3, w[2] + 5.5 + n)], 105 + i * 4)
    return {"hand_right": right, "hand_left": left, "fingers_left": tips}


def ring_points():
    """The broken ring round the star: from the shaft up both sides, with a gap at the upper left as seen from the front."""
    at = lambda a, r=10.5: (STAFF_X + r * math.sin(math.radians(a)), STAR_Y - r * math.cos(math.radians(a)), STAFF_Z)
    return [at(a) for a in (0, 34, 68, 102, 136, 170, 200)], [at(-a) for a in (0, 34, 68, 100)]


def spike(p, direction, w, h, seed, palette=BONE, lit=False):
    """Two crossed cards that narrow to a point."""
    out = []
    img = np.zeros((h, w, 4))
    for y in range(h):
        half = (w / 2) * (y + 1) / h
        for x in range(w):
            if abs(x + 0.5 - w / 2) <= max(half, 0.5):
                tone = 3 + round(3 * (1 - y / h)) + (1 if x < w / 2 else -1)
                img[y, x] = (*palette[min(max(tone, 0), len(palette) - 1)], 2.0 if lit else 1.0)
    for hint in ((0, 0, 1), (1, 0.01, 0)):
        R = basis(direction, hint)
        o = np.asarray(p, float)
        c = card(o + (0, h, 0), img, [(tuple(o), euler(R))])
        out.append(c)
    return out


def staff_parts():
    x, z = STAFF_X, STAFF_Z
    low = [rod((x, 10, z), (x, 33, z), 2, 2, along, BONE, 4, 120)]
    low += [box((x - 1.5, 8, z - 1.5), (x + 1.5, 11, z + 1.5), bone, BONE, 3, 121)]
    low += spike((x, 8, z), (0, -1, 0), 3, 6, 122)
    top = [rod((x, 33, z), (x, 52, z), 2, 2, along, BONE, 4, 123),
           box((x - 2, 49, z - 2), (x + 2, 53, z + 2), bone, BONE, 5, 124),
           box((x - 1.5, 45, z - 1.5), (x + 1.5, 47, z + 1.5), bone, BONE, 3, 125)]
    ring = {"ring_left": [], "ring_right": []}
    for k, pts in enumerate(ring_points()):
        half = ring["ring_right" if k else "ring_left"]
        for j, (a, b) in enumerate(zip(pts, pts[1:])):
            half.append(rod(a, b, 2, 2, along, BONE, 5, 130 + k * 10 + j, extra=1))
        d = np.subtract(pts[-1], pts[-2])
        half += spike(pts[-1], d, 2, 4, 150 + k)
    out = lambda a: (math.sin(math.radians(a)), -math.cos(math.radians(a)), 0)
    for a in (136, -68):  # thorns on the outside of the ring, like the marks of an astrolabe
        d = out(a)
        ring["ring_left" if a > 0 else "ring_right"] += spike((x + d[0] * 11, STAR_Y + d[1] * 11, z), d, 3, 5, 160 + a)
    return {"staff": [], "staff_low": low, "staff_top": top, **ring}


STAR_FRAMES, STAR_FRAME_TICKS = 8, 2  # the lit star's animated texture: a pulse runs from the core to the points


def star_sprite(palette, lit, frame=0):
    """A four-pointed star 15 pixels across with a crack through it. Lit, a bright ring travels outward each loop."""
    n, c = 15, 7
    img = np.zeros((n, n, 4))
    top = len(palette) - 1
    for y in range(n):
        for x in range(n):
            dx, dy = abs(x - c), abs(y - c)
            if dx ** 0.62 + dy ** 0.62 <= 7.6 ** 0.62:
                tone = top - round((dx + dy) * 0.45) - (1 if (x > c) != (y > c) else 0)
                if lit:
                    gap = abs((dx + dy) - 9.0 * frame / STAR_FRAMES)
                    tone = min(top, tone + (2 if gap < 0.9 else 1 if gap < 1.9 else 0))
                img[y, x] = (*palette[max(tone, 1)], 2.0 if lit else 1.0)
    for y, x in ((3, 7), (4, 7), (5, 8), (6, 8), (7, 7), (8, 6), (9, 6), (10, 7)):
        img[y, x, :3] = palette[0] if not lit else palette[min(1, top)]
    return img


def star_parts(palette, lit, frame=0):
    c = np.array((STAFF_X, STAR_Y, STAFF_Z))
    img = star_sprite(palette, lit, frame)
    out = [card(c + (0, 7.5, 0), img), card(c + (0, 7.5, 0), img, facing="x")]

    def facets(h, w, base, seed):
        y, x = np.mgrid[0:h, 0:w]
        return base + np.where(x + y < h - 1, 1, 0) - np.where(x + y > h, 1, 0) + (lit and frame in (0, 1, 7))
    core = box(c - 2, c + 2, facets, palette, len(palette) - 3, 170, [(tuple(c), (45, 0, 0)), (tuple(c), (0, 0, 35))])
    if lit:
        for img in core["tex"].values():
            img[..., 3] = 2.0
    return out + [core]


BOLT_BONES = {"bolt": (None, (0, 0, 0)), "star_lit": ("bolt", (0, 0, 0))}


def bolt_parts(frame=0):
    """The projectile: the lit star again, 9 pixels across, round the model's origin."""
    n, c, top = 9, 4, len(CYAN) - 1
    img = np.zeros((n, n, 4))
    for y in range(n):
        for x in range(n):
            dx, dy = abs(x - c), abs(y - c)
            if dx ** 0.62 + dy ** 0.62 <= 4.6 ** 0.62:
                gap = abs((dx + dy) - 6.0 * frame / STAR_FRAMES)
                img[y, x] = (*CYAN[min(top, max(1, top - round((dx + dy) * 0.7)) + (1 if gap < 1 else 0))], 2.0)
    out = [card((0, 4.5, 0), img), card((0, 4.5, 0), img, facing="x")]
    flat_ = card((0, 4.5, 0), img, [((0, 0, 0), (90, 0, 0))])
    return out + [flat_]


def rest_bones():
    bones = {"figure": [], "torso": torso_parts(), "head": head_parts(), **robe_parts(),
             **arm_parts("right"), **arm_parts("left"), **hand_parts(), **staff_parts(),
             "star_dim": star_parts(DULL, False), "star_lit": star_parts(CYAN, True)}
    return {b: bones[b] for b in BONES}


REST = rest_bones()

# ---------------------------------------------------------------- posing


def world(pose):
    """Each bone's (R, t) in model space for a pose of {bone: {"pos", "rot"}}; `rot` is degrees or a matrix."""
    out = {}
    for b, (parent, pivot) in BONES.items():
        p = (pose or {}).get(b, {})
        r = p.get("rot", (0, 0, 0))
        R = r if isinstance(r, np.ndarray) and r.shape == (3, 3) else rot_matrix(*r)
        pv = np.asarray(pivot, float)
        t = pv + np.asarray(p.get("pos", (0, 0, 0)), float) - R @ pv
        if parent:
            Rp, tp = out[parent]
            R, t = Rp @ R, Rp @ t + tp
        out[b] = (R, t)
    return out


def moved(p, R, t):
    """A copy of part `p` turned by R about the origin, then moved by t."""
    shift = lambda v: tuple(float(a) for a in np.add(v, t))
    q = dict(p)
    q["tr"] = [(shift(pv), r) for pv, r in [*p["tr"], ((0, 0, 0), euler(R))]]
    q["from"], q["to"] = shift(p["from"]), shift(p["to"])
    return q


def shrunk(p, pivot, k):
    """A copy of part `p` scaled by k about `pivot`."""
    at = lambda v: tuple(float(c + (a - c) * k) for a, c in zip(v, pivot))
    return {**p, "from": at(p["from"]), "to": at(p["to"]), "tr": [(at(pv), r) for pv, r in p["tr"]]}


def build_bones(pose=None, lit=None):
    lit = (pose or {}).get("lit", False) if lit is None else lit
    W = world(pose)
    hidden = "star_dim" if lit else "star_lit"
    size = {b: p["scale"] for b, p in (pose or {}).items() if isinstance(p, dict) and "scale" in p}
    out = {}
    for b, parts in REST.items():
        k = size.get(b, 1.0)
        if b == hidden or k < 0.02:
            out[b] = []
            continue
        out[b] = [moved(shrunk(p, BONES[b][1], k) if k != 1 else p, *W[b]) for p in parts]
    return out


def build_parts(pose=None):
    return [p for parts in build_bones(pose).values() for p in parts]
