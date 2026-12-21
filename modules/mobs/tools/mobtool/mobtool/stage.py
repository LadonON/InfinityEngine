"""Move mcflow's own Perf and Mem bots out of distant spawn areas before running gates."""
import json
import subprocess
import time

from .live import Live
from .loadtest import WORKER, node_env


def main():
    names = [f"Perf{i}" for i in range(10)] + [f"Mem{i}" for i in range(3)]
    settings = dict(start=1, count=len(names), mode="idle", gateNames=names, port=25565)
    with Live() as live:
        if "0 of a max of" not in live.command("list"):
            raise RuntimeError("Requires an empty test server")
        with subprocess.Popen(["node", str(WORKER), json.dumps(settings)], env=node_env(),
                              stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True) as worker:
            try:
                remaining = set(names)
                start = time.monotonic()
                for line in worker.stdout:
                    event = json.loads(line)
                    if event["event"] == "spawn" and event["bot"] in remaining:
                        name = event["bot"]
                        i = names.index(name)
                        print(live.command(f"tp {name} {28+i%5} 207 {28+i//5}"))
                        remaining.remove(name)
                    if not remaining or time.monotonic() - start > 25:
                        break
                if remaining:
                    raise RuntimeError(f"Could not stage {remaining}")
                time.sleep(2)
            finally:
                worker.stdin.close()
                worker.stdout.read()
                if worker.wait():
                    raise RuntimeError("Gate bot worker failed")


if __name__ == "__main__":
    main()
