"""The seven animations. Each entry of CLIPS is (control function, seconds, loops). Times are seconds."""
import math

import model as M
import numpy as np
from motion import bake, keys
from render import rot_matrix

TAU = 2 * math.pi
GX, GY, GZ = M.GRIP
LX, LY, LZ = M.REST_L


def wave(t, seconds, n=1, lag=0.0):
    """A sine that runs n whole times in the clip; `lag` is in turns."""
    return math.sin(TAU * (n * t / seconds - lag))


IDLE = 4.0


def idle(t):
    s = lambda n=1, lag=0.0: wave(t, IDLE, n, lag)
    breath = s(2, 0.1)
    return {"fig_pos": (0.6 * s(1, 0.2), 1.7 * s(1), 0.4 * s(2, 0.3)), "fig_rot": (1.2 * s(1, 0.15), 1.5 * s(1, 0.4), 1.0 * s(1, 0.3)),
            "torso": (1.2 * breath, 1.5 * s(1, 0.55), 0), "head": (3 + 1.8 * s(1, 0.3) - breath, 5.0 * s(1, 0.62), 2.5 * s(1, 0.8)),
            "grip": (GX + 0.5 * s(1, 0.35), GY + 0.9 * s(1, 0.22), GZ + 0.4 * s(1, 0.5)), "staff": (2.0 * s(1, 0.3), 0, 1.6 * s(1, 0.45)),
            "left": (LX + 0.8 * s(1, 0.4), LY + 1.6 * s(1, 0.28), LZ + 0.7 * s(1, 0.1)), "left_rot": (-6 + 5 * s(1, 0.36), 6 * s(1, 0.6), 0),
            "curl": 10 + 14 * s(2, 0.15), "wind": (5 + 4.5 * s(2, 0.0), 4.0 * s(1, 0.1))}


WALK = 2.4


def walk(t):
    """The glide: the body leans in, everything loose streams behind."""
    s = lambda n=1, lag=0.0: wave(t, WALK, n, lag)
    return {"fig_pos": (0.5 * s(1, 0.3), 1.3 * s(1), 0), "fig_rot": (17 + 1.5 * s(1, 0.1), 0, 2.2 * s(1, 0.35)),
            "torso": (5 + 1.2 * s(2, 0.2), 2.5 * s(1, 0.5), 0), "head": (-15 - 1.5 * s(1, 0.2), 2.5 * s(1, 0.7), -1.5 * s(1, 0.4)),
            "grip": (GX + 1, GY + 3 + 0.8 * s(1, 0.25), GZ - 2 + 0.6 * s(1, 0.1)), "staff": (-22 + 2.5 * s(1, 0.3), 0, 5 + 1.5 * s(1, 0.5)),
            "left": (LX + 2 + 0.6 * s(1, 0.3), LY - 8 + 1.2 * s(1, 0.35), LZ - 13 + 0.8 * s(1, 0.2)), "left_rot": (48 + 5 * s(1, 0.4), 12, 0),
            "curl": 14 + 8 * s(2, 0.3), "wind": (34 + 6 * s(2, 0.0), 4.5 * s(1, 0.15))}


# cast_bolt: the crystal lights at 0.4 s, the bolts leave at 1.2 s.
BOLT, BOLT_LIT, BOLT_FIRE, BOLT_OUT = 2.2, 0.4, 1.2, 1.75


