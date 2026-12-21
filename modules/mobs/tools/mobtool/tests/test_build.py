"""Unit tests for mobtool build, draft and pack. Run: python -m unittest discover -s tests (from modules/mobs/tools/mobtool)."""
from __future__ import annotations

import base64
import copy
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from PIL import Image  # noqa: E402

from mobtool import build_cmd, curves, deploy_cmd, draft_cmd, paths_cmd  # noqa: E402
from mobtool.model import load  # noqa: E402
from mobtool.build_cmd import Tree, _keyframe  # noqa: E402
from test_mobtool import cube, key, model, png  # noqa: E402


def channel(raw: dict, bone: str, name: str, animation: int = 0) -> list[dict]:
    animator = raw["animations"][animation]["animators"].get(bone) or {}
    return sorted((k for k in animator.get("keyframes") or [] if k["channel"] == name), key=lambda k: k["time"])


def values(keys: list[dict]) -> list[tuple]:
    return [(k["time"], k["interpolation"], tuple(float(k["data_points"][0][a]) for a in "xyz")) for k in keys]


def animated(keys: list[dict], length: float = 1.0) -> dict:
    return model(animations=[{"name": "idle", "loop": "loop", "length": length, "snapping": 50,
                              "animators": {"g2": {"name": "arm", "type": "bone", "keyframes": keys}}}])


class ThinTests(unittest.TestCase):
    def test_rotation_past_360_is_never_wrapped(self):
        keys = [key("rotation", t / 10, (0, 0, 72 * t)) for t in range(11)]  # 0 .. 720 degrees, a straight line
        out, _ = build_cmd.build_model(animated(keys), "m", {})
        kept = channel(out, "g2", "rotation")
        self.assertEqual(values(kept), [(0.0, "linear", (0, 0, 0)), (1.0, "linear", (0, 0, 720))])

    def test_step_keys_are_untouched(self):
        keys = [key("scale", 0.0, (1, 1, 1), "step"), key("scale", 0.3, (1, 1, 1), "step"),
                key("scale", 0.5, (0, 0, 0), "step"), key("scale", 0.8, (1, 1, 1), "step")]
        out, _ = build_cmd.build_model(animated(keys), "m", {})
        self.assertEqual(values(channel(out, "g2", "scale")), values(keys))

    def test_error_stays_within_tolerance(self):
        # A wobbly curve keyed every 20 ms, like a 50 fps export.
        keys = [key("rotation", round(i * 0.02, 2), (0, 0, 40 * ((i * 7919) % 13) / 13 + i)) for i in range(51)]
        raw = animated(keys)
        out, report = build_cmd.build_model(raw, "m", {})
        original = [_keyframe(k) for k in keys]
        thinned = [_keyframe(k) for k in channel(out, "g2", "rotation")]
        self.assertLess(len(thinned), len(original))
        for t in sorted({k.time for k in original} | set(curves.tick_times(1.0))):
            error = max(abs(a - b) for a, b in zip(curves.sample(thinned, t), curves.sample(original, t)))
            self.assertLessEqual(error, build_cmd.TOLERANCE["rotation"] + 1e-9, t)
        self.assertLessEqual(report["thinned"]["largest_error"]["rotation"], build_cmd.TOLERANCE["rotation"])

    def test_bend_is_kept(self):
        keys = [key("position", 0.0, (0, 0, 0)), key("position", 0.5, (0, 8, 0)), key("position", 1.0, (0, 0, 0))]
        out, _ = build_cmd.build_model(animated(keys), "m", {})
        self.assertEqual(len(channel(out, "g2", "position")), 3)

    def test_molang_keys_are_kept(self):
        keys = [key("rotation", 0.0, (0, 0, 0)), key("rotation", 0.5, ("math.sin(q.anim_time*90)", 0, 0)),
                key("rotation", 1.0, (0, 0, 0))]
        out, _ = build_cmd.build_model(animated(keys), "m", {})
        self.assertEqual(len(channel(out, "g2", "rotation")), 3)


