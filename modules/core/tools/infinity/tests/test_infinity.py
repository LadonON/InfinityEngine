import contextlib
import io
import json
import sys
import tempfile
import tomllib
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import install
from infinity import InfinityError, codex, kb, links, task  # noqa: E402
from infinity.__main__ import main  # noqa: E402
from infinity.workspace import check, load_modules, parse_manifest, save_external_skills  # noqa: E402

ENTRY = """---
title: "{0}"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "a test"
sources:
  - "a jar"
date: 2026-12-19
---

Body of {0}.
"""


class Workspace(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name).resolve()
        self.write("mcflow.toml", '[project]\nname = "T"\n[minecraft]\npaper_version = "26.3"\njava_minimum = 25\n'
                                  '[knowledge]\nrepo = "a/b"\n')
        self.write("modules/core/module.yml", "version: 1\nname: core\nagents: [recorder]\n")
        self.write("modules/core/agents/recorder.md", "x")
        self.write("modules/mobs/module.yml", "version: 1\nname: mobs\ndepends: [core]\nskills: [complex]\n"
                                              "agents: [modeller]\ncontent: content/mobs\n")
        self.write("modules/mobs/skills/complex/SKILL.md", "skill")
        self.write("modules/mobs/agents/modeller.md", "x")
        self.write("modules/mobs/knowledge/mob-one.md", ENTRY.format("One"))
        self.write("knowledge/shared-two.md", ENTRY.format("Two"))
        self.write("knowledge/README.md", "not an entry")

    def write(self, path, text):
        target = self.root / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text, encoding="utf-8")
        return target

    @property
    def modules(self):
        return load_modules(self.root)

    def infinity(self, *args):
        out = io.StringIO()
        with mock.patch("pathlib.Path.cwd", return_value=self.root), contextlib.redirect_stdout(out), \
                contextlib.redirect_stderr(out):
            return main(list(args)), out.getvalue()


class ManifestTest(Workspace):
    def test_a_good_workspace_has_no_problems(self):
        self.assertEqual(check(self.root, self.modules), [])

    def test_bad_lines_name_the_file_and_line(self):
        for text, expected in (("version: 1\nskils: [a]", "m.yml:2: unknown key 'skils'"),
                               ("skills: a", "m.yml:1: skills is a list"),
                               ("name: a\nname: b", "m.yml:2: name is set twice")):
            with self.assertRaisesRegex(InfinityError, expected):
                parse_manifest(text, "m.yml")

    def test_check_finds_what_is_missing_unlisted_and_shared(self):
        self.write("modules/core/module.yml", "version: 2\nname: kore\nagents: [recorder, ghost]\ndepends: [none]\njava: [nope]\n")
        self.write("modules/mobs/agents/extra.md", "x")
        self.write("modules/mobs/agents/recorder.md", "x")
        self.write("modules/mobs/module.yml", "version: 1\nname: mobs\nskills: [complex]\nagents: [modeller, recorder]\n")
        found = "\n".join(check(self.root, self.modules))
        for text in ("version is 2", "name is kore", "depends on none", "no agents/ghost.md", "java package nope",
                     "agents/extra.md isn't listed", "recorder also belongs to core"):
            self.assertIn(text, found)


class LinksTest(Workspace):
    def setUp(self):
        super().setUp()
        self.link = self.root / ".claude/skills/mobs-complex"

    def test_links_show_the_modules_files_and_are_made_once(self):
        self.assertIn(".claude/skills/mobs-complex: isn't linked", links.problems(self.root, self.modules))
        links.link_all(self.root, self.modules)
        self.assertEqual((self.link / "SKILL.md").read_text(), "skill")
        self.assertTrue((self.root / ".claude/agents/mobs/modeller.md").is_file())
        self.assertEqual(links.problems(self.root, self.modules), [])
        self.assertEqual(links.link_all(self.root, self.modules), [])

    def test_a_link_nothing_asks_for_goes_and_its_target_stays(self):
        links.link_all(self.root, self.modules)
        self.write("modules/mobs/module.yml", "version: 1\nname: mobs\nagents: [modeller]\n")
        self.assertEqual(links.link_all(self.root, self.modules), ["removed .claude/skills/mobs-complex", "removed .agents/skills/mobs-complex"])
        self.assertFalse(self.link.exists())
        self.assertTrue((self.root / "modules/mobs/skills/complex/SKILL.md").is_file())

    def test_the_users_own_links_and_folders_are_left_alone(self):
        with tempfile.TemporaryDirectory() as elsewhere:
            own = self.root / ".claude/skills/own"
            links._make(own, Path(elsewhere).resolve())
            links.link_all(self.root, self.modules)
            self.assertTrue(links.is_link(own))
            links._unlink(own)
        self.write(".claude/skills/mobs-complex2/SKILL.md", "x")
        links._unlink(self.link)
        self.write(".claude/skills/mobs-complex/SKILL.md", "a copy")
        self.assertIn(".claude/skills/mobs-complex: is a copy, not a link", links.problems(self.root, self.modules))
        with self.assertRaisesRegex(InfinityError, "real folder"):
            links.link_all(self.root, self.modules)
        self.assertEqual((self.link / "SKILL.md").read_text(), "a copy")

    def test_an_external_skill_is_linked_from_where_this_machine_keeps_it(self):
        self.write("modules/mobs/module.yml", "version: 1\nname: mobs\nskills: [complex]\nagents: [modeller]\nexternal-skills: [art]\n")
        self.assertIn("external skill art has no location", "\n".join(links.problems(self.root, self.modules)))
        with tempfile.TemporaryDirectory() as elsewhere:
            (Path(elsewhere) / "SKILL.md").write_text("art")
            save_external_skills(self.root, {"art": elsewhere})
            links.link_all(self.root, self.modules)
            link = self.root / ".claude/skills/mobs-art"
            self.assertEqual((link / "SKILL.md").read_text(), "art")
            links._unlink(link)
            self.assertTrue((Path(elsewhere) / "SKILL.md").is_file())


