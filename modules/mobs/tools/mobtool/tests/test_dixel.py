"""Unit tests for the 3Dixel exporter. Run: python -m unittest discover -s tests (from tools/mobtool)."""
from __future__ import annotations

import base64
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import numpy as np  # noqa: E402
from PIL import Image  # noqa: E402

from mobtool import lint_cmd  # noqa: E402
from mobtool.dixel import Exporter, FlipBook  # noqa: E402
from mobtool.model import load  # noqa: E402

BONES = {"root": (None, (0, 0, 0)), "arm": ("root", (4, 10, 2))}
FACES = ("front", "back", "left", "right", "top", "bottom")


def box(lo, hi, alpha=1.0, faces=FACES, turns=()):
    return {"from": lo, "to": hi, "tr": list(turns), "tex": {f: np.full((4, 4, 4), (1, .5, .2, alpha)) for f in faces}}


def picture(texture):
    return np.asarray(Image.open(io.BytesIO(base64.b64decode(texture["source"].split(",")[1]))))


class DixelTests(unittest.TestCase):
    def setUp(self):
        self.out = Exporter("golem", BONES)
        self.rest = {"root": [box((-4, 0, -4), (4, 8, 4))], "arm": [box((2, 8, 0), (6, 12, 4))]}

    def test_faces_north_and_keeps_the_tree(self):
        doc = self.out.document(self.rest, [])
        arm = next(g for g in doc["groups"] if g["name"] == "arm")
        self.assertEqual(arm["origin"], [-4, 10, -2])
        cube = next(e for e in doc["elements"] if e["name"] == "arm_c1")
        self.assertEqual((cube["from"], cube["to"]), ([-6, 8, -4], [-2, 12, 0]))
        self.assertEqual(len(doc["outliner"]), 1)
        self.assertEqual(doc["outliner"][0]["children"][1]["uuid"], arm["uuid"])

    def test_a_straight_move_needs_two_keys_and_a_still_bone_none(self):
        poses = [{"arm": {"rot": (i, 0, 0)}} for i in range(51)]
        clip = self.out.animation("raise", poses, 1.0, "once")
        (arm,) = clip["animators"].values()
        self.assertEqual(arm["name"], "arm")
        self.assertEqual([k["time"] for k in arm["keyframes"]], [0.0, 1.0])
        self.assertAlmostEqual(float(arm["keyframes"][1]["data_points"][0]["x"]), -50, places=3)

    def test_a_full_spin_is_not_wrapped(self):
        spin = [{"arm": {"rot": (0, 0, 360 * i / 50)}} for i in range(51)]
        (arm,) = self.out.animation("spin", spin, 1.0, "loop")["animators"].values()
        self.assertAlmostEqual(abs(float(arm["keyframes"][-1]["data_points"][0]["z"])), 360, places=3)

    def test_glow_gets_its_own_sheet_even_on_a_plain_face(self):
        eyes = box((-4, 8, -4), (4, 16, 4))
        eyes["tex"]["front"][1, 1, 3] = 2
        doc = self.out.document({**self.rest, "root": [eyes]}, [])
        self.assertEqual([t["name"] for t in doc["textures"]], ["golem_body.png", "golem_glow_e.png"])
        self.assertEqual(int((picture(doc["textures"][1])[..., 3] > 0).sum()), 1)
        eyes["tex"]["back"][1, 1, 3] = 2
        with self.assertRaisesRegex(ValueError, "back face"):
            self.out.document({"root": [eyes]}, [])

    def test_flip_book_is_a_column_of_square_frames(self):
        book = FlipBook(lambda k: [box((2, 8, 0), (6, 12, 4), alpha=2 if k else 1)], frames=3, frame_ticks=2, width=32)
        doc = self.out.document(self.rest, [], {"arm": book})
        star = doc["textures"][1]
        self.assertEqual((star["name"], star["width"], star["height"], star["uv_height"], star["frame_time"]),
                         ("golem_arm_e.png", 32, 96, 32, 2))

    def test_a_part_on_an_unknown_bone_is_named(self):
        with self.assertRaisesRegex(ValueError, "leg"):
            self.out.document({"leg": []}, [])

    def test_the_written_file_passes_lint_and_is_the_same_each_time(self):
        clips = [self.out.animation("idle", [{}] * 50, 1.0, "loop")]
        with tempfile.TemporaryDirectory() as folder:
            a, b = Path(folder) / "golem.bbmodel", Path(folder) / "again.bbmodel"
            self.out.write(a, self.rest, clips)
            Exporter("golem", BONES).write(b, self.rest, clips)
            self.assertEqual(a.read_bytes(), b.read_bytes())
            self.assertEqual(lint_cmd.lint(load(a), None)["errors"], 0)


if __name__ == "__main__":
    unittest.main()
