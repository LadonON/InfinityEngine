# Infinity Engine V2: plan

V1 (`Doc.md`) built the engine: the Infinity Engine plugin on BetterModel, mobtool, and the complex-mobs skill. It proved that a finished `.bbmodel` can become a working mob with no Java changes.

V2 is one workflow for the daunting development tasks that most developers struggle with. Complex mobs are the first and hardest of them: a dragon boss needs models, animations, combat, tuning and load testing, and each step depends on the ones before it.

Take that dragon. A user tells Claude "I want to make a dragon boss in Minecraft". Claude gathers what it needs, makes the models and animations with 3Dixel, reviews them with the user until they're satisfied, and then builds, tests and tunes the boss in game with Infinity Engine and mcflow. The aim is fast, repeatable development, improved by what each task teaches us.

The final deliverable is one bundled plugin: a single jar with every module built in (core, complex mobs, and any added later) and everything the user asked for. If they want a boss, the boss is in it, along with any menus and features that mcflow adds for the same request. The resource pack and BetterModel are separate files, and the plugin can optionally host the pack itself (section 3.3).

It is a single workflow, not a set of workflows: every task goes through the same stages (section 1), with the same agents (section 2). A task that doesn't need models skips the model stages.

mcflow covers everything else: UI, menus, ordinary plugins and resource packs, and the extras a project may want. It was the prototype for Infinity Engine. V2 keeps its tools (server control, the real client, screenshots, bot swarms, the gates) and adds the tools in section 4, which mcflow tasks can use too. Section 4.0 says how a task is routed between the two, and section 4.17 how the knowledge base grows with them.

---

## 1. The workflow

Every Infinity Engine task goes through these stages. The examples are for a boss, the first kind of task; a task without models skips 1.2 and 1.3.

### 1.1 Intake

Claude asks, in one batch, for what the task needs. For a boss that is:

- a reference image;
- a detailed description of the boss;
- the target player count;
- the animations the user wants, and what each should look like;
- how the textures should behave (glow, animated parts, changes between phases);
- size in blocks, the arena, the attacks and how each one is telegraphed, and the phases;
- anything else the user wants in the finished plugin, such as menus, commands, items or a custom boss bar.

The user decides the animations and textures. Nothing in this plan, the skills or the project docs adds animations or requires a set of them. The tools work with whatever the user asks for.

The answers are saved as the task's brief (for a boss, `content/mobs/<id>/brief.yml`). Everything the user asked for also goes on the bundle's contents list (3.3), which the finished plugin is checked against. The budget calculator (4.1) turns the player count into limits that 3Dixel models within.

### 1.2 Models and animations

3Dixel makes the models and animations: boxes and textures written in code, with its own renderer and its own rules for each kind of creature. It's the user's skill, linked into the workspace as `mobs-3dixel` and never edited here. What it does and doesn't cover is in `modules/mobs/research/3Dixel to BetterModel.md`.

The work lives in `content/mobs/<id>/art/`: code in `src/`, pictures beside it, and the exported `.bbmodel` files in `blockbench/`, which `build.json` names as its source. Originals the user makes themselves still go in `assets/`, untouched.

3Dixel has no exporter, so the workflow adds one (4.18). The engine-readiness linter (4.2) runs on every export, so problems that would break the boss in game are caught while it's still being modelled.

### 1.3 Review

1. Every animation is rendered (4.4) and shown to the user on one review page.
2. The user comments on one animation, several, or all of them.
3. Claude edits what was asked for, re-renders only those animations (or all of them, if the user asked for all), and shows them again next to the previous version.
4. Repeat until the user says they're satisfied.

The revision tracker (4.5) keeps every note, version and approval.

### 1.4 In-game development

Once the user approves, the boss goes into the game:

1. Handoff (4.6): build, sync, pack, spawn in a test arena, and compare in-game screenshots with the approved renders.
2. The animation analyzer (4.3) fills in walk speed, hit windows, impact points, dash curves and reach in `mob.yml`.
3. The video recorder (4.7) and the live mob check (4.8) show how it really runs.
4. Combat bots fight it (4.10) and the fight report (4.11) gives balance numbers. The user plays it and gives feel notes.
5. A load run at the brief's player count (4.12) and the usual gates.

### 1.5 Bundle and deliver