class CodexTest(Workspace):
    def setUp(self):
        super().setUp()
        self.text = '---\nname: {0}\ndescription: Says "hi": often\nmodel: sonnet\n{1}---\n\nUse C:\\new and """quotes""".\n'
        self.write("modules/core/agents/recorder.md", self.text.format("recorder", "tools: Read, Write\n"))
        self.write("modules/mobs/agents/modeller.md", self.text.format("modeller", ""))
        self.write(".claude/agents/judge.md", self.text.format("judge", "tools: Read, Grep\n"))

    def agent(self, name):
        return tomllib.loads((self.root / f".codex/agents/{name}.toml").read_text(encoding="utf-8"))

    def test_install_targets(self):
        for target in ("other", "codex", "both", "claude"):
            with self.subTest(target=target), contextlib.redirect_stdout(io.StringIO()):
                install.configure(self.root, target)
                self.assertEqual(self.infinity("modules", "check")[0], 0)
                self.assertEqual(self.infinity("modules", "link")[0], 0)
                self.assertEqual((self.root / ".claude/agents/core").exists(), target in ("both", "claude"))
                self.assertEqual((self.root / ".agents/skills/mobs-complex").exists(), target != "other")
                self.assertEqual((self.root / ".codex/agents/recorder.toml").exists(), target != "other")
        self.write(".codex/agents/recorder.toml", "local edit")
        self.assertEqual(self.infinity("modules", "link")[0], 0)
        install.configure(self.root, "other")
        self.assertEqual(self.infinity("modules", "check")[0], 0)

    def test_install_prompt_and_launcher(self):
        folder = self.root / "local bin"
        with mock.patch.object(sys, "argv", ["install.py", "--to", str(folder)]), \
                mock.patch.object(sys.stdin, "isatty", return_value=True), \
                mock.patch("builtins.input", side_effect=["invalid", "3"]), \
                mock.patch.object(install, "find_root", return_value=self.root), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(install.main(), 0)
        self.assertTrue((folder / "infinity").is_file())
        self.assertEqual((self.root / ".mcflow/infinity-target").read_text().strip(), "other")

    def test_codex_gets_every_skill(self):
        self.write(".claude/skills/verify/SKILL.md", "shared")
        links.link_all(self.root, self.modules)
        self.assertEqual((self.root / ".agents/skills/verify/SKILL.md").read_text(), "shared")
        self.assertEqual((self.root / ".agents/skills/mobs-complex/SKILL.md").read_text(), "skill")
        self.assertEqual(links.problems(self.root, self.modules), [])

    def test_agents_keep_their_words_and_lose_the_claude_model(self):
        codex.write_all(self.root, self.modules)
        agent = self.agent("recorder")
        self.assertEqual(agent, {"name": "recorder", "description": 'Says "hi": often',
                                 "developer_instructions": 'Use C:\\new and """quotes""".\n'})
        self.assertNotIn("Don't create", self.agent("modeller")["developer_instructions"])
        self.assertIn("Don't create", self.agent("judge")["developer_instructions"])
        self.assertEqual(codex.write_all(self.root, self.modules), [])

    def test_a_changed_agent_is_reported_and_a_removed_one_goes(self):
        codex.write_all(self.root, self.modules)
        own = self.write(".codex/agents/own.toml", 'name = "own"\n')
        self.write("modules/mobs/agents/modeller.md", self.text.format("modeller", "tools: Read\n"))
        (self.root / ".claude/agents/judge.md").unlink()
        self.assertEqual(codex.problems(self.root, self.modules),
                         [".codex/agents/modeller.toml: differs from its agent; run `infinity modules link`",
                          ".codex/agents/judge.toml: its agent is gone"])
        codex.write_all(self.root, self.modules)
        self.assertEqual(codex.problems(self.root, self.modules), [])
        self.assertTrue(own.is_file())

    def test_the_users_own_agent_is_never_overwritten(self):
        own = self.write(".codex/agents/judge.toml", 'name = "mine"\n')
        with self.assertRaisesRegex(InfinityError, "wasn't written by infinity"):
            codex.write_all(self.root, self.modules)
        self.assertEqual(own.read_text(), 'name = "mine"\n')


