#!/bin/bash
# Java Flight Recorder (local file only) over 5 fighting mobs with 25 bots. usage: profile_load.sh <server pid> <out.jfr>
python - <<'P'
import re,time
from rcon import Rcon
r=Rcon(); t=time.time()
while int(re.search(r"There are (\d+)",r("list")).group(1))<24 and time.time()-t<120: time.sleep(.5)
P
sleep 5
"/c/Program Files/Java/jdk-25.0.5.1/bin/jcmd.exe" $1 JFR.start name=ie settings=profile duration=40s filename="$2"
python load.py 5 38
sleep 4
