"""Brings bots home as they join: one that logs in thousands of blocks out is kicked for sending too many packets.
usage: bots_home.py <seconds>   (start it just before a swarm whose bots last left far from the origin)"""
import sys
import time

from rcon import Rcon

r = Rcon()
end = time.time() + float(sys.argv[1])
while time.time() < end:
    r("execute as @a[name=!Doom_950] at @s unless entity @s[x=-1.5,y=120,z=-14.5,distance=..200] run tp @s -1.5 120 -14.5")
    time.sleep(.02)
print(r("list"))
