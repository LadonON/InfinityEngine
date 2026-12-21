"""mobtool build: turn a mob's original Blockbench files into the models the server loads.

Reads assets/mobs/<id>/ as set out in content/mobs/<id>/build.json and writes content/mobs/<id>/models/.
The originals are never touched. Every step keeps the look:

- split:      one output model per animation; the others' bones are not copied.
- drop hidden: bones that stay at scale 0 for the whole of every animation (effects only).
- hitboxes:   bones named under "hitboxes" get BetterModel's b_ tag and a box that covers all of them.
- fold:       bones that never move relative to their parent are folded into it, except those under
              "keep" (bones mob.yml shows, hides or breaks).
- retime:     flip-book frames that would round to zero ticks are moved onto their own tick.
              With "flip_books": "resample", the timing is kept instead: each tick shows the
              frame the original shows at that moment, and frames between ticks are dropped.
- merge:      sibling bones with the same pivot, rest rotation and motion become one bone.
- thin:       linear keys whose removal changes no sample by more than the tolerance.
- rename:     duplicate bone names (case-insensitive), emissive textures to *_e.
- textures:   pixels with alpha 1..25, which Minecraft never draws (MC-270998), are cleared
              ("delete") or made fully opaque in their own colour ("opaque").

Same input, same output: nothing depends on time, randomness or dict order of the run.
"""
from __future__ import annotations

import base64
import copy
import fnmatch
import io
import json
import re
from pathlib import Path

from . import curves, hitboxes
from .lint_cmd import FAINT_ALPHA
from .model import Keyframe, _number
from .tags import split_tags

TOLERANCE = {"position": 0.25, "rotation": 0.5, "scale": 0.01}  # px, degrees, scale (Doc section 4)
FRAME_NAME = re.compile(r"^(.*?)_?f\d+$")  # flip-book frame bones: pool_f5, strike_flash_side1_f3
SIBLING_SUFFIX = re.compile(r"(_f?\d+|_[lr])$")


class Tree:
    """The bone tree of a raw .bbmodel dict, editable in place."""

    def __init__(self, raw: dict):
        self.raw = raw
        raw.setdefault("outliner", [])
        self.groups = {g["uuid"]: g for g in raw.get("groups") or []}
        self.nodes: dict[str, dict] = {}
        self.parent: dict[str, str | None] = {}
        self._walk(raw["outliner"], None)

    def _walk(self, children, parent):
        for child in children:
            if isinstance(child, str):
                self.parent[child] = parent
                continue
            self.nodes[child["uuid"]] = child
            self.parent[child["uuid"]] = parent
            self._walk(child.get("children") or [], child["uuid"])

    def data(self, uuid: str) -> dict:
        """Group fields: the groups list in format 5, the outliner node itself in format 4."""
        return self.groups.get(uuid) or self.nodes[uuid]

    def name(self, uuid: str) -> str:
        return self.data(uuid).get("name", "")

    def bones(self) -> list[str]:
        return list(self.nodes)

    def child_list(self, parent: str | None) -> list:
        return self.raw["outliner"] if parent is None else self.nodes[parent].setdefault("children", [])

    def cubes(self, uuid: str) -> list[str]:
        return [c for c in self.nodes[uuid].get("children") or [] if isinstance(c, str)]

    def child_bones(self, uuid: str | None) -> list[str]:
        return [c["uuid"] for c in self.child_list(uuid) if isinstance(c, dict)]

    def subtree(self, uuid: str) -> tuple[list[str], list[str]]:
        bones, cubes = [uuid], []
        for child in self.nodes[uuid].get("children") or []:
            if isinstance(child, str):
                cubes.append(child)
            else:
                more_bones, more_cubes = self.subtree(child["uuid"])
                bones += more_bones
                cubes += more_cubes
        return bones, cubes

    def remove(self, uuid: str):
        bones, cubes = self.subtree(uuid)
        siblings = self.child_list(self.parent[uuid])
        siblings[:] = [c for c in siblings if not (isinstance(c, dict) and c["uuid"] == uuid)]
        self._forget(bones, cubes)

    def merge(self, keep: str, drop: str):
        """Move drop's cubes and child bones into keep, then delete drop."""
        moved = self.nodes[drop].get("children") or []
        self.child_list(keep).extend(moved)
        for child in moved:
            self.parent[child if isinstance(child, str) else child["uuid"]] = keep
        siblings = self.child_list(self.parent[drop])
        siblings[:] = [c for c in siblings if not (isinstance(c, dict) and c["uuid"] == drop)]
        self._forget([drop], [])

    def _forget(self, bones: list[str], cubes: list[str]):
        gone_bones, gone_cubes = set(bones), set(cubes)
        for uuid in bones:
            self.nodes.pop(uuid, None)
            self.parent.pop(uuid, None)
        if "groups" in self.raw:
            self.raw["groups"] = [g for g in self.raw["groups"] if g["uuid"] not in gone_bones]
            self.groups = {g["uuid"]: g for g in self.raw["groups"]}
        self.raw["elements"] = [e for e in self.raw.get("elements") or [] if e["uuid"] not in gone_cubes]
        for anim in self.raw.get("animations") or []:
            animators = anim.get("animators") or {}
            for uuid in gone_bones & animators.keys():
                del animators[uuid]


