"""The workspace and its modules, read from modules/*/module.yml."""
from __future__ import annotations

import json
from dataclasses import dataclass
from pathlib import Path

from . import InfinityError

TARGETS = ("codex", "claude", "other", "both")


def install_target(root: Path) -> str:
    path = root / ".mcflow/infinity-target"
    target = path.read_text(encoding="utf-8").strip() if path.exists() else "both"
    if target not in TARGETS:
        raise InfinityError(f"Invalid target in {path}. Run install.py again.")
    return target


SCHEMA = "1"
JAVA_ROOT = Path("plugins/infinityengine/src/main/java/dev/infinityengine")
LISTS = {"takes", "depends", "tools", "skills", "agents", "java", "external-skills", "needs-python", "needs-programs"}
KEYS = LISTS | {"version", "name", "content"}


def find_root(start: Path) -> Path:
    for folder in (start, *start.parents):
        if (folder / "mcflow.toml").is_file():
            return folder
    raise InfinityError(f"no mcflow.toml in {start} or above it: run this inside the workspace")


@dataclass(frozen=True)
class Module:
    path: Path
    fields: dict

    @property
    def name(self) -> str:
        return self.path.name

    def list(self, key: str) -> list[str]:
        return self.fields.get(key, [])


def parse_manifest(text: str, where: str) -> dict:
    """module.yml is flat: `key: value` and `key: [a, b]` lines, with whole-line comments."""
    fields: dict = {}
    for number, line in enumerate(text.splitlines(), 1):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        key, colon, value = line.partition(":")
        value = value.strip()
        if not colon or key not in KEYS:
            raise InfinityError(f"{where}:{number}: unknown key {key!r}; the keys are {', '.join(sorted(KEYS))}")
        if key in fields:
            raise InfinityError(f"{where}:{number}: {key} is set twice")
        if key in LISTS:
            if not (value.startswith("[") and value.endswith("]")):
                raise InfinityError(f"{where}:{number}: {key} is a list, like [a, b]")
            fields[key] = [item.strip() for item in value[1:-1].split(",") if item.strip()]
        else:
            fields[key] = value
    return fields


def load_modules(root: Path) -> list[Module]:
    found = []
    for manifest in sorted((root / "modules").glob("*/module.yml")):
        where = manifest.relative_to(root).as_posix()
        found.append(Module(manifest.parent, parse_manifest(manifest.read_text(encoding="utf-8"), where)))
    return found


def knowledge_folders(root: Path) -> list[Path]:
    """The shared knowledge folder first, then each module's."""
    return [root / "knowledge", *sorted(p for p in (root / "modules").glob("*/knowledge") if p.is_dir())]


def external_skills(root: Path) -> dict[str, str]:
    """Where this machine keeps each external skill."""
    path = root / ".mcflow" / "infinity.json"
    return json.loads(path.read_text(encoding="utf-8")).get("external-skills", {}) if path.is_file() else {}


def save_external_skills(root: Path, skills: dict[str, str]) -> None:
    path = root / ".mcflow" / "infinity.json"
    path.parent.mkdir(exist_ok=True)
    path.write_text(json.dumps({"external-skills": skills}, indent=2) + "\n", encoding="utf-8")


def check(root: Path, modules: list[Module]) -> list[str]:
    problems = []
    names = {m.name for m in modules}
    owners: dict[tuple[str, str], str] = {}
    for m in modules:
        found = []
        if m.fields.get("version") != SCHEMA:
            found.append(f"module.yml version is {m.fields.get('version')}, this infinity reads version {SCHEMA}")
        if m.fields.get("name") != m.name:
            found.append(f"module.yml name is {m.fields.get('name')}, the folder is {m.name}")
        found += [f"depends on {d}, which isn't a module" for d in m.list("depends") if d not in names]
        files = {"skills": "skills/{0}/SKILL.md", "agents": "agents/{0}.md", "tools": "tools/{0}/{0}/__main__.py"}
        for kind, pattern in files.items():
            listed = m.list(kind)
            found += [f"{kind} lists {item}, but there is no {pattern.format(item)}"
                      for item in listed if not (m.path / pattern.format(item)).is_file()]
            folder = m.path / kind
            found += [f"{kind}/{p.name} isn't listed in module.yml"
                      for p in (sorted(folder.iterdir()) if folder.is_dir() else []) if p.stem not in listed]
        found += [f"java package {package} isn't in {JAVA_ROOT.as_posix()}"
                  for package in m.list("java") if not (root / JAVA_ROOT / package).is_dir()]
        for kind in ("tools", "agents", "java"):
            for item in m.list(kind):
                owner = owners.setdefault((kind, item), m.name)
                if owner != m.name:
                    found.append(f"{kind}: {item} also belongs to {owner}")
        problems += [f"modules/{m.name}: {text}" for text in found]
    return problems
