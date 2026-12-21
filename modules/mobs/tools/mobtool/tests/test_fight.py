import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from mobtool import arena, fight


class FightTest(unittest.TestCase):
    def setUp(self):
        self.brief = {"arena": {"center": [0, 200, 0], "width": 31, "depth": 31,
                               "water": [[-9, 2, 3, 3]], "obstacles": [[8, 2, 2, 2, 3]]}}

    def test_plan(self):
        layout = arena.plan(self.brief)
        self.assertEqual(layout["spawn"], [0, 201, 0])
        self.assertTrue(all(c.endswith(" keep") for c in layout["commands"]))
        self.assertEqual(layout["commands"][-1], "fill -9 201 2 -7 201 4 minecraft:water keep")
        live = Mock()
        live.command.return_value = "Test failed"
        with self.assertRaises(ValueError):
            arena.apply(live, layout)
        live.command.assert_called_once_with(layout["probe"])
        live.command.return_value = "No blocks were filled"
        arena.apply(live, layout, reset=True)

    def test_spawn_and_bounds(self):
        for water in ([[0, 0, 2, 2]], [[-15, 0, 1, 1]], [[7, 2, 1, 1]]):
            self.brief["arena"]["water"] = water
            with self.assertRaises(ValueError):
                arena.plan(self.brief)

    @patch("mobtool.fight.time.sleep")
    def test_polling(self, sleep):
        live = Mock()
        mob = dict(id="abc", phase=1, attack="sweep", state="attacking", health=30)
        hits = {"total": 1, "hits": [{"attack": "sweep", "target": "IeTest001",
                                    "health-before": 12, "health-after": 9}]}
        live.command.side_effect = [{"items": [], "pages": 2}, {"items": [mob]}, hits,
                                    {"items": [dict(mob, state="dead", phase=2)]}, hits]
        with tempfile.TemporaryDirectory() as folder:
            out = Path(folder)
            events = fight.observe(live, "abc", ["IeTest001"], out, 5, {})
            (out/"combat.json").write_text(json.dumps(events))
            (out/"events.jsonl").write_text('{"event":"death"}\n')
            result = fight.report(out)
            self.assertEqual(result["deaths"], 1)
            self.assertEqual(result["outcome"], "killed")
            self.assertEqual(len(result["phases"]), 2)
            self.assertEqual(result["attacks"]["sweep"]["damage"], 3)
            self.assertTrue((out/"fight.md").exists())

    def test_timeout_and_avoidance(self):
        events = [dict(event="attack", attack="a"),
                  {"event":"hit","attack":"a","health-before":8,"health-after":2}] * 3
        result = fight.summarize(events + [dict(event="end", seconds=20, outcome="timeout")], [])
        self.assertIsNone(result["time_to_kill"])
        self.assertTrue(result["attacks"]["a"]["review_avoidance"])