# ---- keyframes ------------------------------------------------------------

def _keyframe(raw_key: dict) -> Keyframe:
    return Keyframe(
        channel=raw_key.get("channel", ""),
        time=float(raw_key.get("time", 0)),
        interpolation=raw_key.get("interpolation", "linear"),
        values=[[_number(p.get(axis, 0)) for axis in "xyz"] for p in raw_key.get("data_points") or []],
    )


def _channel(animator: dict | None, channel: str) -> list[dict]:
    if not animator:
        return []
    keys = [k for k in animator.get("keyframes") or [] if k.get("channel") == channel]
    return sorted(keys, key=lambda k: float(k.get("time", 0)))


def _motion(tree: Tree, uuid: str) -> tuple:
    """Everything that decides how a bone moves, for comparing bones."""
    data = tree.data(uuid)
    per_animation = []
    for anim in tree.raw.get("animations") or []:
        animator = (anim.get("animators") or {}).get(uuid) or {}
        keys = sorted(
            (k.get("channel"), float(k.get("time", 0)), k.get("interpolation", "linear"),
             json.dumps([[str(p.get(a, 0)) for a in "xyz"] for p in k.get("data_points") or []]))
            for k in animator.get("keyframes") or [])
        per_animation.append((tuple(keys), bool(animator.get("rotation_global"))))
    return (tuple(data.get("origin") or (0, 0, 0)), tuple(data.get("rotation") or (0, 0, 0)),
            data.get("visibility", True), data.get("export", True), tuple(per_animation))


def _sample_times(anim: dict) -> list[float]:
    times = set(curves.tick_times(float(anim.get("length") or 0)))
    for animator in (anim.get("animators") or {}).values():
        times.update(float(k.get("time", 0)) for k in animator.get("keyframes") or [])
    return sorted(times)


# ---- steps ----------------------------------------------------------------

