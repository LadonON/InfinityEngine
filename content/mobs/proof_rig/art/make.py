"""Makes proof_rig.bbmodel: a test shape for hitbox bones, animated textures and held items (Doc.md 8.10, 8.11).

An arch 10 blocks long with nothing under it but two legs, a horn that breaks off, an item bone for the right
hand, and a flame whose four frames are red, green, blue and white, so a screenshot shows which one is up.
"""
import base64
import io
import json
import uuid
from pathlib import Path

from PIL import Image

FACES = ("north", "east", "south", "west", "up", "down")


def uid(name):
    """BetterModel refuses a model whose ids aren't real UUIDs."""
    return str(uuid.uuid5(uuid.NAMESPACE_OID, name))


def texture(name, image, frame_height, **extra):
    buf = io.BytesIO()
    image.save(buf, "PNG")
    return {"name": name, "width": image.width, "height": image.height, "uv_width": image.width,
            "uv_height": frame_height, "render_mode": "default", **extra,
            "source": "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()}


body = Image.new("RGBA", (16, 16), (120, 124, 140, 255))
for i in range(16):
    for edge in ((i, 0), (i, 15), (0, i), (15, i)):
        body.putpixel(edge, (60, 62, 76, 255))
flame = Image.new("RGBA", (16, 64))
for n, colour in enumerate([(255, 40, 40, 255), (40, 255, 40, 255), (60, 90, 255, 255), (255, 255, 255, 255)]):
    flame.paste(colour, (0, n * 16, 16, n * 16 + 16))

elements, groups, outliner = [], [], []


def bone(name, origin, boxes, tex=0, under=None):
    gid = uid(f"g_{name}")
    groups.append({"uuid": gid, "name": name, "origin": origin, "rotation": [0, 0, 0]})
    node = {"uuid": gid, "children": []}
    for i, (lo, hi) in enumerate(boxes):
        cid = f"c_{name}_{i}"
        elements.append({"uuid": uid(cid), "name": cid, "type": "cube", "from": lo, "to": hi, "origin": origin,
                         "rotation": [0, 0, 0], "faces": {f: {"uv": [0, 0, 16, 16], "texture": tex} for f in FACES}})
        node["children"].append(uid(cid))
    (under["children"] if under else outliner).append(node)
    return node


root = bone("rig", [0, 0, 0], [])
for i in range(5):  # z -60 to 60, 2 to 3.5 blocks up; each segment is two cubes, so one cube alone is too small
    z = -60 + 24 * i
    bone(f"seg_{i + 1}", [0, 44, z + 12], [([-12, 32, z], [0, 56, z + 24]), ([0, 32, z], [12, 56, z + 24])], under=root)
bone("leg_front", [0, 16, -52], [([-8, 0, -60], [8, 32, -44])], under=root)
bone("leg_back", [0, 16, 52], [([-8, 0, 44], [8, 32, 60])], under=root)
head = bone("head", [0, 52, -60], [([-10, 40, -84], [10, 60, -60])], under=root)
bone("horn", [0, 60, -72], [([-3, 60, -75], [3, 84, -69])], under=head)
arm = bone("arm", [12, 44, -48], [([12, 40, -52], [28, 48, -44])], under=root)
bone("ri_hand", [24, 44, -56], [], under=arm)
bone("flame", [24, 60, -48], [([16, 52, -56], [32, 68, -40])], tex=1, under=arm)


def key(channel, time, xyz):
    return {"channel": channel, "time": time, "interpolation": "linear",
            "data_points": [{"x": str(xyz[0]), "y": str(xyz[1]), "z": str(xyz[2])}]}


def animation(name, loop, length, **bones):
    return {"uuid": uid(name), "name": name, "loop": loop, "length": length, "snapping": 20, "animators": {
        uid(f"g_{b}"): {"name": b, "type": "bone", "keyframes": [key("rotation", t, xyz) for t, xyz in keys]}
        for b, keys in bones.items()}}


sway = [(0, (0, 0, 0)), (1, (0, 4, 0)), (2, (0, 0, 0))]
model = {
    "meta": {"format_version": "5.0", "model_format": "free", "box_uv": False},
    "name": "proof_rig", "model_identifier": "proof_rig", "resolution": {"width": 16, "height": 16},
    "elements": elements, "groups": groups, "outliner": outliner,
    "textures": [texture("proof_body.png", body, 16), texture("proof_flame.png", flame, 16, frame_time=20)],
    "animations": [
        animation("idle", "loop", 2, head=sway),
        animation("walk", "loop", 1, leg_front=[(0, (0, 0, 0)), (0.5, (20, 0, 0)), (1, (0, 0, 0))]),
        animation("slash", "once", 4, arm=[(0, (0, 0, 0)), (1, (0, 0, 60)), (3, (0, 0, 60)), (4, (0, 0, 0))]),
        animation("rear", "once", 4, head=[(0, (0, 0, 0)), (1, (70, 0, 0)), (3, (70, 0, 0)), (4, (0, 0, 0))]),
    ],
}
out = Path(__file__).parent / "blockbench" / "proof_rig.bbmodel"
out.write_text(json.dumps(model), encoding="utf-8")
