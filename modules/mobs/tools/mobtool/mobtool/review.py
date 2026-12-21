"""Review one exported animation at a time with the installed 3Dixel renderer."""
import argparse
import hashlib
import html
import importlib.util
import json
import math
import re
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

from . import curves, paths_cmd, stride_cmd
from .dixel import FACE, FLIP, _angles, turn_matrix
from .model import load

ROOT = Path(__file__).resolve().parents[5]
SIZE = 336, 240
YAW = -42


def renderer():
    path = ROOT / ".agents/skills/mobs-3dixel/core/render.py"
    if not path.exists():
        path = ROOT / ".claude/skills/mobs-3dixel/core/render.py"
    if not path.exists():
        raise ValueError("Register 3Dixel with infinity modules link --skill 3dixel=FOLDER")
    spec = importlib.util.spec_from_file_location("review_renderer", path)
    module = importlib.util.module_from_spec(spec)
    old = sys.dont_write_bytecode
    try:
        sys.dont_write_bytecode = True
        spec.loader.exec_module(module)
    finally:
        sys.dont_write_bytecode = old
    return module


def textures(model, night):
    images = []
    for texture in model.textures:
        image = texture.image()
        if image is None:
            raise ValueError(f"{texture.name} needs an embedded texture")
        pixels = np.array(image, float) / 255
        if Path(texture.name).stem.endswith("_e"):
            pixels[:, :, 3] = (pixels[:, :, 3] > .5) * 2
        elif night:
            pixels[:, :, :3] *= [.33, .42, .62]
        images.append(pixels)
    return images


def faces(model, cube, images, t):
    for name, direction in FACE.items():
        face = cube.faces.get(direction)
        if not face or face.texture is None:
            continue
        tex = model.textures[face.texture]
        sx = tex.width / tex.uv_width
        sy = sx if tex.animated else tex.height / tex.uv_height
        x, y, u, v = np.rint(np.array(face.uv) * [sx, sy, sx, sy]).astype(int)
        offset = int(t * 20 / max(1, tex.frame_time)) % int(tex.frames) * tex.width
        tile = images[face.texture][min(y, v)+offset:max(y, v)+offset, min(x, u):max(x, u)]
        if not tile.size:
            continue
        if (x > u) != (name in ("top", "bottom")):
            tile = tile[:, ::-1]
        if (y > v) != (name in ("top", "bottom")):
            tile = tile[::-1]
        yield name, np.rot90(tile, -int(face.rotation / 90))


def pose(model, channels, images, t):
    transforms = {}

    def world(bone):
        if bone is None:
            return np.eye(3), np.zeros(3)
        if bone.uuid not in transforms:
            def sample(channel, default=0):
                keys = channels.get((bone.uuid, channel))
                return np.array(curves.sample(keys, t) if keys else [default] * 3)

            parent, offset = world(bone.parent)
            # Blockbench applies X first. 3Dixel applies Z first.
            turn = turn_matrix(*-(bone.rotation + sample("rotation"))).T
            scale = sample("scale", 1)
            if not np.allclose(scale, scale[0]):
                raise ValueError(f"{bone.name} has non-uniform scale")
            basis = parent @ turn * scale[0]
            transforms[bone.uuid] = basis, offset + parent @ (bone.origin + sample("position")) - basis @ bone.origin
        return transforms[bone.uuid]

    for cube in model.cubes:
        if not cube.visible or (cube.bone and not cube.bone.export):
            continue
        basis, offset = world(cube.bone)
        center = (np.array(cube.from_) + cube.to) / 2
        rotation = turn_matrix(*-np.array(cube.rotation)).T
        center = FLIP @ (basis @ (rotation @ (center - cube.origin) + cube.origin) + offset)
        radius = (np.array(cube.size) / 2 + cube.inflate) * np.linalg.norm(basis[:, 0])
        angles = -_angles((FLIP @ basis @ rotation @ FLIP).T)
        yield {"from": center - radius, "to": center + radius, "tr": [(center, angles)],
               "tex": dict(faces(model, cube, images, t)), "double": True}


def frame(core, parts, view, night):
    w, h = SIZE
    scale, target, pitch = view["scale"], view["target"], view["pitch"]
    cam = core.rot_matrix(pitch, 0, 0) @ core.rot_matrix(0, YAW, 0)

    def point(x, z):
        p = cam @ (np.array([x, 0, z]) - target)
        return w / 2 + scale * p[0], h / 2 - scale * p[1]

    bg = (18, 25, 44) if night else (183, 210, 224)
    canvas = Image.new("RGB", SIZE, bg)
    draw = ImageDraw.Draw(canvas)
    line = (39, 54, 79) if night else (147, 178, 194)
    for k in range(-256, 257, 16):
        draw.line([point(k, -256), point(k, 256)], line)
        draw.line([point(-256, k), point(256, k)], line)
    x, foot = w - 26, min(h - 8, point(0, 0)[1])
    for width, a, b in [(8, 0, 12), (10, 12, 24), (6, 24, 32)]:
        draw.rectangle((x-width*scale/2, foot-b*scale, x+width*scale/2, foot-a*scale),
                       fill="#637e92" if night else "#829fb1")
    color, alpha, ss = core.render(parts, YAW, pitch, scale, SIZE, 0, ss=2, target=target)
    canvas.paste(core.compose(color, alpha, ss), mask=Image.fromarray(alpha).convert("L").resize(SIZE, Image.Resampling.BOX))
    return canvas


