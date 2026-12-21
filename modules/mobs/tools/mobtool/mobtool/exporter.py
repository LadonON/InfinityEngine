"""Export a trusted Python 3Dixel source defining model() to Blockbench 5."""
import argparse
import json
import math
import runpy
from pathlib import Path
from tempfile import TemporaryDirectory

import numpy as np

from .dixel import CHANNELS, FLIP, FPS, Exporter, _angles, _nearest, _turned, placed, turn_matrix
from .model import load


def split_faces(part):
    """Overlay a thin glow card outside each mixed face, before bone transforms."""
    axes = {"front": (2, 1), "back": (2, -1), "left": (0, -1),
            "right": (0, 1), "top": (1, 1), "bottom": (1, -1)}
    textures = dict(part["tex"])
    cards = []
    for face, image in part["tex"].items():
        if image is None or image.shape[-1] != 4:
            continue
        alpha = image[..., 3]
        if not (alpha > 1.5).any() or not ((alpha > .5) & (alpha < 1.5)).any():
            continue
        glow, plain = image.copy(), image.copy()
        glow[..., 3] = np.where(alpha > 1.5, 2, 0)
        plain[..., 3] = np.minimum(alpha, 1)
        textures[face] = plain
        axis, sign = axes[face]
        low, high = list(part["from"]), list(part["to"])
        low[axis] = high[axis] = (high if sign > 0 else low)[axis] + sign * .05
        cards.append({"from": low, "to": high, "tr": part["tr"], "tex": {face: glow}})
    return [{**part, "tex": textures}, *cards]


def grouped_pose(bones, rest, frame):
    """Convert posed parts in world coordinates to local bone rotations and offsets."""
    world = {}
    pose = {}
    for name, (parent, pivot) in bones.items():
        pr, pt = world[parent] if parent else (np.eye(3), np.zeros(3))
        if len(rest[name]) != len(frame[name]):
            raise ValueError(f"{name}: part count changed")
        for i, (a, b) in enumerate(zip(rest[name], frame[name])):
            r = _turned(b) @ _turned(a).T
            t = placed(b["from"], b) - r @ placed(a["from"], a)
            if i:
                br, bt = world[name]
                if max(np.abs(r - br).max() * 20, np.abs((r - br) @ pivot + t - bt).max()) > .02:
                    raise ValueError(f"{name}: part {i} drifts from its bone")
            else:
                world[name] = r, t
                local = pr.T @ r
                pose[name] = {"rot": local, "pos": local @ pivot + pr.T @ (t - pt) - pivot}
        world.setdefault(name, (pr, pt))
    return pose


def verify_frames(clip, bones, frames):
    """Sample thinned linear keys back at every source time."""
    tracks = {a["name"]: a["keyframes"] for a in clip["animators"].values()}
    times = np.arange(len(frames)) / FPS
    for bone in bones:
        previous = np.zeros(3)
        expected = {channel: [] for channel in CHANNELS}
        for frame in frames:
            pose = frame.get(bone, {})
            turn = pose.get("rot", (0, 0, 0))
            matrix = turn if isinstance(turn, np.ndarray) else turn_matrix(*turn)
            previous = _nearest(_angles(FLIP @ matrix @ FLIP), previous)
            expected["rotation"].append(previous)
            expected["position"].append(FLIP @ pose.get("pos", (0, 0, 0)))
            expected["scale"].append([pose.get("scale", 1.)] * 3)
        for channel, (tolerance, _) in CHANNELS.items():
            keys = [k for k in tracks.get(bone, []) if k["channel"] == channel]
            actual = np.full((len(times), 3), float(channel == "scale"))
            for j, axis in enumerate("xyz"):
                if keys:
                    actual[:, j] = np.interp(times, [k["time"] for k in keys],
                                              [float(k["data_points"][0][axis]) for k in keys])
            if not np.allclose(actual, expected[channel], rtol=0, atol=tolerance + .0001):
                raise ValueError(f"{clip['name']}: {bone} {channel} differs from source")


def export(path, name, bones, rest, animations, ground_speed=None, **options):
    """animations maps clip names to poses, optional loop mode and attack flag."""
    if path.suffix != ".bbmodel":
        raise ValueError("output must be a .bbmodel")
    if ground_speed is not None and (not math.isfinite(ground_speed) or ground_speed < 0):
        raise ValueError("invalid ground speed")
    seen = set()
    for bone, (parent, _) in bones.items():
        if parent is not None and parent not in seen:
            raise ValueError(f"{bone}: list parent {parent} first")
        seen.add(bone)
    writer = Exporter(name, bones)
    clips, source = [], {}
    for label, spec in animations.items():
        mode = "once" if spec.get("attack") else spec.get("loop", "once")
        poses = list(spec["poses"])
        if mode not in ("loop", "once", "hold") or not poses:
            raise ValueError(f"{label}: invalid loop mode or no poses")
        if mode == "loop":
            poses.append(poses[0])
        if len(poses) < 2 or any(set(frame) - seen for frame in poses):
            raise ValueError(f"{label}: missing frames or unknown bones")
        source[label] = poses
        clips.append(writer.animation(label, poses, (len(poses) - 1) / FPS, mode))
    path.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=path.parent) as tmp:
        staged = Path(tmp) / path.name
        parts = {b: [q for p in ps for q in split_faces(p)] for b, ps in rest.items()}
        doc = writer.document(parts, clips, **options)
        staged.write_text(json.dumps(doc, allow_nan=False, separators=(",", ":")), encoding="utf-8")
        parsed = load(staged)
        data = json.loads(staged.read_text(encoding="utf-8"))
        if [g["name"] for g in data["groups"]] != list(bones) or len(parsed.cubes) != len(doc["elements"]):
            raise ValueError("geometry did not survive export")
        for clip in data["animations"]:
            verify_frames(clip, bones, source[clip["name"]])
        metadata = {"fps": FPS, "ground_speed": ground_speed, "loops": {c["name"]: c["loop"] for c in clips}}
        sidecar = staged.with_suffix(".motion.json")
        sidecar.write_text(json.dumps(metadata, indent=2) + "\n", encoding="utf-8")
        staged.replace(path)
        sidecar.replace(path.with_suffix(".motion.json"))
    return metadata


def main(argv=None):
    parser = argparse.ArgumentParser(prog="infinity mobtool export", description=__doc__)
    parser.add_argument("source", type=Path, help="trusted Python file with model() returning export keyword arguments")
    parser.add_argument("output", type=Path)
    args = parser.parse_args(argv)
    model = runpy.run_path(str(args.source))["model"]
    print(json.dumps(export(args.output, **model()), indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

