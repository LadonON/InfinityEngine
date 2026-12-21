"""infinity: mcflow's commands, plus the ones that know about modules.

    infinity modules [list | check | link [--skill name=folder]]
    infinity kb <list | validate | push | pull> ...     every module's knowledge
    infinity task <new | start | report | fail | check | approve | withdraw | show | trap | postmortem> ...
    infinity bundle [--jar JAR] [--out FOLDER]       build the plugin and its matching resource pack
    infinity doctor, infinity update                    mcflow's, plus the modules
    infinity <tool> ...                                 a module's tool, such as mobtool
    infinity <anything else> ...                        passed to mcflow
"""
from __future__ import annotations

import argparse
import importlib.util
import os
import shutil
import subprocess
import sys
from pathlib import Path

from . import InfinityError, codex, kb, learning, links, task
from .workspace import Module, check, external_skills, find_root, load_modules, save_external_skills


def mcflow(args: list[str]) -> int:
    return subprocess.run(["mcflow", *args]).returncode


def run_tool(module: Module, tool: str, args: list[str], quiet: bool = False) -> int:
    """Runs in the caller's folder, so file arguments mean what they say."""
    path = os.pathsep.join(filter(None, [str(module.path / "tools" / tool), os.environ.get("PYTHONPATH")]))
    return subprocess.run([sys.executable, "-m", tool, *args], env={**os.environ, "PYTHONPATH": path},
                          capture_output=quiet).returncode


def show_problems(problems: list[str]) -> int:
    for problem in problems:
        print(f"  problem: {problem}")
    return 1 if problems else 0


def modules_command(root: Path, modules: list[Module], args: list[str]) -> int:
    parser = argparse.ArgumentParser(prog="infinity modules")
    sub = parser.add_subparsers(dest="command")
    sub.add_parser("list", help="each module, what it takes and what it has (the default)")
    sub.add_parser("check", help="module.yml against what's in the folders, and the links")
    link = sub.add_parser("link", help="give Claude Code and Codex each module's skills and agents")
    link.add_argument("--skill", action="append", default=[], metavar="NAME=FOLDER",
                      help="where an external skill is on this machine (remembered)")
    options = parser.parse_args(args)

    if options.command == "link":
        known = external_skills(root)
        for item in options.skill:
            name, _, folder = item.partition("=")
            if not (Path(folder) / "SKILL.md").is_file():
                raise InfinityError(f"{item}: no SKILL.md in {folder or 'that folder'}")
            known[name] = str(Path(folder).resolve())
        if options.skill:
            save_external_skills(root, known)
        for line in links.link_all(root, modules) + codex.write_all(root, modules) or ["everything is already right"]:
            print(line)
        return show_problems(links.problems(root, modules) + codex.problems(root, modules))
    if options.command != "check":
        for m in modules:
            print(f"{m.name}: takes {', '.join(m.list('takes')) or 'no tasks of its own'}")
            for key in ("tools", "skills", "external-skills", "agents", "java"):
                if m.list(key):
                    print(f"  {key}: {', '.join(m.list(key))}")
    problems = check(root, modules) + links.problems(root, modules) + codex.problems(root, modules)
    print(f"{len(modules)} modules, {len(problems)} problems")
    return show_problems(problems)


