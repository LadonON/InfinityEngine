"""Cinderwake first-draft animation poses at 50 fps. All clips are in-place and grounded."""
import math

from model import FPS

CLIPS = {
    "idle": (2.4, "loop"),
    "walk": (1.8, "loop"),
    "bite": (1.6, "once"),
    "tail_sweep": (2.4, "once"),
    "cinder_breath": (2.6, "once"),
    "phase_roar": (2.4, "once"),
    "death": (2.8, "hold"),
}


def ease(u):
    return u * u * (3 - 2 * u)


def k(t, keys):
    if t <= keys[0][0]:
        return keys[0][1]
    for (t0, v0), (t1, v1) in zip(keys, keys[1:]):
        if t <= t1:
            u = (t - t0) / (t1 - t0) if t1 > t0 else 1.0
            return v0 + (v1 - v0) * ease(u)
    return keys[-1][1]


def base():
    return {"breath_glow": {"scale": 0.0}}


def tail_rot(pose, ry=None, rx=None):
    for j in range(1, 7):
        b = f"tail{j}"
        ryj = 0.0 if ry is None else ry[j - 1]
        rxj = 0.0 if rx is None else rx[j - 1]
        pose[b] = {"rot": (rxj, ryj, 0)}


def idle(t):
    p = base()
    w = 2 * math.pi * t / 2.4
    s = math.sin(w)
    p["body"] = {"pos": (0, 0.65 + 0.4 * s, 0), "rot": (0.2 * s, 0, 0)}
    p["neck"] = {"rot": (-1.0 * s, 0, 0)}
    p["head"] = {"rot": (1.2 * math.sin(w - 0.3), 1.4 * math.sin(w - 0.5), 0)}
    p["jaw"] = {"rot": (1.5 + 1.0 * s, 0, 0)}
    p["wing_R"] = {"rot": (0.4 * s, 0, -1.2 * s)}
    p["wing_L"] = {"rot": (0.4 * s, 0, 1.2 * s)}
    tail_rot(p, ry=[2.2 * math.sin(w - 0.12 * j) for j in range(6)])
    return p


LEG_PHASES = {
    "hind_upper_R": 0.0, "front_upper_R": 0.25,
    "hind_upper_L": 0.5, "front_upper_L": 0.75,
}


def _leg(p):
    p %= 1.0
    if p < 0.68:
        u = p / 0.68
        up = -8.0 + 16.0 * u
        return up, -up
    u = (p - 0.68) / 0.32
    up = 8.0 * math.cos(math.pi * u)
    return up, -up - 20.0 * math.sin(math.pi * u)


def walk(t):
    p = base()
    s4 = math.sin(4 * math.pi * t)
    p["body"] = {"pos": (0, 1.6 + 0.3 * (0.5 + 0.5 * math.cos(4 * math.pi * t)), 0),
                 "rot": (0.6 * math.sin(4 * math.pi * t + 0.4), 1.8 * math.sin(2 * math.pi * t), 0)}
    p["neck"] = {"rot": (-1.2 * math.sin(4 * math.pi * t + 0.4), -1.0 * math.sin(2 * math.pi * t), 0)}
    p["head"] = {"rot": (1.4 * math.sin(4 * math.pi * t + 0.8), -1.2 * math.sin(2 * math.pi * t), 0)}
    p["jaw"] = {"rot": (1.5 + 0.8 * s4, 0, 0)}
    p["wing_R"] = {"rot": (0, 0, -1.0 - 0.8 * s4)}
    p["wing_L"] = {"rot": (0, 0, 1.0 + 0.8 * s4)}
    for b, ph in LEG_PHASES.items():
        up, low = _leg(t + ph)
        p[b] = {"rot": (up, 0, 0)}
        p[b.replace("upper", "lower")] = {"rot": (low, 0, 0)}
    tail_rot(p, ry=[2.6 * math.sin(2 * math.pi * (t - 0.09 * j)) for j in range(6)])
    return p


