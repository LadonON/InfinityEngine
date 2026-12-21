import json
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from mobtool import record


class RecorderTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.folder = Path(tmp.name)

    def test_hit_window(self):
        labels = record.timeline([{"seconds": .3, "event": "slam"}], 30)
        self.assertEqual(sorted(labels), [6, 9, 12])
        self.assertEqual(labels[9], ["slam"])

    def test_stop_and_mark(self):
        path = self.folder / "capture.json"
        path.write_text(json.dumps({"active": True, "start_epoch": 15}))
        with patch.object(record.time, "time", return_value=16.25):
            record.control(self.folder, "phase change")
        record.control(self.folder, None)
        self.assertTrue((self.folder / "stop").exists())
        self.assertEqual(record.read_events(self.folder, None), [{"seconds": 1.25, "event": "phase change"}])

    @unittest.skipUnless(shutil.which("ffmpeg") and shutil.which("ffprobe"), "requires ffmpeg and ffprobe")
    def test_synthetic_video(self):
        subprocess.run(["ffmpeg", "-v", "error", "-f", "lavfi", "-i",
                        "color=black:s=160x90:r=20:d=1", "-f", "lavfi", "-i", "color=white:s=160x90:r=20:d=1",
                        "-filter_complex", "[0:v][1:v]concat=n=2:v=1:a=0", str(self.folder / "fight.mp4")], check=True)
        report = record.sheets(self.folder, [{"seconds": .7, "event": "attack"}], 6)
        self.assertEqual(report["frames"], 40)
        self.assertEqual([f["reason"] for f in report["flags"]], ["possible freeze", "abrupt change", "possible freeze"])
        self.assertTrue((self.folder / "frames-002.png").is_file())

    def test_align_combat_and_bot_log(self):
        (self.folder / "capture.json").write_text('{"start_epoch": 100}')
        combat = self.folder / "combat.json"
        combat.write_text('[{"time": 101.2, "seconds": 8, "event": "hit"}]')
        self.assertAlmostEqual(record.read_events(self.folder, combat)[0]["seconds"], 1.2)
        bots = self.folder / "events.jsonl"
        bots.write_text('{"time": 99, "event": "death"}\n{"time": 102, "event": "death"}')
        self.assertEqual(record.read_events(self.folder, bots), [{"event": "death", "seconds": 2, "time": 102}])

