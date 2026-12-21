import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from mobtool.analyze import analyze, load, strokes, updated

MOBS = Path(__file__).resolve().parents[5] / "content/mobs"


class AnalysisTest(unittest.TestCase):
    def test_stationary_weapon(self):
        self.assertEqual(strokes([[1, 0, -1]] * 5, [0] * 5, "auto"), [])

    def test_hound_speed(self):
        model = load(MOBS / "blightbone_hound/models/blightbone_hound.bbmodel")
        report = analyze(model, {})
        self.assertAlmostEqual(report["stride"]["walk_speed"], 1.07, delta=0.02)
        self.assertEqual(len(report["animations"]["walk"]["feet"]), 4)

    def test_vaelen_one_tick_tolerance(self):
        model = load(MOBS / "vaelen/models/vaelen_phase1.bbmodel")
        expected = {"pendulum_sweep": [(1.62, 1.82)], "overhand_toll": [(2.66, 2.76)],
                    "lunge_thrust": [(2.08, 2.30)], "ringing_shockwave": [(2.40, 2.60)],
                    "twin_beat": [(1.28, 1.42), (3.86, 3.96)]}
        attacks = dict.fromkeys(expected, "auto")
        attacks.update(ringing_shockwave="wave", tidewake_dash="dash")
        report = analyze(model, attacks, "bell")
        for name, windows in expected.items():
            hits = report["animations"][name]["hits"]
            self.assertEqual(len(hits), len(windows))
            for hit, window in zip(hits, windows):
                for actual, target in zip(hit["at"], window):
                    self.assertAlmostEqual(actual, target, delta=0.05)
        self.assertIn("warning", report["animations"]["tidewake_dash"])
        text = (MOBS / "vaelen/mob.yml").read_text(encoding="utf-8")
        draft = updated(text, report)
        self.assertIn("at: [1.66, 1.84]", draft)
        self.assertIn("[3.6, 16.3]", draft)
        with self.assertRaises(ValueError):
            updated(text.replace("at: [1.62, 1.82]", "at: 1"), report)