def render(model, clip, base, hit, view):
    core = renderer()
    for bone in model.bones:
        issue = paths_cmd.why_not(bone, clip)
        if issue:
            raise ValueError(issue)
    channels = {(a.uuid, c): a.channel(c) for a in clip.animators for c in ("rotation", "position", "scale")}
    n = max(1, round(clip.length * 20))
    times = [i * clip.length/n for i in range(n)]
    if clip.loop != "loop":
        times[-1] = clip.length
    delay = [10*(round((i+1)*100*clip.length/n) - round(i*100*clip.length/n)) for i in range(n)]
    for night, label in enumerate(("day", "night")):
        images = textures(model, night)
        poses = [list(pose(model, channels, images, t)) for t in times]
        if view is None:
            view = core.fit([part for parts in poses for part in parts], SIZE, pitch=20, yaws=[YAW], margin=.76)
        frames = [frame(core, parts, view, night) for parts in poses]
        w, h = SIZE
        sheet = Image.new("RGB", (4*w, math.ceil(n/4)*(h+24)), "#152135")
        draw = ImageDraw.Draw(sheet)
        for i, (f, t) in enumerate(zip(frames, times)):
            active = any(a <= t <= b for a, b in hit)
            if active:
                ImageDraw.Draw(f).rectangle((0, 0, w-1, h-1), outline="#ff794c", width=4)
            x, y = i%4*w, i//4*(h+24)
            sheet.paste(f, (x, y))
            draw.text((x+8,y+h+5), f"{i+1:02d}   {t:.3f} s" + ("   HIT" if active else ""), fill="white")
        core.save_gif(frames, str(base)+f"_{label}.gif", delay)
        sheet.save(str(base)+f"_{label}.png")
    return view

def contacts(core, model, clip, times, base):
    """The landing paw has just descended to its lowest point, then stays planted."""
    channels = stride_cmd._channels(clip)
    paws = stride_cmd.feet(model)
    images = textures(model, False)
    w, h = 560, 390
    sheet = Image.new("RGB", (2*w, math.ceil(len(times)/2)*h), "#122036")
    draw = ImageDraw.Draw(sheet)
    animation = {(a.uuid, c): a.channel(c) for a in clip.animators for c in ("rotation", "position", "scale")}
    for i, t in enumerate(times):
        def descent(paw):
            prev, now, later = [stride_cmd.position(paw, channels, s % clip.length)[1]
                                for s in (t-.08, t, t+.08)]
            return prev - now - abs(later - now)

        paw = max(paws, key=descent, default=None)
        if not paw or descent(paw) <= 0:
            raise ValueError(f"No landing foot at {t:g} s")
        center = FLIP @ np.array(stride_cmd.position(paw, channels, t))
        yaw = 82 if center[0] < 0 else -82
        parts = list(pose(model, animation, images, t))
        view = core.fit(parts, (w, h-65), pitch=6, yaws=[yaw], margin=.85)
        image = core.shot(parts, yaw, (w, h-65), view, bg=(199, 216, 229))
        x, y = i%2*w, i//2*h
        sheet.paste(image, (x, y))
        projected = core.rot_matrix(6,0,0) @ core.rot_matrix(0,yaw,0) @ (center-view["target"])
        px, py = x+w/2+projected[0]*view["scale"], y+(h-65)/2-projected[1]*view["scale"]
        draw.ellipse((px-32, py-32, px+32, py+32), outline="#ff6428", width=4)
        draw.text((x+20,y+h-47), f"{t:.2f} s    {paw.name.replace('_',' ').title()}",
                  fill="#ffffff", font=ImageFont.truetype("arial.ttf", 25) if sys.platform=="win32" else ImageFont.load_default())
    sheet.save(str(base)+"_contacts.png")



def fingerprint(path, name, hit):
    data = json.loads(path.read_text(encoding="utf-8"))
    data["animations"] = [clip for clip in data["animations"] if clip["name"] == name]
    return hashlib.sha256(json.dumps([data, hit], sort_keys=True).encode()).hexdigest()


