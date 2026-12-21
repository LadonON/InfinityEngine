"""mobtool sync and pack: the two halves of the pack loop around BetterModel.

sync: built models into BetterModel's models folder, mob.yml into the plugin's folder, and the
      paths of the bones mob.yml names (paths_cmd) beside it.
pack: BetterModel's generated pack into resourcepacks/mobs/, plus any packs named in
      content/mobs/pack.json, plus each mob's sounds, then a check that no model element falls
      outside -16..32 (mcflow's pack gate doesn't check that).

Sounds: every audio file in a mob's source folder under sounds/ (assets/mobs/<mob>/sounds/
step.wav) becomes the sound infinityengine:<mob>.step, converted to mono Ogg Vorbis with
ffmpeg, since only mono sounds fade with distance. Files named step_1, step_2 ... become one
sound that picks a variant at random.
"""
from __future__ import annotations

import json
import re
import shutil
import subprocess
from pathlib import Path

from . import paths_cmd
from .model import load

ELEMENT_MIN, ELEMENT_MAX = -16.0, 32.0
PLUGIN_FOLDER = "infinityengine"
SOUND_NAMESPACE = "infinityengine"
AUDIO = {".ogg", ".wav", ".mp3", ".flac"}
VARIANT = re.compile(r"^(.+?)_(\d+)$")
SOUND_KEY = re.compile(r"[a-z0-9_.-]+")
PACK_SOUND = re.compile(SOUND_NAMESPACE + r":([a-z0-9_./-]+)")


def sync(mob: str, root: Path) -> dict:
    server = root / "server" / "plugins"
    models_dir = server / "BetterModel" / "models" / mob
    models_dir.mkdir(parents=True, exist_ok=True)
    built = sorted((root / "content" / "mobs" / mob / "models").glob("*.bbmodel"))
    if not built:
        raise SystemExit(f"mobtool sync: nothing built in content/mobs/{mob}/models (run build first)")
    names = {p.name for p in built}
    removed = sorted(p.name for p in models_dir.glob("*.bbmodel") if p.name not in names)
    for name in removed:
        (models_dir / name).unlink()
    copied = []
    for path in built:
        target = models_dir / path.name
        if not target.exists() or target.read_bytes() != path.read_bytes():
            shutil.copyfile(path, target)
            copied.append(path.name)
    definition = root / "content" / "mobs" / mob / "mob.yml"
    mob_target = None
    baked = {"paths": [], "skipped": []}
    if definition.is_file():
        mob_target = server / PLUGIN_FOLDER / "mobs" / mob / "mob.yml"
        mob_target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(definition, mob_target)
        bones = paths_cmd.bones_in(definition.read_text(encoding="utf-8"))
        baked = paths_cmd.write([load(p) for p in built], bones, mob_target.parent / "paths")
    return {"mob": mob, "models_dir": str(models_dir), "models": sorted(names), "copied": copied,
            "removed": removed, "definition": str(mob_target) if mob_target else None,
            "paths": baked["paths"], "paths_skipped": baked["skipped"],
            "next": "server_restart, so BetterModel rebuilds its pack"}


def _build_folder(server_plugins: Path) -> Path:
    """BetterModel's build-folder-location, relative to plugins/ (default BetterModel/build)."""
    config = server_plugins / "BetterModel" / "config.yml"
    location = "BetterModel/build"
    if config.is_file():
        match = re.search(r"^build-folder-location:\s*['\"]?([^'\"\n#]+?)['\"]?\s*(#.*)?$",
                          config.read_text(encoding="utf-8"), re.M)
        if match:
            location = match.group(1).strip()
    return server_plugins / location


def out_of_bounds(pack: Path) -> list[str]:
    bad = []
    for path in sorted(pack.glob("assets/*/models/**/*.json")):
        try:
            model = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError) as e:
            bad.append(f"{path.relative_to(pack).as_posix()}: unreadable ({e})")
            continue
        for i, element in enumerate(model.get("elements") or []):
            coords = (element.get("from") or []) + (element.get("to") or [])
            if any(not ELEMENT_MIN <= float(v) <= ELEMENT_MAX for v in coords):
                bad.append(f"{path.relative_to(pack).as_posix()} element {i}: {element.get('from')} .. {element.get('to')}")
    return bad


def pack(root: Path, name: str = "mobs") -> dict:
    source = _build_folder(root / "server" / "plugins")
    if not (source / "pack.mcmeta").is_file():
        raise SystemExit(f"mobtool pack: no generated pack at {source} (start the server after sync)")
    target = root / "resourcepacks" / name
    if target.exists():
        shutil.rmtree(target)
    shutil.copytree(source, target)

    merged, conflicts = [], []
    extra = root / "content" / "mobs" / "pack.json"
    for other in (json.loads(extra.read_text(encoding="utf-8")).get("merge") or []) if extra.is_file() else []:
        other_root = root / other
        for path in sorted(p for p in other_root.rglob("*") if p.is_file()):
            relative = path.relative_to(other_root)
            destination = target / relative
            if destination.exists():
                conflicts.append(f"{other}/{relative.as_posix()} (BetterModel's file kept)")
                continue
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(path, destination)
        merged.append(other)

    sounds = pack_sounds(root, target)
    if (source / "assets" / SOUND_NAMESPACE).exists():
        conflicts.append(f"BetterModel's pack has assets/{SOUND_NAMESPACE}/; the sounds were written over it")

    files = sum(1 for p in target.rglob("*") if p.is_file())
    models = sum(1 for _ in target.glob("assets/*/models/**/*.json"))
    return {"pack": str(target), "from": str(source), "files": files, "models": models,
            "merged": merged, "conflicts": conflicts, "out_of_bounds": out_of_bounds(target), **sounds,
            "next": f"gate_resource_pack {name}, then resourcepack_build_and_serve {name}"}