def cast_bolt(t):
    k = lambda *table: keys(t, table)
    hum = 0.35 * math.sin(TAU * 9 * t) * k((0.5, 0), (0.8, 1), (1.08, 1), (1.14, 0))  # the staff shivers as it charges
    return {"fig_pos": k((0, (0, 0, 0)), (0.75, (0, 2, -5)), (1.0, (0, 2.4, -5.6)), (1.22, (0, -1, 7)), (1.45, (0, -0.6, 6)), (BOLT, (0, 0, 0))),
            "fig_rot": k((0, (0, 0, 0)), (0.75, (-7, -14, 0)), (1.05, (-8, -16, 0)), (1.22, (13, 10, 0)), (1.45, (10, 8, 0)), (BOLT, (0, 0, 0))),
            "torso": k((0, (0, 0, 0)), (0.7, (-4, -20, 0)), (0.98, (-5, -23, 0)), (1.2, (9, 24, 0)), (1.5, (6, 19, 0)), (BOLT, (0, 0, 0))),
            "head": k((0, (3, 0, 0)), (0.7, (8, 30, 0)), (1.05, (9, 34, 0)), (1.22, (-14, -26, 0)), (1.5, (-10, -20, 0)), (BOLT, (3, 0, 0))),
            "grip": tuple(np.add(k((0, (GX, GY, GZ)), (0.75, (-22, 39, -3)), (0.99, (-22.5, 40, -4)), (1.2, (-14, 42, 20)), (1.45, (-14.5, 41, 18.5)),
                                   (BOLT, (GX, GY, GZ))), (hum, 0, hum))),
            "staff": k((0, (0, 0, 0)), (0.75, (-24, 0, 12)), (0.97, (-28, 0, 14)), (1.2, (56, 0, 3)), (1.45, (50, 0, 3)), (BOLT, (0, 0, 0))),
            "left": k((0, (LX, LY, LZ)), (0.7, (9, 43, 19)), (1.05, (8, 44, 19.5)), (1.25, (21, 36, -4)), (1.5, (20, 35, -2)), (BOLT, (LX, LY, LZ))),
            "left_rot": k((0, (-6, 0, 0)), (0.7, (-55, -10, 0)), (1.05, (-62, -10, 0)), (1.25, (25, 20, 0)), (BOLT, (-6, 0, 0))),
            "curl": k((0, 10), (0.7, -8), (1.05, -12), (1.25, 45), (BOLT, 10)),
            "wind": k((0, (5, 0)), (0.75, (-8, 0)), (1.05, (-6, 0)), (1.3, (24, 0)), (BOLT, (5, 0))),
            "lit": BOLT_LIT <= t < BOLT_OUT}


# cast_summon: the staff is up from 0.7 s; the call lands at 2.2 s.
CALL, CALL_UP, CALL_AT, CALL_OUT = 3.2, 0.7, 2.2, 2.7


def cast_summon(t):
    k = lambda *table: keys(t, table)
    swell = k((0.7, 0), (1.1, 1), (2.0, 1), (2.15, 0))
    sway = lambda hz, lag: swell * math.sin(TAU * (hz * (t - 0.7) - lag))
    up = (-11.0, 60.0, 9.0)
    return {"fig_pos": tuple(np.add(k((0, (0, 0, 0)), (0.3, (0, -2.5, 0)), (0.7, (0, 3, 0)), (2.0, (0, 6, 0)), (2.25, (0, -3, 2)), (2.55, (0, -1.5, 1)), (CALL, (0, 0, 0))),
                                    (0, 0.6 * sway(1.2, 0), 0))),
            "fig_rot": k((0, (0, 0, 0)), (0.3, (7, 0, 0)), (0.75, (-8, 0, 0)), (2.0, (-11, 0, 0)), (2.25, (12, 0, 0)), (2.55, (9, 0, 0)), (CALL, (0, 0, 0))),
            "torso": tuple(np.add(k((0, (0, 0, 0)), (0.3, (6, -8, 0)), (0.75, (-7, 8, 0)), (2.0, (-9, 8, 0)), (2.25, (9, 5, 0)), (CALL, (0, 0, 0))), (0, 2.5 * sway(0.8, 0), 0))),
            "head": tuple(np.add(k((0, (3, 0, 0)), (0.3, (10, 0, 0)), (0.8, (-16, -6, 0)), (2.0, (-20, -6, 0)), (2.25, (6, -4, 0)), (CALL, (3, 0, 0))), (0, 0, 4 * sway(0.8, 0.2)))),
            "grip": tuple(np.add(k((0, (GX, GY, GZ)), (0.3, (-15, 30, 13)), (0.7, up), (2.0, (-11, 61.5, 8)), (2.22, (-11, 47, 16)), (2.55, (-11.5, 46, 15.5)), (CALL, (GX, GY, GZ))),
                                  (0.3 * sway(7, 0), 0, 0.3 * sway(7, 0.25)))),
            "staff": tuple(np.add(k((0, (0, 0, 0)), (0.3, (12, 0, -4)), (0.7, (-4, 0, -2)), (2.0, (-9, 0, -2)), (2.22, (17, 0, -3)), (2.55, (14, 0, -3)), (CALL, (0, 0, 0))),
                                   (1.5 * sway(1.2, 0.1), 0, 3 * sway(0.8, 0.1)))),
            "left": k((0, (LX, LY, LZ)), (0.3, (9, 33, 16)), (CALL_AT + 0.4, (9, 40, 17)), (CALL, (LX, LY, LZ))),
            "left_rot": (-6, 0, 0), "curl": 10, "both": k((0.28, 0), (0.66, 1), (2.6, 1), (3.0, 0)),
            "wind": tuple(np.add(k((0, (5, 0)), (0.7, (0, 0)), (2.0, (14, 0)), (2.3, (-10, 0)), (CALL, (5, 0))), (5 * sway(1.6, 0), 7 * sway(1.1, 0.1)))),
            "lit": CALL_UP <= t < CALL_OUT}


