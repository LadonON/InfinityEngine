# Infinity Engine: build plan for Claude Code

> This is the V1 plan, kept as the record of how the engine was built. The current plan is `DocV2.md` (Infinity Engine V2, from 2026-12-17). Milestone 8 below is part of V2.
>
> Paths below are V1's. Since 2026-12-19, `mobs/` is `content/mobs/`, mobtool is `modules/mobs/tools/mobtool/` (run it with `infinity mobtool`), the skill is `modules/mobs/skills/complex-mobs/`, and mob knowledge and research are in `modules/mobs/`.

A reusable Paper plugin, with tooling and a Claude skill, for placing and creating complex animated mobs, effects and props from Blockbench files. It is built in an mcflow workspace. Vaelen is the first mob and the acceptance test.

**Names:** the plugin is "Infinity Engine". Its folder, jar, plugin id and permission prefix are `infinityengine`, and its command is `/ie`.

---

## 0. How to use this file

**User, once:**

```bash
pipx install git+https://github.com/LadonON/mcflow.git@v0.1.0
mcflow init infinityengine          # answer 26.3, not "latest" (see 2.2)
cd infinityengine
mcflow tools install && mcflow doctor
```

Then copy in:

| Put this | Here |
|---|---|
| This file | `PLAN.md` (workspace root) |
| The five `.bbmodel` files, exactly as exported | `assets/mobs/vaelen/` |
| `blockbench/VFX_CUES.md` | `assets/mobs/vaelen/VFX_CUES.md` |
| The dash curve source, if you still have the render code | `assets/mobs/vaelen/` |
| Paper 26.3 jar (papermc.io) | `server/` |
| BetterModel 3.8.0, **Paper** build (Modrinth or Hangar) | `server/plugins/` |

Start `claude` and paste:

> Read PLAN.md and CLAUDE.md. Do milestone 0 only, then stop at its checkpoint and show me the results.

**Claude Code, always:**

- `CLAUDE.md` and its ten-step pipeline still apply. Treat each milestone as one task that goes through the whole pipeline.
- Stop at every **Checkpoint** and wait for a go-ahead.
- Facts marked **[source]** were read from BetterModel or mcflow source code and have not been run. Facts marked **[prove]** are open questions. Prove both in game before relying on them, then record them in `knowledge/`.
- If something here turns out to be wrong, say so and propose a change. Don't quietly work around it.
- Never edit `assets/mobs/**`. Those are the originals.

---

## 1. What we are building

| Part | Where | Job |
|---|---|---|
| **Infinity Engine plugin** (Java) | `plugins/infinityengine/` | Spawns mobs, effects and props. Runs behaviour, attack timelines, movement, phases, hitboxes and cleanup. Contains no code specific to any mob. |
| **mobtool** (Python 3.11, offline) | `plugins/infinityengine/tools/mobtool/` | Checks a `.bbmodel`, reports problems, writes an optimised copy, drafts a mob definition, and syncs content and the resource pack. |
| **Mob content** | `mobs/<id>/` | One folder per mob: `mob.yml` plus processed models. Adding a mob means adding a folder. |
| **Claude skill** | `.claude/skills/complex-mobs/SKILL.md` | The repeatable recipe from `.bbmodel` to verified mob in game. |

**The reuse test:** a second, different mob goes from `.bbmodel` to working in game with **zero Java changes**. If it needs Java, the design has failed and gets fixed. Milestone 7 checks this.

**Not in scope:** a Blockbench replacement, Bedrock players, a web editor, loot and economy systems.

---

## 2. Decisions already made

### 2.1 Build on BetterModel. Do not write a model engine.

BetterModel (MIT) already converts `.bbmodel` files, builds the resource pack, and plays animations through item-display packets. Most of the original requirements list is engine work it already does. Writing that again is the largest and riskiest part of this project, and adds nothing to the mobs.

Infinity Engine is the layer BetterModel lacks: definitions, behaviour, synced attack timelines, effects, placement, and controls Claude can drive.

- Pin **3.8.0**, the newest tagged release. The `master` branch says 3.9.0, but that is not tagged and changes public APIs.
- Keep every BetterModel call behind one interface, `ModelEngine`, with a single implementation. Nothing else imports `kr.toxicity.*`. That makes 3.9.0, or another engine, a one-class change.
- Dependency: `compileOnly 'io.github.toxicity188:bettermodel-bukkit-api:3.8.0'`, and declare BetterModel as a required plugin. Confirm that the 3.8.0 jar and the Maven artifact are both published before writing code. If not, use the newest release that is, and re-check the **[source]** facts against its tag.

**Fallback:** if milestone 1 shows BetterModel can't render Vaelen correctly, stop and report which requirement failed. Fix order: preprocess the model in mobtool, then patch upstream. A custom engine is the last resort and needs the user's yes.

### 2.2 Target Paper 26.3, Java 25

Paper 26.3 has stable builds, mcflow 0.1.0 ships a client mod for it, and BetterModel 3.8.0 targets it. Minecraft 26.4 is out, but Paper 26.4 is still in alpha and mcflow 0.1.0 has no client mod for it, so don't choose `latest`.

### 2.3 The server tick is the only clock for gameplay

BetterModel runs its trackers on its own thread pool every 50 ms of real time, not on the server tick, and stops a tracker that has no viewers. **[source]** Therefore:

- Damage, movement, cues, phase changes and cleanup run from Infinity Engine's own tick counter on the main thread.
- Never use BetterModel's "animation finished" callback for gameplay or cleanup. It can arrive on another thread, drift when TPS drops, or not arrive when nobody is watching.
- When TPS drops, animation and gameplay will drift apart. Measure it in milestone 6. If it shows, scale animation speed with server tick rate.

---

## 3. Vaelen's requirements, mapped

This replaces the 22-point list. "Engine" means BetterModel should handle it and we only prove it.

