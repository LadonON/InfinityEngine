"""mobtool: check and prepare Blockbench models for Infinity Engine.

    infinity mobtool inspect <file.bbmodel> [--json out.json]
    infinity mobtool lint <file.bbmodel>... [--budget N] [--json out.json]
    infinity mobtool build <mob> [--json out.json]
    infinity mobtool draft <mob>
    infinity mobtool stride <file.bbmodel> [--animation walk] [--bones name...]
    infinity mobtool sync <mob>
    infinity mobtool pack [--name mobs]

Each command prints a short summary and writes the full result as JSON
(by default to build/mobtool/ in the workspace).
"""
from __future__ import annotations

import argparse
import json
import importlib
import sys
from pathlib import Path

from . import build_cmd, deploy_cmd, draft_cmd, inspect_cmd, lint_cmd, stride_cmd
from .model import load

TOOL_DIR = Path(__file__).resolve().parents[1]


def workspace_root() -> Path:
    """The folder holding mcflow.toml, searched upwards from this tool."""
    for folder in TOOL_DIR.parents:
        if (folder / "mcflow.toml").is_file():
            return folder
    raise SystemExit("mobtool: no mcflow.toml above " + str(TOOL_DIR))


def _write(report, out: Path | None, name: str) -> Path:
    path = out or workspace_root() / "build" / "mobtool" / name
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    return path


def main(argv: list[str] | None = None) -> int:
    argv = sys.argv[1:] if argv is None else argv
    tools = {"intake": "intake", "review": "review", "export": "exporter", "analyze": "analyze",
             "arena": "arena", "fight": "fight", "record": "record", "handoff": "handoff", "load": "loadtest"}
    if argv and argv[0] in tools:
        tool = importlib.import_module("." + tools[argv[0]], __package__)
        if argv[0] == "intake":
            return tool.main(argv[1:], workspace_root())
        return tool.main(argv[1:])
    parser = argparse.ArgumentParser(prog="mobtool", description=__doc__.splitlines()[0])
    sub = parser.add_subparsers(dest="command", required=True)

    for name in tools:
        sub.add_parser(name, help=f"see mobtool {name} --help")

    p = sub.add_parser("inspect", help="bones, cubes, textures, animations and extents")
    p.add_argument("file", type=Path)
    p.add_argument("--json", type=Path, help="where to write the JSON result")

    p = sub.add_parser("lint", help="problems BetterModel or Minecraft will hit")
    p.add_argument("files", type=Path, nargs="+")
    p.add_argument("--require", action="append", default=[], metavar="ANIMATION")
    p.add_argument("--grounded", action="store_true", help="check unrotated rest extents and origin")
    p.add_argument("--front-bone", help="bone expected in front of the origin (-Z)")
    p.add_argument("--budget", type=int, help="warn if the model has more bones than this")
    p.add_argument("--json", type=Path, help="where to write the JSON result")

    p = sub.add_parser("build", help="content/mobs/<mob>/models/ from the originals, as set in content/mobs/<mob>/build.json")
    p.add_argument("mob")
    p.add_argument("--json", type=Path, help="where to write the JSON result")

    p = sub.add_parser("draft", help="a first content/mobs/<mob>/mob.yml from the built models and the cue file")
    p.add_argument("mob")

    p = sub.add_parser("stride", help="the walk-speed at which the walk cycle's planted feet don't slide")
    p.add_argument("file", type=Path)
    p.add_argument("--animation", default="walk")
    p.add_argument("--bones", nargs="+", help="the foot bones, if they aren't found on their own")
    p.add_argument("--json", type=Path, help="where to write the JSON result")

    p = sub.add_parser("sync", help="built models and mob.yml into the test server")
    p.add_argument("mob")

    p = sub.add_parser("pack", help="BetterModel's generated pack into resourcepacks/<name>/, bounds checked")
    p.add_argument("--name", default="mobs")

    args = parser.parse_args(argv)

    if args.command == "inspect":
        report = inspect_cmd.inspect(load(args.file))
        print("\n".join(inspect_cmd.summary(report)))
        print(f"-> {_write(report, args.json, args.file.stem + '.inspect.json')}")
        return 0

    if args.command == "lint":
        reports = [lint_cmd.lint(load(f), args.budget, args.require, args.grounded, args.front_bone) for f in args.files]
        for r in reports:
            print("\n".join(lint_cmd.summary(r)))
        result = reports[0] if len(reports) == 1 else {"files": reports}
        name = args.files[0].stem + ".lint.json" if len(reports) == 1 else "lint.json"
        print(f"-> {_write(result, args.json, name)}")
        return 1 if any(r["errors"] for r in reports) else 0

    if args.command == "build":
        result = build_cmd.build(args.mob, workspace_root())
        print("\n".join(build_cmd.summary(result)))
        print(f"-> {_write(result, args.json, args.mob + '.build.json')}")
        over = [r["model"] for r in result["models"] if r["status"] == "over limit"]
        return 3 if over else 0

    if args.command == "draft":
        result = draft_cmd.draft(args.mob, workspace_root())
        print("\n".join(draft_cmd.summary(result)))
        print(f"-> {_write(result, None, args.mob + '.draft.json')}")
        return 0

    if args.command == "stride":
        report = stride_cmd.stride(load(args.file), args.animation, args.bones)
        print("\n".join(stride_cmd.summary(report)))
        print(f"-> {_write(report, args.json, args.file.stem + '.stride.json')}")
        return 1 if "error" in report or report["walk_speed"] is None else 0

    if args.command == "sync":
        result = deploy_cmd.sync(args.mob, workspace_root())
        print("\n".join(deploy_cmd.sync_summary(result)))
        return 0

    result = deploy_cmd.pack(workspace_root(), args.name)
    print("\n".join(deploy_cmd.pack_summary(result)))
    print(f"-> {_write(result, None, 'pack.json')}")
    return 1 if result["out_of_bounds"] or result["missing_sounds"] else 0


if __name__ == "__main__":
    sys.exit(main())
