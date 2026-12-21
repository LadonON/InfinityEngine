import re,time,sys,json
from rcon import Rcon
r=Rcon(); iid,who=sys.argv[1:3]; num=lambda s:[float(x) for x in re.findall(r"-?\d+\.\d+",s)]
r(f"ie pose {iid} off"); r(f"ie move {iid} world 5000 150 5000 180"); r(f"gamemode survival {who}"); r(f"tp {who} 5000 150 4996 0 0"); time.sleep(1)
p=num(r(f"data get entity {who} Pos").split("data:")[1]); print(r(f"ie attack {iid} staff_sweep {who}")[:90])
top=p[1]
for _ in range(50): top=max(top,num(r(f"data get entity {who} Pos").split("data:")[1])[1]); time.sleep(.04)
q=num(r(f"data get entity {who} Pos").split("data:")[1]); print(who,"from",p,"to",q,"pushed",round(((p[0]-q[0])**2+(p[2]-q[2])**2)**.5,2),"blocks, rose",round(top-p[1],2)); r(f"gamemode creative {who}")
