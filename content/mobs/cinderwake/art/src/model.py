"""Cinderwake, the Kiln Drake: 3Dixel draft model.

Coordinates: X right, Y up, Z forward (head at +Z). 16 units = 1 block.
Rest bounds target about 5 blocks wide (folded wings), 4 high, 9 long.
Bones are listed parents first. Poses are {bone: {"rot": (rx, ry, rz), "pos": (x, y, z), "scale": k}}.
"""
import math
import sys
from pathlib import Path

import numpy as np

_CORE = Path(__file__).resolve().parents[5] / ".claude/skills/mobs-3dixel/core"
if not _CORE.exists():
    _CORE = Path(__file__).resolve().parents[5] / ".agents/skills/mobs-3dixel/core"
sys.dont_write_bytecode = True
sys.path.insert(0, str(_CORE))

from kit import FACES, face_size, hexc, keeled_scales, domed_scales, belly_scutes, part, mirror, to_rgb  # noqa: E402
from render import rot_matrix  # noqa: E402


def pal(*cols):
    return [hexc(c) for c in cols]


CHARCOAL = pal("#0c0e10", "#121417", "#191c1f", "#212428", "#2a2e32", "#34393d", "#41464a", "#50555a")
SLATE = pal("#141516", "#1d1f20", "#282a2b", "#343637", "#414344", "#505253", "#616364")
COPPER = pal("#2a1510", "#3d1f16", "#54281b", "#6b3523", "#82432b", "#995334", "#b06541", "#c47a52")
HORN = pal("#151210", "#211c17", "#2e2721", "#3d342b", "#4d4338", "#5e5244", "#716353")
AMBER = pal("#7a3208", "#c86010", "#ff9a26", "#ffc247", "#ffe39a")
ORANGE = pal("#8a2505", "#d94a08", "#ff7a16", "#ffb13b", "#ffe7b0")
MOUTH = pal("#170a09", "#2a1210", "#431d18", "#5f2a20")

FPS = 50
PHASE = 1
REST_CACHE = {}


def set_phase(phase):
    global PHASE
    PHASE = phase


def glow_pal():
    return AMBER if PHASE == 1 else ORANGE


# name: (parent, pivot)
BONES = {
    "body": (None, (0, 34, 4)),
    "rear": ("body", (0, 32, -8)),
    "neck": ("body", (0, 40, 32)),
    "head": ("neck", (0, 44, 46)),
    "jaw": ("head", (0, 38, 46)),
    "wing_R": ("body", (14, 44, 18)),
    "wing_L": ("body", (-14, 44, 18)),
    "front_upper_R": ("body", (14, 38, 24)),
    "front_lower_R": ("front_upper_R", (14, 20, 25)),
    "front_upper_L": ("body", (-14, 38, 24)),
    "front_lower_L": ("front_upper_L", (-14, 20, 25)),
    "hind_upper_R": ("rear", (12, 34, -18)),
    "hind_lower_R": ("hind_upper_R", (13, 18, -20)),
    "hind_upper_L": ("rear", (-12, 34, -18)),
    "hind_lower_L": ("hind_upper_L", (-13, 18, -20)),
    "tail1": ("rear", (0, 30, -24)),
    "tail2": ("tail1", (0, 29, -34)),
    "tail3": ("tail2", (0, 27, -44)),
    "tail4": ("tail3", (0, 25, -54)),
    "tail5": ("tail4", (0, 23, -63)),
    "tail6": ("tail5", (0, 21, -71)),
    "tail_tip": ("tail6", (0, 20, -78)),
    "breath_glow": ("head", (0, 38, 58)),
}


# ---------------------------------------------------------------- textures

def face_light(face, h, w, seed, top=1.0, low=0.28):
    r = np.arange(h)[:, None] / max(h - 1, 1)
    c = np.arange(w)[None, :] / max(w - 1, 1)
    if face == "top":
        L = np.full((h, w), top) - 0.08 * r
    elif face == "bottom":
        L = np.full((h, w), low * 0.65)
    else:
        L = np.broadcast_to(top - (top - low) * r, (h, w)).copy()
        if face == "right":
            L = L + 0.05 * (1 - c) - 0.05
        elif face == "left":
            L = L + 0.05 * c + 0.03
        elif face == "back":
            L = L - 0.08
    return np.clip(L, 0, 1)


