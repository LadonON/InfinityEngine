"""Links to each module's skills and agents: .claude/ for Claude Code, .agents/skills/ for Codex."""
from __future__ import annotations

import os
from pathlib import Path

from . import InfinityError
from .workspace import Module, external_skills, install_target


def is_link(path: Path) -> bool:
    return path.is_symlink() or path.is_junction()


def wanted(root: Path, modules: list[Module]) -> dict[Path, Path]:
    """Link -> target. Skills are linked one by one, agents as one folder per module."""
    claude, codex, where = root / ".claude", root / ".agents" / "skills", external_skills(root)
    links = {}
    for m in modules:
        for skill in m.list("skills"):
            links[claude / "skills" / f"{m.name}-{skill}"] = m.path / "skills" / skill
        for skill in m.list("external-skills"):
            if skill in where:
                links[claude / "skills" / f"{m.name}-{skill}"] = Path(where[skill])
        if m.list("agents"):
            links[claude / "agents" / m.name] = m.path / "agents"
    skills = {link.name: target for link, target in links.items() if link.parent == claude / "skills"}
    for manifest in sorted((claude / "skills").glob("*/SKILL.md")):
        if not is_link(manifest.parent):
            skills.setdefault(manifest.parent.name, manifest.parent)
    target = install_target(root)
    if target == "other":
        return {}
    if target == "claude":
        return links
    if target == "codex":
        links = {}
    return links | {codex / name: target for name, target in skills.items()}


def stale(root: Path, links: dict[Path, Path]) -> list[Path]:
    """Links into the workspace's own skills and agents that nothing asks for any more. Other links are the user's."""
    target = install_target(root)
    folders = []
    if target in ("claude", "both"):
        folders.extend([root / ".claude/skills", root / ".claude/agents"])
    if target in ("codex", "both"):
        folders.append(root / ".agents/skills")
    ours = ((root / "modules").resolve(), (root / ".claude" / "skills").resolve())
    return [p for folder in folders if folder.is_dir() for p in sorted(folder.iterdir())
            if is_link(p) and p not in links and any(p.resolve().is_relative_to(o) for o in ours)]


def problems(root: Path, modules: list[Module]) -> list[str]:
    links, found = wanted(root, modules), []
    for link, target in links.items():
        name = link.relative_to(root).as_posix()
        if not target.is_dir():
            found.append(f"{name}: {target} doesn't exist")
        elif not is_link(link):
            found.append(f"{name}: " + ("is a copy, not a link" if link.exists() else "isn't linked"))
        elif link.resolve() != target.resolve():
            found.append(f"{name}: points to {link.resolve()}, not {target}")
    found += [f"{p.relative_to(root).as_posix()}: no module asks for this link" for p in stale(root, links)]
    if install_target(root) == "other":
        return found
    known = external_skills(root)
    found += [f"modules/{m.name}: external skill {s} has no location; run `infinity modules link --skill {s}=<folder>`"
              for m in modules for s in m.list("external-skills") if s not in known]
    return found


def _unlink(link: Path) -> None:
    """Removes the link only. Never use a recursive delete here: it would empty the target."""
    if link.is_junction():
        os.rmdir(link)
    else:
        link.unlink()


def _make(link: Path, target: Path) -> None:
    link.parent.mkdir(parents=True, exist_ok=True)
    if os.name != "nt":
        link.symlink_to(target, target_is_directory=True)
        return
    # A junction needs no administrator rights or developer mode. Use CPython's
    # native helper so the workspace path never goes through cmd.exe.
    from _winapi import CreateJunction

    try:
        CreateJunction(str(target), str(link))
    except OSError as error:
        raise InfinityError(f"couldn't link {link}: {error}") from error


def link_all(root: Path, modules: list[Module]) -> list[str]:
    links, done = wanted(root, modules), []
    for link, target in links.items():
        if not target.is_dir():
            raise InfinityError(f"{target} doesn't exist")
        if link.exists() and not is_link(link):
            raise InfinityError(f"{link} is a real folder; move it into its module first")
    for link in stale(root, links):
        _unlink(link)
        done.append(f"removed {link.relative_to(root).as_posix()}")
    for link, target in links.items():
        if is_link(link):
            if link.resolve() == target.resolve():
                continue
            _unlink(link)
        _make(link, target.resolve())
        done.append(f"linked {link.relative_to(root).as_posix()} -> {target}")
    return done
