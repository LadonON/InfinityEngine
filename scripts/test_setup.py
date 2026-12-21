import argparse
import os
import subprocess
import tempfile
import tomllib
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

import setup


class SetupTest(unittest.TestCase):
    def test_project_name_sets_default_folder(self):
        args = argparse.Namespace(dir=None, name=None)
        with tempfile.TemporaryDirectory() as folder, patch.object(Path, "cwd", return_value=Path(folder)):
            root, name = setup.select_project(args, lambda *args, **kwargs: "My Server")
            self.assertEqual(root, Path(folder) / "My Server")
            self.assertEqual(name, "My Server")

    def test_refuses_unrelated_destination(self):
        with tempfile.TemporaryDirectory() as folder:
            args = argparse.Namespace(dir=Path(folder), name="My Server")
            with self.assertRaisesRegex(ValueError, "already exists"):
                setup.select_project(args, self.fail)

    def test_copy_applies_project_name_and_leaves_template_untouched(self):
        with tempfile.TemporaryDirectory() as folder:
            source = Path(folder) / "template"
            installer = source / setup.INSTALL
            installer.parent.mkdir(parents=True)
            installer.touch()
            config = '[project]\nname = "InfinityEngine"\n\n[minecraft]\npaper_version = "26.3"\n'
            (source / "mcflow.toml").write_text(config, encoding="utf-8")
            (source / ".npmignore").write_text("server/*\n", encoding="utf-8")
            root = Path(folder) / "My Server"
            with patch.object(setup, "SOURCE", source):
                setup.copy_workspace(root, 'Landon\'s "Server"')
            settings = tomllib.loads((root / "mcflow.toml").read_text(encoding="utf-8"))
            self.assertEqual(settings["project"]["name"], 'Landon\'s "Server"')
            self.assertEqual(settings["minecraft"]["paper_version"], "26.3")
            self.assertEqual((root / ".gitignore").read_text(encoding="utf-8"), "server/*\n")
            self.assertFalse((root / ".npmignore").exists())
            self.assertEqual((source / "mcflow.toml").read_text(encoding="utf-8"), config)

    def test_startup_steps_follow_the_eula_order(self):
        steps = setup.startup_steps(Path("My Server"), "claude")
        self.assertIn("Claude Code", steps)
        self.assertIn("Activate.ps1" if os.name == "nt" else ". .venv/bin/activate", steps)
        self.assertLess(steps.index("MinecraftEULA"), steps.index("--accept-eula"))
        self.assertLess(steps.index("--accept-eula"), steps.index("client install"))

    def test_install_tools_prints_configuration_warning_as_literal_text(self):
        console = MagicMock()
        warning = "Warning: could not link [module]"
        with patch.object(setup.subprocess, "run", side_effect=[
            subprocess.CompletedProcess([], 0, stdout=b""),
            subprocess.CompletedProcess([], 0, stdout=b""),
            subprocess.CompletedProcess([], 0, stdout=warning.encode()),
        ]), patch.object(Path, "is_file", return_value=True):
            setup.install_tools(console, Path("My Server"), "codex")

        console.print.assert_any_call(warning, style="yellow", markup=False, highlight=False, emoji=False)


if __name__ == "__main__":
    unittest.main()
