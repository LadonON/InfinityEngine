"""Puts N mobs with AI among the load bots once they have joined, keeps the bots alive, and samples /ie stats.
usage: load.py <mobs> <seconds>"""
import json,re,sys,time
from rcon import Rcon
r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1]); n,secs=int(sys.argv[1]),float(sys.argv[2])
online=lambda: int(re.search(r"There are (\d+)",r("list")).group(1)); t=time.time()
while online()<24 and time.time()-t<120: time.sleep(.5)
print("online",online()); r("effect give @a minecraft:resistance infinite 3 true"); r("effect give @a minecraft:regeneration infinite 3 true")
who=re.search(r"online: *(.*)",r("list")).group(1).split(", ")[0].strip(); x,y,z=[float(v) for v in re.findall(r"-?\d+\.\d+",r(f"data get entity {who} Pos").split("data:")[1])]
print("bots near",x,y,z); ids=[]
for k in range(n):
    ids.append(js(f"ie spawn hollow_astronomer world {x+(k-n//2)*6} {y} {z+14}")["id"]); time.sleep(.6)
t=time.time(); S=[]; atk=set(); seen=0; prev={}
while time.time()-t<secs and online()>5:
    L=js("ie list live")["items"]; s=js("ie stats"); S.append((s["displays"],s["summons"],s["ranged"],s["task-us"]["p95"]))
    for i in L:
        if i.get("attack") and prev.get(i["id"])!=i["attack"]: seen+=1; atk.add(i["attack"])
        if "id" in i: prev[i["id"]]=i.get("attack")
    time.sleep(1)
print("samples",len(S),"| displays max",max(a[0] for a in S),"| summons max",max(a[1] for a in S),"| bolts max",max(a[2] for a in S),"| attacks seen",seen,sorted(atk)); print("stats",json.dumps(js("ie stats")))
for i in ids: print(r("ie remove "+i)[:60])
