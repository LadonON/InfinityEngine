"""Read a Blockbench .bbmodel (format 4.x and 5.x) into plain objects.

Only what inspect and lint need is kept. Nothing here writes files.
"""
from __future__ import annotations

import base64
import io
import json
from dataclasses import dataclass, field
from pathlib import Path

# The face pair that faces along each axis: x, y, z.
AXIS_FACES = (("east", "west"), ("up", "down"), ("north", "south"))


@dataclass
class Face:
    uv: list[float]
    texture: int | None
    rotation: float = 0.0


@dataclass
class Cube:
    uuid: str
    name: str
    type: str
    from_: list[float]
    to: list[float]
    origin: list[float]
    rotation: list[float]
    inflate: float
    faces: dict[str, Face]
    visible: bool
    light_emission: int
    shade: bool
    bone: "Bone | None" = None

    @property
    def size(self) -> list[float]:
        return [abs(self.to[i] - self.from_[i]) for i in range(3)]


@dataclass
class Bone:
    uuid: str
    name: str
    origin: list[float]
    rotation: list[float]
    visible: bool
    export: bool
    parent: "Bone | None" = None
    children: list["Bone"] = field(default_factory=list)
    cubes: list[Cube] = field(default_factory=list)

    @property
    def path(self) -> str:
        parts = []
        bone: Bone | None = self
        while bone is not None:
            parts.append(bone.name)
            bone = bone.parent
        return "/".join(reversed(parts))


@dataclass
class Texture:
    index: int
    name: str
    width: int
    height: int
    uv_width: int
    uv_height: int
    render_mode: str
    frame_time: int
    frame_interpolate: bool
    png: bytes | None

    @property
    def animated(self) -> bool:
        """Whether BetterModel writes an animation .mcmeta: the image is taller than its UV size says."""
        return self.height * self.uv_width > self.width * self.uv_height

    @property
    def frames(self) -> float:
        """Minecraft cuts an animated texture into square frames as wide as the image."""
        return self.height / self.width if self.animated else 1

    def image(self):
        """The decoded RGBA image, or None if the file has no embedded PNG."""
        if not self.png:
            return None
        from PIL import Image  # only needed for alpha checks

        return Image.open(io.BytesIO(self.png)).convert("RGBA")


@dataclass
class Keyframe:
    channel: str
    time: float
    interpolation: str
    values: list[list[float | str]]  # one [x, y, z] per data point; str = molang


@dataclass
class Animator:
    uuid: str
    name: str
    type: str
    rotation_global: bool
    quaternion_interpolation: bool
    keyframes: list[Keyframe]

    def channel(self, name: str) -> list[Keyframe]:
        return sorted((k for k in self.keyframes if k.channel == name), key=lambda k: k.time)


@dataclass
class Animation:
    name: str
    loop: str
    length: float
    snapping: int
    animators: list[Animator]


@dataclass
class Model:
    path: Path
    format_version: str
    model_format: str
    resolution: tuple[int, int]
    roots: list[Bone]
    loose_cubes: list[Cube]  # cubes outside any bone
    bones: list[Bone]
    cubes: list[Cube]
    textures: list[Texture]
    animations: list[Animation]

    def bone(self, uuid: str) -> Bone | None:
        return self._by_uuid.get(uuid)

    def __post_init__(self):
        self._by_uuid = {b.uuid: b for b in self.bones}


def _number(value) -> float | str:
    """A keyframe value as a float, or the original text if it is molang."""
    if isinstance(value, (int, float)):
        return float(value)
    text = str(value).strip()
    if text == "":
        return 0.0
    try:
        return float(text)
    except ValueError:
        return text


def _vec(value, default=(0.0, 0.0, 0.0)) -> list[float]:
    if not value:
        return list(default)
    return [float(v) for v in value]


def _decode_png(source: str) -> bytes | None:
    if not source or not source.startswith("data:"):
        return None
    _, _, payload = source.partition(",")
    return base64.b64decode(payload)