class BuildTests(unittest.TestCase):
    def test_same_output_twice_and_input_untouched(self):
        raw = animated([key("rotation", t / 20, (0, 0, t * 3)) for t in range(21)])
        before = copy.deepcopy(raw)
        first, _ = build_cmd.build_model(raw, "m", {"drop_hidden": True})
        second, _ = build_cmd.build_model(raw, "m", {"drop_hidden": True})
        self.assertEqual(build_cmd.dump(first), build_cmd.dump(second))
        self.assertEqual(raw, before)

    def split_model(self) -> dict:
        """Two effects in one file: each animation hides the other's bone."""
        return model(
            elements=[cube("c1", "a", [0, 0, 0], [4, 4, 4]), cube("c2", "b", [0, 0, 0], [4, 4, 4])],
            groups=[{"uuid": "ga", "name": "slam", "origin": [0, 0, 0], "rotation": [0, 0, 0]},
                    {"uuid": "gb", "name": "wave", "origin": [0, 0, 0], "rotation": [0, 0, 0]}],
            outliner=[{"uuid": "ga", "children": ["c1"]}, {"uuid": "gb", "children": ["c2"]}],
            animations=[
                {"name": "slam", "loop": "once", "length": 1.0, "animators": {
                    "gb": {"name": "wave", "keyframes": [key("scale", 0, (0, 0, 0), "step")]}}},
                {"name": "wave", "loop": "once", "length": 1.0, "animators": {
                    "ga": {"name": "slam", "keyframes": [key("scale", 0, (0, 0, 0), "step")]}}},
            ])

    def test_split_keeps_one_animation_and_drops_bones_never_drawn(self):
        out, report = build_cmd.build_model(self.split_model(), "fx_slam", {"drop_hidden": True}, animation="slam")
        self.assertEqual([a["name"] for a in out["animations"]], ["slam"])
        self.assertEqual([g["name"] for g in out["groups"]], ["slam"])
        self.assertEqual([e["uuid"] for e in out["elements"]], ["c1"])
        self.assertEqual(report["dropped_hidden"], ["wave"])
        self.assertEqual(out["name"], "fx_slam")

    def test_flat_card_is_not_hidden(self):
        raw = self.split_model()
        raw["animations"][0]["animators"]["gb"]["keyframes"] = [key("scale", 0, (1, 0, 1), "step")]
        out, _ = build_cmd.build_model(raw, "fx_slam", {"drop_hidden": True}, animation="slam")
        self.assertEqual(len(out["groups"]), 2)

    def test_identical_siblings_merge_and_others_do_not(self):
        spin = [key("rotation", 0, (0, 0, 0)), key("rotation", 1, (0, 90, 0))]
        raw = model(
            elements=[cube(f"c{i}", f"c{i}", [0, 0, 0], [1, 1, 1]) for i in range(4)],
            groups=[{"uuid": "a", "name": "rivet_1", "origin": [0, 0, 0], "rotation": [0, 0, 0]},
                    {"uuid": "b", "name": "rivet_2", "origin": [0, 0, 0], "rotation": [0, 0, 0]},
                    {"uuid": "c", "name": "rivet_3", "origin": [4, 0, 0], "rotation": [0, 0, 0]},
                    {"uuid": "d", "name": "h_head", "origin": [0, 0, 0], "rotation": [0, 0, 0]}],
            outliner=[{"uuid": u, "children": [f"c{i}"]} for i, u in enumerate("abcd")],
            animations=[{"name": "idle", "loop": "loop", "length": 1, "animators": {
                u: {"name": u, "keyframes": copy.deepcopy(spin)} for u in "abcd"}}])
        out, report = build_cmd.build_model(raw, "m", {})
        self.assertEqual(report["merged"], [["rivet_1", "rivet_2"]])  # rivet_3 pivots elsewhere, h_head is tagged
        tree = Tree(out)
        self.assertEqual(sorted(tree.cubes("a")), ["c0", "c1"])
        self.assertEqual(report["after"]["bones_with_cubes"], 3)

    def test_static_child_folds_into_parent(self):
        raw = model()
        raw["animations"][0]["animators"] = {"g1": {"name": "root", "keyframes": [
            key("rotation", 0, (0, 0, 0)), key("rotation", 1, (0, 0, 45))]}}
        out, report = build_cmd.build_model(raw, "m", {})
        self.assertEqual(report["folded"], ["arm"])
        self.assertEqual(sorted(Tree(out).cubes("g1")), ["c1", "c2"])

    def test_lost_flip_book_frame_gets_its_own_tick(self):
        frames = {
            "f1": [key("scale", 0, (1, 1, 1), "step"), key("scale", 0.06, (0, 0, 0), "step")],
            "f2": [key("scale", 0, (0, 0, 0), "step"), key("scale", 0.06, (1, 1, 1), "step"),
                   key("scale", 0.07, (0, 0, 0), "step")],  # 10 ms: rounds to the same tick
            "f3": [key("scale", 0, (0, 0, 0), "step"), key("scale", 0.07, (1, 1, 1), "step")],
        }
        raw = model(
            elements=[cube(f"c{n}", n, [0, 0, 0], [1, 1, 1]) for n in frames],
            groups=[{"uuid": n, "name": f"pool_{n}", "origin": [0, 0, 0], "rotation": [0, 0, 0]} for n in frames],
            outliner=[{"uuid": n, "children": [f"c{n}"]} for n in frames],
            animations=[{"name": "fx", "loop": "once", "length": 0.5, "animators": {
                n: {"name": f"pool_{n}", "keyframes": k} for n, k in frames.items()}}])
        out, report = build_cmd.build_model(raw, "m", {})
        self.assertEqual(report["retimed"][0]["flip_book"], "pool")
        ticks = {n: [curves.round_tick(k["time"]) for k in channel(out, n, "scale")] for n in frames}
        self.assertEqual(ticks, {"f1": [0, 1], "f2": [0, 1, 2], "f3": [0, 2]})

    def test_fast_flip_book_keeps_its_timing_when_resampled(self):
        # five 20 ms frames, as authored at 50 fps: ticks fall at 0, 50 and 100 ms
        frames = {f"f{n}": [key("scale", 0, (0, 0, 0), "step"), key("scale", 0.02 * (n - 1), (1, 1, 1), "step"),
                            key("scale", 0.02 * n, (0, 0, 0), "step")] for n in range(1, 6)}
        frames["f1"] = frames["f1"][1:]
        raw = model(
            elements=[cube(f"c{n}", n, [0, 0, 0], [1, 1, 1]) for n in frames],
            groups=[{"uuid": n, "name": f"streak_{n}", "origin": [0, 0, 0], "rotation": [0, 0, 0]} for n in frames],
            outliner=[{"uuid": n, "children": [f"c{n}"]} for n in frames],
            animations=[{"name": "fx", "loop": "once", "length": 0.1, "animators": {
                n: {"name": f"streak_{n}", "keyframes": k} for n, k in frames.items()}}])
        out, report = build_cmd.build_model(raw, "m", {"flip_books": "resample", "drop_hidden": True})
        self.assertEqual(report["retimed"], [])
        self.assertEqual(report["resampled"][0]["lost"], 3)  # f2, f4 and f5 are on only between ticks
        self.assertEqual(sorted(Tree(out).bones()), ["f1", "f3"])
        shown = {n: [(curves.round_tick(k["time"]), float(k["data_points"][0]["x"])) for k in channel(out, n, "scale")]
                 for n in ("f1", "f3")}
        self.assertEqual(shown, {"f1": [(0, 1.0), (1, 0.0)], "f3": [(0, 0.0), (1, 1.0), (2, 0.0)]})

    def test_duplicate_names_are_renamed(self):
        raw = model()
        raw["groups"][1]["name"] = "ROOT"
        out, report = build_cmd.build_model(raw, "m", {})
        self.assertEqual(report["renamed"], ["ROOT -> ROOT_2"])
        self.assertEqual(out["animations"][0]["animators"]["g2"]["name"], "ROOT_2")

    def test_emissive_texture_renamed_and_faint_pixels_cleared(self):
        raw = model()
        raw["textures"][0].update(name="glow.png", render_mode="emissive", source=png([8, 8, 26, 255]))
        out, report = build_cmd.build_model(raw, "m", {}, textures={"rename_emissive": True, "faint_pixels": "delete"})
        self.assertEqual(out["textures"][0]["name"], "glow_e.png")
        payload = out["textures"][0]["source"].partition(",")[2]
        image = Image.open(io.BytesIO(base64.b64decode(payload))).convert("RGBA")
        self.assertEqual([image.getpixel((i, 0))[3] for i in range(4)], [0, 0, 26, 255])
        self.assertEqual(len(report["textures"]), 2)

    def test_faint_pixels_made_opaque_keep_their_colour(self):
        raw = model()
        raw["textures"][0].update(name="glow.png", render_mode="emissive", source=png([8, 0, 255]))
        out, report = build_cmd.build_model(raw, "m", {}, textures={"faint_pixels": "opaque"})
        payload = out["textures"][0]["source"].partition(",")[2]
        image = Image.open(io.BytesIO(base64.b64decode(payload))).convert("RGBA")
        self.assertEqual(image.getpixel((0, 0)), (255, 200, 0, 255))
        self.assertEqual(image.getpixel((1, 0))[3], 0)
        self.assertIn("made opaque 1 pixels", report["textures"][0])


