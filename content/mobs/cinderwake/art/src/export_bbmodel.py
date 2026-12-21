"""Export Cinderwake phase 1 and phase 2 .bbmodel files through mobtool's shared 3Dixel exporter."""
import sys
import uuid
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[4]
sys.path.insert(0, str(HERE))
sys.path.insert(0, str(ROOT / "modules/mobs/tools/mobtool"))

import anims  # noqa: E402
import model as M  # noqa: E402
from mobtool.dixel import Exporter  # noqa: E402

OUT = HERE.parent / "blockbench"
NS = uuid.UUID("3b6f0d1a-9c7e-4f52-8d3c-2f5a6e71c4b8")


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for phase, name in ((1, "cinderwake_phase1"), (2, "cinderwake_phase2")):
        M.REST_CACHE.clear()
        M.set_phase(phase)
        rest = M.rest_bones(phase)
        exp = Exporter(name, M.BONES, NS)
        clips = [exp.animation(n, anims.poses(n), anims.CLIPS[n][0], anims.CLIPS[n][1])
                 for n in anims.CLIPS]
        exp.write(OUT / f"{name}.bbmodel", rest, clips)
        meta = {"fps": 50, "loops": {n: anims.CLIPS[n][1] for n in anims.CLIPS}, "phase": phase}
        (OUT / f"{name}.motion.json").write_text(__import__("json").dumps(meta, indent=2) + "\n",
                                                 encoding="utf-8")


if __name__ == "__main__":
    main()
