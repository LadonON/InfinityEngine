"""Run a local Paper load comparison. Run with --baseline on an empty arena first."""
import argparse
import json
import os
import re
import statistics
import subprocess
import sys
import threading
import time
from contextlib import contextmanager, ExitStack
from pathlib import Path

from .intake import budget

WORKER = Path(__file__).with_name("bots.cjs")


def node_env():
    env = os.environ.copy()
    cache = Path.home() / "AppData/Local/npm-cache/_npx"
    if not env.get("NODE_PATH"):
        installs = sorted(cache.glob("*/node_modules/mineflayer"), key=lambda p: p.stat().st_mtime)
        if installs:
            env["NODE_PATH"] = str(installs[-1].parent)
    return env


def groups(count):
    if not 1 <= count <= 100:
        raise ValueError("Use 1 to 100 bots")
    return [(start, min(10, count - start + 1)) for start in range(1, count + 1, 10)]


@contextmanager
def bots(count, mode, events, port=25565, target="husk", center=(0, 0, 0), radius=30):
    events = Path(events)
    events.parent.mkdir(parents=True, exist_ok=True)
    processes, readers = [], []
    joined = set()
    lock = threading.Lock()
    with events.open("w", encoding="utf-8") as stream:
        def read(process):
            with process.stdout as lines:
                for line in lines:
                    event = json.loads(line)
                    with lock:
                        stream.write(line)
                        stream.flush()
                        if event["event"] == "spawn":
                            joined.add(event["bot"])
                        elif event["event"] == "quit":
                            joined.discard(event["bot"])

        try:
            for start, size in groups(count):
                settings = dict(start=start, count=size, mode=mode, port=port, target=target,
                                center=center, radius=radius, cues=str(events.with_suffix(".cues.jsonl")))
                proc = subprocess.Popen(["node", str(WORKER), json.dumps(settings)], env=node_env(),
                                        stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, encoding="utf-8")
                processes.append(proc)
                reader = threading.Thread(target=read, args=(proc,), daemon=True)
                reader.start()
                readers.append(reader)
            deadline = time.monotonic() + 45 + count * .5
            while True:
                with lock:
                    names = sorted(joined)
                if len(names) == count:
                    break
                if time.monotonic() > deadline or any(p.poll() is not None for p in processes):
                    raise RuntimeError(f"Only {len(names)}/{count} joined. Check {events} and ViaBackwards.")
                time.sleep(.2)
            yield names
        finally:
            for proc in processes:
                proc.stdin.close()
            for proc in processes:
                try:
                    proc.wait(timeout=4)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()
            for reader in readers:
                reader.join()


def readiness(machine):
    problems = []
    if machine["power"] != "Online":
        problems.append("AC power unavailable")
    if machine["client"]:
        problems.append("Close Minecraft before benchmarking")
    if machine["busy"] > 15:
        problems.append("Background CPU exceeds 15%")
    if statistics.median(machine["performance"][-5:]) < 80:
        problems.append("Sustained CPU speed below 80% of nominal")
    return problems


