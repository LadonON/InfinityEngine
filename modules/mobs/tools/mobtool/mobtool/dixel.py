"""A model made with 3Dixel to a Blockbench file (free model, format 5.0). Imported by a mob's own script:

    sys.path.insert(0, str(WORKSPACE / "modules/mobs/tools/mobtool"))
    from mobtool.dixel import Exporter, FlipBook

    out = Exporter("my_mob", BONES)
    clips = [out.animation("idle", idle_poses, 2.0, "loop"), ...]
    out.write(FOLDER / "my_mob.bbmodel", REST, clips)

BONES is {bone: (parent or None, pivot)}, parents first. REST is {bone: [part, ...]}, each part the dict 3Dixel draws:
`from`, `to`, `tr` (its pivots and turns) and `tex` (an image per face, alpha 2 where it glows). A pose is
{bone: {"rot": degrees or a matrix, "pos": offset, "scale": number}}, one per frame at 50 a second.

Blockbench faces north, so +z becomes -z and x is mirrored with it. Clips are thinned to the fewest linear keys within
0.06 degrees and 0.02 units. Glowing pixels go to a sheet named *_e, which Minecraft draws at full brightness.
"""
from __future__ import annotations

import base64
import io
import json
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Callable

import numpy as np
from PIL import Image

FPS = 50
FLIP = np.diag((-1.0, 1.0, -1.0))
FACE = {"front": "north", "back": "south", "right": "west", "left": "east", "top": "up", "bottom": "down"}
# channel: (tolerance when thinning, the most it may stray and still count as not moving)
CHANNELS = {"rotation": (.06, .02), "position": (.02, .008), "scale": (.004, .004)}


@dataclass
class FlipBook:
    """A bone whose texture is animated. `parts(frame)` gives the bone's parts for that frame, in the order of REST."""
    parts: Callable[[int], list[dict]]
    frames: int
    frame_ticks: int
    width: int = 64


def turn_matrix(rx, ry, rz):
    """As 3Dixel's render.rot_matrix: degrees, z first, then y, then x."""
    (a, b, c), (d, e, f) = np.cos(np.radians((rx, ry, rz))), np.sin(np.radians((rx, ry, rz)))
    return (np.array([[1, 0, 0], [0, a, -d], [0, d, a]]) @ np.array([[b, 0, e], [0, 1, 0], [-e, 0, b]])
            @ np.array([[c, -f, 0], [f, c, 0], [0, 0, 1]]))


def placed(point, part):
    point = np.asarray(point, float)
    for pivot, turn in part["tr"]:
        pivot = np.asarray(pivot, float)
        point = turn_matrix(*turn) @ (point - pivot) + pivot
    return point


def _turned(part):
    total = np.eye(3)
    for _, turn in part["tr"]:
        total = turn_matrix(*turn) @ total
    return total


def _angles(m):
    return np.degrees((np.arctan2(m[2, 1], m[2, 2]), -np.arcsin(np.clip(m[2, 0], -1, 1)), np.arctan2(m[1, 0], m[0, 0])))


def _nearest(angles, last):
    """The same rotation, written with the angles closest to the frame before."""
    best = None
    for c in (angles, np.array((angles[0] + 180, 180 - angles[1], angles[2] + 180))):
        c = c + 360 * np.round((last - c) / 360)
        if best is None or np.abs(c - last).sum() < np.abs(best - last).sum():
            best = c
    return best


def _thin(times, values, tolerance):
    """Indexes of the keys to keep so straight lines between them stay within `tolerance`."""
    keep, stack = {0, len(times) - 1}, [(0, len(times) - 1)]
    while stack:
        a, b = stack.pop()
        if b - a < 2:
            continue
        u = ((times[a + 1:b] - times[a]) / (times[b] - times[a]))[:, None]
        off = np.abs(values[a + 1:b] - (values[a] + u * (values[b] - values[a]))).max(1)
        k = int(off.argmax())
        if off[k] > tolerance:
            k += a + 1
            keep.add(k)
            stack += [(a, k), (k, b)]
    return sorted(keep)


def _rgba(tex):
    tex = np.asarray(tex, float)
    alpha = tex[..., 3] if tex.shape[-1] == 4 else np.ones(tex.shape[:2])
    out = np.zeros(tex.shape[:2] + (4,), np.uint8)
    out[..., :3] = np.round(np.clip(tex[..., :3], 0, 1) * 255)
    out[..., 3] = np.where(alpha > .5, 255, 0)
    out[alpha <= .5] = 0
    return out


def _glows(img):
    return img.shape[-1] == 4 and (img[..., 3] > 1.5).any()