def bite(t):
    p = base()
    neck_rx = k(t, [(0, 0), (0.55, -22), (0.62, -22), (0.74, 20), (0.9, 18), (1.2, 3), (1.6, 0)])
    head_rx = k(t, [(0, 0), (0.55, -14), (0.62, -14), (0.74, 12), (0.9, 10), (1.2, 2), (1.6, 0)])
    jaw = k(t, [(0, 2), (0.55, 2), (0.62, 4), (0.72, 30), (0.9, 24), (1.15, 4), (1.6, 2)])
    body_z = k(t, [(0, 0), (0.55, -3), (0.62, -3), (0.74, 4), (0.9, 3), (1.2, 0), (1.6, 0)])
    body_rx = k(t, [(0, 0), (0.55, -1.0), (0.62, -1.0), (0.74, 1.5), (0.9, 1.2), (1.2, 0), (1.6, 0)])
    body_y = k(t, [(0, 0), (0.55, 0.6), (0.62, 0.6), (0.74, 1.5), (0.9, 1.2), (1.2, 0), (1.6, 0)])
    p["body"] = {"pos": (0, body_y, body_z), "rot": (body_rx, 0, 0)}
    p["neck"] = {"rot": (neck_rx, 0, 0)}
    p["head"] = {"rot": (head_rx, 0, 0)}
    p["jaw"] = {"rot": (jaw, 0, 0)}
    sway = k(t, [(0, 0), (0.55, 5), (0.74, -4), (1.1, 2), (1.6, 0)])
    tail_rot(p, ry=[sway * (0.4 + 0.1 * j) for j in range(6)])
    return p


def tail_sweep(t):
    p = base()
    body_ry = k(t, [(0, 0), (0.25, -7), (0.9, -14), (1.03, 10), (1.16, 18), (1.45, 12), (1.9, 3), (2.4, 0)])
    body_rx = k(t, [(0, 0), (0.4, 0.8), (0.9, 1.2), (1.1, -0.4), (1.5, 0), (2.4, 0)])
    body_y = k(t, [(0, 0.7), (0.4, 0.9), (0.9, 1.1), (1.5, 0.7), (2.4, 0.7)])
    p["body"] = {"pos": (0, body_y, 0), "rot": (body_rx, body_ry, 0)}
    p["neck"] = {"rot": (0, -3 * body_ry / 18, 0)}
    p["head"] = {"rot": (0, -5 * body_ry / 18, 0)}
    brace = k(t, [(0, 0), (0.9, 3), (1.15, 5), (1.6, 0), (2.4, 0)])
    p["front_upper_R"] = {"rot": (0, 0, brace)}
    p["front_upper_L"] = {"rot": (0, 0, -brace)}
    p["front_lower_R"] = {"rot": (-2 * brace, 0, 0)}
    p["front_lower_L"] = {"rot": (-2 * brace, 0, 0)}
    ry = []
    for j in range(6):
        ry.append(k(t, [(0, 0), (0.25, -7), (0.9, -16), (1.02 + j * 0.012, 15), (1.14 + j * 0.012, 25),
                        (1.4 + j * 0.015, 19), (1.8, 7), (2.4, 0)]))
    tail_rot(p, ry=ry)
    return p


def cinder_breath(t):
    p = base()
    charge = k(t, [(0, 0), (0.2, 0), (1.2, 1), (1.95, 1), (2.6, 0)])
    fire = k(t, [(0, 0), (1.15, 0), (1.3, 1), (1.9, 1), (2.2, 0), (2.6, 0)])
    p["body"] = {"pos": (0, 0.7 * charge, k(t, [(0, 0), (0.3, -2), (1.2, -2), (1.35, 2), (1.9, 2), (2.3, 0), (2.6, 0)])),
                 "rot": (1.0 * charge, 0, 0)}
    p["neck"] = {"rot": (18 * charge + 6 * fire, 0, 0)}
    p["head"] = {"rot": (10 * charge + 8 * fire, 0, 0)}
    p["jaw"] = {"rot": (k(t, [(0, 2), (0.3, 4), (1.1, 30), (1.9, 32), (2.2, 4), (2.6, 2)]), 0, 0)}
    p["wing_R"] = {"rot": (0, 0, -2 * charge)}
    p["wing_L"] = {"rot": (0, 0, 2 * charge)}
    p["breath_glow"] = {"scale": 1.0 if 0.5 <= t <= 2.05 else 0.0}
    tail_rot(p, rx=[-1.5 * charge for _ in range(6)])
    return p