def _mobs(root: Path) -> list[tuple[str, Path]]:
    """(mob id, source folder) for each mob with a build.json."""
    found = []
    for build in sorted((root / "content" / "mobs").glob("*/build.json")):
        config = json.loads(build.read_text(encoding="utf-8"))
        found.append((build.parent.name, root / config["source"]))
    return found


def _convert(source: Path, target: Path, ffmpeg: str | None) -> str | None:
    """Writes `source` to `target` as mono Ogg Vorbis. Returns a problem, or None."""
    target.parent.mkdir(parents=True, exist_ok=True)
    if ffmpeg is None:
        if source.suffix.lower() != ".ogg":
            return f"{source.name}: needs ffmpeg to become .ogg"
        shutil.copyfile(source, target)
        return f"{source.name}: copied without ffmpeg, so a stereo file won't fade with distance"
    run = subprocess.run([ffmpeg, "-v", "error", "-y", "-i", str(source), "-ac", "1", "-c:a", "libvorbis",
                          "-q:a", "5", str(target)], capture_output=True, text=True)
    if run.returncode != 0:
        return f"{source.name}: ffmpeg failed: {run.stderr.strip()[:200]}"
    return None


def pack_sounds(root: Path, target: Path, ffmpeg: str | None = None) -> dict:
    """Each mob's sounds/ into the pack, with sounds.json and subtitles; then every infinityengine:
    key in a mob.yml must be one of them."""
    ffmpeg = ffmpeg or shutil.which("ffmpeg")
    events: dict[str, dict] = {}
    subtitles: dict[str, str] = {}
    problems: list[str] = []
    out = target / "assets" / SOUND_NAMESPACE
    for mob, source in _mobs(root):
        folder = source / "sounds"
        for path in sorted(p for p in folder.glob("*") if p.is_file() and p.suffix.lower() in AUDIO) if folder.is_dir() else []:
            stem = path.stem.lower()
            if not SOUND_KEY.fullmatch(stem):
                problems.append(f"{mob}/{path.name}: rename it to lowercase letters, digits and _ . - only")
                continue
            variant = VARIANT.match(stem)
            event = f"{mob}.{variant.group(1) if variant else stem}"
            problem = _convert(path, out / "sounds" / mob / f"{stem}.ogg", ffmpeg)
            if problem:
                problems.append(f"{mob}/{problem}")
                if not (out / "sounds" / mob / f"{stem}.ogg").is_file():
                    continue
            entry = events.setdefault(event, {"sounds": [], "subtitle": f"subtitles.{SOUND_NAMESPACE}.{event}"})
            entry["sounds"].append({"name": f"{SOUND_NAMESPACE}:{mob}/{stem}"})
            subtitles[entry["subtitle"]] = event.replace(".", " ").replace("_", " ").capitalize()
    if events:
        out.mkdir(parents=True, exist_ok=True)
        (out / "sounds.json").write_text(json.dumps(events, indent=2, sort_keys=True), encoding="utf-8")
        (out / "lang").mkdir(exist_ok=True)
        (out / "lang" / "en_us.json").write_text(json.dumps(subtitles, indent=2, sort_keys=True), encoding="utf-8")

    missing = []
    for definition in sorted((root / "content" / "mobs").glob("*/mob.yml")):
        for line_no, line in enumerate(definition.read_text(encoding="utf-8").splitlines(), 1):
            code = line.split("#", 1)[0]
            for key in PACK_SOUND.findall(code):
                if key not in events:
                    missing.append(f"{definition.relative_to(root).as_posix()}:{line_no}: {SOUND_NAMESPACE}:{key}")
    return {"sounds": sorted(events), "sound_problems": problems, "missing_sounds": missing}


def sync_summary(r: dict) -> list[str]:
    return [f"sync {r['mob']}: {len(r['models'])} models in {r['models_dir']}"
            f" ({len(r['copied'])} changed, {len(r['removed'])} removed: {', '.join(r['removed']) or 'none'})",
            f"  mob.yml -> {r['definition'] or 'not written (no content/mobs/<id>/mob.yml)'}",
            f"  bone paths: {', '.join(r['paths']) or 'none'}",
            *(f"  no path (BetterModel's position used): {s}" for s in r['paths_skipped']),
            f"  next: {r['next']}"]


def pack_summary(r: dict) -> list[str]:
    lines = [f"pack -> {r['pack']}: {r['files']} files, {r['models']} models,"
             f" merged {', '.join(r['merged']) or 'nothing'}, {len(r['conflicts'])} conflicts",
             f"  elements outside {ELEMENT_MIN:g}..{ELEMENT_MAX:g}: {len(r['out_of_bounds'])}"]
    lines += [f"    {b}" for b in r["out_of_bounds"][:10]]
    lines.append(f"  sounds: {len(r['sounds'])} ({', '.join(r['sounds'][:8]) or 'none'})")
    lines += [f"    problem: {p}" for p in r["sound_problems"]]
    lines += [f"    ERROR not in the pack: {m}" for m in r["missing_sounds"]]
    lines.append(f"  next: {r['next']}")
    return lines
