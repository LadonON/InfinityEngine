"""Codex's copies of the agents. Codex reads TOML from .codex/agents/, so these are written, not linked."""
from __future__ import annotations

import json
from pathlib import Path

from . import InfinityError
from .workspace import Module, install_target

MARK = "# Written by `infinity modules link` from "


def _parse(source: Path) -> tuple[dict[str, str], str]:
    parts = source.read_text(encoding="utf-8").split("---\n", 2)
    if len(parts) != 3 or parts[0]:
        raise InfinityError(f"{source}: no frontmatter")
    fields = dict(line.split(": ", 1) for line in parts[1].splitlines() if ": " in line)
    if missing := {"name", "description"} - fields.keys():
        raise InfinityError(f"{source}: no {' or '.join(sorted(missing))}")
    return fields, parts[2].strip()


def _toml(source: Path, where: str) -> str:
    fields, body = _parse(source)
    tools = fields.get("tools")
    if tools and not {"Write", "Edit"} & set(tools.split(", ")):
        # Claude Code enforces the tool list. Codex has no such list, so the agent is told instead.
        body += "\n\nDon't create, change or delete any of the workspace's files yourself."
    body = body.replace("\\", "\\\\").replace('"""', '""\\"')
    # The model isn't copied: it names a Claude model, and without one the agent uses the session's.
    return (f"{MARK}{where}. Edit that file instead.\n"
            f"name = {json.dumps(fields['name'], ensure_ascii=False)}\n"
            f"description = {json.dumps(fields['description'], ensure_ascii=False)}\n"
            f'developer_instructions = """\n{body}\n"""\n')


def wanted(root: Path, modules: list[Module]) -> dict[Path, str]:
    """File -> contents, for the shared agents and each module's. A missing source is check's to report."""
    sources = sorted((root / ".claude/agents").glob("*.md"))
    sources += [m.path / "agents" / f"{agent}.md" for m in modules for agent in m.list("agents")]
    return {root / ".codex/agents" / f"{s.stem}.toml": _toml(s, s.relative_to(root).as_posix())
            for s in sources if s.is_file()}


def _ours(path: Path) -> bool:
    return path.read_text(encoding="utf-8").startswith(MARK)


def stale(root: Path, files: dict[Path, str]) -> list[Path]:
    """Files written here for an agent that's gone. Other files are the user's."""
    return [p for p in sorted((root / ".codex/agents").glob("*.toml")) if p not in files and _ours(p)]


def problems(root: Path, modules: list[Module]) -> list[str]:
    if install_target(root) not in ("codex", "both"):
        return []
    files, found = wanted(root, modules), []
    for path, text in files.items():
        name = path.relative_to(root).as_posix()
        if not path.is_file():
            found.append(f"{name}: isn't written; run `infinity modules link`")
        elif path.read_text(encoding="utf-8") != text:
            found.append(f"{name}: differs from its agent; run `infinity modules link`")
    return found + [f"{p.relative_to(root).as_posix()}: its agent is gone" for p in stale(root, files)]


def write_all(root: Path, modules: list[Module]) -> list[str]:
    if install_target(root) not in ("codex", "both"):
        return []
    files, done = wanted(root, modules), []
    for path in stale(root, files):
        path.unlink()
        done.append(f"removed {path.relative_to(root).as_posix()}")
    for path, text in files.items():
        if path.is_file():
            if path.read_text(encoding="utf-8") == text:
                continue
            if not _ours(path):
                raise InfinityError(f"{path} wasn't written by infinity; move it first")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8", newline="\n")
        done.append(f"wrote {path.relative_to(root).as_posix()}")
    return done