def skin_tex(f, t, seed, pal_, style="domed", direction="down", step=4.6):
    tex = {}
    n = len(pal_)
    for i, face in enumerate(FACES):
        h, w = face_size(f, t, face)
        L = face_light(face, h, w, seed + i * 7)
        if style == "belly":
            idx, _ = belly_scutes(h, w, seed + i * 13, n, direction=direction)
        elif style == "keeled":
            idx, _ = keeled_scales(h, w, seed + i * 13, n, step=step, stretch_y=1.7, jitter=1.0,
                                   direction=direction, light=L)
        else:
            idx, _ = domed_scales(h, w, seed + i * 13, n, step=step, jitter=1.4, light=L)
        tex[face] = to_rgb(idx, pal_)
    return tex


def wing_tex(f, t, seed):
    tex = {}
    n = len(COPPER)
    for i, face in enumerate(FACES):
        h, w = face_size(f, t, face)
        L = face_light(face, h, w, seed + i * 5, top=0.96, low=0.34)
        idx, _ = keeled_scales(h, w, seed + i * 11, n, step=4.2, stretch_y=1.9, jitter=1.1,
                               direction="down", light=L)
        if face in ("right", "left", "front", "back") and h > 4:
            rows = np.arange(h)[:, None]
            idx = np.where(rows % 7 == 0, np.maximum(idx - 1, 0), idx)
            idx[0, :] = np.minimum(idx[0, :] + 1, n - 1)
        tex[face] = to_rgb(idx, COPPER)
    return tex


def horn_tex(f, t, seed):
    tex = {}
    n = len(HORN)
    for i, face in enumerate(FACES):
        h, w = face_size(f, t, face)
        r = np.arange(h)[:, None] / max(h - 1, 1)
        base = 1 + np.round((1 - r) * 4).astype(int) + np.zeros((h, w), int)
        rings = np.arange(h)[:, None] % 4 == 0
        base = np.where(rings, np.maximum(base - 1, 0), base)
        if face in ("front", "left") and w > 1:
            base = base + np.zeros((h, w), int)
            base[:, :1] = np.minimum(base[:, :1] + 1, n - 1)
        base[:, -1:] = np.maximum(base[:, -1:] - 1, 0)
        tex[face] = to_rgb(np.clip(base + (seed % 2), 0, n - 1), HORN)
    return tex


def mouth_tex(f, t, seed):
    tex = {}
    for i, face in enumerate(FACES):
        h, w = face_size(f, t, face)
        idx = np.full((h, w), 1)
        idx[0::3, :] = 2
        idx[:, ::4] = 1
        tex[face] = to_rgb(idx, MOUTH)
    return tex


def glow_tex(f, t, pal_, tone=3, seed=0):
    tex = {}
    n = len(pal_)
    for i, face in enumerate(FACES):
        h, w = face_size(f, t, face)
        idx = np.full((h, w), min(n - 1, tone))
        idx[0, :] = max(0, min(n - 1, tone - 1))
        idx[:, 0] = max(0, min(n - 1, tone - 1))
        rgb = to_rgb(idx, pal_)
        a = np.full((h, w, 1), 2.0)
        tex[face] = np.concatenate([rgb, a], -1)
    return tex


def glow_box(f, t, tone=3):
    return part(f, t, glow_tex(f, t, glow_pal(), tone))


def beam(p0, p1, sx, sz, hint, texfn, extra=1):
    """A box between two points. `texfn(f, t, seed)` builds its faces."""
    def unit(v):
        v = np.asarray(v, float)
        return v / np.linalg.norm(v)

    def frame(V, hint):
        V = unit(V)
        h = np.asarray(hint, float)
        W = h - np.dot(h, V) * V
        if np.linalg.norm(W) < 1e-6:
            W = np.array([0.0, 0.0, 1.0]) - V[2] * V
        W = unit(W)
        return np.cross(V, W), V, W

    def euler(R):
        b = math.asin(max(-1.0, min(1.0, R[0, 2])))
        if abs(R[0, 2]) > 0.99999:
            c = 0.0
            a = math.atan2(R[2, 1], R[1, 1])
        else:
            c = math.atan2(-R[0, 1], R[0, 0])
            a = math.atan2(-R[1, 2], R[2, 2])
        return (math.degrees(a), math.degrees(b), math.degrees(c))

    p0, p1 = np.asarray(p0, float), np.asarray(p1, float)
    U, V, W = frame(p1 - p0, hint)
    L = max(1, int(math.ceil(np.linalg.norm(p1 - p0) - 1e-4)) + extra)
    O = p0 - V * extra / 2
    f = (O[0] - sx / 2, O[1], O[2] - sz / 2)
    t = (O[0] + sx / 2, O[1] + L, O[2] + sz / 2)
    R = np.column_stack([U, V, W])
    tex = texfn(f, t, 0)
    return part(tuple(f), tuple(t), tex, [(tuple(p0), euler(R))])