def drop_hidden(tree: Tree) -> list[str]:
    """Remove bones whose cubes are never drawn: scale 0 on two or more axes, on them or a
    parent, at every tick and key time of every animation. Scale 0 on one axis still draws a
    flat card. Molang counts as visible."""
    animations = tree.raw.get("animations") or []
    if not animations:
        return []
    shown = dict.fromkeys(tree.bones(), False)

    def visit(uuid: str, t: float, scale: dict, parent_visible: bool):
        keys = scale[uuid]
        value = curves.sample(keys, t) if keys else [1.0, 1.0, 1.0]
        visible = parent_visible and (value is None or sum(1 for v in value if v == 0) < 2)
        if visible:
            shown[uuid] = True
        for child in tree.child_bones(uuid):
            visit(child, t, scale, visible)

    for anim in animations:
        animators = anim.get("animators") or {}
        scale = {u: [_keyframe(k) for k in _channel(animators.get(u), "scale")] for u in tree.bones()}
        for t in _sample_times(anim):
            for root in tree.child_bones(None):
                visit(root, t, scale, True)

    needed_set: set[str] = set()

    def mark(uuid: str) -> bool:
        """Whether this bone or a descendant has a cube that is drawn at some point."""
        children = [mark(c) for c in tree.child_bones(uuid)]  # a list, so every child gets marked
        if (shown[uuid] and tree.cubes(uuid)) or any(children):
            needed_set.add(uuid)
            return True
        return False

    for root in tree.child_bones(None):
        mark(root)
    removed = []
    for uuid in tree.bones():
        if uuid in tree.nodes and uuid not in needed_set:
            parent = tree.parent[uuid]
            if parent is None or parent in needed_set:
                removed.append(tree.name(uuid))
                tree.remove(uuid)
    return removed


def simplify(tree: Tree, patterns: list[str]) -> list[str]:
    """Remove bones the user chose to drop, by name pattern (fnmatch, case-insensitive)."""
    removed = []
    for uuid in tree.bones():
        if uuid in tree.nodes and any(fnmatch.fnmatch(tree.name(uuid).lower(), p.lower()) for p in patterns):
            removed.append(tree.name(uuid))
            tree.remove(uuid)
    return removed


def retime_flip_books(tree: Tree) -> list[dict]:
    """Move flip-book key times onto ticks so that no frame shares a tick with the next.

    Frames of one flip-book (bones named <stem>_f<n> with step keys on scale) are retimed
    together: every key time of the group maps to its nearest tick, pushed one tick later
    when the previous time already took that tick. Groups with no clash are left alone,
    since BetterModel rounds them the same way [source]."""
    changes = []
    for anim in tree.raw.get("animations") or []:
        animators = anim.get("animators") or {}
        groups: dict[str, list[str]] = {}
        for uuid, animator in animators.items():
            if uuid not in tree.nodes:
                continue
            if not any(k.get("interpolation") == "step" for k in _channel(animator, "scale")):
                continue
            match = FRAME_NAME.match(tree.name(uuid).lower())
            groups.setdefault(match.group(1) if match else tree.name(uuid).lower(), []).append(uuid)
        for stem in sorted(groups):
            members = groups[stem]
            times = sorted({float(k.get("time", 0)) for u in members for k in animators[u].get("keyframes") or []})
            mapping, previous = {}, None
            for t in times:
                tick = curves.round_tick(t)
                if previous is not None and tick <= previous:
                    tick = previous + 1
                mapping[t] = tick
                previous = tick
            if all(mapping[t] == curves.round_tick(t) for t in times):
                continue
            moved = [(t, mapping[t] * curves.TICK) for t in times if mapping[t] != curves.round_tick(t)]
            for u in members:
                for k in animators[u].get("keyframes") or []:
                    k["time"] = round(mapping[float(k.get("time", 0))] * curves.TICK, 6)
            last = max(mapping.values()) * curves.TICK
            changes.append({
                "animation": anim.get("name"), "flip_book": stem, "frames": len(members),
                "moved": [f"{a:g}s -> {b:g}s" for a, b in moved],
                "past_end": last > float(anim.get("length") or 0) + 1e-9,
            })
    return changes


