"""Sends every bot that joins back to world spawn, for `seconds`, so nobody rejoins at an old test spot."""
import re,sys,time
from rcon import Rcon
r=Rcon(); t=time.time(); done=set()
while time.time()-t<float(sys.argv[1]):
    for n in r("list").split("online:")[-1].replace("\n","").split(","):
        n=n.strip()
        if n.startswith(("Swarm","Mem")) and n not in done: r(f"tp {n} -1.5 120 -14.5"); r(f"effect give {n} resistance infinite 3 true"); r(f"effect give {n} regeneration infinite 3 true"); done.add(n)
    pass
print("sent home",len(done))