def _split_glow(part):
    """Glow pixels drawn on a plain face (eyes) become a card just in front of it, so they can go on the glow sheet."""
    out = []
    for face, img in part["tex"].items():
        if img is None or not _glows(img) or not ((img[..., 3] > 0.5) & (img[..., 3] < 1.5)).any():
            continue
        if face != "front":
            raise ValueError(f"glow pixels mixed with plain ones on a {face} face; only front faces can do that")
        glow, plain = img.copy(), img.copy()
        glow[..., 3] = np.where(img[..., 3] > 1.5, 2.0, 0.0)
        plain[..., 3] = np.minimum(img[..., 3], 1.0)
        part = {**part, "tex": {**part["tex"], face: plain}}
        (x0, y0, _), (x1, y1, z1) = part["from"], part["to"]
        out.append({"from": (x0, y0, z1 + 0.05), "to": (x1, y1, z1 + 0.05), "tr": part["tr"], "tex": {"front": glow}})
    return [part] + out


class _Sheet:
    """Packs face images into one texture, with a pixel of repeated edge round each."""

    def __init__(self, width, square=False):
        self.width, self.square, self.items, self.place = width, square, {}, {}

    def pack(self):
        x = y = row = 0
        for key, img in sorted(self.items.items(), key=lambda q: (-q[1].shape[0], -q[1].shape[1], str(q[0]))):
            h, w = img.shape[:2]
            if w + 2 > self.width:
                raise ValueError(f"a face {w} pixels wide doesn't fit a sheet {self.width} wide")
            if x + w + 2 > self.width:
                x, y, row = 0, y + row, 0
            self.place[key] = (x + 1, y + 1, w, h)
            x, row = x + w + 2, max(row, h + 2)
        self.height = self.width if self.square else max(16, 1 << int(np.ceil(np.log2(y + row))))
        if y + row > self.height:
            raise ValueError(f"the faces need {y + row} pixels of height and the sheet has {self.height}; make it wider")

    def paint(self, items=None):
        sheet = np.zeros((self.height, self.width, 4), np.uint8)
        for key, img in (items or self.items).items():
            x, y, w, h = self.place[key]
            mode = "edge" if (img[..., 3] > 0).all() else "constant"
            sheet[y - 1:y + h + 1, x - 1:x + w + 1] = np.pad(img, ((1, 1), (1, 1), (0, 0)), mode)
        return sheet