1. The bundle builder (4.16) builds every module and everything on the contents list into one plugin jar, and writes the matching resource pack as a separate zip.
2. The jar, the pack and BetterModel are installed on a clean test server, without the workspace's own copies of the mobs, configs or pack, and checked again: every item on the list is there and works.
3. The user gets the jar and the resource pack zip, with install steps (including BetterModel) and test results.

A task isn't finished until this set passes. Loose mob folders are working files, not the deliverable.

This stage is built last, in milestone 11. Until then a task ends with the boss running on the test server.

### 1.6 After each task

The trap recorder (4.14) and the postmortem (4.15) feed what went wrong back into the skills and tools.

---

## 2. Agents

One orchestrator hands work to agents with narrow jobs.

| Agent | Job | Module |
|---|---|---|
| Orchestrator | Talks with the user, owns the brief and the approval state, assigns work, decides what runs in parallel. The only agent that asks the user anything. It's the main session, following the `core-orchestrator` skill. | core |
| `modeller` | Builds and edits models and animations with 3Dixel, and exports them. One per animation when edits don't depend on each other. | mobs |
| `renderer` | Renders animations, builds the review page, logs the user's notes per animation. | core |
| `integrator` | Runs the analyzer, writes `mob.yml`, does the handoff into Infinity Engine. | mobs |
| `arena-tester` | Builds arenas, runs combat bots and the video recorder, writes fight reports. | mobs |
| `load-tester` | Load runs and cost reports. | core |
| Verifiers | `verifier-visual` and `verifier-output`, as in V1. | mcflow |
| `recorder` | Records traps and decisions, writes the postmortem. | core |
| Packager | Keeps the contents list in step with the brief, builds the bundled plugin and runs the clean-server check. Added with the bundle builder in milestone 11. | core |

`infinity task` keeps the state in `content/mobs/<id>/task.json`: approvals in the user's words, which agent owns which files, and what's running. It refuses to hand out a file another agent owns, or the test server or game client while another job has it.

**Rules**

- Each file has one owning agent. Two agents never edit the same file.
- There is one test server and one game client on this machine. In-game work (tests, recording, load runs) takes turns, and the orchestrator schedules it.
- Work runs in parallel where it can. While the user reviews renders, the integrator drafts `mob.yml` from approved animations and the arena agent builds the arena from the brief.
- An agent's report is checked before the orchestrator tells the user something is done.
- CLAUDE.md's pipeline still applies to every task that changes code.

---

## 3. Targets and modules

### 3.1 Targets

- **Players:** 50 to 100 on the server (decided 2026-12-17). Scaling beyond that comes later.
- **Engine:** Infinity Engine stays on BetterModel. If a feature can't be done through BetterModel, record what blocked it in `knowledge/`; replacing it is a question for the user only if those records add up.
- **Engine features:** sounds, particles, hit effects, hurt reactions, ranged attacks, more behaviours and movement, summons, spawn rules and arenas, UI and boss bars, bone hitboxes, and animated textures and weapons. These are planned in `Doc.md` milestone 8 and are part of V2.

### 3.2 Modules

The workflow is split into modules so the tooling can grow one area at a time. `core` is the workflow itself; every other module adds what one kind of task needs. Complex mobs are the first module. A UI kit, for example, would later become `modules/ui/`.

```
modules/
  core/     the workflow: orchestrator, intake, review, checks every task needs
  mobs/     complex mobs
  ui/       later
```

Every module has the same shape, so adding one means following the pattern:

```
modules/<name>/
  module.yml    name, the tasks it takes, its tools, skills and agents, its Java packages in the plugin, what it depends on
  README.md     the module's plan and how it works
  skills/       its skills, each with its own traps.md (symptom, cause and fix)
  agents/       its agent definitions
  tools/        its tools
  knowledge/    its proven entries
  research/     its unproven findings
```

**What goes where**

| Module | Tools (section 4) | Also |
|---|---|---|
| core | Review renderer (4.4), revision tracker (4.5), video recorder (4.7), load runner (4.12), cost report (4.13), trap recorder (4.14), postmortem (4.15), `infinity` itself, bundle builder (4.16) | The orchestrator, intake, agent rules (section 2), the verifiers, the rules for how modules plug in, and the plugin's shared code, including optional pack hosting (3.3) |
| mobs | Budget calculator (4.1), engine-readiness linter (4.2), animation analyzer (4.3), 3Dixel exporter (4.18), handoff (4.6), live mob check (4.8), arena generator (4.9), combat bots (4.10), fight report (4.11) | mobtool, the complex-mobs skill, the link to the 3Dixel skill, the BetterModel and `.bbmodel` knowledge entries, and the engine features from `Doc.md` milestone 8 |

