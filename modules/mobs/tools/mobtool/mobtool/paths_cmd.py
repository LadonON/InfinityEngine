"""Bone paths: where each bone that mob.yml names is, through every animation, worked out ahead of time.

BetterModel's own bone position (RenderedBone.worldPosition) goes wrong when a bone turns fast: through
Vaelen's overhand_toll slam it put the staff's bell 8 blocks under the floor while the client drew it
on the floor (logged frame by frame, 2026-12-18). The keyframe maths here matched the client. So sync
writes these paths and Infinity Engine reads positions from them.

Positions are in blocks, in the model's frame (Blockbench: y up, the model faces -z), sampled
SAMPLES_PER_TICK times a tick. The plugin turns them to the mob's facing.

A bone whose path can't be worked out here (molang, Catmull-Rom or Bezier keys, global rotation,
quaternion interpolation, anywhere up its parent chain) gets no path; the plugin then falls back to
BetterModel's position, and lint says so.
"""
from __future__ import annotations

import hashlib
import json
import re
from pathlib import Path

from . import stride_cmd
from .model import Bone, Model
from .tags import split_tags

SAMPLES_PER_TICK = 4
TICKS_PER_SECOND = 20
PX_PER_BLOCK = 16
FORMAT = 1
BONE_KEY = re.compile(r"\bbone:\s*['\"]?([A-Za-z0-9_.-]+)")
EXACT = {"linear", "step"}


def bones_in(mob_yml: str) -> set[str]:
    """Every bone a mob.yml names, lower case, ignoring comments."""
    names = set()
    for line in mob_yml.splitlines():
        code = line.split("#", 1)[0]
        names.update(m.group(1).lower() for m in BONE_KEY.finditer(code))
    return names


def why_not(bone: Bone, animation) -> str | None:
    """Why this bone's path in this animation can't be worked out exactly, or None if it can."""
    animators = {an.uuid: an for an in animation.animators if an.type == "bone"}
    b: Bone | None = bone
    while b is not None:
        an = animators.get(b.uuid)
        if an is not None:
            if an.rotation_global:
                return f"{b.name} uses global rotation"
            if an.quaternion_interpolation:
                return f"{b.name} uses quaternion interpolation"
            for key in an.keyframes:
                if key.channel not in ("rotation", "position"):
                    continue
                if key.interpolation not in EXACT:
                    return f"{b.name} has {key.interpolation} keys"
                if any(isinstance(v, str) for point in key.values for v in point):
                    return f"{b.name} has molang keys"
        b = b.parent
    return None


def bake(model: Model, bones: set[str]) -> dict:
    """Paths for the named bones this model has, in every animation."""
    # mob.yml names bones without BetterModel's tags
    by_name = {split_tags(b.name)[1]: b for b in model.bones}
    found = sorted(n for n in bones if n in by_name)
    animations = {}
    skipped = []
    for animation in model.animations:
        channels = stride_cmd._channels(animation)
        samples = round(animation.length * TICKS_PER_SECOND) * SAMPLES_PER_TICK + 1
        paths = {}
        for name in found:
            reason = why_not(by_name[name], animation)
            if reason:
                skipped.append(f"{animation.name}: {reason}")
                continue
            path = []
            for i in range(samples):
                t = i / (TICKS_PER_SECOND * SAMPLES_PER_TICK)
                p = stride_cmd.position(by_name[name], channels, t)
                path.extend(round(v / PX_PER_BLOCK, 3) for v in p)
            paths[name] = path
        if paths:
            animations[animation.name] = paths
    return {"format": FORMAT, "samples-per-tick": SAMPLES_PER_TICK, "source": _digest(model.path),
            "animations": animations, "skipped": skipped}


def _digest(path: Path) -> str:
    return hashlib.sha1(path.read_bytes()).hexdigest()


def write(models: list[Model], bones: set[str], target: Path) -> dict:
    """Bake every model into target/<model>.json and delete paths for models that are gone."""
    target.mkdir(parents=True, exist_ok=True)
    written, skipped = [], []
    names = set()
    for model in models:
        baked = bake(model, bones)
        skipped.extend(f"{model.path.stem} {s}" for s in baked.pop("skipped"))
        if not baked["animations"]:
            continue
        names.add(model.path.stem + ".json")
        (target / (model.path.stem + ".json")).write_text(json.dumps(baked, separators=(",", ":")),
                                                         encoding="utf-8")
        written.append(model.path.stem)
    for stale in target.glob("*.json"):
        if stale.name not in names:
            stale.unlink()
    return {"paths": written, "skipped": skipped}