def resample_flip_books(tree: Tree) -> list[dict]:
    """Put every flip-book frame's scale keys on ticks without changing the timing.

    For flip-books faster than the server's 20 poses a second (a 50 fps streak, say), spreading
    the frames one per tick would slow the whole thing down and leave it behind whatever it
    follows. Here each frame's step-scale curve is read at every tick and rewritten with keys
    only where that reading changes, so a tick shows what the original shows at that moment.
    Frames that are on only between two ticks end up never shown; run drop_hidden after this."""
    changes = []
    for anim in tree.raw.get("animations") or []:
        animators = anim.get("animators") or {}
        ticks = curves.round_tick(float(anim.get("length") or 0))
        groups: dict[str, list[str]] = {}
        for uuid, animator in animators.items():
            if uuid not in tree.nodes:
                continue
            keys = _channel(animator, "scale")
            if not keys or not all(k.get("interpolation") == "step" for k in keys):
                continue
            match = FRAME_NAME.match(tree.name(uuid).lower())
            if match:
                groups.setdefault(match.group(1), []).append(uuid)
        for stem in sorted(groups):
            lost = 0
            moved = False
            for uuid in groups[stem]:
                animator = animators[uuid]
                keys = _channel(animator, "scale")
                if all(abs(float(k.get("time", 0)) / curves.TICK - round(float(k.get("time", 0)) / curves.TICK)) < 1e-6
                       for k in keys):
                    continue
                moved = True
                rewritten, last, shown = [], None, False
                for tick in range(ticks + 1):
                    t = tick * curves.TICK + 1e-6
                    current = [k for k in keys if float(k.get("time", 0)) <= t]
                    key = current[-1] if current else keys[0]
                    value = json.dumps(key.get("data_points"), sort_keys=True)
                    if value != last:
                        copy_key = copy.deepcopy(key)
                        copy_key["time"] = round(tick * curves.TICK, 6)
                        copy_key.pop("uuid", None)
                        rewritten.append(copy_key)
                        last = value
                    if any(_number(p.get(a, 0)) != 0 for p in key.get("data_points") or [] for a in "xyz"):
                        shown = True
                if not shown:
                    lost += 1
                others = [k for k in animator.get("keyframes") or [] if k.get("channel") != "scale"]
                animator["keyframes"] = others + rewritten
            if moved:
                changes.append({"animation": anim.get("name"), "flip_book": stem,
                                "frames": len(groups[stem]), "lost": lost})
    return changes


def _plain(tree: Tree, uuid: str) -> bool:
    """No BetterModel tag or special name, so merging can't change what the bone does."""
    tags, _ = split_tags(tree.name(uuid))
    return not tags and tree.name(uuid).lower() not in ("hitbox", "shadow")


def _keys_of(tree: Tree, uuid: str) -> list[dict]:
    return [k for anim in tree.raw.get("animations") or []
            for k in ((anim.get("animators") or {}).get(uuid) or {}).get("keyframes") or []]


def _zero_rotation(tree: Tree, uuid: str) -> bool:
    return all(float(v) == 0 for v in tree.data(uuid).get("rotation") or (0, 0, 0))


def fold_static(tree: Tree, keep: frozenset[str] = frozenset()) -> list[str]:
    """Fold bones with no rest rotation and no keys into their parent. Their transform relative
    to the parent is the identity, so nothing moves."""
    folded = []
    for uuid in tree.bones():
        parent = tree.parent.get(uuid)
        if (uuid in tree.nodes and parent is not None and _plain(tree, uuid)
                and tree.name(uuid).lower() not in keep and _zero_rotation(tree, uuid) and not _keys_of(tree, uuid)):
            folded.append(tree.name(uuid))
            tree.merge(parent, uuid)
    return folded


def merge_siblings(tree: Tree, keep: frozenset[str] = frozenset()) -> list[list[str]]:
    """Merge sibling bones that move identically (same pivot, rest rotation and every key).
    Bones whose names carry a BetterModel tag, or are in `keep`, are left alone."""
    merged = []

    def visit(parent: str | None):
        buckets: dict[tuple, list[str]] = {}
        for uuid in tree.child_bones(parent):
            if not _plain(tree, uuid) or tree.name(uuid).lower() in keep:
                continue
            buckets.setdefault(_motion(tree, uuid), []).append(uuid)
        for same in buckets.values():
            if len(same) > 1:
                merged.append([tree.name(u) for u in same])
                for drop in same[1:]:
                    tree.merge(same[0], drop)
        for uuid in tree.child_bones(parent):
            visit(uuid)

    visit(None)
    return merged


