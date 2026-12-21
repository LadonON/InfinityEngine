"""Turns a few body controls into a full pose: both arms by IK, the staff rigid in the right hand, cloth on springs.

A control frame is a dict (all optional), in the figure's own space at rest, units and degrees:
  fig_pos, fig_rot, torso, head          rotations about x (forward), y (toward its left), z
  grip, staff                            where the right hand holds the staff, and the staff's rotation (angles or matrix)
  left, left_rot, curl                   the left wrist, its rotation, and how far its fingers close
  both                                   0 to 1: the left hand on the staff, 14 units under the right
  wind                                   (pitch, roll) the cloth streams toward, in world degrees
  limp                                   0 to 1: the right hand has let go of the staff and lies at `right`
  lying                                  0 to 1: the cuffs lie flat behind the wrists instead of hanging
  star                                   scale of the dim star
"""
import math

import model as M
import numpy as np
from render import rot_matrix

FPS = 50
I3 = np.eye(3)


def mat(r):
    return r if isinstance(r, np.ndarray) and r.shape == (3, 3) else rot_matrix(*r)


def slerp(A, B, u):
    """Rotation a share `u` of the way from A to B."""
    D = A.T @ B
    ang = math.acos(np.clip((np.trace(D) - 1) / 2, -1, 1))
    if ang < 1e-6 or u <= 0:
        return A
    ax = np.array((D[2, 1] - D[1, 2], D[0, 2] - D[2, 0], D[1, 0] - D[0, 1])) / (2 * math.sin(ang))
    K = np.array(((0, -ax[2], ax[1]), (ax[2], 0, -ax[0]), (-ax[1], ax[0], 0)))
    a = ang * u
    return A @ (I3 + math.sin(a) * K + (1 - math.cos(a)) * K @ K)


REST_C = {"fig_pos": (0, 0, 0), "fig_rot": (0, 0, 0), "torso": (0, 0, 0), "head": (0, 0, 0), "grip": tuple(M.GRIP),
          "staff": (0, 0, 0), "left": tuple(M.REST_L), "left_rot": (0, 0, 0), "curl": 0.0, "both": 0.0,
          "wind": (0, 0), "limp": 0.0, "right": tuple(M.WRIST_R), "right_rot": (0, 0, 0), "star": 1.0, "lying": 0.0, "lit": False}


def keys(t, table):
    """A smooth curve through [(time, value), ...] that never overshoots a key. Values are numbers or tuples."""
    ts = np.array([k[0] for k in table], float)
    vs = np.array([np.atleast_1d(k[1]) for k in table], float)
    if t <= ts[0]:
        v = vs[0]
    elif t >= ts[-1]:
        v = vs[-1]
    else:
        d = np.diff(vs, axis=0) / np.diff(ts)[:, None]
        m = np.zeros_like(vs)
        for i in range(1, len(ts) - 1):
            same = d[i - 1] * d[i] > 0
            h0, h1 = ts[i] - ts[i - 1], ts[i + 1] - ts[i]
            w1, w2 = 2 * h1 + h0, h1 + 2 * h0
            with np.errstate(divide="ignore", invalid="ignore"):
                m[i] = np.where(same, (w1 + w2) / (w1 / d[i - 1] + w2 / d[i]), 0)
        i = int(np.searchsorted(ts, t, side="right")) - 1
        h = ts[i + 1] - ts[i]
        u = (t - ts[i]) / h
        v = ((2 * u ** 3 - 3 * u ** 2 + 1) * vs[i] + (u ** 3 - 2 * u ** 2 + u) * h * m[i]
             + (-2 * u ** 3 + 3 * u ** 2) * vs[i + 1] + (u ** 3 - u ** 2) * h * m[i + 1])
    return float(v[0]) if len(v) == 1 else tuple(float(a) for a in v)


# ---------------------------------------------------------------- cloth on springs

