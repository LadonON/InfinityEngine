"""Offline motion measurements. A fast weapon stroke suggests a hit, never damage."""
import argparse
import json
import math
import re
from pathlib import Path

from . import curves, paths_cmd, stride_cmd as stride
from .model import load


def strokes(points, times, mode):
    """One peak per stroke. Separate the windup and recovery from the forward strike."""
    speed = [0] + [math.dist(a, b) for a, b in zip(points, points[1:])]
    peaks = []
    cutoff = max(0.02, max(speed) * 0.55)
    for i in sorted(range(1, len(points)), key=speed.__getitem__, reverse=True):
        if speed[i] < cutoff:
            break
        if points[i][2] >= 0 or any(abs(i - peak) < 30 for peak in peaks):
            continue
        peaks.append(i)
    hits = []
    for i in sorted(peaks):
        delta = [a - b for a, b in zip(points[i], points[i-1])]
        kind = mode
        if mode == "auto":
            kind = ("sweep", "slam", "thrust")[max(range(3), key=lambda j: abs(delta[j]))]
        stop = min(len(points), i + 21)
        if kind in ("slam", "wave"):
            if delta[1] >= 0:
                continue
            if kind == "wave":
                i = next((j for j in range(i, stop) if speed[j] < speed[i] * 0.5), stop - 1)
            else:
                i = min(range(i, stop), key=lambda j: points[j][1])
            start, end = (-5, 5) if kind == "slam" else (0, 20)
        elif kind == "thrust":
            if delta[2] >= 0:
                continue
            start, end = -7, 15
        else:
            start, end = -9, 9
        x, y, z = points[i]
        hits.append({"stroke": kind, "impact_s": times[i],
                     "at": [times[max(0, i + start)], times[min(len(points)-1, i + end)]],
                     "forward_up_x": [round(v, 3) for v in (-z, y, x)]})
    return hits


def diagnose(animation, channels, feet, walk_speed):
    checks = {"pops": [], "loop_seams": [], "feet": {}}
    for (uuid, channel), keys in channels.items():
        if not keys:
            continue
        jump, at = curves.max_tick_delta(keys, animation.length)
        if jump > (90 if channel == "rotation" else 16):
            checks["pops"].append([uuid, channel, at, round(jump, 3)])
        if animation.loop == "loop":
            a, b = [curves.sample(keys, t) for t in (0, animation.length)]
            if a and b:
                diff = [x-y for x, y in zip(a, b)]
                if channel == "rotation":
                    diff = [math.remainder(x, 360) for x in diff]
                if math.hypot(*diff) > 0.1:
                    checks["loop_seams"].append([uuid, channel, round(math.hypot(*diff), 3)])
    for bone in feet:
        times = curves.tick_times(animation.length)
        path = [stride.position(bone, channels, t) for t in times]
        floor = min(p[1] for p in path)
        ground = min(min(c.from_[1], c.to[1])-c.inflate for c in bone.cubes)
        slips = [math.hypot(b[0]-a[0], b[2]-a[2]-16*walk_speed*curves.TICK)
                 for a, b in zip(path, path[1:]) if max(a[1], b[1]) <= floor + stride.PLANTED]
        checks["feet"][bone.name] = {
            "estimated_low_px": round(ground + floor - bone.origin[1], 3),
            "max_planted_slide_px_per_tick": round(max(slips), 3) if slips else None}
    return checks


def analyze(model, attacks, weapon=None, root=None, walk="walk"):
    bones = {bone.name: bone for bone in model.bones}
    if weapon and weapon not in bones or root and root not in bones:
        raise ValueError("unknown weapon or root bone")
    missing = attacks.keys() - {a.name for a in model.animations}
    if missing:
        raise ValueError(f"unknown animations: {sorted(missing)}")
    feet = stride.feet(model)
    result = {"model": model.path.name, "animations": {}}
    for anim in model.animations:
        if anim.name not in attacks and anim.name != walk:
            continue
        channels = stride._channels(anim)
        mode = attacks.get(anim.name)
        bone = bones.get(root) if mode == "dash" else bones.get(weapon)
        if mode == "dash" and not root:
            bone = next((b for b in model.bones if b.parent is None), None)
        if mode and not bone:
            raise ValueError("provide --weapon for strikes or --root for dash")
        for part in feet + ([bone] if mode else []):
            problem = paths_cmd.why_not(part, anim)
            if problem:
                raise ValueError(problem)
        speed = 0
        if anim.name == walk:
            result["stride"] = stride.stride(model, walk)
            speed = result["stride"]["walk_speed"] or 0
        row = diagnose(anim, channels, feet, speed)
        result["animations"][anim.name] = row
        if not mode:
            continue
        times = [i/100 for i in range(int(anim.length*100)+1)]
        points = [[v/16 for v in stride.position(bone, channels, t)] for t in times]
        row["bone"] = bone.name
        row["reach_blocks"] = round(max(math.hypot(x, z) for x, _, z in points), 3)
        if mode == "dash":
            motion = [[times[i], round(points[0][2]-points[i][2], 4)] for i in range(0,len(times),5)]
            if motion[-1][0] != times[-1]:
                motion.append([times[-1], round(points[0][2]-points[-1][2], 4)])
            if max(abs(d) for _, d in motion) < 0.01:
                row["warning"] = "In-place animation. Supply the dash curve separately."
            else:
                row["motion"] = motion
        else:
            row["hits"] = strokes(points, times, mode)
    return result