| # | Requirement | Owner | What to do |
|---|---|---|---|
| 1 | Free cube rotation | Engine | **The original note is out of date.** Since 1.21.11, vanilla item models accept any angle on all three axes. BetterModel 3.8.0 gets the same result by splitting a bone's cubes into several models. **[source]** Prove on the worst multi-axis bone. |
| 2 | Large cubes (78 units) | Engine + mobtool | Each bone is shrunk to fit, then scaled up. **[source]** mobtool scans the *generated* pack for any element outside −16..32, because mcflow's pack gate doesn't check that. |
| 3 | Bone tree, rest rotations | Engine | Prove with a frozen pose. |
| 4 | Zero-thickness cards | Engine + mobtool | A card shows only the faces that have a texture. mobtool flags cards textured on one side only. |
| 5 | Per-face and mirrored UVs | Engine + mobtool | Faces without a texture are skipped. **[source]** UVs outside the texture are dropped silently, so mobtool flags them. |
| 6 | Cutout alpha | Engine | Prove with a screenshot. |
| 7 | Body lit normally | Engine | Default texture mode. |
| 8 | Glow texture fullbright | Engine + mobtool | Automatic when the texture's render mode is `emissive` or its name ends in `_e`. **[source]** The ~75 alpha-8 pixels **will not show**: Minecraft doesn't draw item pixels with alpha of 25 or less (MC-270998). mobtool lists them. Ask the user whether to delete them or raise them to 255. |
| 9 | Phase texture swap | Plugin | Swap without respawning the mob. On 3.8.0, try remapping every bone's item to the phase 2 model. If it flickers, replace the tracker while `phase_transition` covers it. (3.9.0 adds texture groups, which are cleaner.) |
| 10 | Unlit effects | Plugin + mobtool | Set brightness 15/15. That fixes darkness but may leave directional shading on faces. **[prove]** Compare with the Blockbench render. |
| 11 | 50 fps keys | Engine + mobtool | BetterModel samples once per tick (20 per second) and the client blends between. **[source]** Timing can shift by up to 25 ms. mobtool removes redundant keys so each bone isn't sent every tick. |
| 12 | Unwrapped rotations to 1,087° | Engine | Angles are blended before conversion, so spins should survive. **[source]** mobtool must never wrap angles. Prove with the fastest spin. |
| 13 | Position keys | Engine | Prove with the bell falling in `death`. |
| 14 | Scale 0, `step` keys | Engine + mobtool | mobtool flags flip-books that change frame faster than every 50 ms. Those frames will be lost. |
| 15 | Loop modes | Plugin | `mob.yml` sets the mode per animation and overrides the file. Attacks play once. `death` holds. |
| 16 | In-place animation | Plugin | Movement curves in `mob.yml` (section 5.3). |
| 17 | No cues in files | mobtool + plugin | Convert `VFX_CUES.md` into timelines in `mob.yml`. |
| 18 | Effect spawning | Plugin | Anchors: `follow`, `world`, `target`. |
| 19 | One animation per impact copy | mobtool | **Split the impact model into three** (slam, shockwave, hit). Otherwise every hit spawns all 309 bones, most of them hidden. |
| 20 | Cleanup | Plugin | Fixed lifetime per effect, on the server tick. Cancelling an attack removes its `follow` effects. |
| 21 | Bone counts | mobtool | Budgets in section 6. |
| 22 | Hitbox, damage, AI, phases | Plugin | All in `mob.yml`. |

**Extra traps found in the engine source:**

- **Bone names carry meaning.** The first part of a name, before `_`, can be a tag: `h` and `hi` follow the head, `b` and `ob` are hitboxes, `p` and `sp` are seats, `tag` and `mtag` are nametags, `glow` is fullbright. Bones called `hitbox` or `shadow` are special too. A bone named `b_arm` becomes a hitbox. mobtool flags every accidental match.
- **Any cube with "glow" in its name is fullbright.**
- **Duplicate animated bone names make the model fail to load.** Likely in generated effects with hundreds of bones. mobtool renames them consistently.
- **`idle`, `walk` and `spawn` start by themselves** on entity models. Don't also start them by hand.
- **Sight-trace hides a model when its location isn't in view.** Turn it off for bosses and effects, or large models vanish behind a pillar.

---

## 4. mobtool

Python standard library, plus Pillow for alpha checks. Each command prints a short summary and writes JSON, so Claude can read the result.

