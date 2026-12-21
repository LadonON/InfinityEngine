"""`infinity task`: what the orchestrator knows about a task, kept in <content>/<id>/task.json.

Only the orchestrator runs these commands. Work is handed out through `start`, which refuses a file
another agent owns, and a second user of the one test server or game client.
"""
from __future__ import annotations

import json
import re
from datetime import datetime
from pathlib import Path, PurePosixPath

from . import InfinityError
from .workspace import Module

SHARED = ("server", "client")
ID = re.compile(r"[a-z0-9]+(?:[_-][a-z0-9]+)*")


def _now() -> str:
    return datetime.now().isoformat(timespec="seconds")


def content_folder(root: Path, module: Module) -> Path:
    return root / module.fields.get("content", f"content/{module.name}")


def task_files(root: Path, modules: list[Module]) -> dict[str, Path]:
    return {p.parent.name: p for m in modules for p in sorted(content_folder(root, m).glob("*/task.json"))}


def load(root: Path, modules: list[Module], task: str) -> tuple[Path, dict]:
    path = task_files(root, modules).get(task)
    if path is None:
        raise InfinityError(f"no task called {task}; `infinity task new {task} --module <module>` starts one")
    return path, json.loads(path.read_text(encoding="utf-8"))


def save(path: Path, state: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    partial = path.with_suffix(".tmp")
    partial.write_text(json.dumps(state, indent=2) + "\n", encoding="utf-8")
    partial.replace(path)


def new(root: Path, modules: list[Module], task: str, module: str) -> Path:
    if not ID.fullmatch(task):
        raise InfinityError(f"{task!r} isn't a task id: use lowercase letters, digits, _ and -")
    owner = next((m for m in modules if m.name == module), None)
    if owner is None:
        raise InfinityError(f"no module called {module}; there are {', '.join(m.name for m in modules)}")
    if task in task_files(root, modules):
        raise InfinityError(f"there is already a task called {task}")
    path = content_folder(root, owner) / task / "task.json"
    save(path, {"version": 1, "task": task, "module": module, "started": _now(), "approvals": {}, "jobs": []})
    return path


def _relative(root: Path, text: str) -> str:
    root = root.resolve()
    path = (root / text).resolve()
    if path == root or not path.is_relative_to(root):
        raise InfinityError(f"{text}: name files or folders inside the workspace")
    relative = path.relative_to(root)
    if relative.parts[0].lower() == "assets":
        raise InfinityError(f"{text}: assets/ is the user's; no agent may edit it")
    return relative.as_posix()


def overlaps(a: str, b: str) -> bool:
    """One is the other, or holds it. Windows paths ignore case."""
    x, y = PurePosixPath(a.lower()).parts, PurePosixPath(b.lower()).parts
    shared = min(len(x), len(y))
    return x[:shared] == y[:shared]


def start(root: Path, modules: list[Module], task: str, agent: str, paths: list[str], uses: list[str],
          take_over: bool = False, *, stage: str | None = None) -> dict:
    agents = {a for m in modules for a in m.list("agents")} | {p.stem for p in (root / ".claude/agents").glob("*.md")}
    if agent not in agents:
        raise InfinityError(f"no agent called {agent}; there are {', '.join(sorted(agents))}")
    file, state = load(root, modules, task)
    paths = sorted({_relative(root, p) for p in paths})
    for path in task_files(root, modules).values():
        other = json.loads(path.read_text(encoding="utf-8"))
        for job in other["jobs"]:
            running = job["status"] == "running"
            who = f"{job['agent']} ({other['task']} job {job['id']})"
            clash = next((f"{p} overlaps {q}" for p in paths for q in job["paths"] if overlaps(p, q)), None)
            if clash and running:
                raise InfinityError(f"{clash}, which {who} is working on")
            if clash and other["task"] == task and job["agent"] != agent and not take_over:
                raise InfinityError(f"{clash}, which {who} owns; give the work to {job['agent']}, or pass --take-over")
            busy = set(uses) & set(job["uses"]) if running else set()
            if busy:
                raise InfinityError(f"{who} is using the {' and '.join(sorted(busy))}; wait for it to report")
    job = {"id": len(state["jobs"]) + 1, "agent": agent, "paths": paths, "uses": sorted(set(uses)),
           "status": "running", "started": _now()}
    if stage:
        job["stage"] = stage
    state["jobs"].append(job)
    save(file, state)
    return job


def move(root: Path, modules: list[Module], task: str, job_id: int, before: str, after: str, note: str) -> None:
    """Takes a job from one status to the next: running -> reported or failed, reported -> checked."""
    file, state = load(root, modules, task)
    job = next((j for j in state["jobs"] if j["id"] == job_id), None)
    if job is None:
        raise InfinityError(f"{task} has no job {job_id}")
    if job["status"] != before:
        raise InfinityError(f"{task} job {job_id} is {job['status']}, not {before}")
    job["status"] = after
    job[after] = {"at": _now(), "note": note}
    save(file, state)


def approve(root: Path, modules: list[Module], task: str, item: str, words: str) -> None:
    file, state = load(root, modules, task)
    state["approvals"][item] = {"at": _now(), "user_said": words}
    save(file, state)


def withdraw(root: Path, modules: list[Module], task: str, item: str) -> None:
    file, state = load(root, modules, task)
    if state["approvals"].pop(item, None) is None:
        raise InfinityError(f"{item} isn't approved")
    save(file, state)


def describe(path: Path) -> list[str]:
    state = json.loads(path.read_text(encoding="utf-8"))
    brief = "brief.yml" if (path.parent / "brief.yml").is_file() else "no brief yet"
    lines = [f"{state['task']} ({state['module']}, {brief})",
             f"  approved: {', '.join(state['approvals']) or 'nothing'}"]
    for job in state["jobs"]:
        uses = f" using {', '.join(job['uses'])}" if job["uses"] else ""
        lines.append(f"  job {job['id']} {job['status']:<8} {job['agent']}{uses}: {', '.join(job['paths']) or 'no files'}")
    return lines