def task_command(root: Path, modules: list[Module], args: list[str]) -> int:
    parser = argparse.ArgumentParser(prog="infinity task")
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("new", help="start a task")
    p.add_argument("task")
    p.add_argument("--module", required=True)
    p = sub.add_parser("start", help="hand files to an agent; refuses a clash")
    p.add_argument("task")
    p.add_argument("agent")
    p.add_argument("paths", nargs="*")
    p.add_argument("--uses", action="append", default=[], choices=task.SHARED)
    p.add_argument("--take-over", action="store_true", help="take files another agent owned in this task")
    p.add_argument("--stage", help="stage name used in the postmortem")
    steps = {"report": ("running", "reported", "the agent finished"),
             "fail": ("running", "failed", "the agent couldn't finish"),
             "check": ("reported", "checked", "you checked what the agent reported")}
    for name, (_, _, text) in steps.items():
        p = sub.add_parser(name, help=text)
        p.add_argument("task")
        p.add_argument("job", type=int)
        p.add_argument("note")
    p = sub.add_parser("approve", help="the user approved something")
    p.add_argument("task")
    p.add_argument("item", help="for example model, or animation:idle")
    p.add_argument("user_said", help="the user's own words")
    p = sub.add_parser("withdraw", help="an approval no longer holds")
    p.add_argument("task")
    p.add_argument("item")
    p = sub.add_parser("show", help="one task, or all of them")
    p.add_argument("task", nargs="?")
    p = sub.add_parser("trap", help="record a verified trap in its skill's traps.md")
    p.add_argument("task")
    p.add_argument("id", help="stable id for this trap")
    p.add_argument("--skill", required=True, metavar="MODULE/SKILL")
    for field in ("symptom", "cause", "fix"):
        p.add_argument(f"--{field}", required=True)
    p.add_argument("--evidence", required=True, action="append", metavar="FILE")
    p = sub.add_parser("postmortem", help="summarize stage timing, reviews and findings")
    p.add_argument("task")
    p.add_argument("--finding", action="append", default=[], help="add a finding from the task evidence")
    p.add_argument("--write", action="store_true", help="save postmortem.md in the task folder")
    o = parser.parse_args(args)

    if o.command == "new":
        print(f"started {task.new(root, modules, o.task, o.module).relative_to(root).as_posix()}")
        return 0
    if o.command == "start":
        job = task.start(root, modules, o.task, o.agent, o.paths, o.uses, o.take_over, stage=o.stage)
        print(f"job {job['id']}: {job['agent']} owns {', '.join(job['paths']) or 'no files'}")
        return 0
    if o.command == "trap":
        path, changed = learning.record_trap(root, modules, o.task, o.skill, o.id,
                                             o.symptom, o.cause, o.fix, o.evidence)
        print(f"{'recorded' if changed else 'already recorded'} {o.id} in {path.relative_to(root).as_posix()}")
        return 0
    if o.command == "postmortem":
        path, state = task.load(root, modules, o.task)
        report = learning.postmortem(path.parent, state, o.finding)
        if o.write:
            path = path.with_name("postmortem.md")
            learning.write_markdown(path, report)
            print(f"wrote {path.relative_to(root).as_posix()}")
        else:
            print(report, end="")
        return 0
    if o.command in steps:
        before, after, _ = steps[o.command]
        task.move(root, modules, o.task, o.job, before, after, o.note)
    elif o.command == "approve":
        task.approve(root, modules, o.task, o.item, o.user_said)
    elif o.command == "withdraw":
        task.withdraw(root, modules, o.task, o.item)
    files = [task.load(root, modules, o.task)[0]] if o.task else list(task.task_files(root, modules).values())
    for path in files:
        print("\n".join(task.describe(path)))
    if not files:
        print("no tasks")
    return 0


def doctor(root: Path, modules: list[Module], args: list[str]) -> int:
    code = mcflow(["doctor", *args])
    if {"--help", "--json"} & set(args):
        return code
    problems = check(root, modules) + links.problems(root, modules) + codex.problems(root, modules)
    for m in modules:
        missing = [f"{tool} doesn't start" for tool in m.list("tools") if run_tool(m, tool, ["--help"], quiet=True)]
        missing += [f"Python has no {name}" for name in m.list("needs-python") if importlib.util.find_spec(name) is None]
        missing += [f"{name} isn't on PATH" for name in m.list("needs-programs") if shutil.which(name) is None]
        problems += [f"modules/{m.name}: {text}" for text in missing]
    print(f"modules: {len(modules)} checked, {len(problems)} problems")
    return show_problems(problems) or code


def update(root: Path, args: list[str]) -> int:
    """mcflow's own update would pull entries that live in modules into knowledge/ a second time."""
    code = mcflow(["update", "--no-kb", *(a for a in args if a not in ("--kb", "--no-kb"))])
    if code or {"--no-kb", "--dry-run", "--help"} & set(args):
        return code
    return kb.run(root, ["pull"])


def main(argv: list[str] | None = None) -> int:
    args = sys.argv[1:] if argv is None else argv
    if not args or args[0] in ("-h", "--help"):
        print(__doc__)
        return 0
    command, rest = args[0], args[1:]
    try:
        if command == "bundle":
            from . import bundle

            return bundle.command(find_root(Path.cwd()), rest)
        if shutil.which("mcflow") is None:
            raise InfinityError("mcflow isn't on PATH: pipx install git+https://github.com/LadonON/mcflow.git@v0.1.0")
        if command not in ("kb", "update", "modules", "task", "doctor"):
            try:
                modules = load_modules(find_root(Path.cwd()))
            except InfinityError:
                modules = []    # mcflow's own commands work outside a workspace
            owner = next((m for m in modules if command in m.list("tools") and command != "infinity"), None)
            return run_tool(owner, command, rest) if owner else mcflow(args)
        root = find_root(Path.cwd())
        if command == "kb":
            return kb.run(root, rest)
        if command == "update":
            return update(root, rest)
        return {"modules": modules_command, "task": task_command, "doctor": doctor}[command](root, load_modules(root), rest)
    except InfinityError as error:
        print(f"infinity: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
