import json
import sys
import tempfile
import unittest
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from mobtool import exporter
from mobtool.build_cmd import fix_textures


class ExportTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.path = Path(folder.name) / "example.bbmodel"
        self.bones = {"body": (None, (0, 0, 0))}
        self.texture = np.ones((4, 4, 4))
        self.texture[0, 0, 3] = 2
        self.part = {"from": [0, 0, 0], "to": [4, 4, 4], "tr": [], "tex": {"back": self.texture}}

    def test_motion_and_mixed_glow(self):
        frames = [{"body": {"rot": [x, x, 0]}} for x in range(11)]
        animations = {"bite": {"poses": frames, "loop": "loop", "attack": True},
                      "walk": {"poses": frames, "loop": "loop"}}
        exporter.export(self.path, "example", self.bones, {"body": [self.part]}, animations, 1.4)
        doc = json.loads(self.path.read_text())
        self.assertEqual(len(doc["elements"]), 2)
        self.assertEqual(fix_textures(doc, True, "opaque"), [])
        self.assertEqual(self.texture[0, 0, 3], 2)
        self.assertEqual(doc["animations"][0]["loop"], "once")
        self.assertEqual(doc["animations"][0]["length"], .2)
        self.assertEqual(json.loads(self.path.with_suffix(".motion.json").read_text())["ground_speed"], 1.4)
        clip = doc["animations"][0]
        clip["animators"].clear()
        with self.assertRaisesRegex(ValueError, "rotation differs"):
            exporter.verify_frames(clip, self.bones, frames)

    def test_drift(self):
        changed = dict(self.part, tr=[((0, 0, 0), (0, 30, 0))])
        with self.assertRaisesRegex(ValueError, "drifts"):
            exporter.grouped_pose(self.bones, {"body": [self.part, self.part]}, {"body": [self.part, changed]})

    def test_invalid_pose_preserves_target(self):
        self.path.write_text("existing")
        with self.assertRaisesRegex(ValueError, "unknown bones"):
            exporter.export(self.path, "example", self.bones, {}, {"walk": {"poses": [{}, {"bad": {}}]}})
        self.assertEqual(self.path.read_text(), "existing")
