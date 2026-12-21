"""What makes the engine's tick task slow with several mobs: one variant at a time, same 25 bots."""
import json,re,time
from rcon import Rcon
r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1]); online=lambda:int(re.search(r"There are (\d+)",r("list")).group(1))
t=time.time()
while online()<24 and time.time()-t<120: time.sleep(.5)
r("effect give @a minecraft:resistance infinite 3 true"); r("effect give @a minecraft:regeneration infinite 3 true"); r("difficulty normal")
def run(label,at,n=5,flags="",settle=14,kill_vex=False,spread=6):
    x,y,z=at; ids=[js(f"ie spawn hollow_astronomer world {x+(k-n//2)*spread} {y} {z} 180 {flags}".strip()).get("id") for k in range(n)]
    t=time.time()
    while time.time()-t<settle:
        if kill_vex: r("kill @e[type=vex]")
        time.sleep(.5)
    s=js("ie stats"); print(f"{label:44s} p50 {s['task-us']['p50']/1000:6.2f} ms  p95 {s['task-us']['p95']/1000:6.2f}  mobs {s['mobs']} vexes {s['summons']} states {s['states']}",flush=True)
    for i in ids: r(f"ie remove {i}")
    time.sleep(7)
home=[float(v) for v in re.findall(r"-?\d+\.\d+",r("data get entity @e[type=player,limit=1] Pos").split("data:")[1])]; print("bots at",home)
s=js("ie stats"); print("no mobs p50",s["task-us"]["p50"]/1000)
h=(home[0],home[1],home[2]+14)
run("5 fighting, on the terrain by the bots",h)
run("5 standing still (no AI), same place",h,flags="--no-ai")
run("1 fighting, same place",h,n=1)
run("5 fighting, vexes removed at once",h,kill_vex=True)
r("execute as @a run tp @s 5000 150 4990"); r("spreadplayers 5000 4992 1 12 false @a"); time.sleep(5)
run("5 fighting, flat open arena",(5000,150,5004))
run("5 standing still, flat open arena",(5000,150,5004),flags="--no-ai")