def _cube(raw: dict) -> Cube:
    faces = {}
    for name, f in (raw.get("faces") or {}).items():
        faces[name] = Face(uv=_vec(f.get("uv"), (0, 0, 0, 0)), texture=f.get("texture"),
                           rotation=float(f.get("rotation") or 0))
    return Cube(
        uuid=raw["uuid"],
        name=raw.get("name", ""),
        type=raw.get("type", "cube"),
        from_=_vec(raw.get("from")),
        to=_vec(raw.get("to")),
        origin=_vec(raw.get("origin")),
        rotation=_vec(raw.get("rotation")),
        inflate=float(raw.get("inflate") or 0),
        faces=faces,
        visible=raw.get("visibility", True) is not False,
        light_emission=int(raw.get("light_emission") or 0),
        shade=raw.get("shade", True) is not False,
    )


def load(path: str | Path) -> Model:
    path = Path(path)
    with path.open(encoding="utf-8") as fh:
        raw = json.load(fh)

    meta = raw.get("meta") or {}
    res = raw.get("resolution") or {}
    resolution = (int(res.get("width", 16)), int(res.get("height", 16)))

    cubes_by_uuid = {c["uuid"]: _cube(c) for c in raw.get("elements") or []}
    # Format 5 keeps group data in a top-level list; format 4 keeps it in the outliner.
    group_data = {g["uuid"]: g for g in raw.get("groups") or []}

    bones: list[Bone] = []
    roots: list[Bone] = []
    loose: list[Cube] = []

    def walk(node, parent: Bone | None):
        if isinstance(node, str):
            cube = cubes_by_uuid.get(node)
            if cube is None:
                return
            cube.bone = parent
            (parent.cubes if parent else loose).append(cube)
            return
        data = {**group_data.get(node["uuid"], {}), **{k: v for k, v in node.items() if k != "children"}}
        bone = Bone(
            uuid=node["uuid"],
            name=data.get("name", ""),
            origin=_vec(data.get("origin")),
            rotation=_vec(data.get("rotation")),
            visible=data.get("visibility", True) is not False,
            export=data.get("export", True) is not False,
            parent=parent,
        )
        bones.append(bone)
        (parent.children if parent else roots).append(bone)
        for child in node.get("children") or []:
            walk(child, bone)

    for node in raw.get("outliner") or []:
        walk(node, None)

    textures = []
    for i, t in enumerate(raw.get("textures") or []):
        width = int(t.get("width") or resolution[0])
        height = int(t.get("height") or resolution[1])
        textures.append(Texture(
            index=i,
            name=t.get("name", f"texture_{i}"),
            width=width,
            height=height,
            uv_width=int(t.get("uv_width") or width),
            uv_height=int(t.get("uv_height") or height),
            render_mode=t.get("render_mode", "default"),
            frame_time=int(t.get("frame_time") or 0),
            frame_interpolate=bool(t.get("frame_interpolate")),
            png=_decode_png(t.get("source", "")),
        ))

    animations = []
    for a in raw.get("animations") or []:
        animators = []
        for uuid, an in (a.get("animators") or {}).items():
            keys = [Keyframe(
                channel=k.get("channel", ""),
                time=float(k.get("time", 0)),
                interpolation=k.get("interpolation", "linear"),
                values=[[_number(p.get(axis, 0)) for axis in "xyz"] for p in k.get("data_points") or []],
            ) for k in an.get("keyframes") or []]
            animators.append(Animator(
                uuid=uuid,
                name=an.get("name", ""),
                type=an.get("type", "bone"),
                rotation_global=bool(an.get("rotation_global")),
                quaternion_interpolation=bool(an.get("quaternion_interpolation")),
                keyframes=keys,
            ))
        animations.append(Animation(
            name=a.get("name", ""),
            loop=a.get("loop", "once"),
            length=float(a.get("length") or 0),
            snapping=int(a.get("snapping") or 0),
            animators=animators,
        ))

    return Model(
        path=path,
        format_version=str(meta.get("format_version", "")),
        model_format=meta.get("model_format", ""),
        resolution=resolution,
        roots=roots,
        loose_cubes=loose,
        bones=bones,
        cubes=list(cubes_by_uuid.values()),
        textures=textures,
        animations=animations,
    )
