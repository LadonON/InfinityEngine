"""mobtool draft: a first mob.yml from the built models and the cue file.

Only facts found in the files are written. Everything else is TODO, with the text that
needs interpreting kept beside it as a comment.
"""
from __future__ import annotations

import json
import re
from pathlib import Path

from . import curves

CUE_START = re.compile(r"`(\w+)`\s+at\s+\*\*([\d.]+)\s*s\*\*")
NUMBERS = re.compile(r"^\s*(-?[\d.]+)\s*,\s*(-?[\d.]+)\s*,\s*(-?[\d.]+)\s*$")
WALK_SPEED = re.compile(r"\*\*([\d.]+) blocks per second\*\*")
ATTACH = {"ride with him": "follow", "fixed in the world": "world"}
NOT_ATTACKS = {"idle", "walk", "death", "spawn", "idle_fly", "walk_fly"}
REACTIONS = {"hurt": "hurt", "stagger": "poise", "enrage": "enrage"}  # animation name: the reaction that plays it
PHASE_WORDS = ("phase", "transition")  # names that look like a phase change, offered as candidates


def _cells(line: str) -> list[str]:
    return [c.strip() for c in line.strip().strip("|").split("|")]


def parse_cues(text: str) -> list[dict]:
    """The effect table of a cue file: one dict per row, raw text kept for anything unparsed."""
    rows, header = [], None
    for line in text.splitlines():
        if not line.lstrip().startswith("|"):
            if rows:
                break  # only the first table
            header = None
            continue
        cells = _cells(line)
        if header is None:
            header = [c.lower() for c in cells]
            continue
        if set("".join(cells)) <= set("-: "):
            continue
        row = dict(zip(header, cells))
        rows.append({
            "model": row.get("effect model", "").strip("`"),
            "animation": row.get("animation", "").strip("`"),
            "start": row.get(next((h for h in header if h.startswith("start")), ""), ""),
            "at": row.get("spawn at (forward, right, up)", row.get("spawn at", "")),
            "length": row.get("length", ""),
            "attach": row.get("attach", ""),
        })
    return rows


def sound_keys(animation: dict) -> list[tuple[float, str, str]]:
    """Blockbench sound keyframes of one animation: (seconds, sound name, file), in time order.

    They sit on the effect animator as `sound` keys whose data points hold `effect` (the sound's
    name) and `file` (a local audio file Blockbench previews). BetterModel reads them but never
    plays them [source], so draft copies them into mob.yml instead.
    """
    found = []
    for animator in (animation.get("animators") or {}).values():
        for k in animator.get("keyframes") or []:
            if k.get("channel") != "sound":
                continue
            for point in k.get("data_points") or []:
                name = str(point.get("effect") or "").strip()
                found.append((float(k.get("time", 0)), name, str(point.get("file") or "").strip()))
    return sorted(found)


def _sound_entry(indent: str, at: float, name: str, file: str, need) -> str:
    """One timeline or sounds: entry. A name with no namespace is a vanilla key; a bare file needs a pack key."""
    at_text = _num(curves.round_tick(at) * curves.TICK)
    if name and re.fullmatch(r"([a-z0-9_.-]+:)?[a-z0-9_./-]+", name):
        return f"{indent}- {{ at: {at_text}, sound: {name} }}"
    note = f"Blockbench key: {name or 'no name'}" + (f", file {Path(file).name}" if file else "")
    return f"{indent}- {{ at: {at_text}, sound: {need(f'sound key at {at_text} s')} }}   # {note}"


def _plain(text: str) -> str:
    return text.replace("**", "").replace("`", "").strip()


def _num(value: float) -> str:
    return f"{value:g}"