def preflight():
    if sys.platform != "win32":
        raise RuntimeError("Load preflight requires Windows CPU counters")
    def probe(script):
        return json.loads(subprocess.check_output(["powershell.exe", "-NoProfile", "-Command", script],
                                                  text=True, timeout=45))
    machine = probe(r"""
    $ErrorActionPreference='Stop'
    Add-Type -AssemblyName System.Windows.Forms
    $client = Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" |
        Where-Object { $_.CommandLine -match 'net.minecraft.client|KnotClient|--gameDir' }
    $timer = [Diagnostics.Stopwatch]::StartNew()
    $samples = while ($timer.Elapsed.TotalSeconds -lt 15) {
        (Get-CimInstance Win32_PerfFormattedData_PerfOS_Processor -Filter "Name='_Total'").PercentProcessorTime
        Start-Sleep -Milliseconds 250
    }
    if ($samples.Count -lt 5) { throw "Incomplete CPU readings" }
    @{power=[Windows.Forms.SystemInformation]::PowerStatus.PowerLineStatus.ToString()
      client=[bool]$client
      busy=($samples | Measure-Object -Average).Average
    } | ConvertTo-Json -Compress
    """)
    workers = []
    try:
        for _ in range(os.cpu_count() or 1):
            workers.append(subprocess.Popen([sys.executable, "-c",
                "import time,math; stop=time.monotonic()+35\nwhile time.monotonic()<stop: math.factorial(4000)"]))
        machine["performance"] = probe(r"""
        $ErrorActionPreference='Stop'
        $ErrorActionPreference='Stop'
        @(1..10 | ForEach-Object {
            Start-Sleep -Milliseconds 500
            (Get-CimInstance Win32_PerfFormattedData_Counters_ProcessorInformation -Filter "Name='_Total'").PercentProcessorPerformance
        }) | ConvertTo-Json -Compress
        """)
        if len(machine["performance"]) != 10 or any(p.poll() is not None for p in workers):
            raise RuntimeError("Sustained speed measurement incomplete")
    finally:
        for worker in workers:
            if worker.poll() is None:
                worker.terminate()
            worker.wait()
    return machine


def report(stats, events, players, bosses, start, end, reference=None):
    reasons = []
    rates = {}
    samples = {}
    for event in events:
        if event["event"] in ("quit", "kicked", "error", "death") and event["time"] <= end:
            reasons.append(f"{event['bot']} {event['event']}")
        if event["event"] == "sample" and start <= event["time"] <= end:
            samples.setdefault(event["worker"], []).append(event)
    for worker, size in groups(players):
        rows = samples.get(worker, [])
        if len(rows) < 2 or rows[-1]["time"] - rows[0]["time"] < (end - start) - 3:
            reasons.append(f"Worker {worker} incomplete")
            continue
        if any(b["time"] - a["time"] > 1.5 for a, b in zip(rows, rows[1:])):
            reasons.append(f"Worker {worker} missed samples")
        if max(row["lag_ms"] for row in rows) > 100:
            reasons.append(f"Worker {worker} loop lag above 100 ms")
        names = set.intersection(*(set(row["packets"]) for row in rows))
        if len(names) != size:
            reasons.append(f"Worker {worker} missing bots")
        for name in names:
            rates[name] = round((rows[-1]["packets"][name] - rows[0]["packets"][name]) /
                                (rows[-1]["time"] - rows[0]["time"]), 2)
    if any(row["mobs"] != bosses for row in stats):
        reasons.append("Mob count changed")
    avg = statistics.mean(row["task-us"]["avg"] for row in stats) / 1000
    result = dict(reasons=reasons, task_ms=avg, packet_rates=rates,
                  mean_packets_s=statistics.mean(rates.values()) if rates else None,
                  worst_task_p95_ms=max(row["task-us"]["p95"] for row in stats) / 1000,
                  tps=(stats[-1]["tick"] - stats[0]["tick"]) / (end - start))
    if reference:
        limits = budget(players, bosses)
        displays = max(row["displays"] for row in stats) / bosses
        particles = (stats[-1]["particles"] - stats[0]["particles"]) / (end - start) / bosses
        result.update(budget=limits, peak_displays_per_mob=displays, particles_s_per_mob=particles,
                      additional_task_ms_per_mob=(avg - reference["task_ms"]) / bosses,
                      additional_packets_s_per_player=(result["mean_packets_s"] or 0) - reference["mean_packets_s"])
        if displays > limits["displays"] or particles > limits["particles_per_second"]:
            reasons.append("Arena budget exceeded")
    return result


