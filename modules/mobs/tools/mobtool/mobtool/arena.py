"""Test structures in loaded, empty overworld air. Reset only repairs missing blocks."""
import argparse
import json
import re
from pathlib import Path


def plan(brief):
    arena = brief["arena"]
    if not isinstance(arena, dict):
        raise ValueError("arena needs center [x,y,z], width, depth and optional obstacles and water")
    x, y, z = arena["center"]
    w, d = arena["width"], arena["depth"]
    if any(type(n) is not int for n in (x, y, z, w, d)):
        raise ValueError("coordinates and sizes must be whole numbers")
    if not (15 <= w <= 49 and 15 <= d <= 49 and 128 <= y <= 300 and max(abs(x), abs(z)) <= 10000):
        raise ValueError("use a 15-49 block arena near spawn at floor height 128-300")
    left, rear = x-w//2, z-d//2
    right, front = left+w-1, rear+d-1
    commands = []

    def fill(a, b, c, u, v, t, block):
        commands.append(f"fill {a} {b} {c} {u} {v} {t} minecraft:{block} keep")

    fill(left,y,rear,right,y,front,"smooth_stone")
    for side in (left,right):
        fill(side,y+1,rear,side,y+4,front,"glass")
    for end in (rear,front):
        fill(left+1,y+1,end,right-1,y+4,end,"glass")
    reserved = {(x+i,z+j) for i in range(-2,3) for j in range(-2,7)}
    for key in ("obstacles","water"):
        for spec in arena.get(key, []):
            if len(spec) != (5 if key == "obstacles" else 4) or any(type(n) is not int for n in spec):
                raise ValueError("use [dx,dz,width,depth] for pools and append height for obstacles")
            dx, dz, width, depth = spec[:4]
            height = spec[4] if key == "obstacles" else 1
            a,c = x+dx,z+dz
            u,t = a+width-1,c+depth-1
            margin = int(key == "water")
            if not (left < a-margin <= u+margin < right and rear < c-margin <= t+margin < front
                    and width > 0 and depth > 0 and 1 <= height <= 8):
                raise ValueError("object must fit inside arena walls")
            cells = {(i,j) for i in range(a-margin,u+margin+1) for j in range(c-margin,t+margin+1)}
            if reserved & cells:
                raise ValueError("overlapping objects or spawn lane")
            reserved.update(cells)
            if key == "water":
                for edge in (a-1,u+1):
                    fill(edge,y+1,c-1,edge,y+1,t+1,"stone")
                for edge in (c-1,t+1):
                    fill(a,y+1,edge,u,y+1,edge,"stone")
                fill(a,y+1,c,u,y+1,t,"water")
            else:
                fill(a,y+1,c,u,y+height,t,"stone_bricks")

    # Equal adjacent slices propagate the known air block across the entire volume.
    probe = (f"execute if block {left} {y} {rear} minecraft:air "
             f"if blocks {left} {y} {rear} {right-1} {y} {rear} {left+1} {y} {rear} all "
             f"if blocks {left} {y} {rear} {right} {y} {front-1} {left} {y} {rear+1} all "
             f"if blocks {left} {y} {rear} {right} {y+11} {front} {left} {y+1} {rear} all "
             "run time query gametime")
    return {"spawn":[x,y+1,z], "cameras":{"front":[x,y+5,front-1,180,10],
            "side":[right-1,y+5,z,90,10], "top":[x,y+18,z,0,90]}, "probe":probe, "commands":commands}


def read(path):
    return plan(json.loads(path.read_text(encoding="utf-8-sig")))


def apply(live, layout, reset=False):
    if not reset:
        response = live.command(layout["probe"])
        if not re.search(r"\btime is \d+", str(response), re.I):
            raise ValueError(f"cannot confirm empty loaded overworld volume: {response}")
    for command in layout["commands"]:
        reply = str(live.command(command))
        if not re.search(r"\bfilled [1-9]\d* block", reply, re.I) and not (reset and "no blocks" in reply.lower()):
            raise ValueError(f"{command}: {reply}")


def main(argv):
    parser = argparse.ArgumentParser(prog="mobtool arena", description=__doc__)
    parser.add_argument("action", choices=["plan","build","reset"])
    parser.add_argument("brief", type=Path, help="JSON brief with structured arena")
    args = parser.parse_args(argv)
    layout = read(args.brief)
    if args.action != "plan":
        from .live import Live
        receipt = args.brief.with_suffix(".arena.json")
        if args.action == "reset":
            if json.loads(receipt.read_text()) != layout:
                parser.error("reset requires the original arena plan")
        elif receipt.exists():
            parser.error("arena already built, use reset")
        with Live() as live:
            apply(live, layout, args.action == "reset")
        if args.action == "build":
            with receipt.open("x") as stream:
                json.dump(layout, stream)
    print(json.dumps(layout, indent=2))
    return 0

