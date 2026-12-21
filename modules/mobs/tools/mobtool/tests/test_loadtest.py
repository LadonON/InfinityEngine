import json
import shutil
import subprocess
import sys
import unittest
from pathlib import Path
from unittest.mock import Mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from mobtool import loadtest


class LoadTest(unittest.TestCase):
    def test_split(self):
        self.assertEqual(len(loadtest.groups(50)), 5)
        self.assertEqual(len(loadtest.groups(100)), 10)
        self.assertEqual(loadtest.groups(11), [(1, 10), (11, 1)])
        for n in (0, 101):
            with self.assertRaises(ValueError):
                loadtest.groups(n)

    def test_machine(self):
        machine = dict(power="Online", client=False, busy=10, performance=[110]*5 + [85]*5)
        self.assertFalse(loadtest.readiness(machine))
        machine.update(power="Offline", client=True, busy=70, performance=[120]*5 + [45]*5)
        self.assertEqual(len(loadtest.readiness(machine)), 4)

    def setUp(self):
        self.stats = [{"mobs": 1, "displays": 30, "tick": t*20, "particles": t*5,
                       "task-us": {"avg": 1200, "p95": 5500}} for t in (0, 10)]
        self.rows = [dict(event="sample", worker=1, packets={"one": t * 80, "two": t * 120},
                          time=t, lag_ms=11) for t in range(11)]

    def test_cost_per_mob(self):
        result = loadtest.report(self.stats, self.rows, 2, 1, 0, 10, dict(task_ms=.2, mean_packets_s=10))
        self.assertFalse(result["reasons"])
        self.assertEqual(result["tps"], 20)
        self.assertEqual(result["additional_task_ms_per_mob"], 1)
        self.assertEqual(result["additional_packets_s_per_player"], 90)
        self.assertEqual(result["particles_s_per_mob"], 5)
        self.assertEqual(result["peak_displays_per_mob"], 30)

    def test_harness_failure(self):
        self.rows[4]["lag_ms"] = 150
        self.rows[7]["packets"].pop("two")
        self.rows.append(dict(event="quit", bot="two", time=8))
        self.stats[-1]["mobs"] = 0
        reasons = loadtest.report(self.stats, self.rows, 2, 1, 0, 10)["reasons"]
        self.assertEqual(len(reasons), 4)

    def test_wrong_boss(self):
        live = Mock()
        live.command.side_effect = [{"mobs": 1}, {"pages": 1, "items": [{"kind": "mob", "mob": "test"}]}]
        with self.assertRaisesRegex(ValueError, "Expected only"):
            loadtest.check_arena(live, "vaelen", 1, [0, 140, 0])

    @unittest.skipUnless(shutil.which("node"), "Node required for bot tactics")
    def test_tactics(self):
        script = """const { tactics } = require(process.argv[1])
        console.log(JSON.stringify([tactics(5, 1000, 1, false, false, true),
                                    tactics(2, 1500, 1, true, true, true)]))"""
        chase, evade = json.loads(subprocess.check_output(["node", "-e", script, str(loadtest.WORKER)]))
        self.assertTrue(chase["forward"] and chase["sprint"])
        self.assertTrue(evade["back"] and evade["jump"])
        self.assertNotEqual(chase["left"], evade["left"])