def phase_roar(t):
    p = base()
    p["body"] = {"pos": (0, k(t, [(0, 0.8), (0.3, 0.8), (0.75, 3.0), (1.35, 3.0), (1.95, 0.8), (2.4, 0.8)]), 0),
                 "rot": (k(t, [(0, 0), (0.3, 1.0), (0.75, -4), (1.35, -4), (1.95, 0), (2.4, 0)]), 0, 0)}
    p["neck"] = {"rot": (k(t, [(0, 0), (0.3, 8), (0.75, -38), (1.35, -38), (1.95, 0), (2.4, 0)]), 0, 0)}
    p["head"] = {"rot": (k(t, [(0, 0), (0.3, 6), (0.75, -24), (1.35, -24), (1.95, 0), (2.4, 0)]), 0, 0)}
    p["jaw"] = {"rot": (k(t, [(0, 2), (0.3, 4), (0.65, 30), (1.35, 28), (1.8, 4), (2.4, 2)]), 0, 0)}
    flare = k(t, [(0, 0), (0.3, 0), (0.8, 1), (1.4, 1), (2.0, 0), (2.4, 0)])
    p["wing_R"] = {"rot": (0, -6 * flare, -22 * flare)}
    p["wing_L"] = {"rot": (0, 6 * flare, 22 * flare)}
    p["breath_glow"] = {"scale": 1.0 if 0.5 <= t <= 1.55 else 0.0}
    lash = k(t, [(0, 0), (0.75, 5), (1.1, 18), (1.5, -8), (1.95, 0), (2.4, 0)])
    tail_rot(p, ry=[lash * 0.5 for _ in range(6)])
    return p


def death(t):
    p = base()
    drop = k(t, [(0, 0), (0.75, -1.2), (1.8, -1.3), (2.8, -1.3)])
    splay = k(t, [(0, 0), (0.75, 42), (1.8, 44), (2.8, 44)])
    low = k(t, [(0, 0), (0.75, 3), (1.8, 4), (2.8, 4)])
    p["body"] = {"pos": (0, drop, 0), "rot": (0, 0, 0)}
    p["neck"] = {"rot": (k(t, [(0, 0), (0.6, 4), (1.4, 30), (2.0, 32), (2.8, 32)]), 0, 0)}
    p["head"] = {"rot": (k(t, [(0, 0), (0.6, 2), (1.5, 24), (2.0, 26), (2.8, 26)]), 0, 0)}
    p["jaw"] = {"rot": (k(t, [(0, 2), (0.8, 6), (1.7, 14), (2.8, 14)]), 0, 0)}
    p["front_upper_R"] = {"rot": (0, 0, splay)}
    p["front_upper_L"] = {"rot": (0, 0, -splay)}
    p["hind_upper_R"] = {"rot": (0, 0, splay - 4)}
    p["hind_upper_L"] = {"rot": (0, 0, -(splay - 4))}
    for b in ("front_lower_R", "front_lower_L", "hind_lower_R", "hind_lower_L"):
        p[b] = {"rot": (low, 0, 0)}
    sag = k(t, [(0, 0), (0.8, 10), (1.8, 12), (2.8, 12)])
    p["wing_R"] = {"rot": (0, 0, sag)}
    p["wing_L"] = {"rot": (0, 0, -sag)}
    tail_rot(p, rx=[k(t, [(0, 0), (0.9, -2), (1.8, -2.5), (2.8, -2.5)]) for _ in range(6)])
    return p


FUNCS = {
    "idle": idle,
    "walk": walk,
    "bite": bite,
    "tail_sweep": tail_sweep,
    "cinder_breath": cinder_breath,
    "phase_roar": phase_roar,
    "death": death,
}


def poses(name):
    dur, mode = CLIPS[name]
    fn = FUNCS[name]
    n = round(dur * FPS)
    if mode == "loop":
        times = [i / FPS for i in range(n)]
    else:
        times = [min(i / FPS, dur) for i in range(n + 1)]
    return [fn(t) for t in times]