# staff_sweep: wound up at 0.6 s, the star crosses the front between 0.62 and 0.86 s.
SWEEP = 1.8


def staff_sweep(t):
    k = lambda *table: keys(t, table)
    turn = k((0, 0), (0.45, -58), (0.6, -62), (0.74, 18), (0.86, 88), (1.0, 101), (1.2, 98), (1.55, 40), (SWEEP, 0))
    lay = k((0, 0), (0.45, 68), (0.6, 74), (0.74, 100), (0.86, 99), (1.1, 80), (1.5, 28), (SWEEP, 0))
    a = math.radians(turn)
    off, ahead = k((0, 20), (0.6, 16), (0.86, 16), (1.2, 16), (SWEEP, 20)), k((0, 9), (0.6, 13), (0.74, 9), (0.9, 1), (1.2, 0), (SWEEP, 9))
    side, front = np.array((-math.cos(a), 0, math.sin(a))), np.array((math.sin(a), 0, math.cos(a)))
    grip = side * off + front * ahead + (0, k((0, GY), (0.55, 40), (0.74, 37), (0.9, 36), (1.2, 36), (SWEEP, GY)), 0)
    return {"fig_pos": k((0, (0, 0, 0)), (0.55, (2, 1.5, -4)), (0.8, (0, -1, 5)), (1.0, (-1, -1, 5)), (SWEEP, (0, 0, 0))),
            "fig_rot": k((0, (0, 0, 0)), (0.5, (-4, -34, 3)), (0.6, (-4, -37, 3)), (0.86, (11, 26, -5)), (1.02, (9, 34, -5)), (1.25, (6, 28, -3)), (SWEEP, (0, 0, 0))),
            "torso": k((0, (0, 0, 0)), (0.5, (-2, -22, 0)), (0.6, (-2, -25, 0)), (0.82, (8, 22, 0)), (1.0, (7, 30, 0)), (1.25, (5, 24, 0)), (SWEEP, (0, 0, 0))),
            "head": k((0, (3, 0, 0)), (0.55, (4, 50, 0)), (0.82, (-8, -36, 0)), (1.0, (-6, -44, 0)), (1.3, (-3, -32, 0)), (SWEEP, (3, 0, 0))),
            "grip": tuple(grip), "staff": rot_matrix(0, turn, 0) @ rot_matrix(lay, 0, 0),
            "left": k((0, (LX, LY, LZ)), (0.55, (13, 38, 17)), (0.85, (21, 37, -6)), (1.1, (20, 36, -7)), (SWEEP, (LX, LY, LZ))),
            "left_rot": k((0, (-6, 0, 0)), (0.55, (-35, -15, 0)), (0.85, (20, 30, 0)), (SWEEP, (-6, 0, 0))),
            "curl": k((0, 10), (0.55, 30), (0.85, -6), (SWEEP, 10)), "wind": k((0, (5, 0)), (0.6, (0, 0)), (0.9, (16, 0)), (SWEEP, (5, 0)))}


HURT = 0.45