def updated(text, report):
    """Patch only unambiguous, existing fields in the workspace's mob.yml layout."""
    speed = report.get("stride", {}).get("walk_speed")
    if speed:
        text, count = re.subn(r"(?m)^(walk-speed:[ \t]*)[\d.]+(?=\s|$)", rf"\g<1>{speed}", text)
        if count != 1:
            raise ValueError("expected one walk-speed")
    for name, row in report["animations"].items():
        if not row.get("hits") and not row.get("motion"):
            continue
        block = re.compile(r"^  "+re.escape(name)+r":[^\n]*\n(?:    [^\n]*\n?|\n)*", re.M)
        matches = [m for m in block.finditer(text) if "\n    animation:" in m.group()]
        if len(matches) != 1:
            raise ValueError(f"expected one attack named {name}")
        match = matches[0]
        body = match.group()
        if not re.search(r"(?m)^    animation:\s*"+re.escape(name)+r"(?=\s|$)", body):
            raise ValueError(f"{name}: attack and animation names must match")
        if "motion" in row:
            body, count = re.subn(r"(?m)^(    motion:\s*)\[\[.*?\]\]", lambda m: m[1]+json.dumps(row["motion"]), body)
            if count != 1:
                raise ValueError(f"{name}: expected one motion curve")
        else:
            windows = re.compile(r"^(      - (?:\{ )?at: )\[[\d., ]+\]", re.M)
            if len(windows.findall(body)) != len(row["hits"]):
                raise ValueError(f"{name}: window count differs from measured strikes")
            hits = iter(row["hits"])
            body = windows.sub(lambda m: m[1]+json.dumps(next(hits)["at"]), body)
        text = text[:match.start()] + body + text[match.end():]
    return text


def main(argv):
    parser = argparse.ArgumentParser(prog="infinity mobtool analyze")
    parser.add_argument("file", type=Path)
    parser.add_argument("--weapon", help="pivot at the striking end")
    parser.add_argument("--root", help="dash translation bone")
    parser.add_argument("--walk", default="walk")
    parser.add_argument("--attack", action="append", default=[], metavar="NAME[:MODE]",
                        help="repeat for each attack. Modes: auto, sweep, slam, wave, thrust, dash")
    parser.add_argument("--json", type=Path)
    parser.add_argument("--draft", nargs=2, type=Path, metavar=("SOURCE", "NEW_MOB_YML"),
                        help="copy with measured walk-speed, hit windows and root motion")
    args = parser.parse_args(argv)
    attacks = {}
    for attack in args.attack:
        name, _, mode = attack.partition(":")
        if mode not in ("", "auto", "sweep", "slam", "wave", "thrust", "dash"):
            parser.error("unsupported stroke " + mode)
        attacks[name] = mode or "auto"
    try:
        report = analyze(load(args.file), attacks, args.weapon, args.root, args.walk)
        if not report["animations"]:
            raise ValueError("select an animation with --attack or --walk")
        data = json.dumps(report, indent=2) + "\n"
        if args.json:
            protected = [args.file, *(args.draft or [])]
            if args.json.resolve() in {p.resolve() for p in protected}:
                raise ValueError("JSON output must be separate from model and draft paths")
            args.json.parent.mkdir(parents=True, exist_ok=True)
            args.json.write_text(data, encoding="utf-8")
        else:
            print(data, end="")
        if args.draft:
            source, target = args.draft
            draft = updated(source.read_text(encoding="utf-8"), report)
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open("x", encoding="utf-8") as stream:
                stream.write(draft)
    except (ValueError, OSError) as error:
        parser.error(str(error))
    return 0

