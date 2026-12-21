"""Keeps the mob busy while gate_memory runs: hits list full, then spawn with AI by the bots, fight 10 s, kill, repeat.
One more is spawned where no player is, then removed. Its chunk is kept loaded: if it unloaded
first, the removal would miss and the mob would come back with the chunk, since /ie spawn mobs are saved. Its mobs go as soon as the bots leave: the gate counts then, and a live mob holds objects that look like a leak.
Stops when memory.stop exists."""
import json,os,re,time
from rcon import Rcon
r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1]); n=0; far=0
if os.path.exists("memory.stop"): os.remove("memory.stop")
bots=lambda: "Mem" in r("list")  # not the real client, which may stay on
r("forceload add 5000 5000")
while not os.path.exists("memory.stop"):
    if not bots(): time.sleep(.3); continue
    try:
        i=js("ie spawn hollow_astronomer world -1.5 120 -2 180")["id"]; n+=1
        for _ in range(20):
            if os.path.exists("memory.stop") or not bots(): break
            time.sleep(.5)
        if n==1:
            e=next(x for x in js("ie list live")["items"] if x.get("id")==i)["entity"]
            for _ in range(55 if bots() else 0): r(f"damage {e} 0.5 minecraft:generic"); time.sleep(.52)
            print("hits listed",len(js(f"ie hits {i}")["hits"]),flush=True)
        r(f"ie {'kill' if bots() else 'remove'} {i}")
        if n%4==0: f=js("ie spawn hollow_astronomer world 5000 150 5000")["id"]; time.sleep(1); r(f"ie remove {f}"); far+=1
    except Exception as x: print("skip",type(x).__name__,x,flush=True); time.sleep(1)
r("forceload remove 5000 5000")
time.sleep(8); print("spawned and killed",n,"| far ones",far,"|",r("ie stats")[:420])
