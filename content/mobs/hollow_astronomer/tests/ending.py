import json,re,time
from rcon import Rcon
r=Rcon(); js=lambda c: json.loads(r(c).split("IE ",1)[1]); st=lambda *k:{x:js("ie stats")[x] for x in k}
iid=open("fight.tmp").read().strip(); me=lambda: next((i for i in js("ie list live")["items"] if i.get("id")==iid),None)
print("bar viewers near:",st("bars","bar-viewers")); r("tp Doom_950 5000 150 4925"); time.sleep(1.5); print("client 60+ blocks away:",st("bars","bar-viewers")); r("tp Doom_950 5003 152 4984 45 5"); time.sleep(1.5); print("back:",st("bars","bar-viewers"))
r("gamemode creative AstroBot"); time.sleep(4); ent=me()["entity"]
h=me()["health"]; print(r(f"damage {ent} 30 minecraft:player_attack by Doom_950")); 
for _ in range(6): q=me(); print("  after 30 damage:",h,"->",q["health"],"| reacting:",q.get("reacting"),"| state",q["state"]); time.sleep(.1)
r("gamemode survival AstroBot"); time.sleep(3)
print("before death:",st("mobs","summons","bars","trackers","displays")); p=me(); print("y at death",p["y"]); r(f"damage {ent} 2000 minecraft:player_attack by Doom_950"); t=time.time(); open("killed.tmp","w").write(str(t))
for _ in range(9): q=me(); print(f"  {time.time()-t:.1f} s:",q and (q["state"],round(q["y"],2)),js("ie stats")["summons"],"summons"); time.sleep(.6)
print("after:",st("mobs","summons","bars","bar-viewers","trackers","displays","effects","trails"))
r("gamemode creative AstroBot"); r("tp AstroBot 5000 150 4970"); r("gamemode survival AstroBot"); r("tp AstroBot 5000 150 4985"); time.sleep(1)
i=js("ie spawns info hollow_astronomer"); print(f"re-entering {time.time()-t:.0f} s after the death:",i["alive"],i["respawning"],i["last"])
