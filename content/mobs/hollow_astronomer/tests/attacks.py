"""Forces each attack at a standing survival bot and prints what reached it."""
import json, re, sys, time
from rcon import Rcon
r = Rcon(); js = lambda c: json.loads(r(c).split("IE ", 1)[1])
iid, bot = sys.argv[1], "AstroBot"
num = lambda s: [float(x) for x in re.findall(r"-?\d+\.\d+", s)]
pos = lambda: num(r(f"data get entity {bot} Pos").split("data:")[1])
hp = lambda: num(r(f"data get entity {bot} Health").split("data:")[1])[0]
fx = lambda: r(f"data get entity {bot} active_effects").split("data:")[-1].strip()[:160]
def reset(z):
    r(f"ie pose {iid} off"); r(f"ie move {iid} world 5000 150 5000 180"); r(f"effect clear {bot}"); r(f"tp {bot} 5000.0 150 {z} 0 0"); r(f"effect give {bot} minecraft:instant_health 1 10"); time.sleep(1.2)
r(f"gamemode survival {bot}")
print("difficulty:", r("difficulty"))
for attack, z in (("star_bolts", 4988), ("staff_sweep", 4996), ("staff_sweep", 4995.2), ("staff_sweep", 4993.5)):
    reset(z); p0, h0, n0 = pos(), hp(), js(f"ie hits {iid}")["total"]
    print(f"\n== {attack}, player {5000 - z:.1f} blocks away:", r(f"ie attack {iid} {attack} {bot}")[:110])
    t = time.time(); seen = 0
    while time.time() - t < 4.2:
        if attack == "star_bolts":
            b = [i for i in js("ie list live")["items"] if i.get("what") == "star_bolt"]
            if b and not seen: seen = len(b); print("  bolts in the air:", seen, "first seen %.2f s after the order," % (time.time() - t), "speed", round(sum(v * v for v in b[0]["velocity"]) ** .5 * 20, 1), "blocks/s")
        if "slowness" in (e := fx()) and seen != 99: print("  effect:", e); seen = 99
        time.sleep(0.03)
    p1 = pos(); print(f"  health {h0} -> {hp()}, moved {((p1[0]-p0[0])**2 + (p1[2]-p0[2])**2) ** .5:.2f} blocks")
    for h in js(f"ie hits {iid}")["hits"][-(js(f"ie hits {iid}")["total"] - n0) or 99:]: print("  ", json.dumps(h)[:230])
reset(4988); print("\n== call_vexes twice, then a third time")
for k in range(3):
    r(f"ie attack {iid} call_vexes {bot}"); time.sleep(3.6); s = js("ie stats"); print("  summons alive:", s["summons"], "capped:", s["capped-summons"], "| bot health", hp()); r(f"effect give {bot} minecraft:instant_health 1 10")
