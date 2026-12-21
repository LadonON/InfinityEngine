"""mobtool inspect: what is in a .bbmodel."""
from __future__ import annotations

from collections import Counter

from . import curves, hitboxes
from .model import Bone, Model
from .tags import split_tags


def _depth(bone, level=1) -> int:
    return max([level] + [_depth(c, level + 1) for c in bone.children])


def _tree(bone: Bone, level: int = 0) -> list[dict]:
    rows = [{"bone": bone.name, "depth": level, "pivot": [round(v, 2) for v in bone.origin], "cubes": len(bone.cubes)}]
    for child in bone.children:
        rows += _tree(child, level + 1)
    return rows


def _bounds(cubes) -> tuple[list[float], list[float]] | None:
    if not cubes:
        return None
    lo = [min(min(c.from_[i], c.to[i]) - c.inflate for c in cubes) for i in range(3)]
    hi = [max(max(c.from_[i], c.to[i]) + c.inflate for c in cubes) for i in range(3)]
    return lo, hi


def _animation(model: Model, anim) -> dict:
    channels: Counter = Counter()
    interpolations: Counter = Counter()
    bones = set()
    effect_keys = 0
    max_rotation = 0.0
    fastest = {"degrees": 0.0, "bone": None, "at": 0.0}
    last_key = 0.0
    for an in anim.animators:
        if an.type != "bone":
            effect_keys += len(an.keyframes)
            continue
        if an.keyframes:
            bones.add(an.uuid)
        for k in an.keyframes:
            channels[k.channel] += 1
            interpolations[k.interpolation] += 1
            last_key = max(last_key, k.time)
        rot = an.channel("rotation")
        max_rotation = max(max_rotation, curves.max_abs(rot))
        delta, at = curves.max_tick_delta(rot, anim.length)
        if delta > fastest["degrees"]:
            bone = model.bone(an.uuid)
            fastest = {"degrees": round(delta, 2), "bone": bone.name if bone else an.name, "at": round(at, 2)}
    return {
        "name": anim.name,
        "loop": anim.loop,
        "length": anim.length,
        "last_key": round(last_key, 4),
        "animated_bones": len(bones),
        "keys": sum(channels.values()),
        "keys_by_channel": dict(sorted(channels.items())),
        "interpolation": dict(sorted(interpolations.items())),
        "effect_keys": effect_keys,
        "max_abs_rotation": round(max_rotation, 2),
        "fastest_rotation_per_tick": fastest,
    }


def inspect(model: Model) -> dict:
    largest_cube = max(model.cubes, key=lambda c: max(c.size), default=None)
    bone_spans = []
    for bone in model.bones:
        b = _bounds(bone.cubes)
        if b:
            span = max(hi - lo for lo, hi in zip(*b))
            bone_spans.append((span, bone))
    bone_spans.sort(key=lambda s: (-s[0], s[1].path))
    whole = _bounds(model.cubes)
    animations = [_animation(model, a) for a in model.animations]

    return {
        "file": model.path.name,
        "format_version": model.format_version,
        "model_format": model.model_format,
        "resolution": list(model.resolution),
        "counts": {
            "bones": len(model.bones),
            "bones_with_cubes": sum(1 for b in model.bones if b.cubes),
            "cubes": len(model.cubes),
            "cubes_outside_bones": len(model.loose_cubes),
            "element_types": dict(Counter(c.type for c in model.cubes)),
            "bone_tree_depth": max((_depth(r) for r in model.roots), default=0),
            "textures": len(model.textures),
            "animations": len(model.animations),
            "keys": sum(a["keys"] for a in animations),
        },
        "textures": [{
            "index": t.index, "name": t.name, "size": [t.width, t.height],
            "uv_size": [t.uv_width, t.uv_height], "render_mode": t.render_mode,
            "embedded": t.png is not None,
            "animated": {"frames": t.frames, "frame_time": t.frame_time, "interpolate": t.frame_interpolate}
            if t.animated else None,
        } for t in model.textures],
        "extents": {
            "model_min": [round(v, 3) for v in whole[0]] if whole else None,
            "model_max": [round(v, 3) for v in whole[1]] if whole else None,
            "largest_cube": {"name": largest_cube.name, "size": [round(v, 3) for v in largest_cube.size],
                             "bone": largest_cube.bone.path if largest_cube.bone else None} if largest_cube else None,
            "widest_bones": [{"bone": b.path, "span": round(s, 3)} for s, b in bone_spans[:5]],
        },
        "hitboxes": [{"bone": split_tags(b.name)[1], "size": [round(v, 2) for v in hitboxes.box(b) or (0, 0, 0)]}
                     for b in model.bones if hitboxes.is_hitbox(*split_tags(b.name))],
        "bones": [row for root in model.roots for row in _tree(root)],
        "animations": animations,
    }


def summary(report: dict) -> list[str]:
    c = report["counts"]
    lines = [
        f"{report['file']}  (format {report['format_version']} {report['model_format']}, "
        f"{report['resolution'][0]}x{report['resolution'][1]})",
        f"  bones {c['bones']}  cubes {c['cubes']}  textures {c['textures']}  "
        f"animations {c['animations']}  keys {c['keys']}  tree depth {c['bone_tree_depth']}",
    ]
    for t in report["textures"]:
        lines.append(f"  texture {t['name']}  {t['size'][0]}x{t['size'][1]}  {t['render_mode']}"
                     + (f"  animated: {t['animated']['frames']:g} frames of {t['animated']['frame_time']} ticks"
                        if t["animated"] else ""))
    for h in report["hitboxes"]:
        lines.append(f"  hitbox {h['bone']}  {h['size'][0]} x {h['size'][1]} x {h['size'][2]} blocks")
    e = report["extents"]
    if e["largest_cube"]:
        lines.append(f"  largest cube {e['largest_cube']['name']} {e['largest_cube']['size']}"
                     f"  model {e['model_min']} .. {e['model_max']}")
    for b in report["bones"]:
        lines.append(f"  {'  ' * b['depth']}{b['bone']}  pivot {b['pivot']}  cubes {b['cubes']}")
    for a in report["animations"]:
        f = a["fastest_rotation_per_tick"]
        lines.append(f"  anim {a['name']:<18} {a['loop']:<5} {a['length']:>5}s  bones {a['animated_bones']:>3}"
                     f"  keys {a['keys']:>6}  max rot {a['max_abs_rotation']:>7}  "
                     f"fastest {f['degrees']}/tick ({f['bone']} @ {f['at']}s)")
    return lines
