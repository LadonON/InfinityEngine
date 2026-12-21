"""The engine's own tick time with 25 bots on the flat arena: no mobs, one, five, then five that can't act.
/ie stats covers the last 100 ticks, so one sample every 5 s counts each tick once.
usage: tick_cost.py <label>   (start a 25-bot idle swarm of 330 s beside it; if it ends first, the last mobs are saved with their chunk)"""
import json
import re
import statistics as st
import sys
import time

from rcon import Rcon

r = Rcon()
js = lambda c: json.loads(r(c).split("IE ", 1)[1])
online = lambda: int(re.search(r"There are (\d+)", r("list")).group(1))
t = time.time()
while online() < 25 and time.time() - t < 120:
    time.sleep(.5)
print(sys.argv[1], "| online", online(), flush=True)
r("effect give @a minecraft:resistance infinite 4 true")
r("effect give @a minecraft:regeneration infinite 4 true")
BOTS = "@a[name=!Doom_950]"  # the real client stays where it is
r(f"tp {BOTS} 5000 150 4990")
r(f"spreadplayers 5000 4992 1 12 false {BOTS}")
time.sleep(5)
if js("ie stats")["mobs"]:
    sys.exit("mobs are already alive here, left from another run: remove them first (/ie list live)")


def run(label, n, flags="", seconds=40):
    ids = [js(f"ie spawn hollow_astronomer world {5000 + (k - n // 2) * 6} 150 5004 180 {flags}".strip())["id"] for k in range(n)]
    time.sleep(6)
    rows, before = [], js("ie stats")
    for _ in range(seconds // 5):
        time.sleep(5)
        s = js("ie stats")
        rows.append((s["task-us"], s["ranged"]))
    after = js("ie stats")
    part = lambda k: [a[k] / 1000 for a, _ in rows]
    print(f"{label:14s} avg {st.mean(part('avg')):5.2f} ms (samples {min(part('avg')):.2f} to {max(part('avg')):.2f})  p50 {st.median(part('p50')):5.2f}"
          f"  p95 {st.median(part('p95')):5.2f}  max {max(part('max')):5.2f}  particles {after['particles'] - before['particles']}"
          f"  online {online()}", flush=True)
    for i in ids:
        r(f"ie remove {i}")
    time.sleep(7)


run("no mobs", 0, seconds=20)
run("1 fighting", 1)
run("5 fighting", 5, seconds=60)
run("5 without AI", 5, "--no-ai", seconds=20)
r(f"tp {BOTS} -1.5 120 -14.5")  # bots that log in this far out next time are kicked for sending too many packets
