"""Plays an attack without freezing it and samples the engine's box centres as fast as RCON allows, then compares
each sample with the clip. The clip time is fitted once for the run, so a fixed delay doesn't count as an error.
usage: live_boxes.py <instance id> <attack> <clip> [mode]   mode: attack (default) or idle"""
import json
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "art/src"))
import anims
import model as M
from export_bbmodel import hit_bones
import numpy as np
from rcon import Rcon
from render import apply_transforms

iid, attack, clip = sys.argv[1:4]
r = Rcon()
js = lambda c: json.loads(r(c).split("IE ", 1)[1])
live = lambda: next(i for i in js("ie list live")["items"] if i.get("id") == iid)
centre = {}
for b, ps in M.REST.items():
    pts = [apply_transforms(np.array([(np.array(q["from"], float), np.array(q["to"], float))[k >> i & 1][i] for i in range(3)]), q["tr"]) for q in ps for k in range(8)]
    if pts:
        centre[b] = (np.min(pts, 0) + np.max(pts, 0)) / 2
for n, (b, c, _) in hit_bones().items():
    centre[n] = (b, c)
frames = anims.poses(clip)
world = []
for p in frames:
    W = M.world(p)
    world.append({n: W[c[0]][0] @ c[1] + W[c[0]][1] if isinstance(c, tuple) else W[n][0] @ c + W[n][1] for n, c in centre.items()})
r(f"ie pose {iid} off"); time.sleep(1.5)
samples, on = [], False
if attack != "-":
    print(r(f"ie attack {iid} {attack} AstroBot")[:160])
for _ in range(400):
    m = live()
    if attack != "-" and m.get("attack") != attack:
        if samples: break
        continue
    parts = js(f"ie debug {iid} hitbox").get("parts")
    if parts and live().get("attack-at") == m.get("attack-at"):  # both read in the same tick; a swing moves 2 blocks in one
        samples.append((m.get("attack-at", 0), m, parts))
    if attack == "-" and len(samples) > 60: break
    time.sleep(0.02)
def err(sample, shift):
    at, m, parts = sample
    f = world[int(np.clip(round((at + shift) * 50), 0, len(world) - 1))]
    yaw = np.radians(m["yaw"])
    out = {}
    for b, p in parts.items():
        x, y, z = f[b] / 16
        want = np.array((m["x"] + x * np.cos(yaw) - z * np.sin(yaw), m["y"] + y, m["z"] + x * np.sin(yaw) + z * np.cos(yaw)))
        out[b] = np.linalg.norm(np.array((p[0], p[1] + p[4] / 2, p[2])) - want)
    return out
best = min(np.arange(-0.3, 0.31, 0.02), key=lambda s: np.mean([np.mean(list(err(q, s).values())) for q in samples]))
print(f"{len(samples)} samples, best time shift {best:+.2f} s")
names = list(samples[0][2])
table = np.array([[err(q, best)[b] for b in names] for q in samples])
for b, c in zip(names, table.T):
    k = int(c.argmax())
    print(f"{b:13s} mean {c.mean():.2f}  worst {c.max():.2f} at {samples[k][0]:.2f} s")
# The worst sample again, at the moment of the clip it fits best: a small error there means late or early, not misplaced.
k = int(table.max(1).argmax())
own = min(np.arange(-0.3, 0.31, 0.01), key=lambda s: np.mean(list(err(samples[k], s).values())))
print(f"worst sample, at {samples[k][0]:.2f} s: fits {own - best:+.2f} s away, worst {max(err(samples[k], own).values()):.2f} there")
