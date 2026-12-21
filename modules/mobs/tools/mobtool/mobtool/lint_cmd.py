"""mobtool lint: everything in a .bbmodel that BetterModel 3.8.0 or Minecraft will get wrong.

Levels: error (won't load or will look wrong), warn (probably wrong, check it), info (worth knowing).
Rules marked [source] come from reading BetterModel's code and still need proving in game.
"""
from __future__ import annotations

import re
from collections import Counter, defaultdict
from dataclasses import asdict, dataclass

from . import curves, hitboxes, paths_cmd
from .model import AXIS_FACES, Model
from .tags import BONE_TAGS, split_tags

SPECIAL_BONE_NAMES = {"hitbox": "becomes a hitbox", "shadow": "sets the shadow size"}
AUTO_START = ("idle", "walk", "idle_fly", "walk_fly", "spawn")  # exact, case-sensitive [source]
ELEMENT_TYPES = {"cube", "mesh", "locator", "null_object", "camera", "bounding_box"}  # others fail the model
FAINT_ALPHA = 25  # Minecraft skips item pixels with alpha <= 25 (MC-270998)
ELEMENT_MIN, ELEMENT_MAX = -16.0, 32.0
PACK_NAME = re.compile(r"^[a-z0-9_.]+$")  # other characters are replaced by a hash in pack names
HITBOX_SLACK = 1.25  # a bone drawn this much bigger than its hitbox is worth a warning
HITBOX_LOPSIDED = 1.5  # width to depth
MAX_SAFE_TURN = 180.0  # degrees per tick; more than this blends the short way round


def is_glowing_texture(texture) -> bool:
    """3.8.0 reads `render-mode`, but Blockbench writes `render_mode`, so only the _e suffix works [source]."""
    return texture.name.lower().rsplit(".", 1)[0].endswith("_e")


@dataclass
class Finding:
    level: str
    code: str
    message: str
    where: list[str]


