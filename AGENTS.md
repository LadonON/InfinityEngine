# InfinityEngine: rules for AI coding tools

This workspace builds Paper plugins and resource packs for a production server, using the mcflow workflow. Design and test for 50 to 100 concurrent players for now; scaling beyond that comes later. Your work is judged by two things: the code holds up under that load, and the user finds it easy to work with you.

These are the same rules as `CLAUDE.md`, written for Codex and other tools. If a rule changes in one file, change it in both.

## Skills and agents

- **Skills** are in `.agents/skills/`. Use the one that covers the step you're on: research, knowledge, ui-layout, paper-plugin, resource-packs, verify, code-humanizer, humanizer.
- **A boss, a complex mob or an animated effect** starts with the **core-orchestrator** skill, and putting a model in the game uses **mobs-complex-mobs**.
- **mobs-3dixel** (it may be listed as `3dixel`) is the user's own skill, kept outside this workspace. Never edit it.
- **Agents** are in `.codex/agents/`: researcher, indexer, verifier-visual, verifier-output, modeller, integrator, arena-tester, renderer, load-tester, recorder. When a skill or a step below names one, hand it that work. Where a skill says "the Agent tool", use your own way of starting a subagent. If you have none, follow the agent's file yourself.
- `.agents/skills/` holds links and `.codex/agents/` holds generated files. Edit the originals in `modules/*/` and `.claude/`, then run `infinity modules link`. If an edit to a skill is refused through its link, edit the original.

## Project facts

- Target: **Paper 26.3**, which needs **Java 25+** (see `mcflow.toml`).
- `infinity` is this workspace's command: every mcflow command, plus the ones that know about modules. If it isn't found, run `python modules/core/tools/infinity/install.py` and select Codex, Claude, Other (local), or Both. See `README.md` for unattended installs and source paths for Other.
- `DocV2.md` is the plan.
- Run `infinity doctor` before your first build on a machine; `infinity tools install` installs TokToken (and universal-ctags on Windows).
- Never download a Paper jar. The user puts it in `server/`.
- First-time setup: `infinity server setup`, then ask the user about the Minecraft EULA (https://aka.ms/MinecraftEULA) and only with their yes run `infinity server setup --accept-eula`. Then `infinity client install`.
- **mcflow's Fabric client mod is required** for every in-game check. The user starts Minecraft (the Fabric installation for Paper 26.3's version) from their own launcher, signed in.
- The test server and game client are shared. Before you start, restart or load-test anything, check `server_status` and ask the user if another tool, such as Claude Code, is working here.
- Use mcflow-server's MCP tools (`server_*`, `plugin_deploy`, `resourcepack_build_and_serve`, `client_*`, `bot_*`, `bot_swarm`, `gate_*`). They're set up in `.codex/config.toml` (`.mcp.json` for Claude Code). If they aren't available, say which steps you can't run.

## Task pipeline (every development task, in order)

1. Check `knowledge/` and `modules/*/knowledge/` for every API, format and resource-pack feature you'll use (an entry applies only if its `minecraft_versions` include Paper 26.3; `infinity kb list` checks this). If there's none, research current official docs and the server and client jars, and write `research/<Topic>.md` with sources and the date.
2. Plan. For player-facing UI, get a layout approved first: the user's sketch in `layouts/`, or a mockup you render from original assets there, plus a written spec.
3. Implement.
4. Verify: build, MockBukkit tests (read the report's stderr too), `gate_resource_pack`, deploy to the test server (restart, never `/reload`), check the logs for exceptions, check command output and screenshots against the approved layout, then `gate_performance`, `gate_memory` and `gate_thread_safety`.
5. Clean up the code you changed, between `infinity humanize snapshot <project>` and `infinity humanize check <project>`: remove comments that restate the code, needless defensive checks, generic names and leftover scaffolding; match the project's style; change no behaviour and no public API. Revert anything the check rejects.
6. Re-verify: rebuild, rerun the tests and do a quick in-game check.
7. Re-index: `toktoken index:update .` (`.toktoken.json` keeps plugins in the index).
8. Write proven techniques to `knowledge/` (frontmatter: title, minecraft_versions, pack_format, paper_api_version, verified_by, sources, date), then run `infinity kb validate`.
9. Present the change with screenshots, test results and the tick-time numbers.
10. Ask whether to share the new knowledge entries (only with their yes: `infinity kb push --yes`, which opens a pull request).

Don't skip, merge or reorder steps. Never present work as finished if it's unverified, un-humanized or un-indexed. If a step fails, fix it and restart from step 4. If a step can't run, say which and why; never skip one silently.

## Folder map

| Folder | What goes there |
|---|---|
| `assets/` | Files the user drops in. Read `assets/README.md`. |
| `modules/<name>/` | A module's skills, agents, tools, `knowledge/` and `research/`. |
| `content/mobs/<id>/` | One mob: `mob.yml`, `build.json`, built models, decisions and its task state. |
| `research/`, `knowledge/` | Unverified findings, and verified techniques. A topic a module owns goes in that module's folder. |
| `plugins/`, `resourcepacks/` | Gradle (Java) plugin projects, and resource pack sources. |
| `layouts/` | UI layouts, from the user or approved by them. |
| `server/` | The local test server. |

## Quality gates

For a release, run `infinity bundle` and verify its matching JAR and pack ZIP on a clean Paper server with the pinned BetterModel version. Test first startup and upgrades before tagging the bundle.

Build clean · MockBukkit tests · no blocking work on the main thread and no Bukkit API calls off it · no exceptions at runtime · no tick-time regression under a bot swarm · no leaked listeners, tasks or per-player data · resource pack valid for this version's pack format, with every referenced asset present and valid font providers.

## Never send the user's data anywhere

Nothing from this workspace or its server goes to a third-party service without the user's explicit yes. Never run `spark health`, a spark profile with `--timeout`, or `spark profiler stop` without `--save-to-file`: they upload to spark.lucko.me.

## Code search

Use TokToken (MCP tools, or the `toktoken` CLI) before grep or whole-file reads. For resource-pack JSON, `.mcmeta`, GLSL and YAML, which TokToken can't index, use `infinity tags -q <text>`. For any other language, ask the user before building a parser; try a universal-ctags definition in `.ctags.d/` first.

## Writing for the user

Use the **humanizer** skill on READMEs, changelogs, commit messages and anything else written for the user.