# ---------------------------------------------------------------- rest model

def add_plate(parts, f, t, seed, pal_=SLATE, style="domed", step=5.5):
    parts.append(part(f, t, skin_tex(f, t, seed, pal_, style, step=step)))


def body_parts():
    out = []
    f, t = (-14, 22, 4), (14, 46, 34)
    tex = skin_tex(f, t, 10, CHARCOAL, "domed", step=7.0)
    h, w = face_size(f, t, "bottom")
    tex["bottom"] = to_rgb(np.round(np.clip(face_light("bottom", h, w, 11) * 6, 0, 6)).astype(int), CHARCOAL)
    out.append(part(f, t, tex))

    # heavy shoulder plates turned outward
    p = part((12, 31, 8), (21, 47, 29), skin_tex((12, 31, 8), (21, 47, 29), 20, SLATE, "domed", step=6.5),
             [((12, 36, 18), (0, 0, -12))])
    out += [p, mirror(p)]

    # dorsal armour slabs
    add_plate(out, (-8, 46, 8), (8, 50, 23), 30, SLATE, step=6.5)
    add_plate(out, (-7, 45, -3), (7, 48, 10), 31, SLATE, step=6.0)

    # chest seams: a narrow emissive amber diamond below the throat
    out.append(glow_box((-1, 23, 34), (1, 34, 35), 4))
    for p0, p1, w in (((0, 34, 35), (-9, 28, 35), 3), ((0, 28, 35), (-6, 23, 35), 2)):
        g = beam(p0, p1, w, 2, (0, 0, 1), lambda f, t, s: glow_tex(f, t, glow_pal(), 4))
        out += [g, mirror(g)]
    # side chest seams
    g = glow_box((14, 26, 25), (15, 35, 28), 3)
    out += [g, mirror(g)]
    return out


def rear_parts():
    out = []
    f, t = (-12, 22, -24), (12, 42, 8)
    out.append(part(f, t, skin_tex(f, t, 40, CHARCOAL, "domed", step=6.6)))
    add_plate(out, (-7, 42, -18), (7, 45, -6), 41, SLATE, step=6.0)
    add_plate(out, (-8, 40, -7), (8, 43, 5), 42, SLATE, step=6.0)
    return out


def neck_parts():
    out = []
    f, t = (-9, 32, 32), (9, 48, 46)
    tex = skin_tex(f, t, 50, CHARCOAL, "domed", step=6.2)
    out.append(part(f, t, tex))
    add_plate(out, (-7, 48, 34), (7, 51, 45), 51, SLATE, step=5.8)
    # throat seam down the front of the neck
    out.append(glow_box((-1, 33, 46), (1, 46, 47), 4))
    # narrow amber seams along the throat sides
    for sign in (-1, 1):
        x0, x1 = (9, 10) if sign > 0 else (-10, -9)
        out.append(glow_box((x0, 35, 36), (x1, 45, 40), 3))
        g = beam((sign * 7.2, 34, 45.0), (sign * 5.2, 43, 45.6), 2, 2, (1, 0, 0),
                 lambda f, t, s: glow_tex(f, t, glow_pal(), 2))
        out.append(g)
    return out


def head_parts():
    out = []
    # low armoured skull and snout
    f, t = (-8, 36, 44), (8, 48, 56)
    out.append(part(f, t, skin_tex(f, t, 60, CHARCOAL, "domed", step=4.6)))
    f, t = (-6, 35, 55), (6, 41, 63)
    tex = skin_tex(f, t, 61, CHARCOAL, "domed", step=4.2)
    tex["bottom"] = mouth_tex(f, t, 62)["bottom"]
    out.append(part(f, t, tex))

    # brow plates angled over the eyes
    p = part((4, 43, 47), (10, 48, 58), skin_tex((4, 43, 47), (10, 48, 58), 63, SLATE, "domed", step=4.5),
             [((6, 44, 52), (0, 0, -14))])
    out += [p, mirror(p)]

    # swept horns: thick root then thinner tip, sweeping back and up
    for p0, p1, p2, th in (((5, 47, 51), (7, 55, 42), (9, 59, 36), 4), ((6, 42, 51), (10, 48, 43), (12, 51, 38), 3)):
        h1 = beam(p0, p1, th, th, (0, 0, 1), horn_tex)
        h2 = beam(p1, p2, th - 1, th - 1, (0, 0, 1), horn_tex)
        out += [h1, mirror(h1), h2, mirror(h2)]
    # small nose ridge plate
    add_plate(out, (-2, 41, 57), (2, 44, 60), 64, SLATE, step=3.5)

    # amber eyes, fully emissive boxes at the skull sides
    e = glow_box((8, 40, 52), (9, 43, 56), 4)
    out += [e, mirror(e)]

    # upper fangs
    for sign in (-1, 1):
        x0, x1 = (4, 5) if sign > 0 else (-5, -4)
        out.append(part((x0, 32, 60), (x1, 35, 61), horn_tex((x0, 32, 60), (x1, 35, 61), 65)))
    return out