def check_arena(live, mob, count, center):
    if live.command("ie stats")["mobs"] != count:
        raise ValueError(f"Prepare {count} mobs in the test arena before starting")
    page = 1
    actual = []
    while True:
        result = live.command(f"ie list live {page}")
        actual.extend(item for item in result["items"] if item.get("kind") == "mob")
        if page >= result["pages"]:
            break
        page += 1
    if len(actual) != count or any(item["mob"] != mob for item in actual):
        raise ValueError(f"Expected only {mob} mobs for this comparison")
    for item in actual:
        if any(abs(item[key] - coordinate) > 30 for key, coordinate in zip("xyz", center)):
            raise ValueError("Boss outside test arena")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mob")
    parser.add_argument("--center", nargs=3, type=int, required=True, help="x y z at player feet, above floor")
    parser.add_argument("--players", type=int, default=50)
    parser.add_argument("--seconds", type=int, default=60)
    parser.add_argument("--bosses", type=int, default=1)
    parser.add_argument("--spawn", action="store_true", help="place temporary no-AI bosses after joins")
    parser.add_argument("--baseline", action="store_true")
    parser.add_argument("--combat", action="store_true")
    parser.add_argument("--target", default="husk")
    parser.add_argument("--port", type=int, default=25565)
    parser.add_argument("--out", type=Path, default=Path("build/mobtool/load"))
    args = parser.parse_args(argv)
    if not args.mob.replace("_", "").isalnum() or args.seconds < 10 or args.bosses < 1:
        parser.error("Use a mob id, positive boss count and at least ten seconds")
    groups(args.players)
    folder = args.out / args.mob
    folder.mkdir(parents=True, exist_ok=True)
    mode = "combat" if args.combat else "idle"
    tag = f"{args.players}-{mode}"
    baseline = folder / f"{tag}-baseline.json"
    setup = dict(players=args.players, mode=mode, center=args.center, seconds=args.seconds, port=args.port)
    reference = None
    if not args.baseline:
        if not baseline.is_file():
            parser.error("Run with --baseline in the empty arena first")
        saved = json.loads(baseline.read_text())
        if saved["setup"] != setup or saved["report"]["reasons"]:
            parser.error("A matching valid baseline is required")
        reference = saved["report"]
    stamp = time.time_ns()
    output = folder / f"{tag}-{stamp}.json"
    events = output.with_suffix(".jsonl")
    from .live import Live
    bosses = 0 if args.baseline else args.bosses
    with Live() as live:
        status = live.call("server_status")
        if not status.get("rconReachable") or not re.search(r"\b0 of a max of", status.get("onlinePlayers", "")):
            parser.error("Load tests require an empty, running local test server")
        check_arena(live, args.mob, 0 if args.spawn else bosses, args.center)
        machine = preflight()
        if problems := readiness(machine):
            refusal = json.dumps(dict(machine=machine, refused=problems), indent=2)
            output.write_text(refusal, encoding="utf-8")
            print(refusal)
            return 2
        with bots(args.players, mode, events, args.port, args.target, args.center) as names, ExitStack() as cleanup:
            x, y, z = args.center
            for i, name in enumerate(names):
                live.command(f"tp {name} {x + i % 10 - 5} {y} {z + i // 10 - 5}")
            if args.spawn:
                for i in range(bosses):
                    iid = live.command(f"ie spawn {args.mob} world {x+i} {y} {z} 0 --no-ai")["id"]
                    cleanup.callback(live.command, f"ie remove {iid}")
            time.sleep(10)
            check_arena(live, args.mob, bosses, args.center)
            start = time.time()
            stats = [live.command("ie stats")]
            while time.time() - start < args.seconds:
                time.sleep(min(2, max(0, args.seconds - (time.time() - start))))
                stats.append(live.command("ie stats"))
            end = time.time()
    rows = [json.loads(line) for line in events.read_text(encoding="utf-8").splitlines()]
    result = report(stats, rows, args.players, bosses, start, end, reference)
    data = json.dumps(dict(setup=setup, machine=machine, report=result, stats=stats), indent=2)
    output.write_text(data, encoding="utf-8")
    if args.baseline and not result["reasons"]:
        baseline.write_text(data, encoding="utf-8")
    print(output)
    print(json.dumps(result, indent=2))
    return int(bool(result["reasons"]))
