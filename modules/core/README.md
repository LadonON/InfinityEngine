# core

The parts every kind of task needs: the orchestrator, the shared agents and the `infinity` command. The plan is in `DocV2.md`.

| Folder | What it has |
|---|---|
| `skills/orchestrator` | How the main session runs a task: who takes it, the brief, handing out work, approvals |
| `agents/` | `renderer`, `load-tester`, `recorder` |
| `tools/infinity` | The `infinity` command |

## infinity

Run the installer and choose Codex, Claude Code, Other or Both. It links the selected tools automatically. See the [setup guide](../../README.md) for command-line flags. The second command registers your external 3Dixel folder for mob work.

```
python modules/core/tools/infinity/install.py
infinity modules link --skill "3dixel=PATH_TO_FOLDER"
```

The launcher runs the code in this folder, so editing it needs no reinstall. Moving the workspace or removing that Python does: run `install.py` again.

| Command | What it does |
|---|---|
| `infinity modules` | Lists the modules and checks them and their links |
| `infinity kb ...` | mcflow's knowledge commands, over `knowledge/` and every module's |
| `infinity task ...` | What the orchestrator knows about a task: jobs, file owners, approvals |
| `infinity task trap ...` | Add or update a verified symptom, cause and fix in a skill's `traps.md` |
| `infinity task postmortem ...` | Report stage timing, review revisions and findings for a task |
| `infinity mobtool ...` | Runs a module's tool |
| `infinity doctor`, `infinity update` | mcflow's, plus the modules |
| anything else | Passed to mcflow |

Tests: `python -m unittest discover -s tests`, from `modules/core/tools/infinity`.

## After a task

Use `infinity task start --stage <name>` when several roles work on the same stage. The postmortem groups their jobs under that name. Older jobs are grouped by agent. Timings are elapsed between each job's start and its report or failure. Concurrent jobs can overlap, and late reports include the wait before they were filed.

```
infinity task trap dragon missing-glow --skill mobs/complex-mobs --symptom "The muzzle is dark" --cause "The glowing faces were split by an alpha mask" --fix "Keep all faces of each glowing cube on the emissive sheet" --evidence build/dragon/handoff/report.json
infinity task postmortem dragon --finding "Review glow at night before approving the handoff" --write
```

Use the same trap ID to update a row. Repeat `--evidence` to link more proof. The postmortem prints to the terminal by default. Pass `--write` to generate `postmortem.md` beside `task.json`. Repeat `--finding` for findings you want the report to include. Supply those findings again when regenerating the file.

## Adding a module

1. Make `modules/<name>/` with the folders it needs: `skills/`, `agents/`, `tools/`, `knowledge/`, `research/`.
2. Write its `module.yml`. Copy `modules/mobs/module.yml` and change it; `infinity modules check` names anything missing or misspelled.
3. Give each skill the name `<module>-<skill>` in its SKILL.md.
4. Run `infinity modules link`, then start a new Claude or Codex session. Agents load only when a session starts.

`.claude/` and `.agents/skills/` hold links to the modules. `.codex/agents/` holds TOML versions of the agents, because Codex can't read the Markdown ones: run `infinity modules link` again after changing an agent. `infinity modules check` names any that are out of date. Edit the files here, never through a copy.