def jaw_parts():
    out = []
    f, t = (-5.5, 32, 47), (5.5, 37, 61)
    tex = skin_tex(f, t, 70, CHARCOAL, "domed", step=4.2)
    tex["top"] = mouth_tex(f, t, 71)["top"]
    out.append(part(f, t, tex))
    # lower fangs
    for sign in (-1, 1):
        x0, x1 = (3, 4) if sign > 0 else (-4, -3)
        out.append(part((x0, 37, 59), (x1, 40, 60), horn_tex((x0, 37, 59), (x1, 40, 60), 72)))
    return out


def front_leg_parts():
    up = [part((10, 20, 17), (20, 41, 32),
               skin_tex((10, 20, 17), (20, 41, 32), 80, CHARCOAL, "keeled", direction="down", step=4.6))]
    low = [part((11, 5, 19), (19, 21, 31),
                skin_tex((11, 5, 19), (19, 21, 31), 81, CHARCOAL, "keeled", direction="down", step=4.2)),
           part((10, 0, 20), (20, 6, 35),
                skin_tex((10, 0, 20), (20, 6, 35), 82, CHARCOAL, "keeled", direction="down", step=4.0))]
    for k, x in enumerate((11, 14, 17)):
        low.append(part((x, 0, 34), (x + 2, 3, 39), horn_tex((x, 0, 34), (x + 2, 3, 39), 83 + k)))
    return up, low


def hind_leg_parts():
    up = [part((9, 18, -27), (19, 38, -11),
               skin_tex((9, 18, -27), (19, 38, -11), 90, CHARCOAL, "keeled", direction="down", step=4.6))]
    low = [part((10, 5, -25), (18, 20, -13),
                skin_tex((10, 5, -25), (18, 20, -13), 91, CHARCOAL, "keeled", direction="down", step=4.2)),
           part((9, 0, -26), (19, 6, -11),
                skin_tex((9, 0, -26), (19, 6, -11), 92, CHARCOAL, "keeled", direction="down", step=4.0))]
    for k, x in enumerate((10, 13, 16)):
        low.append(part((x, 0, -15), (x + 2, 3, -10), horn_tex((x, 0, -15), (x + 2, 3, -10), 93 + k)))
    return up, low


def tail_parts():
    segs = [
        ("tail1", (-9, 22, -34), (9, 36, -24), 100),
        ("tail2", (-8, 21, -44), (8, 34, -34), 110),
        ("tail3", (-6, 20, -54), (6, 31, -44), 120),
        ("tail4", (-5, 19, -63), (5, 28, -54), 130),
        ("tail5", (-4, 18, -71), (4, 25, -63), 140),
        ("tail6", (-4, 17, -78), (4, 25, -71), 150),
    ]
    out = {b: [] for b, _, _, _ in segs}
    out["tail_tip"] = []
    for bone, f, t, seed in segs:
        out[bone].append(part(f, t, skin_tex(f, t, seed, CHARCOAL, "keeled", direction="down", step=4.2)))
    # blunt wedge tip: wider and taller than the last tail ring
    add_plate(out["tail_tip"], (-6, 12, -87), (6, 28, -78), 160, SLATE, step=5.0)
    p = part((5, 16, -84), (11, 25, -77), skin_tex((5, 16, -84), (11, 25, -77), 161, SLATE, "domed", step=4.5))
    out["tail_tip"] += [p, mirror(p)]
    add_plate(out["tail_tip"], (-4, 28, -86), (4, 30, -79), 162, CHARCOAL, step=4.5)
    return out


