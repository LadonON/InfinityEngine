"""Hitbox bones: the box BetterModel gives one, and `build`'s cube that makes it cover the whole bone.

A bone tagged b_ or ob_, or called `hitbox`, gets a hitbox that follows it. BetterModel sizes it from one
cube only, the bone's longest by diagonal, textured or not, without that cube's rotation. The box never
turns with the mob, and the box a player clicks is square: its sides are the average of width and depth.
See modules/mobs/research/BetterModel 3.8.0 Hitboxes.md.
"""
from __future__ import annotations

import math
import uuid
from itertools import product

from .stride_cmd import PX_PER_BLOCK, _rotate

FIT_CUBE = "hitbox_fit"
HITBOX_TAGS = ("b", "ob")


def is_hitbox(tags: list[str], name: str) -> bool:
    return name == "hitbox" or any(t in HITBOX_TAGS for t in tags)


def _turn(p: list[float], origin: list[float], rotation: list[float]) -> list[float]:
    turned = _rotate([p[i] - origin[i] for i in range(3)], rotation)
    return [turned[i] + origin[i] for i in range(3)]


def corners(from_, to, inflate: float, origin, rotation) -> list[list[float]]:
    """A cube's corners in its bone's space, with its own rotation applied."""
    lo = [min(a, b) - inflate for a, b in zip(from_, to)]
    hi = [max(a, b) + inflate for a, b in zip(from_, to)]
    return [_turn(list(p), origin, rotation) for p in product(*zip(lo, hi))]


def bounds(points: list[list[float]]) -> tuple[list[float], list[float]]:
    return [min(p[i] for p in points) for i in range(3)], [max(p[i] for p in points) for i in range(3)]


def to_model(points: list[list[float]], chain: list[tuple[list[float], list[float]]]) -> list[list[float]]:
    """Points at rest in model space. `chain` is (pivot, rest rotation) from the bone up to its root."""
    for origin, rotation in chain:
        points = [_turn(p, origin, rotation) for p in points]
    return points


def chain_of(bone) -> list[tuple[list[float], list[float]]]:
    chain = []
    while bone is not None:
        chain.append((bone.origin, bone.rotation))
        bone = bone.parent
    return chain


def box(bone) -> list[float] | None:
    """Width, height and depth in blocks of the hitbox BetterModel gives this bone, or None without cubes."""
    cubes = [c for c in bone.cubes if c.type == "cube"]
    if not cubes:
        return None
    longest = max(cubes, key=lambda c: math.hypot(*c.size))
    return [v / PX_PER_BLOCK for v in longest.size]


def extent(bone) -> list[float] | None:
    """Width, height and depth in blocks that the bone's drawn cubes fill at rest."""
    points = [p for c in bone.cubes if c.type == "cube" and any(f.texture is not None for f in c.faces.values())
              for p in corners(c.from_, c.to, c.inflate, c.origin, c.rotation)]
    if not points:
        return None
    lo, hi = bounds(to_model(points, chain_of(bone)))
    return [(h - l) / PX_PER_BLOCK for l, h in zip(lo, hi)]


def fit(tree, names: list[str]) -> list[str]:
    """Tag the named bones as hitboxes and give each an undrawn cube the size of all its cubes together."""
    changes = []
    elements = {e["uuid"]: e for e in tree.raw.get("elements") or []}
    by_name = {tree.name(u).lower(): u for u in tree.bones()}
    for name in names:
        bone = by_name.get(name.lower())
        if bone is None:
            raise ValueError(f"hitboxes: no bone called {name}")
        points = []
        for cube_id in tree.cubes(bone):
            e = elements.get(cube_id)
            if e is not None and e.get("type", "cube") == "cube":
                points += corners([float(v) for v in e["from"]], [float(v) for v in e["to"]],
                                  float(e.get("inflate") or 0), [float(v) for v in e.get("origin") or (0, 0, 0)],
                                  [float(v) for v in e.get("rotation") or (0, 0, 0)])
        if not points:
            raise ValueError(f"hitboxes: bone {name} has no cubes, so there is nothing to size its box from")
        chain, at = [], bone
        while at is not None:
            data = tree.data(at)
            chain.append(([float(v) for v in data.get("origin") or (0, 0, 0)],
                          [float(v) for v in data.get("rotation") or (0, 0, 0)]))
            at = tree.parent.get(at)
        # The box follows the bone's centre but not its rotation: centre it in the bone, size it in the model.
        lo, hi = bounds(points)
        low, high = bounds(to_model(points, chain))
        half = [(h - l) / 2 for l, h in zip(low, high)]
        centre = [(l + h) / 2 for l, h in zip(lo, hi)]
        cube = {
            "uuid": str(uuid.uuid5(uuid.NAMESPACE_OID, f"{FIT_CUBE}:{bone}")),
            "name": FIT_CUBE, "type": "cube",
            "from": [round(c - h, 4) for c, h in zip(centre, half)],
            "to": [round(c + h, 4) for c, h in zip(centre, half)],
            "origin": centre, "rotation": [0, 0, 0],
            "faces": {f: {"uv": [0, 0, 0, 0], "texture": None} for f in ("north", "east", "south", "west", "up", "down")},
        }
        tree.raw.setdefault("elements", []).append(cube)
        tree.nodes[bone].setdefault("children", []).append(cube["uuid"])
        tree.parent[cube["uuid"]] = bone
        rename(tree, bone, "b_" + tree.name(bone))
        size = " x ".join(f"{2 * h / PX_PER_BLOCK:.2f}" for h in half)
        changes.append(f"{name}: hitbox {size} blocks")
    return changes


def rename(tree, bone: str, new: str):
    tree.data(bone)["name"] = new
    if "name" in tree.nodes[bone]:
        tree.nodes[bone]["name"] = new
    for anim in tree.raw.get("animations") or []:
        animator = (anim.get("animators") or {}).get(bone)
        if animator:
            animator["name"] = new
