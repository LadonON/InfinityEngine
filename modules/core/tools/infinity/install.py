"""Puts an `infinity` command on PATH that runs this folder's code, so an edit here needs no reinstall.

    python modules/core/tools/infinity/install.py [--to folder] [--target codex|claude|other|both]

It goes next to mcflow unless --to says otherwise.
"""
import argparse
import os
import shlex
import shutil
import sys
from pathlib import Path

from infinity import InfinityError, codex, links
from infinity.workspace import TARGETS, find_root, install_target, load_modules

MARK = "infinity launcher, written by install.py"


def launchers(here: Path, python: Path) -> dict[str, str]:
    tools_dir = shlex.quote(here.as_posix())
    executable = shlex.quote(python.as_posix())
    files = {"infinity": f'#!/bin/sh\n# {MARK}\n'
                         f'export PYTHONPATH={tools_dir}"${{PYTHONPATH:+{os.pathsep}$PYTHONPATH}}"\n'
                         f'exec {executable} -m infinity "$@"\n'}
    if os.name == "nt":
        tools_dir = str(here).replace("%", "%%")
        executable = str(python).replace("%", "%%")
        files["infinity.cmd"] = (f'@echo off\r\nrem {MARK}\r\nsetlocal DisableDelayedExpansion\r\n'
                                 f'set "PYTHONPATH={tools_dir};%PYTHONPATH%"\r\n'
                                 f'"{executable}" -m infinity %*\r\n')
    return files


def configure(root: Path, target: str) -> None:
    modules = load_modules(root)
    path = root / ".mcflow/infinity-target"
    path.parent.mkdir(exist_ok=True)
    path.write_text(target + "\n", encoding="utf-8")
    for line in links.link_all(root, modules) + codex.write_all(root, modules):
        print(line)
    for problem in links.problems(root, modules):
        print(f"Warning: {problem}", file=sys.stderr)
    print(f"Workspace target: {target}. See README.md for setup and checks.")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--to", type=Path)
    parser.add_argument("--target", choices=TARGETS, help="other installs the local CLI only")
    args = parser.parse_args()
    folder, target = args.to, args.target
    if target is None and sys.stdin.isatty():
        print("1. Codex   2. Claude Code   3. Other (local or Freebuff)   4. Both")
        while target not in TARGETS:
            choice = input("Choose a number or name: ").strip().lower()
            target = dict(zip("1234", TARGETS)).get(choice, choice)
    root = find_root(Path(__file__).resolve().parent)
    target = target or install_target(root)
    if folder is None:
        mcflow = shutil.which("mcflow")
        if mcflow is None:
            print("mcflow isn't on PATH: install it first, or pass --to", file=sys.stderr)
            return 1
        folder = Path(mcflow).parent
    folder.mkdir(parents=True, exist_ok=True)
    files = launchers(Path(__file__).resolve().parent, Path(sys.executable))
    for name in files:
        launcher = folder / name
        if launcher.exists() and MARK not in launcher.read_text(encoding="utf-8", errors="replace"):
            print(f"{launcher} is something else; not replacing it", file=sys.stderr)
            return 1
    for name, text in files.items():
        launcher = folder / name
        launcher.write_bytes(text.encode("utf-8"))
        launcher.chmod(0o755)
        print(f"wrote {launcher}")
    configure(root, target)
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (InfinityError, OSError, EOFError) as error:
        sys.exit(f"Install failed: {error}")