**The `infinity` command (decided 2026-12-17).** Infinity Engine has its own command line, `infinity`, built on mcflow. Every mcflow command also works as `infinity <command>`, and the module-aware versions below replace the mcflow ones, so nothing has to be copied and kept in step:

- `infinity kb list`, `validate` and `push` read `modules/*/knowledge/` as well as `knowledge/`. mcflow's own `kb` reads only the top level of `knowledge/`: an entry put in a subfolder was ignored (checked 2026-12-17).
- `infinity modules` lists and checks the modules. `infinity modules link` links each module's skills into `.claude/skills/` with the module name in front (`mobs-complex-mobs`), and its agents as one folder, `.claude/agents/<module>/`. They are links, not copies, so they can't drift. Claude Code loads both through directory links on Windows (checked 2026-12-19). Since 2026-12-20 it also sets up Codex: links to every skill in `.agents/skills/`, and each agent written as TOML in `.codex/agents/`. Not yet tried in Codex itself.
- A skill kept outside the workspace, such as 3Dixel, is named in `module.yml` under `external-skills`. Where it is on this machine goes in `.mcflow/infinity.json`.
- `infinity task` is the orchestrator's state (section 2).
- `infinity mobtool ...` runs a module's own tool from any folder.
- `infinity doctor` runs mcflow's checks and also checks that every module's tools are installed.
- New tools add their commands under `infinity` (for example `infinity record` for the video recorder).
- It's installed with `python modules/core/tools/infinity/install.py`, which puts a launcher next to mcflow's.
- Where a change has to be made inside mcflow itself, it is proposed to mcflow's repository as a pull request, only with the user's yes, as CLAUDE.md already says for mcflow changes.
- CLAUDE.md, AGENTS.md, the skills and the agent definitions use `infinity` commands (switched in milestone 1).

**What stays where it is**

- The plugin stays in `plugins/infinityengine/`, where `plugin_deploy` expects it, and so do `resourcepacks/` and `server/`. A module's `module.yml` points to them.
- Mob content is in `content/mobs/<id>/` (moved from `mobs/<id>/` in milestone 1), so it isn't confused with `modules/mobs/`.
- `assets/` stays the user's, and is never edited.

**One plugin, always (decided 2026-12-19; replaces "one plugin for now" from 2026-12-17).** Every module's server code is built into the one Infinity Engine plugin, and so is every module added later. It isn't split into per-module plugins. Keep the Java packages tidy: code shared by every kind of task (engine adapter, timelines, effects, placement, commands, pack hosting) apart from module code (for mobs, `mob/` and `attack/`). A new module adds its own package, and its `module.yml` names it.

### 3.3 The final deliverable: one bundled plugin (decided 2026-12-19)

Each project ends in one plugin jar with every module and everything the user asked for in it, whether Infinity Engine or mcflow made it. Two things stay outside the jar: the resource pack and BetterModel.

| File | What it is |
|---|---|
| Plugin jar | Every module, plus the project's content and features |
| Resource pack zip | Separate, built with the jar and carrying the same version |
| BetterModel | Separate required plugin, installed next to the jar at the pinned version |

The bundling and the pack hosting are milestone 11.

**What goes in the jar**

- The server code of every module: `core`, `mobs`, and any added in the future. All of them are always included, whatever the project uses. A module's workspace side (its skills, agents, offline tools such as mobtool, knowledge and research) is for development and stays out.
- The project's mobs: each `mob.yml`, its models and effects, and its spawn and arena definitions.
- The plugin features mcflow builds for the project: menus, commands, items, boss bars and other UI.
- Default configs, and a manifest with the version, the modules, the contents list and the hash of the matching resource pack.

**Rules**

- The contents list covers the project's content and features, not the modules. It comes from the brief and the user approves it. Only what's on it goes in. Vaelen, the hound and the `test_*` attacks stay out unless the user asks for them.
- There is one bundle per project. A second boss or a new menu goes into the same jar as a new version. Two bundles on one server would each carry their own copy of the engine and clash.
- mcflow features for a project are built as part of the bundled plugin, not as separate plugins.
- Content stays data inside the jar. Adding a mob still needs no Java changes, only a rebuild of the bundle.
- On first start the plugin unpacks its content and default configs. An update never overwrites a setting the server owner changed.
- `assets/`, test content and workspace files never go in.
- If BetterModel is missing or the wrong version, the plugin says so clearly in the log.
- **[prove]** that the bundle can give BetterModel its models early enough on first start to load them without a second restart.

