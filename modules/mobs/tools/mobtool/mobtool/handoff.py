"""Run a dedicated test session or compare a mob already deployed to the arena."""
import argparse
import hashlib
import json
import math
import re
import subprocess
import sys
import time
from pathlib import Path

from PIL import Image, ImageChops, ImageStat

from . import arena, inspect_cmd, stride_cmd
from .live import ROOT, Live
from .model import load
from .review import fingerprint


def difference(actual, reference, output):
    with Image.open(actual) as shot, Image.open(reference) as original:
        frame = shot.convert("RGB")
        target = original.convert("RGB")
        if frame.size != target.size:
            raise ValueError("Reference must be a matching 1280x720 client view")
        delta = ImageChops.difference(frame, target)
        delta.save(output)
        return round(sum(ImageStat.Stat(delta).mean) / (3 * 255), 5)


def verify_review(folder, model):
    approvals = json.loads((folder / "task.json").read_text(encoding="utf-8"))["approvals"]
    history = json.loads((folder / "review/history.json").read_text(encoding="utf-8"))
    for item in ("model", "textures"):
        if item not in approvals:
            raise ValueError(f"Missing approval: {item}")
    for clip in model.animations:
        if "animation:" + clip.name not in approvals or not history.get(clip.name):
            raise ValueError("Unreviewed clip " + clip.name)
        rev = history[clip.name][-1]
        if not rev.get("approval") or fingerprint(model.path, clip.name, rev["hit"]) != rev["digest"]:
            raise ValueError("Changed or unapproved clip " + clip.name)


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mob")
    parser.add_argument("brief", type=Path, help="structured arena brief")
    parser.add_argument("--test", action="store_true", help="temporary diagnostic spawn without approval")
    parser.add_argument("--existing", action="store_true", help="use running server with client already joined")
    parser.add_argument("--player", required=True)
    parser.add_argument("--model")
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--reference", type=Path, help="previously approved client capture")
    parser.add_argument("--threshold", type=float, default=.05)
    parser.add_argument("--budget", type=int, default=90)
    args = parser.parse_args(argv)
    if not all(re.fullmatch("[a-zA-Z0-9_]+", s) for s in (args.player, args.mob, args.model or args.mob)):
        parser.error("Use simple player and mob names")
    layout = arena.read(args.brief)
    receipt = args.brief.with_suffix(".arena.json")
    if not receipt.exists() or json.loads(receipt.read_text()) != layout:
        parser.error("Build this arena first")
    folder = ROOT / "content/mobs" / args.mob
    args.out.mkdir(parents=True, exist_ok=False)

    def tool(*words):
        subprocess.run([sys.executable, "-m", "mobtool", *words], cwd=ROOT, check=True)

    with Live() as live:
        running = live.call("server_status")["running"]
        if running != args.existing:
            parser.error("Use --existing for a running server, otherwise start from a stopped test server")
        if not running:
            tool("build", args.mob)
        model = load(folder / "models" / ((args.model or args.mob) + ".bbmodel"))
        if not args.test:
            verify_review(folder, model)
        if not running:
            tool("sync", args.mob)
            live.call("server_restart")
            tool("pack")
            gate = live.call("gate_resource_pack")
            if not gate["pass"]:
                raise RuntimeError(gate["issues"])
            sha = live.call("serve_pack")
            live.call("server_restart")
            joined = live.call("client_join")
            if joined["player"] != args.player:
                raise ValueError("Wrong player")
        else:
            sha = hashlib.sha1((ROOT / ".mcflow/packs/mobs.zip").read_bytes()).hexdigest()
        x, y, z = layout["spawn"]
        live.command(f"tp {args.player} {x} {y+5} {z+10} 180 20")
        time.sleep(2)
        iid = live.command(f"ie spawn {args.mob} world {x} {y} {z} 0 --no-ai")["id"]
        try:
            stride = stride_cmd.stride(model).get("walk_speed") or 0
            low, high = inspect_cmd._bounds(model.cubes)
            width, height = [(high[i] - low[i]) / 16 for i in (0,1)]
            report = live.command(f"ie doctor {iid} {stride} {width} {height} {args.budget} {sha}")
            radius = max(8, height * 2.1)
            dx = math.sin(math.radians(42)) * radius
            dz = math.cos(math.radians(42)) * radius
            eye = y + height / 2 + radius * math.tan(math.radians(20)) - 1.62
            live.command(f"tp {args.player} {x+dx} {eye} {z+dz} 138 20")
            time.sleep(2)
            shot = Path(live.call("client_screenshot", task="handoff", label=iid))
            report["capture"] = str(shot)
            report["comparison"] = "no reference"
            if args.reference:
                score = difference(shot, args.reference, args.out / "diff.png")
                report.update(comparison="pass" if score <= args.threshold else "review", difference=score)
            data = json.dumps(report, indent=2)
            (args.out / "report.json").write_text(data, encoding="utf-8")
            print(data)
            return int(report["comparison"] == "review" or report["model"] != model.path.stem)
        finally:
            live.command(f"ie remove {iid}")
