"""The trap recorder and postmortem for completed workflow tasks."""
from __future__ import annotations

import json
import os
from collections import defaultdict
from datetime import datetime
from html import escape
from pathlib import Path
from tempfile import NamedTemporaryFile
from urllib.parse import quote

from . import InfinityError, task
from .workspace import Module

TRAP_HEADING = "## Recorded traps"
TRAP_HEADER = "| Id | Symptom | Cause | Fix | Evidence |\n|---|---|---|---|---|\n"


def write_markdown(path: Path, content: str) -> None:
    output = NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False)
    temporary = Path(output.name)
    try:
        with output:
            output.write(content)
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)


def cell(value: str) -> str:
    return escape(" ".join(value.split()), quote=False).replace("|", "&#124;").replace("\\", "&#92;")


def record_trap(root: Path, modules: list[Module], task_id: str, skill: str, trap_id: str,
                symptom: str, cause: str, fix: str, evidence: list[str]) -> tuple[Path, bool]:
    task.load(root, modules, task_id)
    if not task.ID.fullmatch(trap_id):
        raise InfinityError("trap id must use lowercase letters, digits, _ or -")
    owner, _, name = skill.partition("/")
    module = next((module for module in modules if module.name == owner and name in module.list("skills")), None)
    if module is None:
        raise InfinityError(f"{skill}: name a local skill listed in its module.yml")
    fields = [cell(value) for value in (symptom, cause, fix)]
    if not all(fields):
        raise InfinityError("a trap needs a symptom, cause and fix")

    path = module.path / "skills" / name / "traps.md"
    if not (path.parent / "SKILL.md").is_file() or not path.resolve().is_relative_to(root):
        raise InfinityError(f"{skill}: skill and its traps.md must be inside the workspace")
    links = []
    for item in evidence:
        source = (root / item).resolve()
        if not source.is_relative_to(root) or not source.is_file():
            raise InfinityError(f"{item}: evidence must be a file inside the workspace")
        relative = Path(os.path.relpath(source, path.parent)).as_posix()
        links.append(f"[{cell(source.name)}]({quote(relative)})")
    row = "| " + " | ".join([f"`{trap_id}`", *fields, f"{task_id}: " + ", ".join(links)]) + " |\n"

    original = path.read_text(encoding="utf-8") if path.exists() else "# Traps\n"
    heading = f"\n{TRAP_HEADING}\n\n"
    before, marker, after = original.partition(heading)
    if not marker:
        updated = original.rstrip() + "\n" + heading + TRAP_HEADER + row
    else:
        if not after.startswith(TRAP_HEADER):
            raise InfinityError(f"{path.name}: unexpected recorded traps header")
        rows = after.removeprefix(TRAP_HEADER).splitlines(keepends=True)
        start = f"| `{trap_id}` |"
        end = next((i for i, line in enumerate(rows) if not line.startswith("| ")), len(rows))
        index = next((i for i, line in enumerate(rows[:end]) if line.startswith(start)), end)
        if index < end:
            rows[index] = row
        else:
            rows.insert(end, row)
        updated = before + marker + TRAP_HEADER + "".join(rows)
    if updated == original:
        return path, False
    write_markdown(path, updated)
    return path, True


def duration(seconds: int) -> str:
    hours, rest = divmod(seconds, 3600)
    minutes, seconds = divmod(rest, 60)
    if hours:
        return f"{hours}h {minutes:02}m {seconds:02}s"
    if minutes:
        return f"{minutes}m {seconds:02}s"
    return f"{seconds}s"


def review_rows(folder: Path) -> list[str]:
    history = folder / "review/history.json"
    if not history.is_file():
        return ["No review history was recorded."]
    reviews = json.loads(history.read_text(encoding="utf-8"))
    lines = ["| Item | Versions | Revisions | Latest version |", "|---|---:|---:|---|"]
    for item, versions in sorted(reviews.items()):
        if versions:
            latest = max(versions, key=lambda version: version["version"])
            approval = "approved" if latest.get("approval") else "approval pending"
            lines.append(f"| {cell(item)} | {len(versions)} | {len(versions) - 1} | "
                         f"v{latest['version']}, {approval} |")
    return lines if len(lines) > 2 else ["No versions were recorded."]


def postmortem(folder: Path, state: dict, findings: list[str]) -> str:
    stages: dict[str, list[int]] = defaultdict(list)
    jobs = []
    failures = []
    for job in state["jobs"]:
        stage = job.get("stage", job["agent"])
        times = stages[stage]
        elapsed = "—"
        finished = job.get("reported") or job.get("failed")
        if finished:
            seconds = int((datetime.fromisoformat(finished["at"]) - datetime.fromisoformat(job["started"])).total_seconds())
            if seconds >= 0:
                times.append(seconds)
                elapsed = duration(seconds)
        jobs.append(f"| {job['id']} | {cell(stage)} | {cell(job['agent'])} | {job['status']} | {elapsed} |")
        if job.get("failed"):
            failures.append(f"- Job {job['id']} ({cell(stage)}). {cell(job['failed']['note'])}")

    lines = [f"# Postmortem for {state['task']}", "",
             f"Task opened {state['started'][:10]}. [Task log](task.json)", "",
             "## Time by stage", "",
             "Times run from job start to report or failure. Jobs can overlap. "
             "Older jobs without stage labels are grouped by agent.", "",
             "| Stage or agent | Finished jobs with timing | Total recorded time |", "|---|---:|---:|"]
    for stage, times in stages.items():
        total = duration(sum(times)) if times else "—"
        lines.append(f"| {cell(stage)} | {len(times)} | {total} |")
    if jobs:
        lines += ["", "## Jobs", "", "| Job | Stage or agent | Agent | Status | Recorded time |",
                  "|---:|---|---|---|---:|", *jobs]
    else:
        lines += ["", "No jobs were recorded."]
    lines += ["", "## Review cycles", "", *review_rows(folder), "", "## Findings", ""]
    notes = failures + [f"- {cell(finding)}" for finding in findings if finding.strip()]
    lines += notes or ["No findings were recorded."]
    for file, label in (("verification.md", "Verification evidence"), ("decisions.md", "Decisions"),
                        ("review/history.json", "Review history")):
        if (folder / file).is_file():
            lines += ["", f"[{label}]({file})"]
    return "\n".join(lines) + "\n"