def thin_channel(keys: list[dict], channel: str, length: float, tolerance: float) -> tuple[list[dict], float]:
    """Drop linear keys while every sample (original key times and ticks) stays within tolerance
    of the original curve. Step keys, keys next to step keys, molang and multi-point keys stay.
    Channels with Catmull-Rom or Bezier keys are not touched. Angles are never wrapped."""
    original = [_keyframe(k) for k in keys]
    if len(original) < 3 or any(k.interpolation not in ("linear", "step") for k in original):
        return keys, 0.0
    end = max(length, original[-1].time)
    times = sorted({k.time for k in original} | set(curves.tick_times(end)))
    kept = list(range(len(original)))
    worst = 0.0
    i = 1
    while i < len(kept) - 1:
        before, this, after = original[kept[i - 1]], original[kept[i]], original[kept[i + 1]]
        removable = (before.interpolation == "linear" and this.interpolation == "linear"
                     and len(this.values) == 1 and len(before.values) == 1
                     and curves.sample([this], this.time) is not None)
        if removable:
            trial = [original[j] for j in kept if j != kept[i]]
            error = 0.0
            for t in times:
                if before.time <= t <= after.time:
                    new, old = curves.sample(trial, t), curves.sample(original, t)
                    if new is None or old is None:
                        error = float("inf")
                        break
                    error = max(error, max(abs(n - o) for n, o in zip(new, old)))
            if error <= tolerance:
                worst = max(worst, error)
                del kept[i]
                continue
        i += 1
    return [keys[j] for j in kept], worst


def thin(tree: Tree, tolerance: dict) -> dict:
    before = after = 0
    worst = {c: 0.0 for c in tolerance}
    for anim in tree.raw.get("animations") or []:
        length = float(anim.get("length") or 0)
        for animator in (anim.get("animators") or {}).values():
            keys = animator.get("keyframes") or []
            channels = sorted({k.get("channel") for k in keys})
            new_keys = []
            for channel in channels:
                channel_keys = _channel(animator, channel)
                if channel in tolerance:
                    channel_keys, error = thin_channel(channel_keys, channel, length, tolerance[channel])
                    worst[channel] = max(worst[channel], error)
                new_keys += channel_keys
            before += len(keys)
            after += len(new_keys)
            animator["keyframes"] = new_keys
    return {"keys_before": before, "keys_after": after,
            "largest_error": {c: round(v, 4) for c, v in worst.items()}}


def rename_duplicates(tree: Tree) -> list[str]:
    """BetterModel compares bone names lowercased; a repeat breaks loading [source]."""
    seen, renamed = set(), []
    for uuid in tree.bones():
        name = tree.name(uuid)
        new, n = name, 1
        while new.lower() in seen:
            n += 1
            new = f"{name}_{n}"
        seen.add(new.lower())
        if new != name:
            tree.data(uuid)["name"] = new
            for anim in tree.raw.get("animations") or []:
                animator = (anim.get("animators") or {}).get(uuid)
                if animator:
                    animator["name"] = new
            renamed.append(f"{name} -> {new}")
    return renamed


