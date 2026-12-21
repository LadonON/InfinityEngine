"""Create a mob brief and calculate a starting budget for one shared arena."""
import argparse
import json
import re
from pathlib import Path

QUESTIONS = {
    "reference": "Reference file or description",
    "description": "Appearance and behaviour",
    "animations": "Requested animations and how each looks",
    "textures": "Textures, glow and phase changes",
    "height_blocks": "Height in blocks",
    "arena": "Arena dimensions, obstacles and water",
    "attacks": "Attacks and visible warnings",
    "phases": "Phases and transitions",
}


def budget(players, bosses, display_cap=360, particle_cap=400, viewer_parts=18000):
    if any(type(n) is not int or n < 1 for n in (players, bosses, display_cap, particle_cap, viewer_parts)):
        raise ValueError("Counts and caps must be positive integers")
    displays = min(display_cap, viewer_parts // (players * bosses))
    particles = min(particle_cap, particle_cap * 50 // (players * bosses))
    if min(displays, particles) < 1:
        raise ValueError("Arena exceeds the available budget. Split the viewers or bosses.")
    bones = max(1, displays // 2)
    return dict(players=players, bosses=bosses, bones=bones, displays=displays,
                simultaneous_effect_parts=displays - bones, particles_per_second=particles,
                viewer_parts=displays * players * bosses)


def main(argv, root: Path):
    parser = argparse.ArgumentParser(prog="mobtool intake")
    parser.add_argument("mob", nargs="?", help="omit for budget only")
    parser.add_argument("--players", type=int, default=50)
    parser.add_argument("--bosses", type=int, default=1)
    parser.add_argument("--viewer-parts", type=int, default=18000)
    parser.add_argument("--answers", type=Path, help="JSON answers instead of prompts")
    args = parser.parse_args(argv)
    try:
        limits = budget(args.players, args.bosses, viewer_parts=args.viewer_parts)
    except ValueError as error:
        parser.error(str(error))
    print(json.dumps(limits, indent=2))
    if not args.mob:
        return 0
    if not re.fullmatch("[a-z0-9_]+", args.mob):
        parser.error("Use lowercase letters, digits and underscores for the mob id")
    path = root / "content/mobs" / args.mob / "brief.yml"
    if path.exists():
        parser.error(f"{path} exists. Edit it directly.")
    answers = (json.loads(args.answers.read_text(encoding="utf-8")) if args.answers else
               {key: input(question + ": ").strip() for key, question in QUESTIONS.items()})
    missing = [key for key in QUESTIONS if key not in answers]
    if missing:
        parser.error("Missing fields: " + ", ".join(missing))
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("x", encoding="utf-8") as stream:
        json.dump(dict(answers, id=args.mob, budget=limits), stream, indent=2)
        stream.write("\n")
    print(path)
    return 0
