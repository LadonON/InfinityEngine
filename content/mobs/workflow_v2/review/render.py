"""Reproduce the approved hound walk review with the camera in history.json.

Yaw -42, pitch 20, 336 x 240. Day RGB (183, 210, 224), night (18, 25, 44).
"""
import subprocess
from pathlib import Path

if __name__ == "__main__":
    root = Path(__file__).resolve().parents[4]
    subprocess.run(["infinity", "mobtool", "review", "render", "workflow_v2",
                    "content/mobs/blightbone_hound/models/blightbone_hound.bbmodel",
                    "walk", "--contact", "0.3", "0.6", "0.9", "1.2"], cwd=root, check=True)