**The resource pack and optional local hosting**

The pack is one merged zip: the generated model pack plus the project's sounds, fonts, glyphs and textures. The plugin can host it from the server itself, so the user doesn't need an outside host. This is part of `core` and is optional:

- It's off by default and turned on in the config. When it's off, the user hosts the zip wherever they like, and the plugin opens no port.
- When it's on, the user puts the zip in the plugin's folder. The plugin serves that one file over HTTP and sends players its URL and hash when they join.
- The config sets the port and the public address players connect to. The port has to be open to players, and the install steps say how to check that.
- It serves only the pack, never other files from the server, and limits simultaneous downloads. File and network work stays off the main thread.
- If the port is taken or the zip is missing, the plugin logs a clear message and keeps running. If the zip's hash differs from the manifest's, it logs a warning and still serves the zip with its real hash, because the user may have merged in their own pack.

---

## 4. Tools

### 4.0 Infinity Engine or mcflow

The orchestrator decides at intake, and tells the user which one a task goes to. It reads each module's `module.yml` to see which tasks the modules take, so adding a module adds what Infinity Engine can do without changing the orchestrator.

- **Infinity Engine** takes a task that needs new models or animations, engine work in the plugin, and long rounds of in-game testing and tuning. Complex mobs and bosses are the first such task.
- **mcflow** takes everything else: UI and menus (through the ui-layout skill), ordinary plugin features, resource-pack work, and the extras a project may want.
- One request can need both. A boss with a custom boss bar is an Infinity Engine task whose boss bar goes through mcflow's ui-layout flow.
- The routing decides how each part is made, not how it's delivered. Both kinds of work end up in the project's one bundled plugin (3.3).
- If it's unclear which one fits, the orchestrator asks the user.

The tools below belong to Infinity Engine modules (section 3.2), but they install into the workspace like mcflow's own tools, so mcflow tasks can use them too (the video recorder, combat bots, load runner and live checks, for example).

"Extends" means an existing tool grows; "new" means it doesn't exist yet. Each row says which V1 problem it comes from.

### Intake

| # | Tool | Status | What it does | From V1 |
|---|---|---|---|---|
| 4.1 | Budget calculator | new | Turns the player count and bosses alive at once into limits on bones, display parts, effect sizes and particles, given to 3Dixel before modelling. | Vaelen's effects were built at 195 to 309 parts, then needed a display cap afterwards. |

### Models and animations

| # | Tool | Status | What it does | From V1 |
|---|---|---|---|---|
| 4.2 | Engine-readiness linter | extends `mobtool lint` | Runs on every export, next to 3Dixel's own checks (pixel size, flicker, ground level), which it doesn't repeat. Checks faint pixels Minecraft won't draw, glow texture naming, feet on the ground, origin and forward direction, hitbox and held-item bone tags, and the bone budget. Checks only that the animations the user asked for exist, never that a fixed set does. | Each of these cost a round trip on Vaelen or the hound. |
| 4.3 | Animation analyzer | extends `mobtool stride` | Reads bone paths and derives walk speed from the stride, hit windows and impact points from the weapon's path, dash distance curves, and reach. Also runs 3Dixel's motion checks on any model: pops, ground, loop seam and foot slide. Writes the numbers into `mob.yml`. | Done by hand for Vaelen's hit windows and slam offsets. |
| 4.4 | Review renderer | extends 3Dixel's `render.py` and `anim.py` | 3Dixel already renders stills, GIFs and numbered frame sheets. This adds times in seconds, a block grid, a player silhouette for scale, optional hit-window markers, Minecraft-like day and night lighting, and one review page. It renders the exported `.bbmodel`, so the user approves what the game will get. | In-game looks were compared by hand with Blockbench renders. |
| 4.5 | Revision tracker | extends `infinity task` | 3Dixel keeps old versions of the code and pictures; `infinity task` keeps approvals. This adds, per animation: version, the user's notes with times ("at 1.2 s the tail clips"), approval. Re-renders only what changed, shows old next to new, and writes the notes into `decisions.md`. | Decisions were collected by hand. |
| 4.18 | 3Dixel exporter | new | One shared exporter from a 3Dixel model and its poses to `.bbmodel`, replacing the script each project writes. Takes a bone list (name, parent, pivot, parts), bakes at 50 fps, thins the keys, packs the textures. Names glow sheets `_e`, writes glow pixels solid and exports attacks as play-once, so `build` has nothing to repair. Reads its own file back and compares it with the source. Writes ground speed and loop modes beside it for the analyzer. | Vaelen, the hound and the worm each have their own exporter. Vaelen's and the hound's have the same glow faults. |

