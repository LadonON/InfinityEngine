"""`infinity kb`: mcflow's knowledge commands over knowledge/ and every modules/*/knowledge/.

mcflow reads one flat folder, so its command runs in a temporary workspace holding every entry, and
whatever it changed there is copied back to where each entry lives.
"""
from __future__ import annotations

import json
import shutil
import subprocess
import tempfile
from pathlib import Path

from . import InfinityError
from .workspace import knowledge_folders

STATE = Path(".mcflow/kb.json")
CONFLICTS = Path(".mcflow/kb-conflicts")


def entries(root: Path) -> dict[str, Path]:
    homes: dict[str, Path] = {}
    for folder in knowledge_folders(root):
        for path in sorted(folder.glob("*.md")):
            if path.name == "README.md":
                continue
            if path.name in homes:
                raise InfinityError(f"two entries are called {path.name}: {homes[path.name]} and {path}")
            homes[path.name] = path
    return homes


def owner(root: Path, path: Path) -> str:
    parts = path.relative_to(root).parts
    return parts[1] if parts[0] == "modules" else "shared"


def run(root: Path, args: list[str]) -> int:
    command = args[0] if args else ""
    homes = entries(root)
    if args == ["validate"]:
        return subprocess.run(["mcflow", "kb", "validate", *map(str, knowledge_folders(root))]).returncode
    if command not in ("list", "push", "pull") or "--help" in args:
        return subprocess.run(["mcflow", "kb", *args]).returncode
    with tempfile.TemporaryDirectory(prefix="infinity-kb-") as folder:
        stage = Path(folder)
        (stage / "knowledge").mkdir()
        (stage / ".mcflow").mkdir()
        shutil.copyfile(root / "mcflow.toml", stage / "mcflow.toml")
        if (root / STATE).is_file():
            shutil.copyfile(root / STATE, stage / STATE)
        for name, path in homes.items():
            shutil.copyfile(path, stage / "knowledge" / name)
        if command == "list":
            return show(root, stage, homes, args[1:])
        code = subprocess.run(["mcflow", "kb", *args], cwd=stage).returncode
        bring_back(root, stage, homes)
        return code


def show(root: Path, stage: Path, homes: dict[str, Path], args: list[str]) -> int:
    run = subprocess.run(["mcflow", "kb", "list", "--json", *(a for a in args if a != "--json")],
                         cwd=stage, capture_output=True, text=True, encoding="utf-8")
    if run.returncode != 0:
        print(run.stdout + run.stderr)
        return run.returncode
    rows = [{"module": owner(root, homes[row["file"]]), **row} for row in json.loads(run.stdout)]
    if "--json" in args:
        print(json.dumps(rows, indent=2))
        return 0
    for row in rows:
        mark = "applies  " if row["applies"] else "lead only"
        print(f"{mark}  {row['module']:<7} {row['file']}  {row['title']} ({row['reason']})")
    print(f"{sum(row['applies'] for row in rows)} of {len(rows)} entries apply.")
    return 0


def bring_back(root: Path, stage: Path, homes: dict[str, Path]) -> None:
    for path in sorted((stage / "knowledge").glob("*.md")):
        home = homes.get(path.name)
        if home is None:
            home = root / "knowledge" / path.name
            print(f"New entry: knowledge/{path.name}. If a module owns it, move it into that module's knowledge/.")
        elif home.read_bytes() == path.read_bytes():
            continue
        shutil.copyfile(path, home)
    if (stage / STATE).is_file():
        shutil.copyfile(stage / STATE, root / STATE)
    for path in (stage / CONFLICTS).glob("*.md"):
        (root / CONFLICTS).mkdir(parents=True, exist_ok=True)
        shutil.copyfile(path, root / CONFLICTS / path.name)
