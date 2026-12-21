"""A local Java Flight Recorder profile of five fighting mobs on the flat arena, with 25 bots.
usage: profile_fight.py <out.jfr>   (start a 25-bot idle swarm of 100 s beside it)"""
import json, re, subprocess, sys, time
from rcon import Rcon

JCMD = "C:/Program Files/Java/jdk-25.0.5.1/bin/jcmd.exe"
r = Rcon()
js = lambda c: json.loads(r(c).split("IE ", 1)[1])
t = time.time()
while int(re.search(r"There are (\d+)", r("list")).group(1)) < 25 and time.time() - t < 60:
    time.sleep(.5)
r("effect give @a minecraft:resistance infinite 4 true"); r("effect give @a minecraft:regeneration infinite 4 true")
r("execute as @a run tp @s 5000 150 4990"); r("spreadplayers 5000 4992 1 12 false @a"); time.sleep(4)
ids = [js(f"ie spawn hollow_astronomer world {5000 + (k - 2) * 6} 150 5004 180")["id"] for k in range(5)]
time.sleep(4)
pid = next(l.split()[0] for l in subprocess.run([JCMD, "-l"], capture_output=True, text=True).stdout.splitlines() if "paper" in l.lower())
print(subprocess.run([JCMD, pid, "JFR.start", "name=ie", "settings=profile", "duration=50s", f"filename={sys.argv[1]}",
                      "jdk.ExecutionSample#period=1ms", "jdk.NativeMethodSample#period=1ms", "jdk.JavaMonitorEnter#threshold=0ms", "jdk.ThreadPark#threshold=1ms"], capture_output=True, text=True).stdout)
for _ in range(10):
    time.sleep(5); s = js("ie stats"); print(s["task-us"], "ranged", s["ranged"], "summons", s["summons"], flush=True)
time.sleep(3)
for i in ids: r(f"ie remove {i}")