### Handoff and in-game checks

| # | Tool | Status | What it does | From V1 |
|---|---|---|---|---|
| 4.6 | One-command handoff | new | Build, sync, pack, refresh, spawn in the test arena, screenshot at the review renders' angles and lighting, and flag mismatches with an image diff. | Milestones 1 and 7 compared screenshots by hand. |
| 4.7 | In-game video recorder | new | Started and stopped by command, lined up with the fight log. Saves a video for the user, and for Claude extracts frames at a set rate plus extra frames around hit windows, phase changes and deaths, as timestamped contact sheets. Flags sharp changes between frames (stutters, pops, a frozen model). | mcflow takes stills only, and `/ie pose` can't jump to a time. |
| 4.8 | Live mob check (`/ie doctor <mob>`) | new | Checks a spawned mob for: base entity showing, dark textures at night, walk speed against stride, hitbox against model size, display count against budget, pack version. | Each was traced by hand at least once. |

### Fight tuning

| # | Tool | Status | What it does | From V1 |
|---|---|---|---|---|
| 4.9 | Test-arena generator | new | Builds the arena from the brief (size, obstacles, water), with a reset command and fixed camera points. | No arenas existed, so dash edges are still unchecked. |
| 4.10 | Combat bots | extends `bot_swarm` | Bots that strafe, attack, jump ground waves and try to dodge telegraphs. | `bot_swarm` only stands still or wanders; balance is still TODO. |
| 4.11 | Fight report | extends IE's combat log | One page per fight: attacks, hits, damage taken per attack, unavoidable attacks, phase change, time to kill, deaths. | Balance numbers had no data behind them. |

### Load

| # | Tool | Status | What it does | From V1 |
|---|---|---|---|---|
| 4.12 | Load runner | extends `gate_performance` | Runs the brief's player count against the boss in its arena, compared with a baseline saved per mob. Splits bots across processes. Checks the machine's state first (client open, power source, other load) and says when a result isn't trustworthy. | One bot process failed at 50 bots; runs varied with the client and power state. |
| 4.13 | Cost report | new | Packets per second per player, display count and tick time per mob, against the budget from 4.1. | Network cost was measured once, by hand, in milestone 6. |

### Learning and packaging

| # | Tool | Status | What it does | From V1 |
|---|---|---|---|---|
| 4.14 | Trap recorder | new | Every failure and its fix becomes a symptom and cause row in the skill's `traps.md`. | The hound's 16 findings were turned into fixes by hand. |
| 4.15 | Postmortem | new | After each boss: time per stage, review cycles, what went wrong. Shows where the workflow is slow. | No record of where time went. |
| 4.16 | Bundle builder (`infinity bundle`) | new | Builds the final deliverable (3.3): one versioned plugin jar with every module, the project's mobs, the mcflow features and the default configs, plus the matching resource pack as a separate zip. Fails if a module or anything on the contents list is missing, or anything not on it got in. Then runs the clean-server check from 1.5. | Mobs exist only in this workspace, and the plugin, mobs and pack are installed separately. |

### 4.17 Knowledge

The knowledge base grows with the tools. A capability is not done until what it proved is in its module's `knowledge/` folder.

- Entries live with their module: `modules/core/knowledge/` for the workflow, `modules/mobs/knowledge/` for mobs, and so on. Entries about Paper or the game in general that no module owns stay in the top-level `knowledge/`.
- Each new tool or engine feature ships with verified entries for what it relies on (APIs, file formats, 3Dixel output, BetterModel behaviour), written with the **knowledge** skill and checked with `infinity kb validate`.
- The trap recorder (4.14) turns each failure into a row in the relevant skill, and into a knowledge entry once the fix is proven.
- Unproven findings stay in the module's `research/` until a test or an in-game check proves them.
- Skills are updated with the tools: the complex-mobs skill for the boss workflow, and mcflow's own skills (verify, resource-packs, paper-plugin) when a tool changes how they work.
- New entries are shared with `infinity kb push --yes` only after the user says yes. Until then they stay local, as decided in V1.

