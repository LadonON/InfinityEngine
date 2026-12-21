"""mobtool stride: the walk-speed at which a walk cycle's feet don't slide.

While a foot is planted it should stay put on the ground, so the body must move forward as fast as the
animation moves the planted foot backward. That speed, in blocks per second, is the mob's `walk-speed`.
Vaelen's planted foot moves 1.1 px every 0.05 s, which is 1.375 b/s; the hound measured 1.07 b/s and
walked 1.07 b/s in game (milestone 7 reuse test).
"""
from __future__ import annotations

import math
import statistics

from . import curves
from .model import Bone, Model

STEP = 0.01          # seconds between samples
PLANTED = 0.6        # px: a foot within this of its lowest point is on the ground
GROUND = 1.0         # px: a foot bone's cubes reach this close to the model's lowest point
PX_PER_BLOCK = 16


def _rotate(p: list[float], degrees: list[float]) -> list[float]:
    """Blockbench's bone rotation: X, then Y, then Z."""
    x, y, z = p
    rx, ry, rz = (math.radians(d) for d in degrees)
    y, z = y * math.cos(rx) - z * math.sin(rx), y * math.sin(rx) + z * math.cos(rx)
    x, z = x * math.cos(ry) + z * math.sin(ry), -x * math.sin(ry) + z * math.cos(ry)
    x, y = x * math.cos(rz) - y * math.sin(rz), x * math.sin(rz) + y * math.cos(rz)
    return [x, y, z]


def _channels(animation) -> dict[tuple[str, str], list]:
    return {(an.uuid, name): an.channel(name) for an in animation.animators if an.type == "bone"
            for name in ("rotation", "position")}


def _value(channels, uuid: str, name: str, t: float) -> list[float]:
    keys = channels.get((uuid, name))
    return (curves.sample(keys, t) if keys else None) or [0.0, 0.0, 0.0]


def position(bone: Bone, channels, t: float) -> list[float]:
    """Where the bone's pivot is at time t, in model pixels."""
    p = list(bone.origin)
    b: Bone | None = bone
    while b is not None:
        rest = b.rotation
        turn = _value(channels, b.uuid, "rotation", t)
        move = _value(channels, b.uuid, "position", t)
        local = [p[i] - b.origin[i] for i in range(3)]
        rotated = _rotate(local, [rest[i] + turn[i] for i in range(3)])
        p = [rotated[i] + b.origin[i] + move[i] for i in range(3)]
        b = b.parent
    return p


def feet(model: Model) -> list[Bone]:
    """Bones with no children whose cubes reach the model's lowest point."""
    cubes = [c for c in model.cubes if c.bone is not None]
    if not cubes:
        return []
    floor = min(min(c.from_[1], c.to[1]) - c.inflate for c in cubes)
    return [b for b in model.bones if not b.children and b.cubes
            and min(min(c.from_[1], c.to[1]) - c.inflate for c in b.cubes) <= floor + GROUND]


def _planted_run(samples: list[tuple[float, list[float]]]) -> tuple[float, float, float] | None:
    """The longest stretch with the foot on the ground, how far it moves along the ground, and when it lands.

    The cycle loops, so a stretch that runs past the end carries on from the start.
    Returns (seconds, px, landing time) or None. The landing time is where a footstep sound goes.
    """
    n = len(samples) - 1  # the last sample is the first one again
    points = [p for _, p in samples[:n]]
    low = min(p[1] for p in points)
    down = [p[1] <= low + PLANTED for p in points]
    if all(down):
        return None  # never lifts: not a foot
    start = down.index(False)  # count from a lifted sample, so no stretch is split at the loop point
    best = None
    length, moved, landed = 0, 0.0, 0
    for i in range(1, n + 1):
        here, before = (start + i) % n, (start + i - 1) % n
        if down[here]:
            if length:
                a, b = points[before], points[here]
                moved += math.hypot(b[0] - a[0], b[2] - a[2])
            else:
                landed = here
            length += 1
        elif length:
            seconds = (length - 1) * STEP
            if seconds > 0 and (best is None or seconds > best[0]):
                best = (seconds, moved, landed * STEP)
            length, moved = 0, 0.0
    return best


def stride(model: Model, animation: str = "walk", names: list[str] | None = None) -> dict:
    anim = next((a for a in model.animations if a.name == animation), None)
    if anim is None:
        return {"file": model.path.name, "animation": animation, "error": "no animation called " + animation}
    channels = _channels(anim)
    bones = [b for b in model.bones if b.name in names] if names else feet(model)
    steps = int(round(anim.length / STEP))
    rows = []
    for bone in bones:
        samples = [(i * STEP, position(bone, channels, i * STEP)) for i in range(steps + 1)]
        run = _planted_run(samples)
        row = {"bone": bone.path}
        if run is None:
            row["planted"] = None
        else:
            seconds, px, lands = run
            row.update({"planted_seconds": round(seconds, 2), "moved_px": round(px, 2),
                        "blocks_per_second": round(px / PX_PER_BLOCK / seconds, 3), "lands_at": round(lands, 2)})
        rows.append(row)
    speeds = [r["blocks_per_second"] for r in rows if r.get("blocks_per_second")]
    return {
        "file": model.path.name,
        "animation": animation,
        "length": anim.length,
        "feet": rows,
        "walk_speed": round(statistics.median(speeds), 2) if speeds else None,
    }


def summary(report: dict) -> list[str]:
    if "error" in report:
        return [f"{report['file']}: {report['error']}"]
    lines = [f"{report['file']}  {report['animation']} ({report['length']}s)"]
    if not report["feet"]:
        lines.append("  no feet found: name them with --bones")
    for r in report["feet"]:
        if r.get("blocks_per_second") is None:
            lines.append(f"  {r['bone']:<40} never lifts")
        else:
            lines.append(f"  {r['bone']:<40} lands {r['lands_at']:>5}s  planted {r['planted_seconds']:>5}s"
                         f"  moves {r['moved_px']:>6} px  {r['blocks_per_second']} b/s")
    if report["walk_speed"] is not None:
        lines.append(f"  walk-speed: {report['walk_speed']}  (median of the feet)")
    return lines
