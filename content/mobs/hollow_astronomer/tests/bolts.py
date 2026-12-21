import json,re,sys,time
from rcon import Rcon
r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1]); iid=sys.argv[1]
r("gamemode survival AstroBot"); r("kill @e[type=vex]")
for d in (7,12,16,23):
    r(f"ie pose {iid} off"); r(f"ie move {iid} world 5000 150 5000 180"); r(f"tp AstroBot 5000.0 150 {5000-d} 0 0"); r("effect give AstroBot instant_health 1 10"); time.sleep(1.2)
    r(f"ie attack {iid} star_bolts AstroBot"); time.sleep(5); h=[x for x in js(f"ie hits {iid}")["hits"]]; h=sorted(h,key=lambda x:x["tick"])[-3:]
    print(d,"blocks:",[(x["tick"]-h[0]["tick"],x["health-before"]-x["health-after"]) for x in h])
# a player stepping sideways as each bolt comes