def draft(mob: str, root: Path) -> dict:
    mob_dir = root / "content" / "mobs" / mob
    config = json.loads((mob_dir / "build.json").read_text(encoding="utf-8"))
    models = {p.stem: json.loads(p.read_text(encoding="utf-8")) for p in sorted((mob_dir / "models").glob("*.bbmodel"))}
    cue_path = root / config["source"] / "VFX_CUES.md"
    cue_text = cue_path.read_text(encoding="utf-8") if cue_path.is_file() else ""
    cues = parse_cues(cue_text)

    # (source model, animation) -> built model, so cue rows naming the original file still resolve.
    built_from = {}
    for stem, settings in config["models"].items():
        for name, animation in (settings.get("split") or {stem: None}).items():
            built_from[(stem, animation)] = name
    effect_sources = {c["model"] for c in cues}
    bosses = [s for s in config["models"] if s not in effect_sources and not config["models"][s].get("split")]
    # Every body stands idle at some point. A model that never does, beside one that does, is something the mob fires.
    stands = {s for s in bosses if any(a["name"] == "idle" for a in models[s].get("animations") or [])}
    fired = [s for s in bosses if stands and s not in stands]
    bosses = [s for s in bosses if s not in fired]
    todo: list[str] = []

    def need(what: str) -> str:
        todo.append(what)
        return "TODO"

    lines = [
        f"# Drafted by mobtool draft from content/mobs/{mob}/models/"
        + (f" and {cue_path.relative_to(root).as_posix()}." if cue_text else " (no cue file)."),
        "# TODO marks what the files don't say. Fill those in from the user's answers; never guess.",
        "schema-version: 1",
        f"id: {mob}",
        f"base: {need('base entity type')}",
        f"model: {bosses[0] if bosses else need('body model')}",
        "sight-trace: false            # big models and effects stay visible behind pillars",
        "",
        f"stats: {{ health: {need('health')}, armor: {need('armor')}, knockback-resistance: {need('knockback resistance')} }}",
    ]
    if bosses:
        cubes = models[bosses[0]].get("elements") or []
        lo = [min(min(c["from"][i], c["to"][i]) for c in cubes) / 16 for i in range(3)]
        hi = [max(max(c["from"][i], c["to"][i]) for c in cubes) / 16 for i in range(3)]
        lines.append(f"hitbox: {{ width: {need('hitbox width')}, height: {need('hitbox height')} }}"
                     f"   # model spans {hi[0] - lo[0]:.2f} x {hi[1] - lo[1]:.2f} x {hi[2] - lo[2]:.2f} blocks")
    speed = WALK_SPEED.search(cue_text)
    lines.append(f"walk-speed: {speed.group(1)}            # blocks per second, from the cue file" if speed
                 else f"walk-speed: {need('walk speed')}            # infinity mobtool stride <body model>")

    boss_anims = {a["name"]: a for a in (models[bosses[0]].get("animations") if bosses else [])}
    phase_candidates = [n for n in boss_anims if any(w in n for w in PHASE_WORDS)]
    lines += ["", "animations:                    # overrides the loop flags in the file"]
    for name, a in boss_anims.items():
        mode, note = a.get("loop", "once"), "from the file"
        if name == "death":
            mode, note = "hold", "Doc.md 5.3: death holds"
        elif name not in NOT_ATTACKS and mode != "once":
            mode, note = "once", f"file says {mode}; Doc.md 5.3: attacks and phase changes play once"
        length = _num(curves.round_tick(float(a.get("length") or 0)) * curves.TICK)
        lines.append(f"  {name + ':':<20} {mode:<5} # {length} s, {note}")
    if bosses and "death" not in boss_anims:
        lines.append("  # no death animation: the mob dies without one, after ai.corpse seconds")

    lines += ["", "effects:"]
    effects_at = len(lines) - 1
    effect_ids, timeline = {}, {}
    for cue in cues:
        model = built_from.get((cue["model"], cue["animation"])) or built_from.get((cue["model"], None)) or cue["model"]
        effect = model.removeprefix(f"{mob}_vfx_").removeprefix(f"{mob}_fx_")
        length = re.match(r"([\d.]+)", cue["length"])
        anchor = ATTACH.get(_plain(cue["attach"]).split(";")[0].strip().lower())
        if effect not in effect_ids:
            effect_ids[effect] = model
            anchor_text = anchor or need(f"anchor for {effect}")
            comment = "" if anchor else f"   # cue file: {_plain(cue['attach'])}"
            lines.append(f"  {effect}: {{ model: {model}, animation: {cue['animation']}, "
                         f"life: {_num(float(length.group(1))) if length else need(f'life of {effect}')}, anchor: {anchor_text} }}{comment}")
        start = CUE_START.search(cue["start"])
        at = NUMBERS.match(_plain(cue["at"]))
        if start:
            offset = f"[{', '.join(at.groups())}]" if at else need(f"offset for {effect}")
            entry = f"      - {{ at: {start.group(2)}, effect: {effect}, offset: {offset} }}"
            if not at:
                entry += f"   # cue file: {_plain(cue['at'])}"
            timeline.setdefault(start.group(1), []).append(entry)
        else:
            lines.append(f"  # {effect} has no fixed start: \"{_plain(cue['start'])}\"; spawn: {_plain(cue['at'])}")

    if len(lines) - 1 == effects_at:
        lines[effects_at] = "effects: {}"

    if fired:
        lines += ["", "projectiles:   # models with no idle animation; move one to effects: if the mob doesn't fire it"]
        for name in fired:
            played = [a["name"] for a in models[name].get("animations") or []]
            lines += [
                f"  {name.removeprefix(f'{mob}_')}:",
                f"    model: {name}",
                f"    animation: {played[0] if played else need(f'{name} animation')}",
                f"    speed: {need(f'{name} speed')}",
                f"    range: {need(f'{name} range')}",
                f"    damage: {need(f'{name} damage')}",
            ]

    reacts = [n for n in boss_anims if n in REACTIONS]
    if reacts:
        keys = {
            "hurt": lambda: "animation: hurt",
            "stagger": lambda: f"animation: stagger, damage: {need('stagger damage')}, window: {need('stagger window')}, "
                               f"seconds: {need('stagger seconds')}",
            "enrage": lambda: f"animation: enrage, below: {need('enrage health share')}",
        }
        lines += ["", "reactions:"] + [f"  {REACTIONS[n]}: {{ {keys[n]()} }}" for n in reacts]

    attack_names = [n for n in boss_anims if n not in NOT_ATTACKS and n not in phase_candidates and n not in REACTIONS]
    sounded = {n: sound_keys(a) for n, a in boss_anims.items()}
    looped = [n for n in boss_anims if n not in attack_names and sounded[n]]
    if looped:
        lines += ["", "sounds:   # from the Blockbench sound keys; looping animations play them each time round"]
        for name in looped:
            lines.append(f"  {name}:")
            lines += [_sound_entry("    ", at, sound, file, need) for at, sound, file in sounded[name]]

    lines += ["", "attacks:"]
    attacks_at = len(lines) - 1
    for name, a in boss_anims.items():
        if name not in attack_names:
            continue
        lines += [
            f"  {name}:",
            f"    animation: {name}   # {_num(curves.round_tick(float(a.get('length') or 0)) * curves.TICK)} s",
            f"    range: {need(f'{name} range')}",
            f"    cooldown: {need(f'{name} cooldown')}",
            f"    phases: {need(f'{name} phases')}",
            "    timeline:",
            *timeline.get(name, []),
            *[_sound_entry("      ", at, sound, file, need) for at, sound, file in sounded[name]],
            f"      - {{ at: {need(f'{name} hit time')}, damage: {need(f'{name} damage')}, "
            f"shape: {need(f'{name} hit shape')} }}",
        ]

    if len(lines) - 1 == attacks_at:
        lines[attacks_at] = (f"attacks: {{}}   # {need('attacks: the model has no attack animation')}: "
                             "ask the user (traps.md, 'No attack or death animation')")

    lines += ["", "phases:"]
    for model in bosses[1:]:
        lines.append(f"  - {{ at-health: {need('phase health')}, model: {model}, animation: {need('phase animation')}, "
                     f"swap-at: {need('model swap time')}, invulnerable: {need('invulnerable during phase change')} }}")
        for name in phase_candidates:
            lines.append(f"    # candidate animation: {name}")
            lines += ["    # " + e.strip() for e in timeline.get(name, [])]
    if len(bosses) < 2:
        lines[-1] = "phases: []"

    target = mob_dir / "mob.yml"
    if target.exists():
        target = mob_dir / "mob.draft.yml"
    target.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return {"mob": mob, "file": str(target), "bosses": bosses, "effects": effect_ids,
            "cues": len(cues), "todo": todo}


def summary(result: dict) -> list[str]:
    return [
        f"draft {result['mob']} -> {result['file']}",
        f"  body models {', '.join(result['bosses'])}; {len(result['effects'])} effects from {result['cues']} cue rows",
        f"  {len(result['todo'])} TODOs: {', '.join(result['todo'][:12])}{' ...' if len(result['todo']) > 12 else ''}",
    ]
