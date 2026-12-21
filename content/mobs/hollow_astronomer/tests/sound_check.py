"""Plays every sound the mob has to one listening player, naming each on their screen first.
usage: sound_check.py <player>   The player should be in creative, so nothing fights back."""
import json
import sys
import time

from rcon import Rcon

who = sys.argv[1]
r = Rcon()


def js(c):
    d = json.loads(r(c).split("IE ", 1)[1])
    if not d["ok"]:
        raise SystemExit(f"{c}: {d['error']}")
    return d


def say(big, small):
    r(f"title {who} times 5 50 10")
    r(f"title {who} subtitle {json.dumps({'text': small})}")
    r(f"title {who} title {json.dumps({'text': big})}")
    time.sleep(3)


def played():
    return js("ie stats")["sounds"]


def step(big, small, command, seconds):
    say(big, small)
    before = played()
    command()
    time.sleep(seconds)
    print(f"{big:14s} {played() - before} sounds played", flush=True)


for m in js("ie list live")["items"]:
    js(f"ie remove {m['id']}")
r(f"tp {who} 5000 151 4993 0 -5")
time.sleep(1)
mob = js("ie spawn hollow_astronomer world 5000 150 5004 180 --no-ai")
i = mob["id"]
step("1 Idle", "low crystal hum, then a breath of air", lambda: None, 8)
step("2 Gliding", "slow wing beats", lambda: js(f"ie play {i} walk"), 6)
step("3 Star bolts", "charge, then three shots, each a little higher", lambda: js(f"ie attack {i} star_bolts {who}"), 6)
step("4 Staff sweep", "breath in, then a deep swoosh", lambda: js(f"ie attack {i} staff_sweep {who}"), 5)
step("5 Call vexes", "summoning chant, then the cast", lambda: js(f"ie attack {i} call_vexes {who}"), 6)
r("kill @e[type=minecraft:vex,x=5000,y=151,z=5000,distance=..60]")
entity = next(m for m in js("ie list live")["items"] if m["id"] == i)["entity"]
step("6 Hurt", "bony rattle", lambda: r(f"damage {entity} 5 minecraft:generic"), 3)
step("7 Death", "groan, power fading, bones hitting the floor", lambda: js(f"ie kill {i}"), 7)
r("kill @e[type=minecraft:vex,x=5000,y=151,z=5000,distance=..60]")
say("Done", "tell Claude what you thought")
print("left", js("ie stats")["mobs"], "mobs")
