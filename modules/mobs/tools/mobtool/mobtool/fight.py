"""Observe one test boss, correlate combat and bot logs, and preserve raw readings for replay."""
import argparse
import json
import re
import time
from pathlib import Path

from .arena import read


def instance(live, iid):
    page = 1
    while True:
        result = live.command(f"ie list live {page}")
        for item in result["items"]:
            if item.get("id") == iid:
                return item
        if page >= result["pages"]:
            return None
        page += 1


def observe(live, iid, names, out, seconds, waves, respawn=None):
    start = time.monotonic()
    events = []
    known = set()
    phase = attack = None
    elapsed = 0
    outcome = "timeout"

    def record(kind, **values):
        events.append(dict(event=kind, time=time.time(), seconds=round(time.monotonic()-start, 3), **values))

    cursor = 0
    pending = {}
    with (out/"events.cues.jsonl").open("x") as cues:
        while time.monotonic()-start < seconds:
            log = out/"events.jsonl"
            if respawn and log.exists():
                with log.open(newline="") as stream:
                    stream.seek(cursor)
                    for line in stream:
                        if not line.endswith("\n"):
                            break
                        cursor += len(line.encode())
                        event = json.loads(line)
                        if event["event"] == "death" and event["bot"] in names:
                            pending[event["bot"]] = time.monotonic() + 2
                for name, due in list(pending.items()):
                    if time.monotonic() >= due:
                        respawn(name, list(names).index(name))
                        del pending[name]
            mob = instance(live, iid)
            if not mob:
                outcome = "missing"
                break
            if phase != mob["phase"]:
                phase = mob["phase"]
                record("phase", phase=phase)
            current = mob.get("attack")
            at = mob.get("attack-at", 0)
            if current and (attack != current or at < elapsed):
                record("attack", attack=current, at=at)
                print(json.dumps({"event":"telegraph","time":time.time()}), file=cues, flush=True)
                elapsed = 0
            if current in waves and elapsed < waves[current] <= at:
                print(json.dumps({"event":"wave","time":time.time()}), file=cues, flush=True)
            attack, elapsed = current, at
            rows = live.command(f"ie hits {iid}")
            if rows["total"] > len(rows["hits"]) and not any(
                    json.dumps(hit, sort_keys=True) in known for hit in rows["hits"]):
                record("gap")
            for hit in rows["hits"]:
                key = json.dumps(hit, sort_keys=True)
                if key not in known and hit["target"] in names:
                    record("hit", **hit)
                known.add(key)
            if mob["state"] == "dead" or mob["health"] <= 0:
                outcome = "killed"
                break
            time.sleep(0.15)
    record("end", outcome=outcome)
    return events


def summarize(events, bot_events):
    attacks = {}
    landed = set()
    phases = []
    for event in events:
        kind = event["event"]
        if kind == "phase":
            phases.append([event["seconds"], event["phase"]])
        if kind not in ("attack","hit"):
            continue
        row = attacks.setdefault(event["attack"], dict(casts=0,hits=0,damage=0,landed_casts=0))
        if kind == "attack":
            row["casts"] += 1
        else:
            row["hits"] += 1
            row["damage"] += max(0, event["health-before"]-event["health-after"])
            cast = (event["attack"], row["casts"])
            if row["casts"] and cast not in landed:
                landed.add(cast)
                row["landed_casts"] += 1
    last = events[-1]
    for row in attacks.values():
        row["damage"] = round(row["damage"], 3)
        row["review_avoidance"] = row["casts"] >= 3 and row["landed_casts"] == row["casts"]
    return dict(outcome=last["outcome"], seconds=last["seconds"], phases=phases, attacks=attacks,
                deaths=sum(e["event"]=="death" for e in bot_events),
                strikes=sum(e["event"]=="strike" for e in bot_events),
                gaps=sum(e["event"]=="gap" for e in events),
                time_to_kill=last["seconds"] if last["outcome"]=="killed" else None)


def report(out):
    events = json.loads((out/"combat.json").read_text())
    bots = [json.loads(line) for line in (out/"events.jsonl").read_text().splitlines() if line.strip()]
    result = summarize(events,bots)
    (out/"summary.json").write_text(json.dumps(result,indent=2)+"\n")
    lines = [f"# Fight result ({result['outcome']})", "",
             f"Elapsed {result['seconds']} s. Time to kill {result['time_to_kill'] or 'unconfirmed'}. "
             f"Bot deaths {result['deaths']}. Bot strikes {result['strikes']}. Hit-log gaps {result['gaps']}.",
             "", " | ".join(f"Phase {phase} at {s}s" for s,phase in result["phases"]), "",
             "| Attack | Casts | Hits | Health lost | Check avoidance |", "|---|---:|---:|---:|---|"]
    for name,row in result["attacks"].items():
        lines.append(f"| {name} | {row['casts']} | {row['hits']} | {row['damage']} | "
                     f"{'yes' if row['review_avoidance'] else ''} |")
    lines += ["", "Review attacks that hit on every observed cast across three or more casts. "
              "Polling can miss short attacks or attribute delayed hits to a later cast. "
              "A clean hit record alone cannot prove that dodging was impossible."]
    (out/"fight.md").write_text("\n".join(lines)+"\n",encoding="utf-8")
    return result


def main(argv):
    parser = argparse.ArgumentParser(prog="mobtool fight", description=__doc__)
    parser.add_argument("mob")
    parser.add_argument("brief", type=Path)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--seconds", type=int, default=180)
    parser.add_argument("--bots", type=int, default=1)
    parser.add_argument("--target", default="husk", help="base entity type")
    parser.add_argument("--wave", action="append", default=[], metavar="ATTACK=JUMP_SECOND")
    args = parser.parse_args(argv)
    if not (1 <= args.bots <= 5 and 1 <= args.seconds <= 1800 and re.fullmatch("[a-z0-9_]+",args.mob)):
        parser.error("use 1-5 bots, 1-1800 seconds, and a lowercase mob id")
    waves = {name:float(t) for name,t in (item.split("=") for item in args.wave)}
    arena = read(args.brief)
    receipt = args.brief.with_suffix(".arena.json")
    if not receipt.exists() or json.loads(receipt.read_text()) != arena:
        parser.error("build the arena first")
    x,y,z = arena["spawn"]
    from .live import Live
    from .loadtest import bots
    out = args.out
    out.mkdir(parents=True,exist_ok=False)
    with Live() as live, bots(args.bots,"combat",out/"events.jsonl",port=25565,
                              target=args.target,center=(x,y,z),radius=30) as names:
        def prepare(name, i):
            if not re.fullmatch(r"IeTest\d+",name):
                raise ValueError("unexpected bot name")
            live.command(f"tp {name} {x+i-len(names)//2} {y} {z+5} 180 0")
            live.command(f"gamemode survival {name}")
            live.command(f"item replace entity {name} weapon.mainhand with minecraft:diamond_sword")
        for i,name in enumerate(names):
            prepare(name,i)
        iid = live.command(f"ie spawn {args.mob} world {x} {y} {z} 0")["id"]
        try:
            events = observe(live,iid,names,out,args.seconds,waves,prepare)
            (out/"combat.json").write_text(json.dumps(events,indent=2))
        finally:
            if instance(live,iid):
                live.command(f"ie remove {iid}")
    result = report(out)
    print(out/"fight.md")
    return 0 if result["outcome"] == "killed" and not result["gaps"] else 1