# bone: (parent whose tilt it inherits, share of that tilt it follows, share of the wind, Hz, damping, pull from speed)
CLOTH = {
    "robe_one": ("figure", 0.55, 0.45, 1.7, 0.45, 0.5), "robe_two": ("robe_one", 0.5, 0.8, 1.3, 0.38, 0.9),
    "robe_three": ("robe_two", 0.5, 1.1, 1.1, 0.34, 1.3),
    "panel_front": ("robe_one", 0.4, 0.5, 1.2, 0.36, 0.9), "panel_back": ("robe_one", 0.4, 1.0, 1.1, 0.34, 1.2),
    "panel_right": ("robe_one", 0.4, 0.8, 1.25, 0.36, 1.0), "panel_left": ("robe_one", 0.4, 0.8, 1.15, 0.36, 1.0),
}


def tilt(R):
    """How far the bone's `down` leans: pitch (toward -z is positive) and roll (toward +x is positive)."""
    d = R @ np.array((0, -1.0, 0))
    return np.degrees((math.atan2(-d[2], -d[1]), math.atan2(d[0], -d[1])))


def drape_targets(c):
    return np.asarray(c["wind"], float)


def cloth(frames, loop):
    """World pitch and roll for every cloth bone in every frame."""
    n, dt = len(frames), 1 / FPS
    F = [mat(c["fig_rot"]) for c in frames]
    pos = np.array([c["fig_pos"] for c in frames], float)
    step = (np.roll(pos, -1, 0) - np.roll(pos, 1, 0)) / (2 * dt) if loop else np.gradient(pos, dt, axis=0)
    yaw = np.unwrap(np.radians([math.degrees(math.atan2(R[0, 2], R[2, 2])) for R in F]))
    turn = np.degrees((np.roll(yaw, -1) - np.roll(yaw, 1)) / (2 * dt) if loop else np.gradient(yaw, dt))
    out = {}
    body = np.array([tilt(R) for R in F])
    laps = 6 if loop else 1
    for b, (parent, follow, wind, hz, damp, drag) in CLOTH.items():
        lead = body if parent == "figure" else out[parent]
        tgt = np.array([follow * lead[i] + wind * drape_targets(frames[i]) for i in range(n)])
        # Moving forward (+z) leaves the cloth behind (pitch +), moving to +x leaves it at -x (roll -).
        tgt[:, 0] += drag * 0.22 * step[:, 2]
        tgt[:, 1] -= drag * 0.22 * step[:, 0] + drag * 0.02 * turn
        tgt[:, 0] += drag * 0.10 * np.abs(step[:, 1])
        w = 2 * math.pi * hz
        q, v = tgt[0].copy(), np.zeros(2)
        track = np.zeros((n, 2))
        for lap in range(laps):
            for i in range(n):
                for _ in range(4):
                    v += (w * w * (tgt[i] - q) - 2 * damp * w * v) * dt / 4
                    q = q + v * dt / 4
                track[i] = q
        out[b] = np.clip(track, -75, 75)
    return out


# ---------------------------------------------------------------- the solver


def inv(T):
    return T[0].T, -T[0].T @ T[1]


def mul(A, B):
    return A[0] @ B[0], A[0] @ B[1] + A[1]


def about(R, pivot, to):
    """The transform that turns by R and takes `pivot` to `to`."""
    return R, np.asarray(to, float) - R @ np.asarray(pivot, float)


def arm(side, T, wrist, hand, out, gaps, lying=0.0):
    """Two-bone IK in figure space. The hand keeps the rotation `hand`, whatever the forearm does."""
    S, E, W, pole = ((M.SHOULDER_R, M.ELBOW_R, M.WRIST_R, M.ELBOW_R_POLE) if side == "right" else
                     (M.SHOULDER_L, M.ELBOW_L, M.REST_L, M.ELBOW_L_POLE))
    s = T[0] @ S + T[1]
    e = M.two_bone(s, wrist, T[0] @ np.asarray(pole, float))
    d = e - s
    reach = np.linalg.norm(wrist - s)
    gaps[side] = max(0.0, reach - (2 * M.ARM - 0.05))
    end = e + (wrist - e) / np.linalg.norm(wrist - e) * M.ARM
    Ru = M.basis(d, end - e) @ M.basis(E - S, W - E).T
    Rf = M.basis(end - e, d) @ M.basis(W - E, E - S).T
    U, F = about(Ru, S, s), about(Rf, E, e)
    out[f"upper_{side}"], out[f"fore_{side}"] = U, F
    out[f"hand_{side}"] = about(hand, W, wrist)
    # The cuff's cloth hangs straight down whatever the sleeve does.
    drop = np.array(M.BONES[f"drape_{side}"][1])
    f = Rf @ (0, 0, 1.0)
    yaw = math.atan2((Rf @ (W - E))[0], (Rf @ (W - E))[2]) - math.atan2((W - E)[0], (W - E)[2])
    out[f"drape_{side}"] = about(rot_matrix(0, math.degrees(yaw), 0) @ rot_matrix(84 * lying, 0, 0), drop, Rf @ drop + F[1])