class HitboxBuildTests(unittest.TestCase):
    def two_cubes(self) -> dict:
        return animated([key("rotation", 0.0, (0, 0, 0)), key("rotation", 1.0, (0, 0, 9))]) | {
            "elements": [cube("c1", "left", [0, 0, 0], [16, 8, 8]), cube("c2", "right", [16, 0, 0], [32, 16, 8])]}

    def test_box_covers_every_cube_of_the_bone(self):
        raw = self.two_cubes()
        raw["outliner"] = [{"uuid": "g1", "children": [{"uuid": "g2", "children": ["c1", "c2"]}]}]
        out, report = build_cmd.build_model(raw, "m", {"hitboxes": ["arm"]})
        fit = next(e for e in out["elements"] if e["name"] == "hitbox_fit")
        self.assertEqual((fit["from"], fit["to"]), ([0, 0, 0], [32, 16, 8]))
        self.assertTrue(all(f["texture"] is None for f in fit["faces"].values()))
        self.assertEqual(Tree(out).name("g2"), "b_arm")
        self.assertEqual(out["animations"][0]["animators"]["g2"]["name"], "b_arm")
        self.assertIn("2.00 x 1.00 x 0.50", report["hitboxes"][0])

    def test_box_is_sized_as_the_bone_stands_at_rest(self):
        raw = self.two_cubes()
        raw["groups"][1]["rotation"] = [0, 0, 90]
        raw["outliner"] = [{"uuid": "g1", "children": [{"uuid": "g2", "children": ["c1", "c2"]}]}]
        _, report = build_cmd.build_model(raw, "m", {"hitboxes": ["arm"]})
        self.assertIn("1.00 x 2.00 x 0.50", report["hitboxes"][0])

    def test_unknown_or_empty_hitbox_bone_is_refused(self):
        with self.assertRaisesRegex(ValueError, "no bone called tail"):
            build_cmd.build_model(model(), "m", {"hitboxes": ["tail"]})

    def test_kept_bone_is_not_folded(self):
        raw = model(animations=[])
        self.assertEqual(build_cmd.build_model(raw, "m", {})[1]["folded"], ["arm"])
        self.assertEqual(build_cmd.build_model(raw, "m", {"keep": ["arm"]})[1]["folded"], [])
        with self.assertRaisesRegex(ValueError, "blade"):
            build_cmd.build_model(raw, "m", {"keep": ["blade"]})