class Lint:
    def __init__(self, model: Model, budget: int | None = None):
        self.model = model
        self.budget = budget
        self.findings: list[Finding] = []

    def add(self, level: str, code: str, message: str, where=()):
        """Record a finding. `where` keeps the first 20 places so the JSON stays readable."""
        where = sorted(set(where))
        if len(where) > 20:
            where = where[:20] + [f"... {len(where) - 20} more"]
        self.findings.append(Finding(level, code, message, where))

    def run(self) -> list[Finding]:
        for check in (self.format, self.elements, self.bone_names, self.hitboxes, self.cube_names, self.duplicates,
                      self.visibility, self.textures, self.animated_textures, self.faces, self.cards, self.rotations, self.sizes,
                      self.animations, self.flip_books, self.tick_rounding, self.spins, self.keys, self.budget_check):
            check()
        order = {"error": 0, "warn": 1, "info": 2}
        self.findings.sort(key=lambda f: (order[f.level], f.code))
        return self.findings

    # ---- structure -------------------------------------------------------

    def format(self):
        m = self.model
        if not m.format_version.startswith(("4.", "5.")):
            self.add("warn", "format-version", f"format_version {m.format_version!r} is untested; mobtool reads 4.x and 5.x")
        if not m.format_version.startswith("5."):
            self.add("info", "legacy-axes", "format before 5.0: BetterModel uses its legacy axis conversion [source]")
        if not PACK_NAME.match(m.path.stem.lower()):
            self.add("warn", "model-name-chars", f"file name {m.path.stem!r} has characters BetterModel replaces with a hash")
        if m.loose_cubes:
            self.add("warn", "cube-outside-bone", f"{len(m.loose_cubes)} cubes sit outside any bone and can't be animated",
                     [c.name for c in m.loose_cubes])

    def elements(self):
        kinds = Counter(c.type for c in self.model.cubes)
        bad = {k: n for k, n in kinds.items() if k not in ELEMENT_TYPES}
        if bad:
            self.add("error", "element-type", f"element types BetterModel can't load, so the model fails: {bad} [source]",
                     [c.name for c in self.model.cubes if c.type in bad])
        if kinds.get("mesh"):
            self.add("info", "element-mesh", f"{kinds['mesh']} mesh elements; mobtool's other checks only cover cubes")

    def bone_names(self):
        tagged, special, bad_chars = [], [], []
        for bone in self.model.bones:
            tags, stripped = split_tags(bone.name)
            if tags and not any(c.name == hitboxes.FIT_CUBE for c in bone.cubes):  # `build` tags those itself
                tagged.append(f"{bone.path} ({', '.join(BONE_TAGS[t] for t in tags)})")
            if stripped in SPECIAL_BONE_NAMES:
                special.append(f"{bone.path} ({SPECIAL_BONE_NAMES[stripped]})")
            if not PACK_NAME.match(bone.name.lower()):
                bad_chars.append(bone.path)
        if tagged:
            self.add("warn", "bone-tag", f"{len(tagged)} bone names start with a BetterModel tag [source]; "
                     "rename them if that isn't meant", tagged)
        if special:
            self.add("warn", "bone-special-name", "bone names BetterModel treats specially [source]", special)
        if bad_chars:
            self.add("warn", "bone-name-chars", f"{len(bad_chars)} bone names have characters BetterModel replaces "
                     "with a hash (allowed: a-z 0-9 _ .)", bad_chars)

    def hitboxes(self):
        sizes, empty, partial, lopsided = [], [], [], []
        for bone in self.model.bones:
            tags, name = split_tags(bone.name)
            if not hitboxes.is_hitbox(tags, name):
                continue
            box = hitboxes.box(bone)
            if box is None:
                empty.append(name)
                continue
            sizes.append(f"{name} {box[0]:.2f} x {box[1]:.2f} x {box[2]:.2f}")
            drawn = hitboxes.extent(bone)
            if drawn and any(d > b * HITBOX_SLACK and d - b > 0.1 for d, b in zip(drawn, box)):
                partial.append(f"{name} draws {drawn[0]:.2f} x {drawn[1]:.2f} x {drawn[2]:.2f}")
            if max(box[0], box[2]) > HITBOX_LOPSIDED * max(min(box[0], box[2]), 1e-6):
                lopsided.append(f"{name} {box[0]:.2f} x {box[2]:.2f}")
        if sizes:
            self.add("info", "hitbox-size", f"{len(sizes)} hitbox bones (width x height x depth, blocks); each is two "
                     "entities in game", sizes)
        if empty:
            self.add("warn", "hitbox-empty", f"{len(empty)} hitbox bones have no cubes, so their box is tiny", empty)
        if partial:
            self.add("warn", "hitbox-partial", f"{len(partial)} hitboxes are smaller than their bone: BetterModel "
                     "measures only the longest cube. List the bone under `hitboxes` in build.json", partial)
        if lopsided:
            self.add("warn", "hitbox-lopsided", f"{len(lopsided)} hitboxes are much longer one way than the other. A box "
                     "never turns with the mob, and the one players click is square; split the bone", lopsided)

    def cube_names(self):
        glow = [c for c in self.model.cubes if "glow" in c.name.lower()]
        if not glow:
            return
        emissive = {t.index for t in self.model.textures if is_glowing_texture(t)}
        not_glow_tex = [c.name for c in glow
                        if any(f.texture is not None and f.texture not in emissive for f in c.faces.values())]
        self.add("info", "cube-glow-name", f"{len(glow)} cubes have 'glow' in their name and render fullbright [source]",
                 [c.name for c in glow])
        if not_glow_tex:
            self.add("warn", "cube-glow-name-body-texture",
                     f"{len(not_glow_tex)} of them use a normal texture, so body pixels will glow too", not_glow_tex)

    def duplicates(self):
        animated = {an.uuid for a in self.model.animations for an in a.animators if an.type == "bone" and an.keyframes}
        by_name = defaultdict(list)
        for bone in self.model.bones:
            by_name[bone.name.lower()].append(bone)  # BetterModel compares lowercased names
        dup_animated, dup_other = [], []
        for name, bones in by_name.items():
            if len(bones) < 2:
                continue
            (dup_animated if any(b.uuid in animated for b in bones) else dup_other).append(f"{name} x{len(bones)}")
        if dup_animated:
            self.add("error", "duplicate-bone-animated",
                     f"{len(dup_animated)} animated bone names are used more than once; the model fails to load [source]",
                     dup_animated)
        if dup_other:
            self.add("error", "duplicate-bone", f"{len(dup_other)} bone names are used more than once; siblings "
                     "overwrite each other and cousins fail at spawn [source]", dup_other)

    def visibility(self):
        hidden_bones = [b.path for b in self.model.bones if not b.visible or not b.export]
        hidden_cubes = [c.name for c in self.model.cubes if not c.visible]
        if hidden_bones:
            self.add("warn", "hidden-bone", f"{len(hidden_bones)} bones are hidden or not exported in Blockbench", hidden_bones)
        if hidden_cubes:
            self.add("warn", "hidden-cube", f"{len(hidden_cubes)} cubes are hidden in Blockbench", hidden_cubes)

    # ---- textures and faces ---------------------------------------------

    def textures(self):
        for t in self.model.textures:
            if t.png is None:
                self.add("error", "texture-not-embedded", f"texture {t.name} has no embedded image", [t.name])
                continue
            img = t.image()
            if img.size != (t.width, t.height):
                self.add("warn", "texture-size", f"{t.name} is {img.size[0]}x{img.size[1]}, file says {t.width}x{t.height}")
            alpha = {a: n for a, n in enumerate(img.getchannel("A").histogram()) if n}
            faint = sum(n for a, n in alpha.items() if 0 < a <= FAINT_ALPHA)
            partial = sum(n for a, n in alpha.items() if FAINT_ALPHA < a < 255)
            if faint:
                levels = sorted(a for a in alpha if 0 < a <= FAINT_ALPHA)
                self.add("warn", "faint-pixels",
                         f"{t.name}: {faint} pixels with alpha {levels} won't be drawn (alpha <= {FAINT_ALPHA}, MC-270998); "
                         "delete them or make them solid", [t.name])
            if partial:
                self.add("info", "partial-alpha", f"{t.name}: {partial} pixels are semi-transparent", [t.name])
            glowing = is_glowing_texture(t)
            if t.render_mode != "default" and not glowing:
                self.add("error", "texture-render-mode-ignored",
                         f"{t.name}: render_mode {t.render_mode!r} is ignored by BetterModel 3.8.0, so it won't glow "
                         "[source]; only a name ending in _e works. `build` renames it", [t.name])
            if glowing:
                self.add("info", "texture-emissive", f"{t.name} renders fullbright (_e name)", [t.name])
            stem = t.name.lower().rsplit(".", 1)[0]
            if stem.startswith("-") or stem.startswith("global_"):
                self.add("warn", "texture-name-prefix", f"{t.name}: '-' isn't exported, 'global_' is shared between models")
            elif not PACK_NAME.match(stem):
                self.add("warn", "texture-name-chars", f"{t.name} has characters BetterModel replaces with a hash")

    def animated_textures(self):
        for t in self.model.textures:
            if not t.animated:
                if t.width and t.height > t.width and t.height % t.width == 0:
                    self.add("info", "texture-tall-still", f"{t.name} is {t.width}x{t.height} but its UV size covers all "
                             "of it, so it doesn't animate. Set its UV size to one frame if it should", [t.name])
                continue
            whole = t.height % t.width == 0
            if t.uv_width != t.uv_height or not whole:
                why = (f"{t.height} isn't a multiple of {t.width}" if not whole
                       else f"a frame is {t.uv_width}x{t.uv_height} in UV")
                self.add("error", "animated-texture-size", f"{t.name}: {why}, and Minecraft cuts animated textures into "
                         "square frames as wide as the image", [t.name])
            if t.frame_time < 1:
                self.add("error", "animated-texture-time", f"{t.name} has no frame_time; set it to 1 tick or more", [t.name])
            self.add("info", "texture-animated", f"{t.name}: {t.frames:g} frames of {t.frame_time} ticks"
                     + (", blended" if t.frame_interpolate else "")
                     + f", {t.frames * t.frame_time / paths_cmd.TICKS_PER_SECOND:g} s a loop", [t.name])

    def faces(self):
        n_tex = len(self.model.textures)
        outside, bad_index, untextured = [], [], 0
        for c in self.model.cubes:
            for name, f in c.faces.items():
                if f.texture is None:
                    untextured += 1
                    continue
                if not isinstance(f.texture, int) or not 0 <= f.texture < n_tex:
                    bad_index.append(f"{c.name}.{name}")
                    continue
                t = self.model.textures[f.texture]
                u = (f.uv[0], f.uv[2])
                v = (f.uv[1], f.uv[3])
                if min(u) < 0 or min(v) < 0 or max(u) > t.uv_width or max(v) > t.uv_height:
                    outside.append(f"{c.name}.{name} {f.uv}")
        if bad_index:
            self.add("error", "face-texture-missing", f"{len(bad_index)} faces point at a texture that doesn't exist", bad_index)
        if outside:
            self.add("error", "uv-outside", f"{len(outside)} faces have UVs outside their texture and will be dropped [source]",
                     outside)
        if untextured:
            self.add("info", "face-untextured", f"{untextured} faces have no texture and are skipped")

    def cards(self):
        one_sided, cards = [], 0
        for c in self.model.cubes:
            size = c.size
            for axis in range(3):
                if size[axis] != 0 or c.inflate:
                    continue
                cards += 1
                a, b = AXIS_FACES[axis]
                ta = c.faces.get(a) and c.faces[a].texture is not None
                tb = c.faces.get(b) and c.faces[b].texture is not None
                if bool(ta) != bool(tb):
                    one_sided.append(f"{c.name} ({a if ta else b} only)")
        if cards:
            self.add("info", "cards", f"{cards} zero-thickness cards")
        if one_sided:
            self.add("warn", "card-one-sided", f"{len(one_sided)} cards are textured on one side and vanish from behind",
                     one_sided)

    # ---- geometry --------------------------------------------------------

    def rotations(self):
        multi = [c.name for c in self.model.cubes if sum(1 for r in c.rotation if r) > 1]
        odd = [c.name for c in self.model.cubes
               if any(r and abs(r / 22.5 - round(r / 22.5)) > 1e-6 for r in c.rotation)]
        rest = [b.path for b in self.model.bones if any(b.rotation)]
        if multi:
            self.add("info", "rotation-multi-axis", f"{len(multi)} cubes rotate on more than one axis "
                     "(row 1: BetterModel splits these [source]; prove on the worst one)", multi)
        if odd:
            self.add("info", "rotation-free-angle", f"{len(odd)} cubes use angles that aren't multiples of 22.5", odd)
        if rest:
            self.add("info", "bone-rest-rotation", f"{len(rest)} bones have a rest rotation (row 3)", rest)

    def sizes(self):
        span = ELEMENT_MAX - ELEMENT_MIN
        big = []
        for bone in self.model.bones:
            if not bone.cubes:
                continue
            lo = [min(min(c.from_[i], c.to[i]) - c.inflate for c in bone.cubes) for i in range(3)]
            hi = [max(max(c.from_[i], c.to[i]) + c.inflate for c in bone.cubes) for i in range(3)]
            widest = max(h - l for l, h in zip(lo, hi))
            if widest > span:
                big.append((widest, bone.path))
        if big:
            big.sort(reverse=True)
            self.add("info", "bone-oversize",
                     f"{len(big)} bones are wider than {span:g} units and get shrunk then scaled up [source]; "
                     f"widest {big[0][0]:g} ({big[0][1]}). `pack` checks the generated elements",
                     [f"{p} {w:g}" for w, p in big])

    # ---- animation -------------------------------------------------------

    def animations(self):
        names = [a.name for a in self.model.animations]
        for name, n in Counter(names).items():
            if n > 1:
                self.add("error", "animation-duplicate", f"animation {name!r} appears {n} times")
        auto = [n for n in AUTO_START if n in names]
        if auto:
            self.add("info", "animation-auto-start", f"{auto} start by themselves on entity models [source]; "
                     "don't also start them by hand")
        if "damage" in names:
            # BetterModel 3.8.0 plays it on every hit, over whatever is playing, and damageAnimation(false)
            # doesn't stop it (modules/mobs/research/BetterModel 3.8.0 Animation Layering and Tints.md).
            self.add("warn", "animation-damage", "'damage' plays by itself on every hit and cuts attacks short; "
                     "rename it and set it as reactions.hurt.animation in mob.yml")
        for a in self.model.animations:
            if a.length <= 0:
                self.add("error", "animation-length", f"{a.name} has length {a.length}")
            late = [an.name for an in a.animators for k in an.keyframes if k.time > a.length + 1e-6]
            if late:
                self.add("warn", "key-after-end", f"{a.name}: {len(late)} keys fall after its {a.length}s end", late)
            effect_keys = [k for an in a.animators if an.type != "bone" for k in an.keyframes]
            if any(k.channel == "sound" for k in effect_keys):
                self.add("info", "sound-keys", f"{a.name} has sound keys; BetterModel doesn't play them, "
                         "so mobtool draft copies them into mob.yml")
            if any(k.channel != "sound" for k in effect_keys):
                self.add("warn", "effect-keys", f"{a.name} has particle/timeline keys; cues belong in mob.yml (row 17)")
            unbakeable = sorted({paths_cmd.why_not(b, a) for b in self.model.bones} - {None})
            if unbakeable:
                self.add("info", "bone-path-curves", f"{a.name}: mobtool sync can't bake these bones' paths, so a "
                         "sound or particle on them uses BetterModel's position (meters off in a fast swing)",
                         unbakeable)
            unknown = [an.name or an.uuid for an in a.animators
                       if an.type == "bone" and an.keyframes and self.model.bone(an.uuid) is None]
            if unknown:
                self.add("error", "animator-unknown-bone", f"{a.name}: keys for bones that don't exist", unknown)
            odd = [an.name for an in a.animators if an.rotation_global or an.quaternion_interpolation]
            if odd:
                self.add("warn", "animator-mode", f"{a.name}: global rotation or quaternion interpolation is on", odd)
            molang = [an.name for an in a.animators for k in an.keyframes
                      if any(isinstance(v, str) for p in k.values for v in p)]
            if molang:
                self.add("warn", "molang", f"{a.name}: {len(molang)} keys use molang expressions", molang)
            interp = Counter(k.interpolation for an in a.animators for k in an.keyframes)
            unusual = {i: n for i, n in interp.items() if i not in ("linear", "step")}
            if unusual:
                self.add("info", "interpolation", f"{a.name}: {unusual} keys (mobtool samples these as linear)")
        loops = [f"{a.name} ({a.loop})" for a in self.model.animations if a.loop != "once"]
        if loops:
            self.add("info", "loop-mode", "loop modes in the file; mob.yml overrides them (row 15)", loops)

    def flip_books(self):
        """Step keys on scale (row 14). BetterModel rounds key times to the nearest tick [source],
        so a frame is lost when its start and end round to the same tick, and frames that last
        less than a tick get stretched or shortened to a whole tick."""
        lost, retimed = [], []
        for a in self.model.animations:
            for an in a.animators:
                keys = an.channel("scale")
                bone = self.model.bone(an.uuid)
                label = bone.path if bone else an.name
                for k, nxt in zip(keys, keys[1:]):
                    if k.interpolation != "step" or nxt.time <= k.time:
                        continue
                    visible = any(v != 0 for v in (k.values[0] if k.values else []) if not isinstance(v, str))
                    if not visible:
                        continue
                    ticks = curves.round_tick(nxt.time) - curves.round_tick(k.time)
                    where = f"{a.name} {label} @ {k.time:g}s, {(nxt.time - k.time) * 1000:.0f} ms -> {ticks * 50} ms"
                    if ticks == 0:
                        lost.append(where)
                    elif abs(ticks * curves.TICK - (nxt.time - k.time)) > 1e-6:
                        retimed.append(where)
        if lost:
            self.add("error", "flipbook-frame-lost",
                     f"{len(lost)} flip-book frames round to zero ticks and never show [source]", lost)
        if retimed:
            self.add("info", "flipbook-frame-retimed",
                     f"{len(retimed)} flip-book frames change length when key times round to ticks", retimed)

    def tick_rounding(self):
        """Key times round to the nearest tick [source]; keys that land on the same tick collapse."""
        merged, lengths = 0, []
        for a in self.model.animations:
            if abs(curves.round_tick(a.length) * curves.TICK - a.length) > 1e-6:
                lengths.append(f"{a.name} {a.length:g}s -> {curves.round_tick(a.length) * curves.TICK:g}s")
            for an in a.animators:
                for ch in ("rotation", "position", "scale"):
                    ticks = [curves.round_tick(k.time) for k in an.channel(ch)]
                    merged += len(ticks) - len(set(ticks))
        if lengths:
            self.add("info", "length-rounded", "animation lengths round to whole ticks [source]", lengths)
        if merged:
            self.add("info", "keys-share-tick", f"{merged} keys land on the same tick as another key and collapse "
                     "(expected at 50 fps; the client blends between ticks)")

    def spins(self):
        """Row 12: the client blends each tick the short way, so >180 degrees per tick turns backwards."""
        worst, too_fast = (0.0, ""), []
        for a in self.model.animations:
            for an in a.animators:
                rot = an.channel("rotation")
                if not rot:
                    continue
                delta, at = curves.max_tick_delta(rot, a.length)
                bone = self.model.bone(an.uuid)
                label = f"{a.name} {bone.path if bone else an.name} @ {at:.2f}s: {delta:.1f}"
                if delta > worst[0]:
                    worst = (delta, label)
                if delta > MAX_SAFE_TURN:
                    too_fast.append(label)
        if too_fast:
            self.add("warn", "spin-too-fast", f"{len(too_fast)} bones turn more than {MAX_SAFE_TURN:g} degrees in one "
                     "tick; BetterModel says it inserts keys for these [source]. Prove they don't spin backwards",
                     too_fast)
        if worst[0]:
            self.add("info", "spin-fastest", f"fastest turn per tick: {worst[1]} degrees")
        biggest = max(((curves.max_abs(an.channel("rotation")), a.name)
                       for a in self.model.animations for an in a.animators), default=(0.0, ""))
        if biggest[0] > 360:
            self.add("info", "rotation-unwrapped", f"rotations reach {biggest[0]:g} degrees ({biggest[1]}); "
                     "never wrap them (row 12)")

    def keys(self):
        total = redundant = 0
        for a in self.model.animations:
            for an in a.animators:
                for ch in ("rotation", "position", "scale"):
                    keys = an.channel(ch)
                    total += len(keys)
                    redundant += curves.redundant_keys(keys)
        if total:
            self.add("info", "keys-redundant",
                     f"{redundant} of {total} keys lie exactly on a straight line between neighbours and can go "
                     f"({redundant / total:.0%}); `build` thins further within tolerance")

    def budget_check(self):
        n = len(self.model.bones)
        if self.budget is not None and n > self.budget:
            self.add("warn", "over-budget", f"{n} bones, budget {self.budget}")