def fix_textures(raw: dict, rename_emissive: bool, faint: str | None) -> list[str]:
    """faint: "delete" clears pixels with alpha 1..25; "opaque" raises them to 255, keeping the
    colour. Blockbench shows such pixels (Vaelen's orange visor and crack glow are alpha 8);
    Minecraft drops them, so "opaque" is the one that matches Blockbench."""
    from PIL import Image

    if faint not in (None, "delete", "opaque"):
        raise ValueError(f"textures.faint_pixels must be delete or opaque, not {faint!r}")
    changes = []
    for texture in raw.get("textures") or []:
        name = texture.get("name", "")
        if rename_emissive and texture.get("render_mode") == "emissive":
            stem, dot, ext = name.rpartition(".") if "." in name else (name, "", "")
            if not stem.lower().endswith("_e"):
                texture["name"] = f"{stem}_e{dot}{ext}"
                changes.append(f"{name}: renamed to {texture['name']} so BetterModel draws it fullbright")
        source = texture.get("source", "")
        if faint is None or not source.startswith("data:"):
            continue
        header, _, payload = source.partition(",")
        image = Image.open(io.BytesIO(base64.b64decode(payload))).convert("RGBA")
        pixels = image.load()
        changed = 0
        for y in range(image.height):
            for x in range(image.width):
                r, g, b, a = pixels[x, y]
                if 0 < a <= FAINT_ALPHA:
                    pixels[x, y] = (r, g, b, 255) if faint == "opaque" else (0, 0, 0, 0)
                    changed += 1
        if changed:
            out = io.BytesIO()
            image.save(out, format="PNG")
            texture["source"] = "data:image/png;base64," + base64.b64encode(out.getvalue()).decode()
            verb = "made opaque" if faint == "opaque" else "cleared"
            changes.append(f"{name}: {verb} {changed} pixels with alpha 1..{FAINT_ALPHA}")
    return changes


# ---- whole model ----------------------------------------------------------

def counts(raw: dict) -> dict:
    tree = Tree(raw)
    return {
        "bones": len(tree.nodes),
        "bones_with_cubes": sum(1 for u in tree.nodes if tree.cubes(u)),
        "cubes": len(raw.get("elements") or []),
        "keys": sum(len(a.get("keyframes") or []) for anim in raw.get("animations") or []
                    for a in (anim.get("animators") or {}).values()),
    }


def options(tree: Tree) -> list[dict]:
    """Bone families, largest first: what the user can choose to simplify."""
    families: dict[str, int] = {}
    for uuid in tree.bones():
        if tree.cubes(uuid):
            stem = tree.name(uuid).lower()
            while SIBLING_SUFFIX.search(stem):
                stem = SIBLING_SUFFIX.sub("", stem)
            families[stem] = families.get(stem, 0) + 1
    return [{"family": f + "*", "bones": n} for f, n in sorted(families.items(), key=lambda x: (-x[1], x[0]))]


def build_model(raw: dict, name: str, settings: dict, tolerance: dict | None = None,
                textures: dict | None = None, animation: str | None = None,
                drop_patterns: list[str] | None = None) -> tuple[dict, dict]:
    """One output model from one input dict. The input is not modified."""
    out = copy.deepcopy(raw)
    tolerance = tolerance or TOLERANCE
    textures = textures or {}
    report: dict = {"model": name, "before": counts(out)}
    if animation is not None:
        out["animations"] = [a for a in out.get("animations") or [] if a.get("name") == animation]
        if not out["animations"]:
            raise ValueError(f"{name}: animation {animation!r} not found")
    out["name"] = name
    if "model_identifier" in out:
        out["model_identifier"] = name
    tree = Tree(out)
    resample = settings.get("flip_books") == "resample"
    report["resampled"] = resample_flip_books(tree) if resample else []
    report["dropped_hidden"] = drop_hidden(tree) if settings.get("drop_hidden") else []
    report["simplified"] = simplify(tree, drop_patterns) if drop_patterns else []
    report["retimed"] = [] if resample else retime_flip_books(tree)
    keep = frozenset(n.lower() for n in settings.get("keep") or [])
    missing = keep - {tree.name(u).lower() for u in tree.bones()}
    if missing:
        raise ValueError(f"{name}: keep names bones the model doesn't have: {', '.join(sorted(missing))}")
    report["hitboxes"] = hitboxes.fit(tree, settings.get("hitboxes") or [])
    report["folded"] = fold_static(tree, keep)
    report["merged"] = merge_siblings(tree, keep)
    report["thinned"] = thin(tree, tolerance)
    report["renamed"] = rename_duplicates(tree)
    report["textures"] = fix_textures(out, textures.get("rename_emissive", False), textures.get("faint_pixels"))
    report["after"] = counts(out)
    report["options"] = options(tree)
    return out, report


