import argparse
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from mobtool import review


class ReviewTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.task = self.root / "content/mobs/hound"
        self.task.mkdir(parents=True)
        self.path = self.task / "dog.bbmodel"
        self.data = {"meta": {"format_version": "5.0"}, "animations": [
            {"name": "walk", "length": 1.2}, {"name": "idle", "length": 2.0}]}
        self.save()
        self.args = argparse.Namespace(task="hound", animation="walk", file=self.path,
                                       action="render", hit=[], time=.3, words="Pause <here>")

    def save(self):
        self.path.write_text(json.dumps(self.data), encoding="utf-8")

    @patch.object(review, "render", return_value={"scale": 2})
    def test_only_changed_clip_renders_and_notes_stay_with_their_version(self, render):
        page = review.update(self.args, self.root)
        self.args.action = "note"
        review.update(self.args, self.root)
        self.args.action = "render"
        self.data["animations"][1]["length"] = 5
        self.save()
        review.update(self.args, self.root)
        self.assertEqual(render.call_count, 1)
        self.data["animations"][0]["length"] = 1.5
        self.save()
        review.update(self.args, self.root)
        self.assertEqual(render.call_count, 2)
        self.assertEqual(render.call_args.args[-1], {"scale": 2})
        self.assertIn("Pause &lt;here&gt;", page.read_text(encoding="utf-8"))
        self.assertIn("walk_v2_day", page.read_text(encoding="utf-8"))
        self.assertIn("0.3 s", (self.task / "decisions.md").read_text())

    @patch.object(review.subprocess, "run")
    @patch.object(review, "render", return_value={"scale": 2})
    def test_approval_checks_source_and_new_render_withdraws_it(self, render, run):
        review.update(self.args, self.root)
        self.args.action = "approve"
        review.update(self.args, self.root)
        self.assertEqual(run.call_args.args[0][-4:], ["approve", "hound", "animation:walk", self.args.words])
        (self.task / "task.json").write_text('{"approvals":{"animation:walk":{}}}')
        self.data["animations"][0]["length"] = 3
        self.save()
        with self.assertRaisesRegex(ValueError, "Source changed"):
            review.update(self.args, self.root)
        self.args.action = "render"
        review.update(self.args, self.root)
        self.assertEqual(run.call_args.args[0][-3:], ["withdraw", "hound", "animation:walk"])

    def test_rejects_invalid_windows_and_names(self):
        self.args.hit = [[.5, 2]]
        with self.assertRaisesRegex(ValueError, "Hit window"):
            review.update(self.args, self.root)
        self.args.task = ".."
        with self.assertRaisesRegex(ValueError, "Invalid name"):
            review.update(self.args, self.root)