class PackAndDraftTests(unittest.TestCase):
    def setUp(self):
        self._dir = tempfile.TemporaryDirectory()
        self.addCleanup(self._dir.cleanup)
        self.root = Path(self._dir.name)

    def test_pack_flags_elements_out_of_bounds(self):
        models = self.root / "assets" / "bettermodel" / "models" / "item"
        models.mkdir(parents=True)
        (models / "ok.json").write_text(json.dumps({"elements": [{"from": [-16, 0, 0], "to": [32, 1, 1]}]}))
        (models / "bad.json").write_text(json.dumps({"elements": [{"from": [0, 0, 0], "to": [33, 1, 1]}]}))
        bad = deploy_cmd.out_of_bounds(self.root)
        self.assertEqual(len(bad), 1)
        self.assertIn("bad.json", bad[0])

    def test_cue_table_is_parsed_and_unknowns_stay_todo(self):
        text = ("| Effect model | Animation | Start it when | Spawn at (forward, right, up) | Length | Attach |\n"
                "|---|---|---|---|---|---|\n"
                "| `fx_a` | `boom` | `swing` at **1.5 s** | 2, 0, 0 | 1.00 s | fixed in the world |\n"
                "| `fx_a` | `spark` | whenever it hits | at the target | 0.50 s | somewhere |\n")
        rows = draft_cmd.parse_cues(text)
        self.assertEqual([r["animation"] for r in rows], ["boom", "spark"])
        self.assertEqual(draft_cmd.CUE_START.search(rows[0]["start"]).groups(), ("swing", "1.5"))
        self.assertIsNone(draft_cmd.CUE_START.search(rows[1]["start"]))

    def test_draft_without_cues_or_attack_animations(self):
        """The milestone 7 hound: idle and walk only, no cue file."""
        mob = self.root / "content" / "mobs" / "hound"
        (mob / "models").mkdir(parents=True)
        (self.root / "assets").mkdir()
        (mob / "build.json").write_text(json.dumps({"source": "assets", "models": {"hound": {}}}))
        walking = model(animations=[{"name": n, "loop": "loop", "length": 1.0, "snapping": 20, "animators": {}}
                                    for n in ("idle", "walk")])
        (mob / "models" / "hound.bbmodel").write_text(json.dumps(walking))

        result = draft_cmd.draft("hound", self.root)
        text = (mob / "mob.yml").read_text(encoding="utf-8")

        self.assertIn("(no cue file)", text.splitlines()[0])
        self.assertIn("schema-version: 1", text)
        for line in ("effects: {}", "phases: []", "# no death animation"):
            self.assertIn(line, text)
        self.assertIn("attacks: {}   # TODO", text)
        self.assertIn("attacks: the model has no attack animation", result["todo"])
        self.assertIn("mobtool stride", text)

    def test_draft_knows_a_projectile_and_a_flinch(self):
        """The Hollow Astronomer: draft called its bolt a phase and its hurt animation an attack."""
        mob = self.root / "content" / "mobs" / "caster"
        (mob / "models").mkdir(parents=True)
        (self.root / "assets").mkdir()
        (mob / "build.json").write_text(json.dumps({"source": "assets", "models": {"caster": {}, "caster_bolt": {}}}))
        clip = lambda name, loop="once": {"name": name, "loop": loop, "length": 1.0, "snapping": 20, "animators": {}}
        body = model(animations=[clip("idle", "loop"), clip("cast"), clip("hurt"), clip("stagger")])
        (mob / "models" / "caster.bbmodel").write_text(json.dumps(body))
        (mob / "models" / "caster_bolt.bbmodel").write_text(json.dumps(model(animations=[clip("fly", "loop")])))

        result = draft_cmd.draft("caster", self.root)
        text = (mob / "mob.yml").read_text(encoding="utf-8")

        self.assertEqual(result["bosses"], ["caster"])
        self.assertIn("phases: []", text)
        self.assertIn("  bolt:\n    model: caster_bolt\n    animation: fly\n    speed: TODO", text)
        self.assertIn("  hurt: { animation: hurt }", text)
        self.assertIn("  poise: { animation: stagger, damage: TODO", text)
        attacks = text[text.index("attacks:"):]
        self.assertIn("animation: cast ", attacks)
        self.assertNotIn("hurt", attacks)
        self.assertNotIn("stagger", attacks)

    def test_draft_keeps_phase_bodies_that_both_stand_idle(self):
        mob = self.root / "content" / "mobs" / "king"
        (mob / "models").mkdir(parents=True)
        (self.root / "assets").mkdir()
        (mob / "build.json").write_text(json.dumps({"source": "assets", "models": {"king": {}, "king_two": {}}}))
        for name in ("king", "king_two"):
            (mob / "models" / f"{name}.bbmodel").write_text(json.dumps(model(
                animations=[{"name": "idle", "loop": "loop", "length": 1.0, "snapping": 20, "animators": {}}])))
        result = draft_cmd.draft("king", self.root)
        self.assertEqual(result["bosses"], ["king", "king_two"])
        self.assertNotIn("projectiles:", (mob / "mob.yml").read_text(encoding="utf-8"))

    def _sound_mob(self, mob="hound", files=("step_1.wav", "step_2.wav", "howl.ogg"), yml=""):
        source = self.root / "assets" / "mobs" / mob
        (source / "sounds").mkdir(parents=True)
        for name in files:
            (source / "sounds" / name).write_bytes(b"audio")
        (self.root / "content" / "mobs" / mob).mkdir(parents=True)
        (self.root / "content" / "mobs" / mob / "build.json").write_text(json.dumps({"source": f"assets/mobs/{mob}", "models": {}}))
        (self.root / "content" / "mobs" / mob / "mob.yml").write_text(yml, encoding="utf-8")

    def test_pack_sounds_become_events_with_variants_and_subtitles(self):
        self._sound_mob(yml="sounds:\n  walk:\n    - { at: 0.4, sound: infinityengine:hound.step }\n")
        calls = []

        def fake_ffmpeg(args, **kwargs):
            calls.append(args)
            Path(args[-1]).write_bytes(b"OggS")
            return type("Run", (), {"returncode": 0, "stderr": ""})()

        target = self.root / "pack"
        original = deploy_cmd.subprocess.run
        deploy_cmd.subprocess.run = fake_ffmpeg
        try:
            result = deploy_cmd.pack_sounds(self.root, target, ffmpeg="ffmpeg")
        finally:
            deploy_cmd.subprocess.run = original

        self.assertEqual(result["sounds"], ["hound.howl", "hound.step"])
        self.assertEqual(result["missing_sounds"], [])
        self.assertTrue(all("-ac" in c and c[c.index("-ac") + 1] == "1" for c in calls), "every file is made mono")
        events = json.loads((target / "assets/infinityengine/sounds.json").read_text())
        self.assertEqual(events["hound.step"]["sounds"],
                         [{"name": "infinityengine:hound/step_1"}, {"name": "infinityengine:hound/step_2"}])
        self.assertEqual(events["hound.step"]["subtitle"], "subtitles.infinityengine.hound.step")
        lang = json.loads((target / "assets/infinityengine/lang/en_us.json").read_text())
        self.assertEqual(lang["subtitles.infinityengine.hound.step"], "Hound step")
        self.assertTrue((target / "assets/infinityengine/sounds/hound/step_2.ogg").is_file())

    def test_pack_reports_mob_yml_keys_it_has_no_sound_for(self):
        self._sound_mob(files=("Bad Name.ogg",),
                        yml="attacks:\n  bite:\n    timeline:\n      - { at: 1, sound: infinityengine:hound.snap }   # infinityengine:hound.ignored\n")
        result = deploy_cmd.pack_sounds(self.root, self.root / "pack", ffmpeg=None)
        self.assertEqual(result["missing_sounds"], ["content/mobs/hound/mob.yml:4: infinityengine:hound.snap"])
        self.assertEqual(len(result["sound_problems"]), 1)
        self.assertIn("rename it", result["sound_problems"][0])

    def test_draft_copies_blockbench_sound_keys(self):
        mob = self.root / "content" / "mobs" / "hound"
        (mob / "models").mkdir(parents=True)
        (self.root / "assets").mkdir()
        (mob / "build.json").write_text(json.dumps({"source": "assets", "models": {"hound": {}}}))

        def sound(t, effect, file=""):
            return {"channel": "sound", "time": t, "data_points": [{"effect": effect, "file": file}]}

        effects = lambda *keys: {"effects": {"name": "Effects", "type": "effect", "keyframes": list(keys)}}
        raw = model(animations=[
            {"name": "walk", "loop": "loop", "length": 1.6, "animators": effects(sound(1.2, "entity.ravager.step"),
                                                                                  sound(0.41, "entity.ravager.step"))},
            {"name": "bite", "loop": "once", "length": 2.0, "animators": effects(sound(0.9, "", "C:/sfx/snap.wav"))},
        ])
        (mob / "models" / "hound.bbmodel").write_text(json.dumps(raw))

        result = draft_cmd.draft("hound", self.root)
        text = (mob / "mob.yml").read_text(encoding="utf-8")

        self.assertIn("sounds:", text)
        walk = text.index("  walk:\n", text.index("sounds:"))
        self.assertIn("    - { at: 0.4, sound: entity.ravager.step }\n    - { at: 1.2, sound: entity.ravager.step }",
                      text[walk:])
        self.assertIn("      - { at: 0.9, sound: TODO }   # Blockbench key: no name, file snap.wav", text)
        self.assertIn("sound key at 0.9 s", result["todo"])
        # The engine takes damage and shape on the timeline entry, not on the attack.
        self.assertIn("      - { at: TODO, damage: TODO, shape: TODO }", text)
        self.assertNotIn("\n    damage:", text)
        self.assertNotIn("\n    shape:", text)