LEFT_ON_STAFF = np.array(((0, -1, 0), (1, 0, 0), (0, 0, 1.0)))  # Rz(90): palm toward the shaft


def solve(c, tilts=None):
    """One control frame to a pose of local bone rotations and offsets, as model.world() reads it."""
    c = {**REST_C, **c}
    gaps, P = {}, {b: np.asarray(v[1], float) for b, v in M.BONES.items()}
    fig = mat(c["fig_rot"])
    G = {"torso": about(mat(c["torso"]), P["torso"], P["torso"])}  # every transform in G is in figure space
    G["head"] = mul(G["torso"], about(mat(c["head"]), P["head"], P["head"]))
    Rs = mat(c["staff"])
    G["staff"] = about(Rs, M.GRIP, c["grip"])
    held = mul(G["staff"], (I3, np.zeros(3)))
    wrist = held[0] @ M.WRIST_R + held[1]
    k = c["limp"]
    Rh = slerp(Rs, mat(c["right_rot"]), k)
    arm("right", G["torso"], wrist * (1 - k) + np.asarray(c["right"], float) * k, Rh, G, gaps, c["lying"])
    k = c["both"]
    on = G["staff"][0] @ (M.GRIP + (2.2, -14.0, -3.5)) + G["staff"][1]
    arm("left", G["torso"], np.asarray(c["left"], float) * (1 - k) + on * k, slerp(mat(c["left_rot"]), Rs @ LEFT_ON_STAFF, k), G, gaps, c["lying"])
    hand = G["hand_left"]
    curl = c["curl"] * (1 - k) + 55 * k
    G["fingers_left"] = mul(hand, about(rot_matrix(-curl, 0, 0), P["fingers_left"], P["fingers_left"]))
    for b in CLOTH:  # cloth angles are in the world: take the figure's own turn out
        parent = M.BONES[b][0]
        want = c.get("cloth", {}).get(b)
        if want is None:
            q = tilts[b] if tilts else tilt(fig)
            yaw = rot_matrix(0, math.degrees(math.atan2(fig[0, 2], fig[2, 2])), 0)
            want = fig.T @ (rot_matrix(q[0], 0, 0) @ rot_matrix(0, 0, q[1]) @ yaw)
        else:
            want = mat(want)
        Tp = G[parent] if parent != "figure" else (I3, np.zeros(3))
        G[b] = about(want, P[b], Tp[0] @ P[b] + Tp[1])
    pose = {"figure": {"pos": tuple(map(float, c["fig_pos"])), "rot": fig}}
    for b, T in G.items():
        parent = M.BONES[b][0]
        R, t = T if parent == "figure" else mul(inv(G[parent]), T)
        pose[b] = {"rot": R, "pos": tuple(map(float, R @ P[b] + t - P[b]))}
    if c["star"] != 1:
        pose["star_dim"] = {"scale": c["star"]}
    pose["lit"] = c["lit"]
    pose["gaps"] = gaps
    return pose


def bake(control, seconds, loop):
    """`control(t)` sampled at 50 fps and solved. A loop leaves out its last frame, which is its first."""
    n = round(seconds * FPS)
    frames = [{**REST_C, **control(i / FPS)} for i in range(n if loop else n + 1)]
    q = cloth(frames, loop)
    return [solve(c, {b: v[i] for b, v in q.items()}) for i, c in enumerate(frames)]
