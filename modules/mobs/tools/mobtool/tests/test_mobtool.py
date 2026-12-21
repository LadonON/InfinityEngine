"""Unit tests for mobtool inspect and lint. Run: python -m unittest discover -s tests (from tools/mobtool)."""
from __future__ import annotations

import base64
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from PIL import Image  # noqa: E402

from mobtool import curves, inspect_cmd, lint_cmd, stride_cmd  # noqa: E402
from mobtool.model import Keyframe, load  # noqa: E402


def png(alpha_values: list[int]) -> str:
    img = Image.new("RGBA", (4, 4), (255, 255, 255, 255))
    for i, a in enumerate(alpha_values):
        img.putpixel((i % 4, i // 4), (255, 200, 0, a))
    buf = io.BytesIO()
    img.save(buf, "PNG")
    return "data:image/png;base64," + base64.b64encode(buf.getvalue()).decode()


def face(tex=0, uv=(0, 0, 4, 4)):
    return {"uv": list(uv), "texture": tex}


def cube(uuid, name, frm, to, faces=None, rotation=(0, 0, 0)):
    faces = faces or {f: face() for f in ("north", "east", "south", "west", "up", "down")}
    return {"uuid": uuid, "name": name, "type": "cube", "from": frm, "to": to,
            "origin": [0, 0, 0], "rotation": list(rotation), "faces": faces}


def key(channel, t, xyz, interp="linear"):
    return {"channel": channel, "time": t, "interpolation": interp,
            "data_points": [{"x": str(xyz[0]), "y": str(xyz[1]), "z": str(xyz[2])}]}


def model(**overrides) -> dict:
    data = {
        "meta": {"format_version": "5.0", "model_format": "free"},
        "resolution": {"width": 4, "height": 4},
        "elements": [
            cube("c1", "body", [0, 0, 0], [4, 4, 4]),
            cube("c2", "card", [0, 0, 0], [4, 4, 0],
                 faces={"north": face(), "south": face(None), "east": face(None),
                        "west": face(None), "up": face(None), "down": face(None)}),
        ],
        "groups": [
            {"uuid": "g1", "name": "root", "origin": [0, 0, 0], "rotation": [0, 0, 0]},
            {"uuid": "g2", "name": "arm", "origin": [0, 0, 0], "rotation": [0, 0, 0]},
        ],
        "outliner": [{"uuid": "g1", "children": ["c1", {"uuid": "g2", "children": ["c2"]}]}],
        "textures": [{"name": "body.png", "width": 4, "height": 4, "render_mode": "default", "source": png([])}],
        "animations": [{
            "name": "idle", "loop": "loop", "length": 1.0, "snapping": 50,
            "animators": {"g2": {"name": "arm", "type": "bone", "keyframes": [
                key("rotation", 0.0, (0, 0, 0)), key("rotation", 1.0, (0, 0, 90))]}},
        }],
    }
    data.update(overrides)
    return data


class Fixture(unittest.TestCase):
    def setUp(self):
        self._dir = tempfile.TemporaryDirectory()
        self.addCleanup(self._dir.cleanup)

    def load(self, data: dict):
        path = Path(self._dir.name) / "m.bbmodel"
        path.write_text(json.dumps(data), encoding="utf-8")
        return load(path)

    def codes(self, data: dict, **kw) -> dict[str, dict]:
        return {f["code"]: f for f in lint_cmd.lint(self.load(data), **kw)["findings"]}


class ModelTests(Fixture):
    def test_format5_groups_and_tree(self):
        m = self.load(model())
        self.assertEqual([b.name for b in m.bones], ["root", "arm"])
        self.assertEqual(m.bone("g2").path, "root/arm")
        self.assertEqual(m.bone("g2").cubes[0].name, "card")
        self.assertEqual(m.loose_cubes, [])

    def test_format4_outliner_carries_names(self):
        data = model(groups=None, meta={"format_version": "4.10", "model_format": "free"})
        data["outliner"] = [{"uuid": "g1", "name": "old_root", "origin": [0, 0, 0], "children": ["c1"]}]
        m = self.load(data)
        self.assertEqual(m.bones[0].name, "old_root")

    def test_molang_values_stay_text(self):
        data = model()
        data["animations"][0]["animators"]["g2"]["keyframes"].append(
            {"channel": "rotation", "time": 0.5, "data_points": [{"x": "math.sin(q.anim_time)", "y": "0", "z": ""}]})
        m = self.load(data)
        k = m.animations[0].animators[0].channel("rotation")[1]
        self.assertEqual(k.values[0], ["math.sin(q.anim_time)", 0.0, 0.0])


class CurveTests(unittest.TestCase):
    def k(self, t, v, interp="linear"):
        return Keyframe("rotation", t, interp, [[v, 0.0, 0.0]])

    def test_linear_and_step(self):
        keys = [self.k(0, 0), self.k(1, 100)]
        self.assertAlmostEqual(curves.sample(keys, 0.25)[0], 25)
        keys = [self.k(0, 0, "step"), self.k(1, 100)]
        self.assertEqual(curves.sample(keys, 0.99)[0], 0)
        self.assertEqual(curves.sample(keys, 1.0)[0], 100)

    def test_rotation_past_360_is_not_wrapped(self):
        keys = [self.k(0, 0), self.k(1, 1087)]
        self.assertAlmostEqual(curves.sample(keys, 1.0)[0], 1087)
        delta, _ = curves.max_tick_delta(keys, 1.0)
        self.assertAlmostEqual(delta, 1087 / 20, places=6)

    def test_round_tick_is_nearest_halves_up(self):
        self.assertEqual(curves.round_tick(0.06), 1)
        self.assertEqual(curves.round_tick(0.08), 2)
        self.assertEqual(curves.round_tick(0.025), 1)
        self.assertEqual(curves.round_tick(0.02), 0)
        self.assertEqual(curves.round_tick(5.58), 112)

    def test_redundant_keys(self):
        keys = [self.k(0, 0), self.k(0.5, 50), self.k(1, 100), self.k(1.5, 100)]
        self.assertEqual(curves.redundant_keys(keys), 1)


class LintTests(Fixture):
    def test_clean_model_has_no_errors(self):
        report = lint_cmd.lint(self.load(model()))
        self.assertEqual(report["errors"], 0)

    def test_one_sided_card(self):
        self.assertIn("card-one-sided", self.codes(model()))

    def test_faint_pixels_counted(self):
        data = model()
        data["textures"][0]["source"] = png([8, 8, 8, 26])
        found = self.codes(data)
        self.assertIn("3 pixels", found["faint-pixels"]["message"])
        self.assertIn("1 pixels are semi-transparent", found["partial-alpha"]["message"])

    def test_uv_outside_texture(self):
        data = model()
        data["elements"][0]["faces"]["north"] = face(uv=(0, 0, 8, 4))
        self.assertEqual(self.codes(data)["uv-outside"]["level"], "error")

    def test_bone_tag_and_special_names(self):
        data = model()
        data["groups"][1]["name"] = "b_arm"
        data["groups"][0]["name"] = "shadow"
        found = self.codes(data)
        self.assertIn("b_arm", found["bone-tag"]["where"][0])
        self.assertIn("bone-special-name", found)

    def test_tags_follow_bettermodel_parsing(self):
        split = lint_cmd.split_tags
        self.assertEqual(split("b_arm"), (["b"], "arm"))
        self.assertEqual(split("H_Glow"), (["h"], "glow"))     # one part always stays the name
        self.assertEqual(split("h_glow_x"), (["h", "glow"], "x"))
        self.assertEqual(split("x_h_y"), ([], "x_h_y"))        # tags only as a prefix
        self.assertEqual(split("glow"), ([], "glow"))
        self.assertEqual(split("bell_trail_1"), ([], "bell_trail_1"))

    def test_hitbox_bones_are_sized_and_a_partial_box_is_flagged(self):
        data = model()
        data["groups"][0]["name"] = "b_root"
        data["elements"].append(cube("c3", "long", [0, 0, 0], [32, 2, 2]))
        data["outliner"][0]["children"].append("c3")
        found = self.codes(data)
        self.assertEqual(found["hitbox-size"]["where"], ["root 2.00 x 0.12 x 0.12"])
        self.assertIn("hitbox-partial", found)
        self.assertIn("hitbox-lopsided", found)

    def test_hitbox_bones_tagged_by_build_are_not_warned_about(self):
        data = model()
        data["groups"][0]["name"] = "b_root"
        self.assertIn("bone-tag", self.codes(data))
        data["elements"].append(cube("c3", "hitbox_fit", [0, 0, 0], [8, 8, 8]))
        data["outliner"][0]["children"].append("c3")
        self.assertNotIn("bone-tag", self.codes(data))

    def test_hitbox_bone_without_cubes(self):
        data = model()
        data["groups"][1]["name"] = "ob_arm"
        data["outliner"][0]["children"][1]["children"] = []
        self.assertIn("hitbox-empty", self.codes(data))

    def animated_texture(self, **over) -> dict:
        texture = {"name": "flame.png", "width": 4, "height": 16, "uv_width": 4, "uv_height": 4, "frame_time": 3,
                   "render_mode": "default", "source": png([])} | over
        return self.codes(model(textures=[texture]))

    def test_animated_texture_is_reported_with_its_loop_time(self):
        found = self.animated_texture()
        self.assertIn("4 frames of 3 ticks, 0.6 s a loop", found["texture-animated"]["message"])
        self.assertNotIn("animated-texture-size", found)
        self.assertNotIn("animated-texture-time", found)

    def test_broken_animated_textures_are_errors(self):
        self.assertIn("animated-texture-size", self.animated_texture(height=18))
        self.assertIn("animated-texture-size", self.animated_texture(uv_height=8))
        self.assertIn("animated-texture-time", self.animated_texture(frame_time=0))

    def test_tall_texture_with_full_uv_does_not_animate(self):
        found = self.animated_texture(uv_height=16)
        self.assertIn("texture-tall-still", found)
        self.assertNotIn("texture-animated", found)

    def test_duplicate_bone_names_are_errors_any_case(self):
        data = model()
        data["groups"][0]["name"] = "ARM"
        self.assertEqual(self.codes(data)["duplicate-bone-animated"]["level"], "error")
        data = model()
        data["animations"] = []
        data["groups"][0]["name"] = "arm"
        self.assertEqual(self.codes(data)["duplicate-bone"]["level"], "error")

    def test_render_mode_emissive_is_ignored_but_e_suffix_glows(self):
        data = model()
        data["textures"][0]["render_mode"] = "emissive"
        found = self.codes(data)
        self.assertEqual(found["texture-render-mode-ignored"]["level"], "error")
        data["textures"][0]["name"] = "body_e.png"
        found = self.codes(data)
        self.assertNotIn("texture-render-mode-ignored", found)
        self.assertIn("texture-emissive", found)

    def test_unsupported_element_type_fails(self):
        data = model()
        data["elements"][0]["type"] = "spline"
        self.assertEqual(self.codes(data)["element-type"]["level"], "error")
        data["elements"][0]["type"] = "mesh"
        self.assertNotIn("element-type", self.codes(data))

    def test_flipbook_frame_rounding_to_zero_ticks_is_lost(self):
        data = model()
        anim = data["animations"][0]["animators"]["g2"]
        anim["keyframes"] = [
            key("scale", 0.0, (0, 0, 0), "step"), key("scale", 0.06, (1, 1, 1), "step"),
            key("scale", 0.07, (0, 0, 0), "step")]
        self.assertIn("flipbook-frame-lost", self.codes(data))
        # 0.06 -> tick 1 and 0.10 -> tick 2: shown for one tick, not lost
        anim["keyframes"][2]["time"] = 0.10
        found = self.codes(data)
        self.assertNotIn("flipbook-frame-lost", found)
        self.assertIn("flipbook-frame-retimed", found)

    def test_spin_too_fast(self):
        data = model()
        data["animations"][0]["animators"]["g2"]["keyframes"] = [
            key("rotation", 0.0, (0, 0, 0)), key("rotation", 0.05, (0, 200, 0))]
        self.assertEqual(self.codes(data)["spin-too-fast"]["level"], "warn")

    def test_an_animation_called_damage_is_flagged(self):
        self.assertNotIn("animation-damage", self.codes(model()))
        data = model()
        data["animations"][0]["name"] = "damage"
        self.assertEqual(self.codes(data)["animation-damage"]["level"], "warn")

    def test_over_budget(self):
        self.assertIn("over-budget", self.codes(model(), budget=1))
        self.assertNotIn("over-budget", self.codes(model(), budget=2))

    def test_output_is_deterministic(self):
        m = self.load(model())
        self.assertEqual(json.dumps(lint_cmd.lint(m)), json.dumps(lint_cmd.lint(m)))
        self.assertEqual(json.dumps(inspect_cmd.inspect(m)), json.dumps(inspect_cmd.inspect(m)))


if __name__ == "__main__":
    unittest.main()


def walker() -> dict:
    """A body with one foot. The foot slides back 8 px on the ground over 0.5 s, then lifts and returns."""
    return model(
        elements=[cube("c1", "body", [0, 8, 0], [4, 12, 4]), cube("c2", "paw", [0, 0, 0], [2, 2, 2])],
        groups=[{"uuid": "g1", "name": "root", "origin": [0, 0, 0], "rotation": [0, 0, 0]},
                {"uuid": "g2", "name": "paw", "origin": [1, 0, 1], "rotation": [0, 0, 0]}],
        outliner=[{"uuid": "g1", "children": ["c1", {"uuid": "g2", "children": ["c2"]}]}],
        animations=[{"name": "walk", "loop": "loop", "length": 1.0, "snapping": 100, "animators": {"g2": {
            "name": "paw", "type": "bone", "keyframes": [
                key("position", 0.0, (0, 0, 0)), key("position", 0.5, (0, 0, -8)),
                key("position", 0.6, (0, 4, -6)), key("position", 0.9, (0, 4, -1)),
                key("position", 1.0, (0, 0, 0))]}}}])


class StrideTests(Fixture):
    def test_finds_the_foot_and_measures_the_planted_slide(self):
        report = stride_cmd.stride(self.load(walker()))
        self.assertEqual([f["bone"] for f in report["feet"]], ["root/paw"])
        self.assertAlmostEqual(report["walk_speed"], 1.0, delta=0.1)  # 8 px in 0.5 s

    def test_missing_animation_is_reported(self):
        self.assertIn("error", stride_cmd.stride(self.load(walker()), "gallop"))

    def test_rotation_order_is_x_then_y_then_z(self):
        x, y, z = stride_cmd._rotate([0, 0, 1], [90, 90, 0])
        self.assertAlmostEqual(x, 0, places=6)
        self.assertAlmostEqual(y, -1, places=6)  # X turns +z to -y (right-handed); Y then leaves y alone


class InspectTests(Fixture):
    def test_bone_tree_has_pivots_and_depth(self):
        rows = inspect_cmd.inspect(self.load(walker()))["bones"]
        self.assertEqual([(r["bone"], r["depth"], r["pivot"]) for r in rows],
                         [("root", 0, [0, 0, 0]), ("paw", 1, [1, 0, 1])])