class Exporter:
    """One .bbmodel. The same input gives the same file, ids included."""

    def __init__(self, name: str, bones: dict, namespace: uuid.UUID | None = None):
        self.name, self.bones = name, bones
        self.namespace = namespace or uuid.uuid5(uuid.NAMESPACE_OID, name)

    def _id(self, *what):
        return str(uuid.uuid5(self.namespace, "/".join(map(str, what))))

    def animation(self, name: str, poses, seconds: float, loop: str, only=None) -> dict:
        """`loop` is loop, once or hold. `only` limits the keys to those bones (a hurt flinch, for example)."""
        frames = list(poses)
        if loop == "loop" and len(frames) == round(seconds * FPS):
            frames.append(frames[0])
        times = np.minimum(np.arange(len(frames)) / FPS, seconds)
        animators = {}
        for bone in self.bones:
            if only and bone not in only:
                continue
            moves, last = {c: [] for c in CHANNELS}, np.zeros(3)
            for pose in frames:
                p = pose.get(bone, {})
                turn = p.get("rot", (0, 0, 0))
                turn = turn if isinstance(turn, np.ndarray) else turn_matrix(*turn)
                last = _nearest(_angles(FLIP @ turn @ FLIP), last)
                moves["rotation"].append(last)
                moves["position"].append(FLIP @ np.asarray(p.get("pos", (0, 0, 0)), float))
                moves["scale"].append((p.get("scale", 1.0),) * 3)
            keys = []
            for channel, (tolerance, still) in CHANNELS.items():
                rest = 1 if channel == "scale" else 0
                values = np.array(moves[channel]) - rest
                if np.abs(values).max() > still:
                    keys += [self._key(name, bone, channel, times[j], values[j] + rest)
                             for j in _thin(times, values, tolerance)]
            if keys:
                animators[self._id("bone", bone)] = {"name": bone, "type": "bone", "rotation_global": False,
                                                     "quaternion_interpolation": False, "keyframes": keys}
        return {"uuid": self._id("anim", name), "name": name, "loop": loop, "override": False, "length": seconds,
                "snapping": FPS, "selected": False, "animators": animators}

    def _key(self, animation, bone, channel, t, value):
        return {"channel": channel, "uuid": self._id(animation, bone, channel, round(t, 4)),
                "time": round(float(t), 4), "color": -1, "interpolation": "linear",
                "data_points": [dict(zip("xyz", (str(round(float(x), 4)) for x in value)))]}

    def _texture(self, n, name, img, uv_height, **extra):
        buf = io.BytesIO()
        Image.fromarray(img).save(buf, "PNG")
        h, w = img.shape[:2]
        return {"name": name, "id": str(n), "uuid": self._id("tex", name), "width": w, "height": h, "uv_width": w,
                "uv_height": uv_height, "render_mode": "default", "render_sides": "front", "internal": True, **extra,
                "source": "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()}

    def _cube(self, name, part, uvs):
        lo, hi = np.array(part["from"], float), np.array(part["to"], float)
        middle, half = FLIP @ placed((lo + hi) / 2, part), (hi - lo) / 2
        faces = {}
        for ours, theirs in FACE.items():
            if ours not in uvs:
                faces[theirs] = {"uv": [0, 0, 0, 0], "texture": None}
                continue
            sheet, (x, y, w, h) = uvs[ours]
            uv = [x + w, y + h, x, y] if ours in ("top", "bottom") else [x, y, x + w, y + h]
            faces[theirs] = {"uv": uv, "texture": sheet}
        v = lambda q: [round(float(n), 5) for n in q]
        return {"name": name, "type": "cube", "uuid": self._id("cube", name), "box_uv": False, "rescale": False,
                "locked": False, "visibility": True, "autouv": 0, "color": 0, "from": v(middle - half),
                "to": v(middle + half), "origin": v(middle), "rotation": v(_angles(FLIP @ _turned(part) @ FLIP)),
                "faces": faces}

    def document(self, rest: dict, clips: list[dict], flip_books: dict[str, FlipBook] | None = None,
                 body_width=256, glow_width=32) -> dict:
        """`flip_books` is {bone: FlipBook}; each gets a sheet of its own, named after the bone's last word."""
        flip_books = flip_books or {}
        missing = set(rest) - set(self.bones)
        if missing:
            raise ValueError(f"parts for bones that aren't in the skeleton: {', '.join(sorted(missing))}")
        sheets = {"body": _Sheet(body_width), "glow_e": _Sheet(glow_width),
                  **{b: _Sheet(f.width, square=True) for b, f in flip_books.items()}}
        parts = {b: [q for p in ps for q in _split_glow(p)] for b, ps in rest.items()}
        where = {}
        for bone, ps in parts.items():
            for i, part in enumerate(ps):
                for face, img in part["tex"].items():
                    if img is not None:
                        sheet = bone if bone in flip_books else "glow_e" if _glows(img) else "body"
                        sheets[sheet].items[bone, i, face] = _rgba(img)
                        where[bone, i, face] = sheet
        used = [s for s in sheets if sheets[s].items]
        textures = []
        for n, s in enumerate(used):
            sheets[s].pack()
            book = flip_books.get(s)
            if book is None:
                textures.append(self._texture(n, f"{self.name}_{s}.png", sheets[s].paint(), sheets[s].height))
                continue
            column = [sheets[s].paint({(s, i, f): _rgba(img) for i, p in enumerate(book.parts(k))
                                       for f, img in p["tex"].items() if img is not None}) for k in range(book.frames)]
            textures.append(self._texture(n, f"{self.name}_{s.split('_')[0]}_e.png", np.concatenate(column),
                                          sheets[s].width, frame_time=book.frame_ticks, frame_interpolate=False))

        elements, cubes = [], {b: [] for b in self.bones}
        for bone, ps in parts.items():
            for i, part in enumerate(ps):
                uvs = {f: (used.index(where[bone, i, f]), sheets[where[bone, i, f]].place[bone, i, f])
                       for f, img in part["tex"].items() if img is not None}
                elements.append(self._cube(f"{bone}_c{i + 1}", part, uvs))
                cubes[bone].append(elements[-1]["uuid"])

        def node(bone):
            return {"uuid": self._id("bone", bone), "isOpen": False,
                    "children": cubes[bone] + [node(c) for c in self.bones if self.bones[c][0] == bone]}

        groups = [{"name": b, "uuid": self._id("bone", b),
                   "origin": [round(float(x), 5) for x in FLIP @ np.asarray(pivot, float)], "rotation": [0, 0, 0],
                   "export": True, "visibility": True, "locked": False, "isOpen": False, "color": 0, "autouv": 0}
                  for b, (_, pivot) in self.bones.items()]
        return {"meta": {"format_version": "5.0", "model_format": "free", "box_uv": False}, "name": self.name,
                "model_identifier": self.name,
                "resolution": {"width": textures[0]["uv_width"], "height": textures[0]["uv_height"]},
                "elements": elements, "groups": groups,
                "outliner": [node(b) for b in self.bones if self.bones[b][0] is None],
                "textures": textures, "animations": clips}

    def write(self, path: Path, rest: dict, clips: list[dict], flip_books: dict[str, FlipBook] | None = None,
              **widths) -> dict:
        doc = self.document(rest, clips, flip_books, **widths)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(doc, separators=(",", ":")), encoding="utf-8")
        print(f"{path.name}: {path.stat().st_size // 1024} KB, {len(doc['elements'])} cubes, {len(doc['groups'])} bones, "
              f"{len(clips)} animations, " + ", ".join(f"{t['name']} {t['width']}x{t['height']}" for t in doc["textures"]))
        return doc
