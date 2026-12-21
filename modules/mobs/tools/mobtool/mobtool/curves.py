"""Sample keyframe channels the way a once-per-tick player would see them."""
from __future__ import annotations

import math

from .model import Keyframe

TICK = 0.05  # seconds; BetterModel samples once per server tick


def _numbers(values: list[float | str]) -> list[float] | None:
    if any(isinstance(v, str) for v in values):
        return None  # molang: can't be sampled offline
    return [float(v) for v in values]


def sample(keys: list[Keyframe], t: float) -> list[float] | None:
    """Value of a sorted channel at time t. Catmull-Rom is treated as linear.

    A keyframe with two data points has a value before (first) and after (second) it.
    Returns None when a key involved uses molang.
    """
    if not keys:
        return None
    if t <= keys[0].time:
        return _numbers(keys[0].values[0])
    for a, b in zip(keys, keys[1:]):
        if a.time <= t < b.time:
            start = _numbers(a.values[-1])
            if a.interpolation == "step" or b.time == a.time:
                return start
            end = _numbers(b.values[0])
            if start is None or end is None:
                return None
            f = (t - a.time) / (b.time - a.time)
            return [s + (e - s) * f for s, e in zip(start, end)]
    return _numbers(keys[-1].values[-1])


def tick_times(length: float) -> list[float]:
    count = int(math.floor(length / TICK + 1e-9))
    return [round(i * TICK, 6) for i in range(count + 1)]


def max_tick_delta(keys: list[Keyframe], length: float) -> tuple[float, float]:
    """Largest change on any one axis between two consecutive ticks, and when it starts."""
    worst, at = 0.0, 0.0
    prev = None
    for t in tick_times(length):
        value = sample(keys, t)
        if value is not None and prev is not None:
            delta = max(abs(v - p) for v, p in zip(value, prev))
            if delta > worst:
                worst, at = delta, t - TICK
        prev = value
    return worst, at


def max_abs(keys: list[Keyframe]) -> float:
    best = 0.0
    for k in keys:
        for point in k.values:
            for v in point:
                if not isinstance(v, str):
                    best = max(best, abs(v))
    return best


def round_tick(seconds: float) -> int:
    """BetterModel rounds key times and lengths to the nearest tick, halves up [source]."""
    return math.floor(seconds / TICK + 0.5 + 1e-9)


def redundant_keys(keys: list[Keyframe], tolerance: float = 1e-6) -> int:
    """Keys that change nothing: linear keys lying exactly on the line between neighbours.

    This is only the lossless lower bound; build thins further within a tolerance.
    """
    count = 0
    for a, b, c in zip(keys, keys[1:], keys[2:]):
        if "step" in (a.interpolation, b.interpolation) or len(b.values) != 1:
            continue
        va, vb, vc = _numbers(a.values[-1]), _numbers(b.values[0]), _numbers(c.values[0])
        if va is None or vb is None or vc is None or c.time == a.time:
            continue
        f = (b.time - a.time) / (c.time - a.time)
        if all(abs(x + (z - x) * f - y) <= tolerance for x, y, z in zip(va, vb, vc)):
            count += 1
    return count
