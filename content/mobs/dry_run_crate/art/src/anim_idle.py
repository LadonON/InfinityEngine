"""Idle: the lid rocks slowly from side to side and settles. Loops every 2 seconds.

pose_at(t) takes the loop phase, 0 to 1, as `anim.loop` in the 3Dixel core passes it.
For real speed in a GIF use n=50, delay=40 (ms). Keys fall on 0.1 s steps.
"""
import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import model  # puts the skill's core on the path
from anim import track

SECONDS = 2.0
LOOP = True
LID_HALF_WIDTH = 8

# Seconds, degrees. Positive tilt lifts the +x edge.
TILT = [(0, 0), (0.3, 4.5), (0.6, 0), (0.9, -3.5), (1.2, 0), (1.4, 1.5), (1.6, 0), (2.0, 0)]
TWIST = [(0, 0), (0.3, 1.5), (0.9, -1.5), (1.4, 0.5), (1.6, 0), (2.0, 0)]


def pose_at(t):
    phase = lambda keys: [(s / SECONDS, v) for s, v in keys]
    tilt, twist = track(t, phase(TILT)), track(t, phase(TWIST))
    # Raise the lid so the low edge keeps resting on the posts instead of sinking in.
    lift = LID_HALF_WIDTH * math.sin(math.radians(abs(tilt)))
    return {"lid": {"pos": (0, lift, 0), "rot": (0, twist, tilt)}}
