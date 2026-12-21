import json
import tempfile
import unittest
from pathlib import Path

from PIL import Image

from mobtool import handoff, intake, lint_cmd
from mobtool.model import load


class WorkflowTest(unittest.TestCase):
    def test_budget_includes_every_viewer(self):
        limits = intake.budget(100, 2)
        self.assertEqual(limits["viewer_parts"], 18000)
        self.assertEqual(limits["bones"] + limits["simultaneous_effect_parts"], 90)
        self.assertEqual(limits["particles_per_second"], 100)
        with self.assertRaises(ValueError):
            intake.budget(0, 1)

    def test_brief_is_never_replaced(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            answers = root / "input.json"
            answers.write_text(json.dumps(dict.fromkeys(intake.QUESTIONS, "test")))
            args = ["sample", "--answers", str(answers)]
            intake.main(args, root)
            with self.assertRaises(SystemExit):
                intake.main(args, root)
            brief = json.loads((root / "content/mobs/sample/brief.yml").read_text())
            self.assertEqual(brief["id"], "sample")

    def test_lint_only_requires_requested_clips(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "test.bbmodel"
            path.write_text(json.dumps({"meta":{"format_version":"5.0"}, "animations":[]}))
            model = load(path)
            report = lint_cmd.lint(model, required=["sprint"], front_bone="nose")
            issues = {row["code"]:row["message"] for row in report["findings"]}
            self.assertIn("sprint", issues["requested-animation"])
            self.assertIn("forward-axis", issues)
            self.assertNotIn("requested-animation", {r["code"] for r in lint_cmd.lint(model)["findings"]})

    def test_image_difference(self):
        with tempfile.TemporaryDirectory() as tmp:
            a, b, diff = [Path(tmp) / name for name in ("a.png","b.png","diff.png")]
            Image.new("RGB", (4,4), "black").save(a)
            Image.new("RGB", (4,4), "white").save(b)
            self.assertEqual(handoff.difference(a, a, diff), 0)
            self.assertEqual(handoff.difference(a, b, diff), 1)
            Image.new("RGB", (3,4)).save(b)
            with self.assertRaises(ValueError):
                handoff.difference(a, b, diff)