def wing_side_parts():
    out = []
    out.append(part((14, 44, 8), (24, 54, 26), skin_tex((14, 44, 8), (24, 54, 26), 200, SLATE, "domed", step=5.5)))
    tr = [((16, 42, 0), (0, -14, -16))]
    f, t = (17, 28, -24), (30, 62, 16)
    wt = wing_tex(f, t, 210)
    wt["bottom"] = skin_tex(f, t, 212, CHARCOAL, "domed", step=5.5)["bottom"]
    out.append(part(f, t, wt, tr))
    # charcoal wing arm and finger ridges over the folded copper membrane
    arm = beam((17, 51, 15), (30, 61, -22), 5, 5, (0, 1, 0),
               lambda ff, tt, s: skin_tex(ff, tt, 220, SLATE, "domed", step=5.0))
    arm["tr"] = list(arm["tr"]) + tr
    out.append(arm)
    finger = beam((29, 57, 10), (33, 46, -24), 4, 4, (0, 1, 0),
                  lambda ff, tt, s: skin_tex(ff, tt, 221, SLATE, "domed", step=5.0))
    finger["tr"] = list(finger["tr"]) + tr
    out.append(finger)
    return out


def breath_parts():
    out = []
    out.append(glow_box((-4, 35, 49), (4, 40, 56), 3))
    out.append(glow_box((-1, 34, 55), (1, 38, 62), 4))
    for dx, dy in ((0, 0), (3, -1), (-3, -1), (2, 1), (-2, 1)):
        a = beam((0, 37, 61), (dx, 37 + dy, 72), 2, 2, (0, 1, 0),
                 lambda f, t, s: glow_tex(f, t, glow_pal(), 4 if dx == 0 else 3))
        out.append(a)
    return out


def rest_bones(phase=None):
    phase = PHASE if phase is None else phase
    if phase in REST_CACHE:
        return REST_CACHE[phase]
    set_phase(phase)
    tail = tail_parts()
    wing = wing_side_parts()
    fu, fl = front_leg_parts()
    hu, hl = hind_leg_parts()
    rest = {
        "body": body_parts(),
        "rear": rear_parts(),
        "neck": neck_parts(),
        "head": head_parts(),
        "jaw": jaw_parts(),
        "wing_R": wing,
        "wing_L": [mirror(p) for p in wing],
        "front_upper_R": fu,
        "front_lower_R": fl,
        "front_upper_L": [mirror(p) for p in fu],
        "front_lower_L": [mirror(p) for p in fl],
        "hind_upper_R": hu,
        "hind_lower_R": hl,
        "hind_upper_L": [mirror(p) for p in hu],
        "hind_lower_L": [mirror(p) for p in hl],
        "breath_glow": breath_parts(),
    }
    for bone, parts in tail.items():
        rest[bone] = parts
    REST_CACHE[phase] = rest
    return rest


# ---------------------------------------------------------------- posing

def world(pose):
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
    shift = lambda v: tuple(float(a) for a in np.add(v, t))
    q = dict(p)
    tr = list(p["tr"]) + [((0, 0, 0), _euler(R))]
    q["tr"] = [(shift(pv), r) for pv, r in tr]
    q["from"], q["to"] = shift(p["from"]), shift(p["to"])
    return q


def _euler(R):
    b = math.asin(max(-1.0, min(1.0, float(R[0, 2]))))
    if abs(R[0, 2]) > 0.99999:
        c = 0.0
        a = math.atan2(float(R[2, 1]), float(R[1, 1]))
    else:
        c = math.atan2(-float(R[0, 1]), float(R[0, 0]))
        a = math.atan2(-float(R[1, 2]), float(R[2, 2]))
    return (math.degrees(a), math.degrees(b), math.degrees(c))


def shrunk(p, pivot, k):
    at = lambda v: tuple(float(c + (a - c) * k) for a, c in zip(v, pivot))
    return {**p, "from": at(p["from"]), "to": at(p["to"]), "tr": [(at(pv), r) for pv, r in p["tr"]]}


def build_bones(pose=None, phase=None):
    phase = PHASE if phase is None else phase
    rest = rest_bones(phase)
    active = set(rest)
    W = world(pose)
    size = {b: p["scale"] for b, p in (pose or {}).items() if isinstance(p, dict) and "scale" in p}
    out = {}
    for b in BONES:
        k = float(size.get(b, 1.0))
        if k < 0.02:
            out[b] = []
            continue
        out[b] = [moved(shrunk(p, BONES[b][1], k) if k != 1 else p, *W[b]) for p in rest.get(b, [])]
    return out


def build_parts(pose=None, phase=None):
    if pose is None:
        pose = {"breath_glow": {"scale": 0.0}}
    return [p for parts in build_bones(pose, phase).values() for p in parts]
