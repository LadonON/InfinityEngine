"""Spawn rule, arena, hovering, spacing and attack choice with the AI on. Samples the live list for `seconds`."""
import json,re,sys,time
from collections import Counter
import numpy as np
from rcon import Rcon
r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1]); secs=float(sys.argv[1])
num=lambda s:[float(x) for x in re.findall(r"-?\d+\.\d+",s)]
bot=lambda: num(r("data get entity AstroBot Pos").split("data:")[1])
info=lambda: js("ie spawns info hollow_astronomer")
print("bot outside the arena: alive", info()["alive"]); r("tp AstroBot 5000 150 4985 0 0"); t0=time.time()
while info()["alive"]<1 and time.time()-t0<10: time.sleep(.05)
print(f"bot inside: alive {info()['alive']} after {time.time()-t0:.1f} s; last: {info()['last']}")
m=lambda: next((i for i in js("ie list live")["items"] if i.get("spawn")=="hollow_astronomer"),None)
iid=m()["id"]; open("fight.tmp","w").write(iid)
S=[];starts=[];prev=None;spots=[(5000,4985),(5010,4990),(5019,4981),(4981,5019),(4990,5005),(5000,4996)];k=0;t1=time.time();nx=t1+secs/6
while time.time()-t1<secs:
    q=m()
    if not q: print("gone"); break
    p=bot(); S.append((q["x"],q["y"],q["z"],np.hypot(q["x"]-p[0],q["z"]-p[2]),q["state"]))
    a=q.get("attack")
    if a and a!=prev: starts.append((round(time.time()-t1,1),a,round(S[-1][3],1)))
    prev=a
    if time.time()>nx: k+=1; nx+=secs/6; r(f"tp AstroBot {spots[k%6][0]} 150 {spots[k%6][1]}")
    time.sleep(.05)
A=np.array([s[:4] for s in S],float)
print("x",A[:,0].min(),A[:,0].max(),"y",A[:,1].min(),A[:,1].max(),"z",A[:,2].min(),A[:,2].max(),"(arena 4980..5020, 150..166)")
calm=A[[s[4]!="attack" for s in S]]; print("height when not attacking: median",np.median(calm[:,1])-150,"| distance to the player: 10%/50%/90%",np.round(np.percentile(A[:,3],(10,50,90)),1))
print("attacks (time, attack, distance):",starts); print("count",Counter(a for _,a,_ in starts)); print("max summons seen / stats:",{k:v for k,v in js("ie stats").items() if "summon" in k or "capped" in k or k=="task-us"})