class KnowledgeTest(Workspace):
    def test_list_covers_every_module(self):
        code, out = self.infinity("kb", "list", "--json")
        self.assertEqual((code, [(r["module"], r["file"], r["applies"]) for r in json.loads(out)]),
                         (0, [("mobs", "mob-one.md", True), ("shared", "shared-two.md", True)]))

    def test_two_entries_with_one_name_are_refused(self):
        self.write("knowledge/mob-one.md", ENTRY.format("Copy"))
        code, out = self.infinity("kb", "validate")
        self.assertEqual(code, 1)
        self.assertIn("two entries are called mob-one.md", out)

    def test_changes_go_back_to_where_each_entry_lives(self):
        def pull(args, cwd, **_):
            (cwd / "knowledge/mob-one.md").write_text("updated", encoding="utf-8")
            (cwd / "knowledge/new.md").write_text("new", encoding="utf-8")
            (cwd / ".mcflow/kb.json").write_text("{}", encoding="utf-8")
            (cwd / ".mcflow/kb-conflicts").mkdir()
            (cwd / ".mcflow/kb-conflicts/shared-two.md").write_text("theirs", encoding="utf-8")
            return mock.Mock(returncode=0)

        (self.root / ".mcflow").mkdir()
        with mock.patch("infinity.kb.subprocess.run", side_effect=pull), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(kb.run(self.root, ["pull"]), 0)
        read = lambda path: (self.root / path).read_text(encoding="utf-8")
        self.assertEqual(read("modules/mobs/knowledge/mob-one.md"), "updated")
        self.assertFalse((self.root / "knowledge/mob-one.md").exists())
        self.assertEqual(read("knowledge/new.md"), "new")
        self.assertEqual(read("knowledge/shared-two.md"), ENTRY.format("Two"))
        self.assertEqual(read(".mcflow/kb-conflicts/shared-two.md"), "theirs")
        self.assertEqual(read(".mcflow/kb.json"), "{}")


class TaskTest(Workspace):
    def setUp(self):
        super().setUp()
        task.new(self.root, self.modules, "dragon", "mobs")

    def start(self, agent, *paths, uses=(), name="dragon", take_over=False):
        return task.start(self.root, self.modules, name, agent, list(paths), list(uses), take_over)

    def move(self, job, before, after):
        task.move(self.root, self.modules, "dragon", job, before, after, "note")

    def test_two_agents_never_get_the_same_file(self):
        self.start("modeller", "content/mobs/dragon/models")
        for path in ("content/mobs/dragon/models/a.bbmodel", "content/mobs/dragon", "Content/Mobs/Dragon/MODELS"):
            with self.assertRaisesRegex(InfinityError, "modeller .dragon job 1. is working on"):
                self.start("recorder", path)
        self.start("recorder", "content/mobs/dragon/models-notes.md")

    def test_files_keep_their_owner_after_the_report(self):
        self.start("modeller", "content/mobs/dragon/a")
        self.move(1, "running", "reported")
        with self.assertRaisesRegex(InfinityError, "owns; give the work to modeller"):
            self.start("recorder", "content/mobs/dragon/a")
        self.start("modeller", "content/mobs/dragon/a")
        self.move(2, "running", "failed")
        self.start("recorder", "content/mobs/dragon/a", take_over=True)

    def test_one_job_at_a_time_on_the_server_across_tasks(self):
        task.new(self.root, self.modules, "wolf", "mobs")
        self.start("modeller", uses=["server"])
        with self.assertRaisesRegex(InfinityError, "using the server"):
            self.start("recorder", uses=["server", "client"], name="wolf")
        self.start("recorder", uses=["client"], name="wolf")
        self.move(1, "running", "reported")
        self.start("modeller", uses=["server"], name="wolf")

    def test_the_users_files_and_outside_paths_are_refused(self):
        for path in ("assets/mobs/dragon", "../other", ".", "C:/Windows" if sys.platform == "win32" else "/etc"):
            with self.assertRaises(InfinityError):
                self.start("modeller", path)

    def test_an_unknown_agent_is_refused(self):
        with self.assertRaisesRegex(InfinityError, "no agent called modeler"):
            self.start("modeler", "content/mobs/dragon/a")

    def test_a_report_must_come_before_its_check(self):
        self.start("modeller", "content/mobs/dragon/a")
        with self.assertRaisesRegex(InfinityError, "is running, not reported"):
            self.move(1, "reported", "checked")

    def test_the_command_line_runs_a_task_through(self):
        for args in (("start", "dragon", "modeller", "content/mobs/dragon/a", "--uses", "client"),
                     ("report", "dragon", "1", "built"), ("check", "dragon", "1", "looked at it"),
                     ("approve", "dragon", "animation:idle", "love it")):
            code, out = self.infinity("task", *args)
            self.assertEqual(code, 0, out)
        self.assertIn("approved: animation:idle", out)
        self.assertIn("job 1 checked  modeller using client: content/mobs/dragon/a", out)
        self.assertEqual(self.infinity("task", "new", "dragon", "--module", "mobs")[0], 1)