def hurt(t):
    """Played over any other clip, so only the torso and the head are exported (ONLY). The torso barely turns: its arms hold the staff."""
    k = lambda *table: keys(t, table)
    return {"torso": k((0, (0, 0, 0)), (0.08, (-6, 4, 0)), (0.22, (-3, 2, 0)), (HURT, (0, 0, 0))),
            "head": k((0, (0, 0, 0)), (0.07, (-21, 12, 9)), (0.2, (-9, 4, 3)), (0.32, (3, 0, -1)), (HURT, (0, 0, 0)))}


# death: the star goes out by 0.9 s. In game the body falls from its hover at the same time.
DEATH = 2.6


def death(t):
    k = lambda *table: keys(t, table)
    sink = k((0.35, 0), (0.8, 0.16), (1.35, 0.86), (1.55, 0.97), (1.9, 1))
    flat = k((0.5, 0), (1.3, 0.75), (1.75, 1.0))
    tip = k((0.6, 0), (1.45, 0.9), (1.55, 1.0), (1.66, 0.965), (1.78, 1.0))  # the staff drops, bounces once and lies still
    lay = lambda rx, rz: (rx * flat, 0, rz * flat)
    rise = 2.2 * k((0, 0), (0.3, 1), (0.7, 0)) - 23.8 * sink
    stand = 31 * math.cos(math.radians(89 * tip)) + 2.0  # the staff tips over its butt end, so its height comes from its angle
    return {"fig_pos": (0, rise, 0), "fig_rot": (0, 0, 0),
            "torso": k((0, (0, 0, 0)), (0.28, (-13, 6, 0)), (0.8, (4, 3, 0)), (1.45, (63, 4, 4)), (1.7, (68, 5, 5)), (DEATH, (69, 5, 5))),
            "head": k((0, (3, 0, 0)), (0.25, (-30, 8, 6)), (0.75, (-12, 4, 2)), (1.35, (8, 0, 0)), (1.75, (22, -6, 10)), (DEATH, (23, -6, 11))),
            "limp": k((0.55, 0), (0.85, 1)), "right": k((0.55, (-20, 32, 7)), (0.95, (-22, 34, 4)), (1.5, (-17, 26.8, 15)), (1.9, (-18, 26.6, 17))),
            "right_rot": k((0.55, (0, 0, 0)), (1.5, (10, -20, -70))),
            "grip": (GX - 3.5 * tip, stand - rise * min(1, max(0, (t - 0.35) / 0.35)), GZ + 2 * tip), "staff": rot_matrix(0, -24 * tip, 0) @ rot_matrix(89 * tip, 0, 0),
            "left": k((0, (LX, LY, LZ)), (0.28, (23, 42, 4)), (0.9, (21, 36, 5)), (1.5, (17, 26.6, 15)), (1.9, (18, 26.2, 17))),
            "lying": k((0.9, 0), (1.55, 1)), "left_rot": k((0, (-6, 0, 0)), (0.28, (-50, 20, 0)), (1.5, (6, 25, 0))), "curl": k((0, 10), (0.28, -15), (1.5, 25), (2.1, 6)),
            "star": k((0.1, 1), (0.22, 0.55), (0.34, 0.9), (0.5, 0.4), (0.62, 0.65), (0.9, 0.0)),
            "cloth": {"robe_one": lay(80, 0), "robe_two": lay(86, 0), "robe_three": lay(89, 0), "panel_front": lay(-81, 0), "panel_back": lay(72, 0),
                      "panel_right": lay(0, -70), "panel_left": lay(0, 70)} if flat > 0 else {}}


CLIPS = {"idle": (idle, IDLE, "loop"), "walk": (walk, WALK, "loop"), "cast_bolt": (cast_bolt, BOLT, "once"), "cast_summon": (cast_summon, CALL, "once"),
         "staff_sweep": (staff_sweep, SWEEP, "once"), "hurt": (hurt, HURT, "once"), "death": (death, DEATH, "hold")}
ONLY = {"hurt": ("torso", "head")}
_baked = {}


def poses(name):
    if name not in _baked:
        fn, seconds, mode = CLIPS[name]
        _baked[name] = bake(fn, seconds, mode == "loop")
    return _baked[name]