def page(folder, history):
    lines = ['<!doctype html><meta charset=utf-8><title>Motion review</title>',
             '<style>body{background:#121d2d;color:#edf6ff;font:16px system-ui;margin:3vw}'
             'section{display:flex;gap:2vw}article{flex:1;min-width:0}img{width:49%;max-width:520px}'
             'a{color:#88dfeb}small{color:#acc1d5}</style><h1>Motion review</h1>'
             '<small>Day and night previews / 1 block grid / 2 block figure / orange marks hit windows</small>']
    for name, revisions in history.items():
        lines.append(f"<h2>{html.escape(name)}</h2><section>")
        for rev in revisions[-2:]:
            base = f"{name}_v{rev['version']}"
            lines.append(f"<article><h3>Version {rev['version']} · {rev['duration']} s · "
                         f"{'Approved' if rev.get('approval') else 'Awaiting review'}</h3>")
            for light in ("day", "night"):
                lines.append(f'<a href="{base}_{light}.png"><img alt="{light}" src="{base}_{light}.gif"></a>')
            lines.append(f'<p><a href="{base}_day.png">Day frames</a> / '
                         f'<a href="{base}_night.png">Night frames</a></p>')
            if rev.get("contacts"):
                lines.append(f'<a href="{base}_contacts.png"><img style="width:100%;max-width:none" src="{base}_contacts.png" alt="Paw contacts"></a>')
            for note in rev["notes"]:
                lines.append(f"<p>{note['time']:g} s · {html.escape(note['words'])}</p>")
            lines.append("</article>")
        lines.append("</section>")
    (folder / "index.html").write_text("\n".join(lines), encoding="utf-8")


def update(args, root=ROOT):
    for key in (args.task, args.animation):
        if not re.fullmatch(r"[A-Za-z0-9_][\w.-]*", key):
            raise ValueError(f"Invalid name {key}")
    task = root / "content/mobs" / args.task
    folder = task / "review"
    folder.mkdir(exist_ok=True)
    manifest = folder / "history.json"
    history = json.loads(manifest.read_text(encoding="utf-8")) if manifest.exists() else {}
    revisions = history.setdefault(args.animation, [])
    current = revisions[-1] if revisions else None
    item = "animation:" + args.animation
    if args.action == "render":
        source = args.file.resolve()
        model = load(source)
        clip = next((a for a in model.animations if a.name == args.animation), None)
        if not clip or clip.length <= 0:
            raise ValueError("Expected a named animation with positive duration")
        if any(not 0 <= a <= b <= clip.length for a, b in args.hit):
            raise ValueError("Hit window outside clip")
        digest = fingerprint(source, args.animation, args.hit)
        times = getattr(args, "contact", [])
        if any(not 0 <= t <= clip.length for t in times):
            raise ValueError("Contact outside clip")
        location = str(source.relative_to(root) if source.is_relative_to(root) else source)
        if current and current["digest"] == digest and current.get("contacts", []) == times:
            current["source"] = location
        else:
            version = len(revisions)+1
            view = render(model, clip, folder / f"{args.animation}_v{version}", args.hit, current and current["view"])
            if times:
                contacts(renderer(), model, clip, times, folder / f"{args.animation}_v{version}")
            if (task / "task.json").exists():
                approvals = json.loads((task / "task.json").read_text(encoding="utf-8"))["approvals"]
                if item in approvals:
                    subprocess.run([sys.executable, "-m", "infinity", "task", "withdraw", args.task, item], check=True)
            revisions.append(dict(version=version, source=location, duration=clip.length, digest=digest,
                                  contacts=times, view=view, yaw=YAW, size=SIZE, hit=args.hit, notes=[]))
    else:
        if not current or not args.words.strip():
            raise ValueError("Render first and supply the user's words")
        if args.action == "note":
            if not 0 <= args.time <= current["duration"]:
                raise ValueError("Note outside clip")
            current["notes"].append(dict(time=args.time, words=args.words))
            label = f"{args.time:g} s"
        else:
            if current["digest"] != fingerprint(root / current["source"], args.animation, current["hit"]):
                raise ValueError("Source changed. Render again before approval.")
            subprocess.run([sys.executable, "-m", "infinity", "task", "approve", args.task, item, args.words], check=True)
            current["approval"] = args.words
            label = "approved"
        with (task / "decisions.md").open("a", encoding="utf-8") as out:
            out.write(f"\n- {args.animation} v{current['version']} ({label}) {args.words}\n")
    tmp = manifest.with_suffix(".tmp")
    tmp.write_text(json.dumps(history, indent=2)+"\n", encoding="utf-8")
    tmp.replace(manifest)
    page(folder, history)
    return folder / "index.html"


def main(argv=None):
    parser = argparse.ArgumentParser(prog="infinity mobtool review")
    commands = parser.add_subparsers(dest="action", required=True)
    for command in ("render", "note", "approve"):
        sub = commands.add_parser(command)
        sub.add_argument("task")
        if command == "render":
            sub.add_argument("file", type=Path)
            sub.add_argument("--contact", type=float, nargs="+", default=[])
            sub.add_argument("--hit", action="append", type=float, nargs=2, default=[])
        sub.add_argument("animation")
        if command == "note":
            sub.add_argument("time", type=float)
        if command != "render":
            sub.add_argument("words")
    try:
        print(update(parser.parse_args(argv)))
        return 0
    except (ValueError, OSError, subprocess.CalledProcessError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    sys.exit(main())