class LearningTest(Workspace):
    def setUp(self):
        super().setUp()
        self.task_path = task.new(self.root, self.modules, "dragon", "mobs")

    def test_trap_keeps_existing_prose_and_updates_the_same_row(self):
        self.write("modules/mobs/skills/complex/traps.md", "# Traps\n\nEstablished advice.\n")
        self.write("build/check 7/report.json", "{}")
        args = ("task", "trap", "dragon", "missed-highlight", "--skill", "mobs/complex",
                "--symptom", "Highlights | missing", "--cause", "Wrong sheet",
                "--evidence", "build/check 7/report.json")
        self.assertEqual(self.infinity(*args, "--fix", "Move the glowing face")[0], 0)
        self.assertIn("already recorded", self.infinity(*args, "--fix", "Move the glowing face")[1])
        self.assertEqual(self.infinity(*args, "--fix", "Move every glowing face")[0], 0)
        traps = (self.root / "modules/mobs/skills/complex/traps.md").read_text(encoding="utf-8")
        self.assertIn("Established advice.", traps)
        self.assertEqual(traps.count("| `missed-highlight` |"), 1)
        self.assertIn("Highlights &#124; missing", traps)
        self.assertIn("Move every glowing face", traps)
        self.assertIn("../../../../build/check%207/report.json", traps)

    def test_trap_refuses_missing_evidence(self):
        code, output = self.infinity("task", "trap", "dragon", "unproven", "--skill", "mobs/complex",
                                     "--symptom", "Missing", "--cause", "Unknown", "--fix", "Retry",
                                     "--evidence", "missing.json")
        self.assertEqual(code, 1, output)
        self.assertIn("evidence must be a file", output)
        self.assertFalse((self.root / "modules/mobs/skills/complex/traps.md").exists())

    def test_postmortem_times_jobs_and_counts_review_revisions(self):
        with mock.patch("infinity.task._now", side_effect=["2026-12-19T10:00:00", "2026-12-19T10:01:30",
                                                         "2026-12-19T10:02:00"]):
            self.assertEqual(self.infinity("task", "start", "dragon", "modeller", "--stage", "Export")[0], 0)
            self.assertEqual(self.infinity("task", "fail", "dragon", "1", "Missing texture")[0], 0)
            task.start(self.root, self.modules, "dragon", "recorder", [], [])
        self.write("content/mobs/dragon/review/history.json",
                   json.dumps({"walk": [{"version": 1}, {"version": 2, "approval": "Approved"}]}))
        code, output = self.infinity("task", "postmortem", "dragon")
        self.assertEqual(code, 0, output)
        self.assertIn("| Export | 1 | 1m 30s |", output)
        self.assertIn("| recorder | 0 | — |", output)
        self.assertIn("| walk | 2 | 1 | v2, approved |", output)
        self.assertIn("Job 1 (Export). Missing texture", output)
        report = self.task_path.with_name("postmortem.md")
        self.assertFalse(report.exists())
        self.assertEqual(self.infinity("task", "postmortem", "dragon", "--write",
                                       "--finding", "Retry passed")[0], 0)
        self.assertIn("- Retry passed", report.read_text(encoding="utf-8"))


if __name__ == "__main__":
    unittest.main()