---

## 5. Milestones

Each milestone goes through the CLAUDE.md pipeline and stops at its checkpoint. Each one also updates `knowledge/` and the skills it changes (4.17).

### 0. 3Dixel and the plan (done 2026-12-19)
- Read the user's 3Dixel skill and listed what it already does, so section 4 doesn't duplicate it.
- Researched how its output reaches BetterModel: `modules/mobs/research/3Dixel to BetterModel.md`.
- Corrected this plan: 4.4 and 4.5 extend 3Dixel instead of starting over, 4.2 and 4.3 leave its checks to it, and 4.18 is new because 3Dixel has no exporter.

**Checkpoint:** this plan, and the open questions in section 7.

### 1. Modules, orchestrator and agents (done 2026-12-19)
- `modules/core/` and `modules/mobs/` with their `module.yml` files (section 3.2).
- Moved into `modules/mobs/`: mobtool, the complex-mobs skill and its references, and the mob knowledge and research entries. General Paper research (particles, sounds, hit effects, projectile collision) stays in `research/`. Mob content moved to `content/mobs/`.
- The `infinity` command on mcflow: module-aware `kb`, `modules`, `doctor` and `update`, `task` for the orchestrator, and every mcflow command passed through. Nothing had to change inside mcflow.
- Agent definitions for section 2, except the packager.

**Done when:** `infinity kb list` and `validate` show the module entries, the module skills load in a fresh session, Vaelen and the hound still spawn and pass their gates after the move, and a dry run hands work to every agent and collects their reports, with no file touched by two agents.

**Result:** all met; see `server/screenshots/after-module-move/evidence.md` and the dry run's `content/mobs/dry_run_crate/`.

### 2. Intake and review
- Brief questionnaire, budget calculator (4.1), review renderer (4.4), revision tracker (4.5).

**Done when:** an existing model (the hound) goes through a full review cycle: render, notes on one animation, re-render of that one only, approval.

### 3. Export, model checks and analysis
- 3Dixel exporter (4.18), engine-readiness linter (4.2), animation analyzer (4.3).

**Done when:** the shared exporter rebuilds the hound from its 3Dixel source with no faults for `build` to repair, and it looks the same in game; the analyzer reproduces Vaelen's hand-measured hit windows and the hound's walk speed within tolerance.

### 4. Handoff and in-game checks
- One-command handoff (4.6), video recorder (4.7), live mob check (4.8).

**Done when:** an approved model reaches the arena with one command, the image diff passes, and a recorded attack gives readable contact sheets.

### 5. Fight tuning
- Arena generator (4.9), combat bots (4.10), fight report (4.11).

**Done when:** bots fight Vaelen to a finish and the report gives time to kill and damage per attack.

### 6. Load
- Load runner (4.12), cost report (4.13).
- Before a load run, the load runner measures the machine's sustained processor speed and refuses to judge a throttled one. A slowed laptop froze the server while bots joined (`server/screenshots/join-freeze/evidence.md`).

**Done when:** 50 bots (and 100, if the machine allows) run against one boss without the bot harness being the bottleneck.

### 7. Engine features
- `Doc.md` milestone 8. It can run alongside milestones 2 to 6, since it touches the plugin and they touch the tools.

### 8. Learning
- `infinity task trap` records a symptom, cause, fix and local evidence in the owning skill's `traps.md`.
- `infinity task postmortem` reports stage timing, review cycles and findings from a task. The [V2 workflow postmortem](content/mobs/workflow_v2/postmortem.md) records the Hound and Vaelen trial.

### 9. End-to-end test

- In a fresh session, a user asks for a new boss (a dragon) and the whole workflow runs: intake, 3Dixel, review until satisfied, in-game development, tuning, load, postmortem. The request also includes one mcflow feature, such as a menu, so both kinds of work are tested together. No Java changes for the boss.

**Checkpoint:** the boss and the mcflow feature running on the test server, the postmortem, and the fixes it led to.

### 10. Production readiness

Everything up to milestone 9 runs on the local test server. This step makes the plugin, its modules and the resource pack safe to run on the real server for 50 to 100 players.