def dump(raw: dict) -> str:
    return json.dumps(raw, ensure_ascii=False, separators=(",", ":")) + "\n"


def build(mob: str, root: Path) -> dict:
    mob_dir = root / "content" / "mobs" / mob
    config = json.loads((mob_dir / "build.json").read_text(encoding="utf-8"))
    source = root / config["source"]
    out_dir = mob_dir / "models"
    out_dir.mkdir(parents=True, exist_ok=True)
    budget, limit = config.get("budget"), config.get("budget_limit")
    results, written = [], set()
    for stem, settings in config["models"].items():
        raw = json.loads((source / f"{stem}.bbmodel").read_text(encoding="utf-8"))
        targets = settings.get("split") or {stem: None}
        for name, animation in targets.items():
            out, report = build_model(raw, name, settings, config.get("tolerance"), config.get("textures"),
                                      animation, (config.get("simplify") or {}).get(name))
            # a split model can have its own budget under "budgets"
            own_budget = (settings.get("budgets") or {}).get(name, settings.get("budget", budget))
            bones = report["after"]["bones_with_cubes"]
            report["budget"] = own_budget
            report["status"] = ("ok" if own_budget is None or bones <= own_budget
                                else "over budget, within limit" if limit is not None and bones <= limit
                                else "over limit")
            if report["status"] == "ok":
                report.pop("options")
            (out_dir / f"{name}.bbmodel").write_text(dump(out), encoding="utf-8")
            written.add(f"{name}.bbmodel")
            results.append(report)
    stale = sorted(p.name for p in out_dir.glob("*.bbmodel") if p.name not in written)
    for name in stale:
        (out_dir / name).unlink()
    return {"mob": mob, "out": str(out_dir), "removed_stale": stale, "models": results}


def summary(result: dict) -> list[str]:
    lines = [f"build {result['mob']} -> {result['out']}"]
    for r in result["models"]:
        b, a = r["before"], r["after"]
        err = r["thinned"]["largest_error"]
        lines.append(
            f"  {r['model']:<24} bones {b['bones_with_cubes']:>3} -> {a['bones_with_cubes']:>3}"
            f" (budget {r['budget']}, {r['status']})  keys {b['keys']} -> {a['keys']}"
            f"  max error {err.get('position', 0)} px, {err.get('rotation', 0)} deg, {err.get('scale', 0)}")
        if r["dropped_hidden"]:
            lines.append(f"      dropped {len(r['dropped_hidden'])} bones never drawn in this model's animations")
        if r["folded"]:
            lines.append(f"      folded {len(r['folded'])} bones that never move into their parents")
        if r["merged"]:
            lines.append(f"      merged {sum(len(m) for m in r['merged'])} sibling bones into {len(r['merged'])}")
        for c in r.get("resampled", []):
            lines.append(f"      resampled {c['flip_book']} in {c['animation']} to ticks, timing kept:"
                         f" {c['frames'] - c['lost']} of {c['frames']} frames show")
        for c in r["retimed"]:
            lines.append(f"      retimed {c['flip_book']} in {c['animation']}: {', '.join(c['moved'])}"
                         + (" (PAST THE END)" if c["past_end"] else ""))
        for t in r["hitboxes"] + r["textures"] + [f"renamed {n}" for n in r["renamed"]] + [f"simplified {n}" for n in r["simplified"]]:
            lines.append(f"      {t}")
        if "options" in r:
            top = ", ".join(f"{o['family']} {o['bones']}" for o in r["options"][:8])
            lines.append(f"      largest bone families: {top}")
    return lines
