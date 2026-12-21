"""Use mcflow's installed local transport without opening another server controller on shutdown."""
import json
import os
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[5]


def runtime():
    if os.getenv("MCFLOW_SERVER_DIR"):
        return Path(os.environ["MCFLOW_SERVER_DIR"]).resolve()
    caches = [Path.home() / "AppData/Local/npm-cache", Path.home() / ".npm"]
    for cache in caches:
        for path in cache.glob("_npx/*/node_modules/mcflow-server"):
            if json.loads((path / "package.json").read_text())["version"] == "0.1.0":
                return path
    raise RuntimeError("Run mcflow server mcp once or set MCFLOW_SERVER_DIR to the installed mcflow-server")


class Live:
    def __enter__(self):
        self.proc = subprocess.Popen(["node", Path(__file__).with_name("live.mjs"), runtime()], cwd=ROOT,
                                     stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, encoding="utf-8")
        return self

    def __exit__(self, *_):
        self.proc.stdin.close()
        try:
            self.proc.wait(timeout=5)
        except subprocess.TimeoutExpired:
            self.proc.terminate()
            self.proc.wait()
        self.proc.stdout.close()

    def call(self, name, **args):
        self.proc.stdin.write(json.dumps([name, args]) + "\n")
        self.proc.stdin.flush()
        line = self.proc.stdout.readline()
        if not line:
            raise RuntimeError("mcflow transport closed unexpectedly")
        result = json.loads(line)
        if "error" in result:
            raise RuntimeError(result["error"])
        return result["value"]

    def command(self, cmd):
        if re.match(r"^/?(reload|rl)(\s|$)", cmd, re.I) or "\n" in cmd:
            raise ValueError("Expected one command, never reload")
        result = self.call("server_command", cmd=cmd)
        if isinstance(result, str) and result.strip().startswith("IE "):
            answer = json.loads(result.strip()[3:])
            if not answer["ok"]:
                raise RuntimeError(answer["error"])
            return answer
        return result