- **Load on real hardware.** Run the load runner (4.12) at 50 and 100 players on server hardware, or a copy of it, with the bots on a separate machine. Recheck the removal stalls seen on the laptop (`modules/mobs/knowledge/infinityengine-load-26-3.md`). Record the baselines the production server is compared against from then on.
- **Soak test.** Bosses spawning, fighting, dying and unloading for several hours with players joining and leaving. `gate_memory` stays flat and no tasks, listeners or models leak.
- **Failure and recovery.** A crash, a hard stop, a restart mid-fight and a full world reload all leave every mob either restored exactly once or removed, with nothing duplicated or stuck.
- **Compatibility.** Merge the resource pack with the production server's own pack, if it has one. Test alongside the production plugin list. Pin and record the Paper, BetterModel and Java versions, and how to upgrade each.
- **Configuration.** Every setting has a safe default and is documented: display caps, animation range, removals per tick, particle and projectile limits. A bad `mob.yml` or `spawns/*.yml` disables only that mob or spawn, logs a clear error and never stops the plugin.
- **Schema versions.** `mob.yml` and `module.yml` carry a version number, and older files keep loading or get a clear message saying how to update them.
- **Permissions and safety.** Every `/ie` command has a permission node; debug, pose and force commands are for operators only. Nothing is sent to third-party services, and the resource pack is hosted where the user chooses.
- **Logging and monitoring.** Normal play logs nothing at INFO level beyond startup. `/ie stats` and the cost report (4.13) are the health checks, with written thresholds for when to act.
- **Docs for the server team.** How to install, configure, add a boss and read the health checks, written for someone who didn't build it.

**Checkpoint:** a production checklist with every item ticked or explained, load and soak results from real hardware, and the user's go-ahead to deploy.

### 11. The bundled plugin and pack hosting

The last step turns the workspace's work into the final deliverable (3.3): one plugin jar with every module and the project's content, the resource pack as a separate zip, and BetterModel as a separate plugin.

- **Research and prove** the open points in 3.3: handing models to BetterModel on first start without a second restart, and serving the pack from the plugin.
- **Bundle builder** (4.16) and the packager agent.
- **First start and updates.** The plugin unpacks its content and default configs, and an update never overwrites a setting the server owner changed.
- **Optional pack hosting** in `core` (3.3): off by default, one file over HTTP, off the main thread, with a cap on simultaneous downloads.
- **Instructions.** CLAUDE.md and the verify, paper-plugin, resource-packs and complex-mobs skills change so every project ends with the bundle and is verified from it.
- **Release.** A versioned release of the jar and its matching pack zip, naming the BetterModel version it needs, with a changelog, install and upgrade steps, and a rollback plan back to the previous release.

**Done when:** one jar holding every module, Vaelen, the hound and one mcflow-built menu runs on a clean server that has only Paper, BetterModel, the jar and the resource pack zip. Both mobs spawn and fight, and the menu opens. The pack loads for a player with local hosting on, and from an outside URL with it off. All the gates pass, including with many players downloading the pack at once. Updating to a newer jar keeps an edited config.

**Checkpoint:** the jar and the pack zip, the clean-server results, the load numbers from milestone 10 repeated on the bundle, and the user's go-ahead to release.

---

## 6. What carries over from V1

- The Infinity Engine plugin, mobtool and the complex-mobs skill (mobtool and the skill move into `modules/mobs/`).
- `knowledge/` entries and V1's traps (mob entries move into `modules/mobs/knowledge/`).
- The mcflow tools and gates.
- Rules: never edit `assets/`, restart and never `/reload`, never send data to third parties, ask before `infinity kb push`.

---

## 7. Open questions

| Question | Default until answered |
|---|---|
| Should `visual-taste` be added? The 3Dixel skill tells Claude to run it before showing any picture, but it isn't installed. | Use 3Dixel's own checks and the visual verifier |
| Which Vaelen is current? The Models folder has a newer export with hitbox bones (`b_legs`, `b_torso`, `b_head`) than `assets/mobs/vaelen/`. | Keep the one in `assets/`; ask before the custom hitboxes feature |
| How does the video recorder capture the game: through the mcflow client mod, or by recording the game window? | Research in milestone 4 |
| Does V2 rename the plugin or the workspace? | Keep the current names |
| What is the bundled plugin called? | `infinityengine`, until the user names the project |
| Which daunting tasks besides complex mobs should the workflow take on next? | Complex mobs only, until the user names more |
