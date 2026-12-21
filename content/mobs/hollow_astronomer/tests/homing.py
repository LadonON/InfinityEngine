"""Does a bolt follow a player who steps aside? The bot moves `step` blocks sideways `wait` s after the first bolt appears."""
import json,time
from rcon import Rcon
r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1])
r("ie spawns disable hollow_astronomer"); r("forceload add 4976 4976 5023 5023"); r("gamemode survival Mem0"); r("attribute Mem0 max_health base set 200")
r("tp Mem0 5000.0 150 4985 0 0"); time.sleep(2); iid=js("ie spawn hollow_astronomer world 5000 150 5000 180 --no-ai")["id"]; time.sleep(1.5)
try:
    for step,wait in ((0,0),(3,.1),(3,.6),(5,.1),(5,.8),(8,.1),(8,.9)):
        r(f"ie move {iid} world 5000 150 5000 180"); r("tp Mem0 5000.0 150 4985 0 0"); r("effect give Mem0 instant_health 1 10"); time.sleep(1.5)
        tick=js("ie stats")["tick"]; r(f"ie attack {iid} star_bolts Mem0"); t=time.time()
        while js("ie stats")["ranged"]<1 and time.time()-t<3: time.sleep(.01)
        time.sleep(wait)
        if step: r(f"tp Mem0 {5000.0+step} 150 4985 0 0")
        time.sleep(5); h=[x for x in js(f"ie hits {iid}")["hits"] if x["tick"]>tick]
        print(f"steps {step} blocks aside {wait} s after the first bolt: {len(h)} of 3 bolts hit",flush=True)
finally:
    r(f"ie remove {iid}"); r("gamemode creative Mem0"); r("tp Mem0 -1.5 120 -14.5"); r("forceload remove 4976 4976 5023 5023"); r("ie spawns enable hollow_astronomer"); s=js("ie stats"); print("left over: mobs",s["mobs"],"bolts",s["ranged"])
