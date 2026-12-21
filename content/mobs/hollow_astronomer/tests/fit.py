import sys, json, time
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "art/src"))
import anims, model as M, numpy as np
from rcon import Rcon
from render import apply_transforms
iid=sys.argv[1]; r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1])
rows={}
for atk,clip,times in (("call_vexes","cast_summon",(0.3,0.9,1.2,1.8,2.4,2.8)),("star_bolts","cast_bolt",(0.4,0.8,1.6))):
    for sec in times:
        r(f"ie pose {iid} off"); time.sleep(.3); r(f"ie move {iid} world 5000 150 5000 180"); r(f"ie pose {iid} {atk} {sec} Doom_950"); time.sleep(sec+1.2)
        m=next(i for i in js("ie list live")["items"] if i.get("id")==iid); parts=js(f"ie debug {iid} hitbox").get("parts") or js(f"ie debug {iid} hitbox")["parts"]
        W=M.world(anims.poses(clip)[round(m["attack-at"]*50)]); yaw=np.radians(m["yaw"]); c,s=np.cos(yaw),np.sin(yaw)
        for b,p in parts.items():
            d=np.array((p[0]-m["x"],p[1]+p[4]/2-m["y"],p[2]-m["z"]))*16
            got=np.array((d[0]*c+d[2]*s,d[1],-d[0]*s+d[2]*c))
            piv=np.array(M.BONES[b][1],float); R,t=W[b]; Rp=W[M.BONES[b][0]][0] if M.BONES[b][0] else np.eye(3)
            rows.setdefault(b,[]).append((got-(R@piv+t),Rp.T@R,R,piv))
r(f"ie pose {iid} off")
for b,q in rows.items():
    pts=[apply_transforms(np.array([(np.array(z["from"],float),np.array(z["to"],float))[k>>i&1][i] for i in range(3)]),z["tr"]) for z in M.REST[b] for k in range(8)]
    o=(np.min(pts,0)+np.max(pts,0))/2-q[0][3]
    A=np.concatenate([L-R for _,L,R,_ in q]); y=np.concatenate([g-L@o for g,L,R,_ in q])
    a,*_=np.linalg.lstsq(A,y,rcond=None); res=np.sqrt(np.mean(np.sum((A@a-y).reshape(-1,3)**2,1)))/16
    tru=np.sqrt(np.mean([np.sum((g-R@o)**2) for g,L,R,_ in q]))/16
    print(f"{b:13s} measured error {tru:.2f} | left after fitting {res:.2f} | item offset {np.round(a/16,2)} blocks | pivot {np.round(q[0][3]/16,2)}")