class PathTests(unittest.TestCase):
    def _load(self, raw: dict) -> "object":
        folder = Path(tempfile.mkdtemp())
        path = folder / "hound.bbmodel"
        path.write_text(json.dumps(raw))
        return load(path)

    def test_bones_in_reads_bone_keys_and_skips_comments(self):
        yml = "sounds:\n  walk:\n    - { at: 0.3, sound: x, bone: Left_Paw }\n# bone: tail\n    bone: 'jaw'  # bone: ear\n"
        self.assertEqual(paths_cmd.bones_in(yml), {"left_paw", "jaw"})

    def test_bake_samples_four_times_a_tick_in_blocks(self):
        baked = paths_cmd.bake(self._load(animated([key("position", 0, (0, 0, 0)), key("position", 1, (16, 0, 0))])),
                               {"arm", "missing"})
        arm = baked["animations"]["idle"]["arm"]
        self.assertEqual(len(arm), (20 * 4 + 1) * 3)
        self.assertEqual(arm[40 * 3:40 * 3 + 3], [0.5, 0.0, 0.0])  # t = 0.5 s
        self.assertEqual(baked["skipped"], [])

    def test_bake_finds_a_tagged_bone_by_its_plain_name(self):
        raw = model()
        raw["groups"][1]["name"] = "b_arm"
        self.assertIn("arm", paths_cmd.bake(self._load(raw), {"arm"})["animations"]["idle"])

    def test_bake_skips_curves_it_cannot_match(self):
        baked = paths_cmd.bake(self._load(animated([key("rotation", 0, (0, 0, 0), "catmullrom"),
                                                    key("rotation", 1, (0, 90, 0))])), {"arm"})
        self.assertEqual(baked["animations"], {})
        self.assertEqual(baked["skipped"], ["idle: arm has catmullrom keys"])

    def test_lint_names_bones_whose_paths_cannot_be_baked(self):
        from mobtool import lint_cmd
        report = lint_cmd.lint(self._load(animated([key("rotation", 0, (0, 0, 0), "bezier"),
                                                    key("rotation", 1, (0, 90, 0))])))
        found = [f for f in report["findings"] if f["code"] == "bone-path-curves"]
        self.assertEqual(len(found), 1)
        self.assertEqual(found[0]["where"], ["arm has bezier keys"])


if __name__ == "__main__":
    unittest.main()
