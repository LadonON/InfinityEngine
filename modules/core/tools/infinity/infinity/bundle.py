"""Build the versioned plugin and matching resource pack from approved inputs."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path
from tempfile import TemporaryDirectory
from typing import Iterator
from zipfile import ZIP_DEFLATED, BadZipFile, ZipFile, ZipInfo

from . import InfinityError
from .workspace import load_modules

IDENTIFIER = re.compile(r"[a-z0-9][a-z0-9_-]*")
ASSET = re.compile(r"[a-z0-9_./-]+")
VERSION = r"[0-9]+\.[0-9]+\.[0-9]+(?:-[a-zA-Z0-9.-]+)?"


def identifiers(names: list[str]) -> list[str]:
    if not isinstance(names, list) or not all(isinstance(name, str) and IDENTIFIER.fullmatch(name) for name in names):
        raise InfinityError("invalid bundle identifiers")
    if len(names) != len(set(names)):
        raise InfinityError("duplicate bundle identifiers")
    return sorted(names)


def write_zip(path: Path, contents: dict[str, bytes]) -> None:
    with ZipFile(path, "w") as archive:
        for name, data in sorted(contents.items()):
            entry = ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            entry.external_attr = 0o100644 << 16
            archive.writestr(entry, data, compress_type=ZIP_DEFLATED, compresslevel=9)


def references(value: object) -> Iterator[tuple[str, str]]:
    if isinstance(value, list):
        for row in value:
            yield from references(row)
    elif isinstance(value, dict):
        for key, child in value.items():
            if key in {"parent", "model", "file", "texture"} and isinstance(child, str):
                if not child.startswith("#"):
                    kind = "textures" if key in {"file", "texture"} else "models"
                    yield kind, child
            elif key == "textures" and isinstance(child, dict):
                for texture in child.values():
                    if isinstance(texture, str) and not texture.startswith("#"):
                        yield "textures", texture
            else:
                yield from references(child)


def asset_path(kind: str, identifier: str) -> tuple[str, str]:
    namespace, separator, name = identifier.partition(":")
    if not separator:
        namespace, name = "minecraft", namespace
    if not IDENTIFIER.fullmatch(namespace) or not ASSET.fullmatch(name) or any(
        part in {"", ".", ".."} for part in name.split("/")
    ):
        raise InfinityError(f"invalid pack reference: {identifier}")
    suffix = ".json" if kind == "models" else ".png"
    if not name.endswith(suffix):
        name += suffix
    return namespace, f"assets/{namespace}/{kind}/{name}"


def assemble_pack(
    root: Path, model_names: list[str], features: list[str], pack_format: int, version: str
) -> dict[str, bytes]:
    source = root / "resourcepacks" / "mobs"
    overlay = root / "resourcepacks" / "infinityengine"
    if features != ["arena-menu"]:
        raise InfinityError("this bundle supports the arena-menu feature")
    metadata = json.loads((source / "pack.mcmeta").read_text(encoding="utf-8"))["pack"]
    if metadata.get("pack_format") != pack_format and metadata.get("max_format") != pack_format:
        raise InfinityError("generated BetterModel pack does not match the bundle pack format")
    items = source / "assets" / "bettermodel" / "items" / "model"
    roots = []
    for model in model_names:
        matching = sorted(items.glob(f"{model}_*.json"))
        if not matching:
            raise InfinityError(f"BetterModel pack has no item assets for {model}")
        roots.extend(matching)
    required_icons = ("arena_enter", "arena_close")
    if any(not (overlay / f"assets/infinityengine/items/{name}.json").is_file() for name in required_icons):
        raise InfinityError("arena menu item assets are missing")
    contents = {
        "pack.mcmeta": json.dumps({"pack": {"description": f"InfinityEngine {version}", "min_format": pack_format,
                                          "max_format": pack_format}}, separators=(",", ":")).encode(),
    }
    pending = [(path.relative_to(source).as_posix(), path) for path in roots]
    pending += [(path.relative_to(overlay).as_posix(), path) for path in (overlay / "assets").rglob("*")
                if path.is_file()]
    while pending:
        name, path = pending.pop()
        if name in contents:
            continue
        contents[name] = path.read_bytes()
        if path.suffix == ".png":
            animation = path.with_suffix(".png.mcmeta")
            if animation.is_file():
                pending.append((name + ".mcmeta", animation))
        if path.suffix != ".json":
            continue
        for kind, identifier in references(json.loads(contents[name])):
            namespace, referenced = asset_path(kind, identifier)
            match = next((folder / referenced for folder in (overlay, source) if (folder / referenced).is_file()),
                         None)
            if match is None:
                if namespace == "minecraft":
                    continue
                raise InfinityError(f"{name} references missing asset {referenced}")
            pending.append((referenced, match))
    return contents


def without_test_attacks(definition: str) -> str:
    kept = []
    in_attacks = False
    skipping = False
    for line in definition.splitlines(keepends=True):
        section = re.match(r"^([a-z][a-z0-9-]*):", line)
        if section:
            in_attacks = section[1] == "attacks"
            skipping = False
        attack = re.match(r"^  ([a-z][a-z0-9_-]*):", line) if in_attacks else None
        if attack:
            skipping = attack[1].startswith("test_")
        if not skipping:
            kept.append(line)
    return "".join(kept)


def extract_payload(root: Path, config: dict, temporary: Path) -> tuple[dict[str, bytes], list[str]]:
    sys.path.insert(0, str(root / "modules" / "mobs" / "tools" / "mobtool"))
    try:
        from mobtool.deploy_cmd import PACK_SOUND
        from mobtool import paths_cmd
        from mobtool.model import load
    finally:
        sys.path.pop(0)
    payload = {}
    models = []
    for mob in identifiers(list(config["mobs"])):
        folder = root / "content" / "mobs" / mob
        mob_yaml = without_test_attacks((folder / "mob.yml").read_text(encoding="utf-8"))
        if any(PACK_SOUND.search(line.split("#", 1)[0]) for line in mob_yaml.splitlines()):
            raise InfinityError(f"{mob}: custom sound assets must be added to the bundle")
        payload[f"engine/mobs/{mob}/mob.yml"] = mob_yaml.encode()
        model_names = identifiers(config["mobs"][mob])
        if not model_names:
            raise InfinityError(f"{mob} has no models")
        models.extend(model_names)
        built = [folder / "models" / f"{name}.bbmodel" for name in model_names]
        for path in built:
            payload[f"bettermodel/models/{mob}/{path.name}"] = path.read_bytes()
        paths = temporary / mob
        paths_cmd.write([load(path) for path in built], paths_cmd.bones_in(mob_yaml), paths)
        for path in paths.glob("*.json"):
            payload[f"engine/mobs/{mob}/paths/{path.name}"] = path.read_bytes()
    for mob in identifiers(config["spawns"]):
        if mob not in config["mobs"]:
            raise InfinityError(f"no bundled mob for the {mob} spawn")
        path = root / "content" / "mobs" / mob / "spawns" / f"{mob}.yml"
        payload[f"engine/spawns/{mob}.yml"] = path.read_bytes()
    return payload, identifiers(models)


def read_jar(path: Path) -> tuple[str, dict[str, bytes]]:
    with ZipFile(path) as jar:
        files = [entry.filename for entry in jar.infolist() if not entry.is_dir()]
        if any(name.startswith("bundle/") for name in files):
            raise InfinityError("supply the Gradle plugin JAR, not an existing bundle")
        if len(files) != len(set(files)):
            raise InfinityError("plugin JAR contains duplicate entries")
        plug = jar.read("plugin.yml").decode("utf-8")
        version = re.search(rf"(?m)^version:\s*['\"]?({VERSION})['\"]?\s*$", plug)
        if not version or "name: infinityengine" not in plug:
            raise InfinityError("could not identify the InfinityEngine plugin JAR and version")
        return version[1], {name: jar.read(name) for name in files}


def digest(path: Path, algorithm: str) -> str:
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, algorithm).hexdigest()


def build(root: Path, base_jar: Path, out: Path) -> tuple[Path, Path, Path]:
    config = json.loads((root / "bundle.json").read_text(encoding="utf-8"))
    if not isinstance(config, dict) or set(config) != {"bettermodel", "pack_format", "mobs", "spawns", "features"}:
        raise InfinityError("invalid bundle.json fields")
    if not isinstance(config["bettermodel"], str) or not re.fullmatch(VERSION, config["bettermodel"]):
        raise InfinityError("bundle.json requires a pinned BetterModel version")
    if type(config["pack_format"]) is not int or config["pack_format"] < 1:
        raise InfinityError("bundle.json requires a positive integer pack format")
    if not isinstance(config["mobs"], dict):
        raise InfinityError("bundle.json mobs must list the models by mob")
    version, jar = read_jar(base_jar)
    modules = load_modules(root)
    prefix = "dev/infinityengine/"
    for module in modules:
        if any(not any(name.startswith(f"{prefix}{package}/") for name in jar) for package in module.list("java")):
            raise InfinityError(f"plugin JAR is missing Java packages from {module.name}")
    if not modules or not config["mobs"]:
        raise InfinityError("bundle must contain the workspace modules and approved mobs")
    features = identifiers(config["features"])
    if "arena-menu" in features and f"{prefix}ui/ArenaMenu.class" not in jar:
        raise InfinityError("plugin JAR is missing the arena menu")
    out.mkdir(parents=True, exist_ok=True)
    names = (f"infinityengine-{version}.jar", f"infinityengine-{version}-pack.zip", "SHA256SUMS")
    if (out / names[0]).resolve() == base_jar.resolve():
        raise InfinityError("bundle output would overwrite the Gradle plugin JAR")
    with TemporaryDirectory(dir=out) as folder:
        temporary = Path(folder)
        plugin, pack, sums = (temporary / name for name in names)
        payload, models = extract_payload(root, config, temporary)
        write_zip(pack, assemble_pack(root, models, features, config["pack_format"], version))
        manifest = {
            "version": version,
            "bettermodel": config["bettermodel"],
            "pack-file": pack.name,
            "pack-sha1": digest(pack, "sha1"),
            "pack-sha256": digest(pack, "sha256"),
            "entries": ",".join(sorted(payload)),
            "modules": ",".join(identifiers([m.name for m in modules])),
            "mobs": ",".join(identifiers(list(config["mobs"]))),
            "features": ",".join(features),
        }
        jar["bundle/manifest.properties"] = "".join(f"{k}={v}\n" for k, v in manifest.items()).encode("ascii")
        jar.update({f"bundle/content/{name}": data for name, data in payload.items()})
        write_zip(plugin, jar)
        sums.write_text("".join(f"{digest(path, 'sha256')}  {path.name}\n" for path in (plugin, pack)),
                        encoding="ascii", newline="\n")
        for artifact in (plugin, pack, sums):
            artifact.replace(out / artifact.name)
    return tuple(out / name for name in names)


def command(root: Path, argv: list[str]) -> int:
    parser = argparse.ArgumentParser(prog="infinity bundle", description=__doc__)
    parser.add_argument("--jar", type=Path, help="existing Gradle JAR (defaults to running the plugin build)")
    parser.add_argument("--out", type=Path, default=root / "build" / "bundle", help="artifact directory")
    opts = parser.parse_args(argv)
    base_jar = opts.jar
    if base_jar is None:
        project = root / "plugins" / "infinityengine"
        wrapper = project / ("gradlew.bat" if sys.platform == "win32" else "gradlew")
        launcher = [str(wrapper)] if sys.platform == "win32" else ["bash", str(wrapper)]
        try:
            subprocess.run([*launcher, "clean", "build"], cwd=project, check=True)
        except (OSError, subprocess.CalledProcessError) as error:
            raise InfinityError(f"plugin build failed: {error}") from error
        jars = list((project / "build" / "libs").glob("infinityengine-*.jar"))
        if len(jars) != 1:
            raise InfinityError("the plugin build did not produce exactly one JAR")
        base_jar = jars[0]
    try:
        artifacts = build(root, base_jar, opts.out)
    except (OSError, KeyError, ValueError, BadZipFile) as error:
        raise InfinityError(f"bundle could not be built: {error}") from error
    for path in artifacts:
        print(path)
    return 0