| Command | Does |
|---|---|
| `inspect <file>` | Bones, cubes, textures, animations, lengths, loop modes, key counts, largest extents. |
| `lint <file>` | Every check in section 3. Levels: `error` (won't load or will look wrong), `warn`, `info`. |
| `build <id>` | Reads `assets/mobs/<id>/`, writes `mobs/<id>/models/`. Splits, merges, renames, thins keys. Same input always gives the same output. |
| `draft <id>` | Writes a first `mob.yml` from the models and the cue file. Anything unknown is written as `TODO`, never guessed. |
| `sync <id>` | Copies models into BetterModel's models folder and definitions into the plugin's folder on the test server. |
| `pack` | Copies BetterModel's generated pack into `resourcepacks/mobs/`, merges any other pack named in config, and checks element bounds. |

**Optimising must not change the look.**

- *Thinning keys:* drop a key only if the blended result stays within tolerance (start at 0.25 px, 0.5°, 0.01 scale) at every original key time. Never thin `step` keys.
- *Merging bones:* combine bones only if they have the same parent and identical motion in every animation.
- `build` prints before and after counts and the largest error introduced.
- If merging can't reach the budget, stop and show the options. Don't delete visible parts.

**The pack loop** matters because two tools are involved:

1. `mobtool sync`, then `server_restart`. BetterModel builds its pack on start.
2. `mobtool pack`.
3. `gate_resource_pack mobs`, which must pass.
4. `resourcepack_build_and_serve mobs`. This restarts the server.
5. `client_join`, then screenshots.

BetterModel settings for the test server: `pack-type: folder`, `pack.use-obfuscation: false` (readable file names), `metrics: false` and `version-check: false` (mcflow's rule: nothing leaves the workspace without a yes). Obfuscation can go back on for production.

---

## 5. Infinity Engine plugin

### 5.1 Structure

```
engine/    ModelEngine, BetterModelEngine      the only code that touches BetterModel
define/    MobDefinition, loader, validator    mob.yml to immutable objects
timeline/  Timeline, Cue, MotionCurve          pure logic, no Bukkit, fully unit tested
mob/       MobInstance, StateMachine, Phases   one live mob
attack/    AttackRunner, HitShapes, selector
fx/        EffectManager                       spawn, anchor, lifetime, cancel
place/     PlacementStore                      persistent props and spawn points
command/   Commands with machine-readable output
```

Rules:

- All state changes happen on the main thread. Anything arriving from BetterModel's threads hops back with `runTask`.
- One repeating task ticks all mobs, not one task per mob.
- Definitions are validated on load. A bad file names its file and key, and that mob is disabled. Others keep working.
- Every live mob stores its id in its `PersistentDataContainer`. After a restart it is either restored or removed, never left as an invisible bare entity.
- BetterModel also saves models onto entities. Check who restores what, so a mob never gets two models. **[prove]**
- On disable: remove every effect, tracker and task.

### 5.2 States

`SPAWN → IDLE ⇄ CHASE → ATTACK → RECOVER → CHASE`, plus `TRANSITION` (interrupts anything, optional invulnerability) and `DEAD` (ends everything, holds the last frame, then despawns).

The base entity is a normal mob, hidden by the engine, with its vanilla goals removed. Chasing uses Paper's pathfinder.

### 5.3 Example `mob.yml`

Names and numbers marked `TODO` come from the files, the cue list or the user.

```yaml
id: vaelen
base: HUSK
model: vaelen_phase1
sight-trace: false

stats: { health: TODO, armor: TODO, knockback-resistance: 1.0 }
hitbox: { width: TODO, height: TODO }
walk-speed: 1.375            # blocks per second, so feet don't slide

animations:                  # overrides the loop flags in the file
  idle: loop
  walk: loop
  phase_transition: once
  death: hold

effects:
  dash:       { model: vaelen_fx_dash,       life: 2.5, anchor: follow }
  slam:       { model: vaelen_fx_slam,       life: 2.2, anchor: world }
  shockwave:  { model: vaelen_fx_shockwave,  life: 2.5, anchor: world }
  weapon_hit: { model: vaelen_fx_hit,        life: 0.5, anchor: target, face: along-blow }
  transition: { model: vaelen_fx_transition, life: 5.6, anchor: TODO }

attacks:
  tidewake:
    animation: TODO          # exact name from the file
    range: [TODO, TODO]
    cooldown: TODO
    lock-facing-at: 1.84
    motion:                  # seconds: blocks travelled along facing
      { 1.84: 0.1, 2.0: 1.0, 2.2: 3.3, 2.5: 6.8, 2.8: 10.3, 3.2: 14.6, 3.6: 16.3 }
    on-blocked: stop         # stop | slide
    timeline:
      - { at: TODO, effect: dash, offset: TODO }
      - { at: [TODO, TODO], damage: TODO, shape: TODO, once-per-target: true, on-hit: weapon_hit }

phases:
  - { at-health: TODO, model: vaelen_phase2, animation: phase_transition,
      effect: transition, swap-at: TODO, invulnerable: true }
```

Times are seconds in the file and ticks in memory (`round(s × 20)`).

**Dash:** the curve peaks at about 11.7 blocks per second, roughly 0.6 blocks per tick. Sweep the hitbox each tick and stop before walls, drops over a set height, and the arena edge (done in 8.8). If it stops early, end the dash effect on the same tick.

### 5.4 Commands

This is how Claude uses the plugin, through `server_command` and `client_run`. Every command works from the console and answers with one line of JSON starting `IE `. Keep each reply under 4 KB and page long lists.

| Command | Purpose |
|---|---|
| `/ie list [live\|mobs\|effects]` | What exists, and what is alive. |
| `/ie info <mob>` | Animations with lengths, attacks, effects, budget numbers. |
| `/ie spawn <mob> <world> <x> <y> <z> [yaw] [--no-ai]` | Returns an instance id. |
| `/ie place <model> <world> <x> <y> <z> [yaw] [scale] [animation]` | A permanent prop that survives restarts. |
| `/ie move`, `/ie remove <id\|all>` | Edit or clear. |
| `/ie play <id> <animation>` | Play one animation. |
| **`/ie pose <id> <animation> <seconds>`** | **Freeze on an exact moment.** Screenshots are single frames, so this is what makes animation checkable. Pausing the tracker after N ticks should do it. **[prove]** |
| `/ie attack <id> <attack> [target]` | Force an attack. |
| `/ie phase <id> <n>`, `/ie kill <id>` | Force a phase change or death. |
| `/ie fx <effect> <world> <x> <y> <z> [yaw]` | One effect alone. |
| `/ie cam <id> <front\|back\|left\|right\|top> [distance]` | Put the calling player at a repeatable camera position. |
| `/ie debug <id> <hitbox\|damage\|off>` | Draw hit shapes with particles. |
| `/ie stats` | Live mobs, trackers, display count, task time. |
| `/ie validate [mob]`, `/ie refresh` | Check or re-read `mob.yml`. |

Permission `infinityengine.admin`, operators only by default. Limit spawns per command and per world so a mistake can't flood the server.

---

## 6. Budgets

Starting targets. Adjust them after the first measurements and record why.

**Target load (decided 2026-12-17):** 50 to 100 players on the server. Design and test for that; scaling beyond it is a later task.

| | Now | Target |
|---|---|---|
| Boss bones | 49 | 49 |
| Dash effect | 9 | 9 |
| Impact (slam, shockwave, hit) | 309 in one model | three models, 60 or fewer each |
| Transition effect | 266 | 60 or fewer |
| Worst case for one Vaelen | 1,242 (boss + transition + 3 impacts) | 300 or fewer |

- Enforce a live display cap per mob. Over the cap, skip the smallest effects first (`weapon_hit`), never the boss.
- Server: passes `gate_performance`. Aim for Infinity Engine's own work under 1 ms per tick with 5 bosses fighting.
- Client frame rate isn't measured by mcflow. Ask the user to read F3 with the transition effect on screen.

**Measured in milestone 6 (2026-12-16).** Details and method: `knowledge/infinityengine-load-26-3.md`.

| | Measured | Target met? |
|---|---|---|
| IE tick task, 5 bosses fighting 10 bots | p50 0.03 to 0.07 ms, average 0.24 to 0.42 ms, p95 1.0 to 1.9 ms | Yes on average; p95 ticks (effect spawns) go over 1 ms |
| IE tick task, 10 bosses fighting 10 bots | p50 0.07 ms, average 0.38 ms, p95 1.5 ms | Yes on average |
| IE tick task, 5 bosses, 50 bots | average 0.18 to 0.50 ms, p95 0.8 to 2.6 ms | Yes on average |
| Server median tick, 10 bots: none / 1 / 5 / 10 bosses | 9.9 / 11.4 / 8.8 to 11.3 / 9.7 to 12.1 ms | Passes `gate_performance` |
| Server, 5 bosses, 25 bots | median 11.7 ms, no bots dropped | Passes |
| Server, 5 bosses, 50 bots | median 12.0 to 12.5 ms, but about 30 bots dropped and 5-second p95 up to 80 ms | **Fails** (see below) |
| Network per player near one boss | 1,250 packets/s idle, 1,830 attacking (26 to 53 kB/s) | No target set |
| Network per player near five bosses | 5,600 to 6,000 packets/s (170 to 215 kB/s) | No target set |
| Network per player 70 blocks from a boss, `animation-range: 48` | about 290 packets/s (2 kB/s) against 1,120 (25 kB/s) without it; 250 with no boss at all | No target set |
| Server, 5 bosses in separate arenas 120 blocks apart, 10 bots each (50) | off: 26.2 then 16.5 ms median, 8 then 0 bots dropped. On: 23.1, 24.8, 23.4, 15.1 ms, 1, 0, 0, 3 dropped | Passes when the machine is quiet; no clear tick difference |
| Sounds, 5 hounds walking and Vaelen, 25 bots | about 4 a second per walking hound, 1 a second per walking Vaelen, at most 2 per attack; 1,475 played and none capped in 2 minutes; server median 12.5 ms against 11.7 ms with no mobs (+0.8 ms, under the +2.1 ms measured for 5 hounds before sounds) | Cap built: `limits.sounds-per-tick`, default 32 |
| Particles, 5 hounds and 5 Vaelens swinging every 7 s, 25 bots | a bone trail is 4 spawns a tick (Vaelen's 0.4 s end_rod trail: 66 particles, one packet per spawn per player in `animation-range`); 4,860 spawned in 100 s with none capped; server median 11.2 ms against 10.8 ms for the same scene without particles and 11.7 ms baseline; with the cap at 40, 1,670 capped and the median 10.9 ms | Cap built: `limits.particles-per-mob-per-second`, default 400 |
| Hit effects, 5 hounds and 5 Vaelens swinging every 7 s, 25 bots | no per-tick cost: on-hit runs once per target per window, when damage lands (knockback, potion, fire, one sound, particles counted in the particle cap); server median 9.1 ms against the 11.7 ms baseline | No cap needed |
| Reactions, 5 hounds and 5 Vaelens swinging every 7 s and each Vaelen hit 4 times a second, 25 bots | per mob per tick: one tint-expiry check and one enrage health check; per landed hit: one tint update packet (BetterModel), at most one hurt animation per `hurt.cooldown`, a poise window entry (dropped after `poise.window`); server median 10.8 ms and p95 12.2 ms against the 11.7 and 14.1 ms baseline; Infinity Engine's task p95 0.95 ms | No cap needed: the cost is per hit, and vanilla damage immunity (10 ticks; only a bigger hit gets through) keeps it near 2 hits a second per mob |
| Ranged attacks, 5 Vaelens firing in turn, 5 hounds, 25 bots | per shot per tick: one block ray (projectiles, tracking beams) and one box test per player; 1 or 2 out at a time; a projectile draws its whole model and is not in the display cap. Four clean runs: median 7.0 to 7.6 ms, p95 8.2 to 8.7 ms, worst tick 77 ms | Caps built: `limits.ranged-per-mob` 12, `limits.ranged-per-world` 60 |
| Behaviours and movement, 10 mobs (2 each keep-distance, fly, hover and wander with leaps and blinks, 1 patrol, 1 random target), 5 bots joining and leaving | per moving mob per tick: one collision box and one floor ray per 0.25 blocks moved, and for flyers a floor ray every 5 ticks; Infinity Engine's task median 0.10 ms, p95 0.23 ms, worst 0.6 ms. With 5 hounds, 5 Vaelens and 25 bots as well: server median 4.8 ms, p95 7.6 ms, against 5.6 and 7.0 ms without the ten | No cap needed beyond `limits.mobs-per-world` |
| Summons, 3 summoners with up to 20 hounds and zombies, one summoner killed and replaced about every 6 s, 25 bots | per tick: at most one spawn on the whole server; every 5 ticks, one owner check per summon. A modelled mob took 8 to 20 ms of one tick to spawn, a vanilla zombie up to 4 ms. Two 60 s runs: server median 5.6 and 6.1 ms, p95 10.9 and 10.1 ms, worst tick 65 and 90 ms; the same mobs spawned by command: 5.8, 9.0 and 59 ms | Caps built: `limits.summons-per-mob` 8, `limits.summons-per-world` 20. What makes the spawn slow wasn't isolated; bots were dropped in 5 of 11 loads (8.7) |
| Homing bolts, 5 Hollow Astronomers fighting, 25 bots | IE tick task average 0.87 and 0.30 ms in two runs, p50 0.25 and 0.12 ms, p95 3.37 and 0.78 ms, worst tick 17.7 and 14.7 ms; 3.39 ms average before sends moved to a background thread. What's left in the slow ticks is mostly vanilla: landing a hit and spawning vexes | Yes on average; single ticks go over 1 ms |
| Spawn rules and arenas, 4 loaded test spawns, 25 idle bots, `featureCommand: /menu` | per tick: one pass over live mobs for deaths, timer and redstone checks per spawn, a player-area check for one spawn per tick every 5 ticks; at most one mob spawned per tick. `gate_performance` against `hounds-25-ac`: median 8.5 against 11.7 ms baseline, p95 13.9 against 14.1 ms, worst tick 41.6 against 36.2 ms, 25 bots, none dropped. With 200 spawn files, about 10 hounds alive in an arena and one killed every 5 s: two runs, median 8.3 and 8.0 ms, p95 14.4 and 15.3 ms, worst tick 99 and 85 ms, none dropped; 200 files alone cost under 0.05 ms a tick | Cap built: `limits.spawns` 200 |
| Hitbox bones, 5 test shapes with 9 boxes each hunting 25 bots | two server entities per box; about 7 packets a second per box and viewer while its bone moves, none while still; every 20 ticks, one pass per mob to remove unwanted boxes. `gate_performance` against `hounds-25-ac`: median 7.6 and 7.5 ms, 7.5 with the boxes off, against 11.7 ms baseline; p95 8.7 and 8.6 against 14.1 ms; worst tick 35.6 and 49.6 against 36.2 ms | Cap built: `limits.hitboxes-per-mob`, default 32 |
| Held items and shown bones | no per-tick cost: one equipment update and one bone update when an attack changes the look, and again when it ends | No new cap needed |
| Live displays, one Vaelen | 46 body, up to about 160 with effects in a fight, 345 during a phase change; 5 bosses up to 580 | Per-mob cap built: `limits.displays-per-mob`, default 360 |
| Boss bars and nametags, two boss bars shown to the client, 25 idle bots, `featureCommand: /menu` | per tick per mob with a bar: one health read, one range check per online player, and no art rebuild unless phase, health slots, colour or name changed; per tick per nametag mob: one health read, one comparison. `gate_performance` against `hounds-25-ac`: median 8.9 against 11.7 ms baseline, p95 16.0 against 14.1 ms, worst tick 59.2 against 36.2 ms, 25 bots, none dropped; idle median 3.6 ms. `gate_memory`: 5 bots joining and leaving, no leaked bars or viewers | No new cap needed |

The display cap (built 2026-12-16) ends a mob's smallest effects first, or skips the new one, and never touches the boss. It is 360 rather than 300 because today's phase change needs about 350 (both phase models and the 253-part transition effect). Lower it to 300 once the transition effect meets its 60-part target. In normal fights it never fired, so it bounds the worst case but doesn't reduce the steady traffic below.

The 50-bot failure is mostly packet volume: every display part sends a transform to every viewer 20 times a second. The test bots all share one process behind ViaBackwards and can't keep up, so real clients may do better. The levers are an animation range, the per-mob display cap above, and smaller effects.

BetterModel's `max-sight` can't be used on its own: it sits in the same check as sight-trace, which also hides a model whose origin is outside the player's view cone, and we turn sight-trace off for that reason (section 3). So the plugin has its own `animation-range` setting (tried 2026-12-16): players beyond it still see the model, holding its last pose, and get its animation again as soon as they come back within range. At 48 blocks it removes nearly all of a far boss's traffic. Server tick time didn't change measurably, because the packets are sent from BetterModel's own threads. Each 50-bot run on this machine varies by 10 ms depending on what the game client is doing, so drop counts and medians from single runs don't separate the two. Some runs had a single tick of about 1.4 s. A watchdog thread dump showed it is the end of the test, when all 50 bots disconnect in one tick and Paper removes them from its nearby-player maps (`PlayerList.remove` → `NearbyPlayers.removePlayer`). It happens with the setting off too, and no IE or BetterModel code is in the stack; whether a run reports it depends on whether the last 5-second sample covers that tick. It is a test-harness artifact, since real players don't all leave at once. The default is 48 blocks (decided 2026-12-16): far players see a frozen boss in exchange for the bandwidth.

---

## 7. Milestones

### 0. Setup and facts
- `mcflow doctor` clean, server started once, client mod joined, BetterModel loaded with no errors.
- Build `mobtool inspect` and `lint`. Run them on all five files.
- Compare the output with section 3. The bone, cube and key counts there came from an earlier read, so **the files win**.
- List every `TODO` that only the user can answer.

**Checkpoint:** lint report, corrected numbers, questions.

### 1. Prove the engine (the go/no-go gate)
- Load the **unmodified** boss in BetterModel with its own spawn command, before writing any plugin code.
- Use `idle`, `walk`, one attack, `death` and the transition effect. Screenshot front, side and back, by day and in the dark.
- Compare with Blockbench renders at the same angles (user supplies them, or Claude takes them if a Blockbench MCP is connected). Save them in `layouts/vaelen/`.
- Answer rows 1 to 8 and 10 to 14 of section 3: pass, fail, or needs preprocessing.

**Checkpoint:** a pass/fail table with screenshots. Continue on BetterModel, or stop and discuss.

### 2. mobtool build and pack loop
- `build`, `draft`, `sync`, `pack`. Split the impact model, thin keys, reach the budgets.
- Unit tests: rotations past 360° kept, `step` keys untouched, same output twice, error within tolerance.

**Done when:** the five-step pack loop works end to end, and before/after screenshots match.

### 3. Plugin core: spawn, place, pose
- Engine adapter, definitions, validation, commands, persistence, cleanup.
- Claude can spawn, pose, frame and screenshot a mob without the user touching anything.

**Done when:** a placed prop and a live mob both survive a restart exactly once, `remove all` leaves zero displays, and `gate_memory` passes.

**Checkpoint:** demo through commands only.

### 4. Timelines, movement and effects
- Timeline runner, motion curves, the three anchors, lifetimes, cancelling.
- Unit tests: a cue fires once on the right tick, the dash matches the curve within 0.1 blocks at every listed time, and a blocked dash stops and removes its effect.

**Done when:** every Vaelen attack and effect plays at the times in `VFX_CUES.md`, checked with `pose` screenshots.

### 5. Combat, phases and AI
- Hit shapes, damage windows, attack choice, cooldowns, chase, phase change, death.
- Bots act as targets. Check damage numbers, one hit per target per swing, no damage after death, and no double phase change on a huge hit.

**Checkpoint:** the user fights Vaelen and gives feel notes. Numbers change in `mob.yml`, not in Java.

### 6. Load
- Save a baseline with `gate_performance`, then run 1, 5 and 10 bosses fighting 50 bots.
- Cases: many hits overlapping, transition during an attack, chunk unload mid-dash, every player leaving, server slowed to 10 TPS.
- `gate_memory` and `gate_thread_safety` on `infinityengine`.

**Done when:** all gates pass and section 6 is updated with measured numbers.

### 7. Make it reusable
- Write `.claude/skills/complex-mobs/SKILL.md` (section 8). Written 2026-12-16, with `mob-yml.md`, `mobtool.md` and `traps.md` beside it; every command in it was run on Vaelen.
- **Reuse test:** in a *fresh* Claude Code session, using only the skill, add a different mob (quadruped or flying, not another humanoid). No Java changes allowed.
- Whatever that session stumbled on gets fixed in the skill, mobtool or the schema.
- Ran 2026-12-16 with the Blightbone Hound (`mobs/blightbone_hound/`, four-legged, 25 bones, `idle` and `walk` only). It went in with no Java changes, passed all four gates, and matched the user's renders in game (2026-12-17). Its 16 findings are in `mobs/blightbone_hound/reuse-test.md`. Twelve were gaps in the skill, now fixed. mobtool gained `stride` (walk-speed from the walk cycle) and a bone tree in `inspect`, and `draft` now writes empty sections correctly. One was an engine bug that also hit Vaelen: a mob whose unload Paper never reported stayed in IE's live list, so a kill there never reached the saved copy, which came back alive when its chunk loaded. IE now drops such mobs at the start of each tick and closes their models (`MobManager.forgetUnloaded`), and a second copy of a live mob is removed on load. Load follow-up (2026-12-17): removing a model costs main-thread time per player watching (12 at once with 10 bots: 22 to 44 ms), so IE now removes at most 2 dead mobs per tick; the worst tick for 12 deaths became 2 to 19 ms. Single removals still spike to 15 ms with 30 watchers. A trace showed the server thread was off the CPU then, not running code: an OS scheduling stall on this laptop. Mains power didn't change it (1.2 to 20.8 ms), so recheck on server hardware with the bots on another machine. Five hounds in view of 25 bots added 2.1 ms to the median tick (12.0 ms on battery, 11.7 ms on mains). Details in `knowledge/infinityengine-load-26-3.md`.
- Record proven techniques in `knowledge/`. Ask before `mcflow kb push`.

**Checkpoint:** the second mob in game, plus the skill.

### 8. Extended mob features

Eleven features that complex mobs commonly need and the engine can't do yet. Each goes through the full pipeline as its own task, in the order below, and is shown to the user before the next one starts. All of them stay inside the existing design: BetterModel draws the model, the server tick is the only clock (2.3), every number lives in `mob.yml`, and the plugin contains no code for any one mob.

**Rules for every feature**

- Research first. Each feature below lists what BetterModel 3.8.0 offers. Facts marked **[source]** were read in its code (`research/BetterModel 3.8.0 Model Loading.md`, `research/BetterModel 3.8.0 Plugin API.md`) and haven't been run; prove them in game before building on them.
- Use BetterModel when it has the piece. If a feature can't be done through it, write down what blocked it in `knowledge/`. Only if those notes add up does replacing it with a custom model provider become a question for the user. The `ModelEngine` interface keeps that change to one class.
- New `mob.yml` keys go in `mob-yml.md`, and new lint rules in `mobtool lint`. New traps go in `traps.md` and the skill. A key the parser doesn't know is an error, never ignored.
- Each feature gets MockBukkit tests and an in-game check, then `gate_performance` against the `hounds-25-ac` baseline, plus `gate_memory` and `gate_thread_safety`.
- Anything a player sees (boss bars, nametags, damage numbers, HUD glyphs) goes through the **ui-layout** flow and is approved before code.
- Add every new per-tick or per-player cost (particles, projectiles, hitbox entities, summoned mobs) to the budgets in section 6, with a cap in `config.yml`.

**8.1 Sounds**
- BetterModel: Blockbench `sound` keyframes are read into the `sound` channel but not played **[source]**.
- Plan:
  - A timeline entry `{ at, sound, volume, pitch, bone }` plays a sound at the mob's position, or at a bone's position if `bone` is set.
  - Vanilla sound keys work as they are. Custom sounds are `.ogg` files from `assets/`, added to the resource pack with a `sounds.json`.
  - Loops: idle breathing, footsteps tied to `walk`, a hum while an effect lives.
  - `mobtool draft` copies Blockbench sound keyframes into the timeline as a first draft.
- Prove: reading a bone's world position each tick through BetterModel's API; whether IE's pack and BetterModel's generated pack merge cleanly.
- Done when the hound's footsteps match its stride and each Vaelen attack has its sound on the right tick.

**8.2 Particles**
- BetterModel: the `particle` channel is read but not played **[source]**. Effect models (already built) remain the way to make large visual effects.
- Plan:
  - A timeline entry `{ at, particle, count, spread, speed, bone | offset }`, using any Paper particle with its data (dust colour, block, item).
  - A `trail` form that emits every tick from a bone for a time window, such as a glowing staff tip.
  - Particles are sent only to players within `animation-range`.
- Budget: particles per mob per second, capped in `config.yml`.
- Done when a trail follows a swinging bone in screenshots, and the cap holds under `gate_performance`.

**8.3 Hit effects**
- Plan: an `on-hit` list on each damage entry, applied to every target the window hits.
  - Knockback or pull: strength, and direction (away from the mob, along its facing, or up).
  - Potion effects: type, seconds, level.
  - Fire: seconds.
  - Also: a sound or particle from 8.1 or 8.2, and an effect model anchored to the target (the anchor already exists).
- Tests: once per target per window, nothing after the mob dies, and nothing to anyone outside a duel.
- Status (2026-12-18): done. Verified in game (server/screenshots/hit-effects/evidence.md), humanized, re-indexed; knowledge/mob-hit-effects-26-3.md.

**8.4 Reactions to being hit**
- Plan:
  - `hurt` animation: played on damage with its own cooldown. If BetterModel can layer animations, it plays over the current one; otherwise only when the mob is idle or walking.
  - `poise`: damage within a time window that interrupts the current attack and plays `stagger`.
  - `enrage`: below a health share, change speeds and cooldowns, play an animation and/or effect. This is separate from phases: no model swap.
  - Brief tints or flashes when hit, if BetterModel's tracker update actions allow them.
- Prove: animation layering, and the tint or brightness update actions.
- Tests: a stagger cancels the attack's damage windows and effects at once, and a phase change can't be staggered.
- Status (2026-12-18): done. Verified in game (server/screenshots/reactions/evidence.md), humanized, re-indexed; knowledge/mob-hit-reactions-bettermodel-3-8.md. Vaelen's values and his `hurt` stand-in are placeholders.

**8.5 Ranged attacks**
- BetterModel: entity-free (dummy) trackers already draw effect models, shown to each player in range (`knowledge/bettermodel-plugin-api-26-3.md`).
- Plan:
  - A timeline entry `{ at, projectile }` naming a projectile defined in `mob.yml`.
  - The projectile has: a model and animation, or particles only; a start bone or offset; speed; a path (`straight`, `arc` with gravity, `homing` with a turn rate); a range and life; a hit radius.
  - Its own `damage` and `on-hit` list, and what happens on reaching a block (stop, bounce, burst into an area).
  - Area attacks fit here too: a ground wave that travels outward, a delayed strike at the target's position, a beam with a warning line.
- IE moves projectiles itself, once per tick. They are not vanilla entities.
- Tests: the path matches its curve within 0.1 blocks, and a projectile ends when its owner dies or the chunk unloads.
- Budget: live projectiles per mob and per world.
- Status (2026-12-19): built, humanized and re-indexed; checked in game except as listed in server/screenshots/ranged/evidence.md; memory, thread-safety and performance gates pass. The gate also exposed an older bug, now fixed: starting an animation could kick players who were watching (knowledge/infinityengine-load-26-3.md). `gate_performance` passes, four runs out of four. Open risk: a 10 s server stall while a bot joins, seen three times under load on this laptop, the first before this fix; no Infinity Engine code in its trace, cause not proven (server/screenshots/ranged/evidence.md). knowledge/mob-ranged-attacks-26-3.md. Vaelen's `bell_bolt` values are placeholders, and the `test_*` attacks are there only for testing.

**8.6 Extra behaviours and movement**
- Targeting rules: nearest (today's default), last attacker, lowest health, random, and stick time.
- Distance keeping for ranged mobs: preferred range, strafing or circling, backing off.
- Retreat below a health share. Idle wander within a radius. Patrol along points. Return home and heal after leashing.
- Movement:
  - Vertical motion in attack curves, for leaps and slams from the air.
  - Jumping up blocks while chasing.
  - `fly` and `hover` modes with a preferred height. Swimming.
  - Teleport (blink) as a timeline entry, with an effect at both ends.
- Each behaviour is a named block under `ai` with its own numbers, chosen per mob.
- Tests: no behaviour can move a mob through walls or out of its arena (8.8), and a flying mob can still be leashed and killed.
- Status (2026-12-19): done. Verified in game (server/screenshots/behaviours/evidence.md), humanized, re-indexed; all three gates pass. modules/mobs/knowledge/mob-movement-behaviours-26-3.md. Keys are in mob-yml.md. `ai.return-home.range` limits how far a mob walks by itself; an arena (8.8) holds it against everything. Vaelen and the hound use none of the new blocks yet.

**8.7 Summons**
- Plan: a timeline entry `{ at, summon, count, offset | ring, limit }`.
  - Summons are IE mobs or vanilla mobs. They belong to the summoner: they count toward its limit, can share its target, and can despawn when it dies (configurable).
  - A phase can summon on entry.
- Tests: the limit holds, owner links are cleaned up on death, unload and restart, and `gate_memory` stays flat with summons cycling.
- Budget: summoned mobs per owner and per world.
- Status (2026-12-19): built, humanized and re-indexed, and checked in game (server/screenshots/summons/evidence.md). All three gates pass. Keys are in mob-yml.md; modules/mobs/knowledge/mob-summons-26-3.md. No real mob summons anything yet.
- Open risk: with 25 bots near up to 20 mobs, bots were dropped for not answering in 5 of 11 summon loads (the last 4 were clean) and in 1 of 9 loads without summons. Cause not found. In thread dumps the server thread was twice waiting on a joining player's network thread (`Connection.syncAfterConfigurationChange`), the stall noted under 8.5.

**8.8 Spawn rules and arenas**
- Plan: spawn definitions in `spawns/<id>.yml`, separate from `mob.yml`, so one mob can spawn in many places.
  - Where: a point, a box or a radius in a world.
  - When: a player enters, a timer, a command, or a block powered by redstone.
  - How many alive at once, the respawn delay, and conditions (time of day, players nearby).
  - Spawns survive restarts like placed props.
- An arena is a box tied to a spawn. Its mobs stay inside it, and their dashes and leaps stop at its edge, which closes the open item from milestone 4.
- Commands: list, enable, disable and test-trigger spawns.
- Status (2026-12-19): built, humanized and re-indexed, and checked in game (server/screenshots/spawns/evidence.md). All three gates pass. Keys are in modules/mobs/skills/complex-mobs/spawns.md (file name = id; lowercase, digits, `_`); modules/mobs/knowledge/mob-spawns-26-3.md. An arena holds its mobs against dashes, leaps, blinks, teleports, knockback, portals and boats. No real mob has a spawn file yet.

**8.9 UI and boss bars**
- First: a layout under `layouts/` for the boss bar and any nametag, approved by the user.
- Plan:
  - A boss bar per boss with name, health and phase colour. It is shown to players in range, or only to the duel target. It updates on damage, not every tick.
  - Name and health above normal mobs through BetterModel's nametag bones (`tag`, `mtag`) **[source]**.
  - Optional custom boss-bar art as font glyphs in the resource pack, behind the same approval.
- Tests: the bar goes away for players who leave range, log off or die, or when the mob dies; there are no leaked bars in `gate_memory`.
- Status (2026-12-19): done. Layout `layouts/boss_bar.layout.md` (approved 2026-12-19), checked in game with the real client (server/screenshots/ui889/evidence.md), humanized, re-indexed; all gates pass. A review the same day found five bugs, and fixing them turned up two more nametag faults; all seven are fixed and everything was checked again ("Recheck after the fixes" in the evidence). Keys are in modules/mobs/skills/complex-mobs/mob-yml.md (`bar:`, `display-name`, phase `display-name`); modules/mobs/knowledge/mob-hud-26-3.md. Vaelen is the only mob with a `bar:` block (duel-only, range 48); no shipped model has a nametag bone yet.

**8.10 Custom hitboxes**
- BetterModel: bones tagged `b_` or `ob_` get a hitbox that follows the bone, and a bone named `hitbox` is special **[source]**. Hits arrive as `HitBoxDamagedEvent`.
- Plan:
  - `hitbox.mode: bones` uses the model's tagged bones instead of the scaled base entity.
  - Hits route into IE's health rules, so phase locks, invulnerability and duel rules still apply.
  - Per-part settings in `mob.yml`: a damage multiplier (weak points, armoured parts) and optional breakable parts that hide a bone and fire an effect.
  - `mobtool lint` reports tagged hitbox bones and their sizes.
- Prove: how BetterModel hitboxes interact with melee, arrows and sweeping attacks; their count and packet cost per mob.
- Done when a long or oddly shaped test model is hit where its body is, and not in empty air.
- First status (2026-12-19): done. Checked with `content/mobs/proof_rig`, an arch 10 blocks long (server/screenshots/hitboxes-8-10/evidence.md). Keys are in modules/mobs/skills/complex-mobs/mob-yml.md ("Hitboxes on bones"); modules/mobs/knowledge/mob-hitboxes-and-looks-26-3.md. Known limit: with `mode: bones` a mob can walk through holes 1 block wide. No real mob uses it yet.
- Status (2026-12-20): reopened and fixed. It was reopened because the first check used one shallow turn and missed that boxes on strongly turning bones were up to 3.3 blocks off. The engine now places each box itself (`BoxPlace`). With boxes on the Hollow Astronomer's own limbs, the listed parts average 0.03 to 0.08 blocks off over three attacks, and a bot hit all 23 boxes in the raised pose. In the fastest moments single samples still reach 0.4 to 0.8 blocks (2.28 in one earlier run), mostly less than a tick of lag. Open: one worst sample in the sweep isn't fully explained.

**8.11 Extra textures and animated weapons**
- BetterModel:
  - A texture taller than it is wide becomes an animated texture with a generated `.mcmeta` (`frame_time`, `frame_interpolate`) **[source]**.
  - Glow comes from the `_e` texture suffix or the `glow` bone tag (see the `render_mode` bug in the research).
  - Bones tagged `li_` and `ri_` hold real items **[source]**, so a weapon can be an item model with its own animated or glowing texture.
- Plan:
  - `mobtool lint` checks animated textures (frame count, size, frame time) and reports them in `inspect`.
  - A timeline entry swaps a held item or shows and hides a bone, for example a weapon that ignites during an attack.
  - Prove whether whole-texture swaps per phase are possible without a second model. If not, phases keep swapping models as they do now.
- Done when an animated texture plays at its frame time in game and a held weapon changes during an attack, in screenshots.
- Status (2026-12-19): built, and the weapon change is in screenshots (server/screenshots/looks-8-11/). Whole-texture swaps aren't possible in BetterModel 3.8.0: use variant bones or a phase model. The first timing was on an idle client drawing 10 frames a second, so the texture ran at half speed, as the client's code says it should. Timed again 2026-12-20, on an active client: 17 screenshots of the Hollow Astronomer's 8-frame star fit 19.9 texture ticks a second, a 0.80 s loop as designed. No check is open.

**Before starting, ask in one batch**
- Which feature comes first, if not this order.
- Sounds and textures to use from `assets/`, or vanilla only.
- Boss bar style, and who sees it.
- A third test mob for the checkpoint: ideally ranged and flying, with a held weapon, so that it uses most of the features.

**Checkpoint (milestone):** a third mob, built with the skill in a fresh session and with zero Java changes, that uses sounds, particles, a ranged attack, a hit effect, a hurt reaction, a summon, a spawn rule, a boss bar, bone hitboxes and an animated weapon. Same reuse-test rules as milestone 7.

- Ran 2026-12-20 with the Hollow Astronomer (`content/mobs/hollow_astronomer/`, a flying caster with a staff, 38 bones, 23 hitboxes). All ten features work in game with no Java changes. The resource pack, performance and thread safety gates pass. The memory gate failed its full run because it counted in mid-fight; a count with no mobs alive showed no leak. Its 14 findings are in `content/mobs/hollow_astronomer/reuse-test.md`. Two needed Java and were fixed the same day: hitboxes on bones that turn a lot (8.10, reopened) and homing bolts, which took the engine's tick task to 4.3 to 7.0 ms on average with five mobs and 25 bots. It now averages 0.30 to 0.87 ms, under the 1 ms target in section 6. The gaps in the skill's docs and tools are closed too. The user approved the model, textures and all seven animations. The animated texture runs at its normal speed (8.11). The user heard every sound on 2026-12-20 and approved them ("Sounds are good"). Nothing from the checkpoint is open.

---

## 8. The skill

`.claude/skills/complex-mobs/SKILL.md`. Its description should trigger on "add a mob", "boss", "place a model", "bbmodel", "custom entity", "effect model". Keep it under about 200 lines, with long reference material in separate files beside it.

1. **Intake.** Originals in `assets/mobs/<id>/`. Run `inspect` and `lint`. Fix or report every error.
2. **Define.** `build`, `draft`, then fill each `TODO` from the cue file or by asking once, in one batch.
3. **Load.** The pack loop from section 4.
4. **See.** Spawn with `--no-ai`, `cam` and `pose`. For each animation: first frame, middle, the moment of impact, last frame. Compare with the references.
5. **Fight.** Force each attack with `debug damage` on, then each phase, then death.
6. **Gate.** Performance, memory, thread safety, resource pack.
7. **Record.** New traps go into `knowledge/`.

Also include: the full `mob.yml` reference, the bone-name traps, a symptom table (invisible, purple and black, dark at night, spinning the wrong way, stuck after death), and a rule: **if a mob seems to need Java, extend the schema for everyone. Never special-case one mob.**

---

## 9. Questions for the user

Ask at milestone 0, in one batch. Use the default if there's no answer.

| Question | Default |
|---|---|
| Health, damage per attack, cooldowns, phase 2 threshold | Placeholder values, clearly marked |
| Is a 16-block dash right for your arenas? | Keep it, stop at walls and the arena's edge (8.8) |
| Faint glow pixels that Minecraft won't draw: delete or make solid? | Delete |
| Expected Vaelens alive at once, and players nearby | 1 boss, 50 players |
| Other resource packs or plugins (MythicMobs, Nexo, ItemsAdder) to merge with? | None |

---

## 10. Risks

| Risk | Plan |
|---|---|
| BetterModel renders something wrong | Milestone 1 finds it before any plugin code exists |
| Effects can't reach 60 bones without visible loss | Show the options and let the user choose quality or count |
| BetterModel 3.9.0 changes the API | Version pinned, one adapter class. Upgrade as its own task |
| Animation and damage drift under lag | One server-tick clock, tested at 10 TPS |
| mcflow 0.1.0 has no video or key presses | `pose` and `cam` for stills. The user judges motion and feel |