def lint(model: Model, budget: int | None = None, required=(), grounded=False, front_bone=None) -> dict:
    checks = Lint(model, budget)
    for name in sorted(set(required) - {a.name for a in model.animations}):
        checks.add("error", "requested-animation", f"Missing requested animation {name}")
    if grounded:
        from .inspect_cmd import _bounds
        bounds = _bounds([c for c in model.cubes if c.visible and c.type == "cube"])
        if bounds:
            low, high = bounds
            if abs(low[1]) > 0.5:
                checks.add("warn", "ground-offset", f"Unrotated rest geometry starts at Y={low[1]:.2f} px")
            if any(low[i] > 0 or high[i] < 0 for i in (0, 2)):
                checks.add("warn", "origin-outside", "Origin outside the unrotated footprint")
    if front_bone:
        bone = next((b for b in model.bones if b.name == front_bone), None)
        if not bone or bone.origin[2] >= 0:
            checks.add("warn", "forward-axis", f"Expected {front_bone} pivot in front of the origin (-Z)")
    findings = checks.run()
    counts = Counter(f.level for f in findings)
    return {
        "file": model.path.name,
        "bones": len(model.bones),
        "errors": counts["error"],
        "warnings": counts["warn"],
        "infos": counts["info"],
        "findings": [asdict(f) for f in findings],
    }


def summary(report: dict) -> list[str]:
    lines = [f"{report['file']}: {report['errors']} errors, {report['warnings']} warnings, {report['infos']} info"]
    for f in report["findings"]:
        lines.append(f"  {f['level']:<5} {f['code']:<28} {f['message']}")
    return lines
