"""Local regression probes for the workflow_v2 fixture in its empty test arena."""
import json
from contextlib import contextmanager
from pathlib import Path
from time import sleep, monotonic

from .live import Live
from .loadtest import bots


@contextmanager
def spawn(cmd, x=32, z=32):
    iid = cmd(f"ie spawn workflow_probe world {x} 207 {z} 0 --no-ai")["id"]
    try:
        yield iid
    finally:
        cmd(f"ie remove {iid}")


def test(out):
    out.mkdir(parents=True, exist_ok=False)
    with Live() as live:
        cmd = live.command
        if not cmd("ie validate workflow_probe")["valid"] or cmd("ie stats")["mobs"]:
            raise ValueError("Requires valid test fixture and no other live mobs")
        with bots(2, "probe", out/"bots.jsonl") as names:
            a, b = names
            for name in names:
                cmd(f"gamemode creative {name}")
            for kind in ("paths", "particles", "follow", "blast", "shield"):
                cmd(f"tp {a} 32 207 42 180 0")
                cmd(f"tp {b} 34 207 44 180 0")
                if kind == "particles":
                    for name, x in zip(names, (79,81)):
                        cmd(f"gamemode spectator {name}")
                        cmd(f"tp {name} {x} 209 32")
                if kind in ("follow", "blast", "shield"):
                    cmd(f"gamemode survival {a}")
                    cmd(f"gamemode survival {b}")
                    if kind == "shield":
                        cmd(f"item replace entity {a} weapon.mainhand with minecraft:shield")
                sleep(.1 if kind == "particles" else 1)
                with spawn(cmd) as iid:
                    before = cmd("ie stats")
                    attack = "blast" if kind == "shield" else kind
                    cmd(f"ie attack {iid} {attack} {a}")
                    start = monotonic()
                    moved = False
                    frames = []
                    while monotonic()-start < 2.2:
                        t = monotonic()-start
                        if kind == "follow" and t > .35 and not moved:
                            cmd(f"tp {a} 37 207 42")
                            moved = True
                        frames.append([round(t,3),[s for s in cmd("ie list live")["items"] if s["kind"] == "ranged"]])
                        sleep(.075)
                    after = cmd("ie stats")
                    hits = cmd(f"ie hits {iid}")["hits"]
                    result = dict(before=before, after=after, frames=frames, hits=hits)
                    (out/f"{kind}.json").write_text(json.dumps(result,indent=2))
                    print(kind, max(len(f) for _,f in frames), [(h["target"],h["damage"]) for h in hits],
                          after["particles"]-before["particles"],after["capped-particles"]-before["capped-particles"])
            for name in names:
                cmd(f"gamemode creative {name}")
            cmd(f"item replace entity {a} weapon.mainhand with minecraft:air")
            for name in names:
                cmd(f"gamemode survival {name}")
        from contextlib import ExitStack
        with ExitStack() as stack:
            ids = [stack.enter_context(spawn(cmd, 26 + i*2)) for i in range(6)]
            before = cmd("ie stats")
            for iid in ids:
                cmd(f"ie attack {iid} caps")
            sleep(.35)
            after = cmd("ie stats")
            print("ranged",after["ranged"],"capped",after["capped-ranged"]-before["capped-ranged"])
            (out/"caps.json").write_text(json.dumps([before,after,cmd("ie list live")],indent=2))


if __name__ == "__main__":
    import sys
    test(Path(sys.argv[1]))
