"""Engine tick cost of the bolt trail: the same fight with each version of mob.yml, 25 bots, one and five mobs."""
import json,re,time,shutil
from rcon import Rcon
r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1]); online=lambda:int(re.search(r"There are (\d+)",r("list")).group(1))
LIVE="C:/Users/Landon/Documents/Projects/InfinityEngine/server/plugins/infinityengine/mobs/hollow_astronomer/mob.yml"
t=time.time()
while online()<24 and time.time()-t<120: time.sleep(.5)
r("effect give @a minecraft:resistance infinite 3 true"); r("effect give @a minecraft:regeneration infinite 3 true"); x,y,z=-1.5,120.0,-.5
try:
    for rep in (1,2):
        for v in ("dense","nobolt","none"):
            shutil.copy(f"mob_{v}.tmp",LIVE); r("ie refresh"); time.sleep(1.5)
            for n in (1,5):
                ids=[js(f"ie spawn hollow_astronomer world {x+(k-n//2)*6} {y} {z}")["id"] for k in range(n)]; time.sleep(17)
                s=js("ie stats")["task-us"]; print(f"run {rep} {v:7s} {n} mobs: avg {s['avg']/1000:5.2f}  p50 {s['p50']/1000:5.2f}  p95 {s['p95']/1000:5.2f}  max {s['max']/1000:5.2f} ms",flush=True)
                for i in ids: r(f"ie remove {i}")
                time.sleep(4)
finally:
    shutil.copy("../mob.yml",LIVE); r("ie refresh")
