# Milestone 7 reuse test: Blightbone Hound

A fresh session added the Blightbone Hound using only the `complex-mobs` skill (`SKILL.md`, `mob-yml.md`, `mobtool.md`, `traps.md`). No Java was changed and the skill wasn't edited. Date: 2026-12-16.

Below is every place the skill was wrong, unclear or silent, and every point where I had to look elsewhere to carry on. Each item gives the step I was on. Items marked **outside** were answered from somewhere other than the skill.

## Result

| Check | Result |
|---|---|
| `/ie validate blightbone_hound` | No errors |
| Chases a bot | Yes, at 1.07 b/s, the measured stride speed (10.3 blocks in about 9.5 s) |
| Bites a bot | Yes. 9 damage lands as 5.5 on Easy, one hit per window, every 6.5 s (4 s attack + 2.5 s cooldown) |
| Takes damage | Yes. 100 damage took 93.6 HP (armor 8) |
| Dies cleanly | Yes, from `/ie kill` and from a lethal hit: removed after 3 s, 0 trackers and 0 displays left. See finding 14 for the exception |
| `gate_resource_pack mobs` | Pass (pack format 97, 3,206 models) |
| `gate_performance` | Pass. Median 13.3 ms against 11.0 ms with no hound (+2.3 ms, +21%, limit 25%). IE's own tick task: p50 21 µs, max 2.7 ms |
| `gate_memory` | Pass on the second run (see finding 12) |
| `gate_thread_safety infinityengine` | Pass |
| In game against the renders | Pass, 2026-12-17: front, back, both sides, day and night, walk at 0, 0.3, 0.6 and 0.9 s, idle at 0 and 1.84 s (`server/screenshots/blightbone_hound/`), judged by the visual verifier. The skull looks bone-coloured where the render shows a green glow: the file's skull faces are opaque bone colour plus alpha-8 green pixels that Minecraft never draws. Left to the user. |

The hound runs on placeholders the user agreed to: the attack plays `idle`, and it dies without a death animation, because the model has neither (finding 3).

## Findings

### Step 1, intake

1. **`inspect` doesn't list the bones.** The skill says "Note the bones", and mobtool.md says `inspect` gives "Bones, cubes, ...". The summary and the JSON give only counts. I parsed the `.bbmodel` myself to get the tree (names, pivots, cubes per bone), which I needed for the jaw, the paws and the hitbox. **Outside:** my own script and `modules/mobs/knowledge/bbmodel-5-structure.md`.
2. **A lint `error` doesn't always stop anything.** SKILL.md says "Every `error` stops the model loading or makes it look wrong", and `lint` exits 1. Here the only error was `texture-render-mode-ignored`, which `build` fixes with `rename_emissive`. The skill could say which error codes `build` fixes, so an exit 1 at intake isn't read as a blocker.
3. **Silent: a model with no attack or death animation.** The hound has only `idle` and `walk`. `mob-yml.md` makes `attacks.<name>.animation` required, so a mob can't fight without an attack animation. Nothing says what to do: ask for the animation, use a placeholder, or stop. I asked the user, who chose a placeholder (the bite plays `idle`, with damage on its jaw snap). That conflicts with traps.md ("`idle`, `walk` and `spawn` start by themselves. Don't play them from a timeline"), which only covers timelines. Playing `idle` as an attack worked in game. The skill should cover this case and say whether reusing `idle` or `walk` as an attack is allowed.
4. **Unclear: a missing death animation.** mob-yml.md says of `ai.death-animation` (default `death`): "If the model has no animation by that name, the mob dies without one (and naming one that doesn't exist is an error)." It doesn't say whether leaving the key out, so the default `death` is missing, counts as "naming" it. I left it out and `/ie validate` passed, so the default is allowed. Say so.

### Step 2, define

5. **Silent: how to measure `walk-speed` without a cue file.** The skill says to match the stride ("Feet slide → measure the stride") but not how, and mobtool has no command for it. **Outside:** `modules/mobs/knowledge/infinityengine-combat-26-3.md` describes the planted-foot method (Vaelen's foot moves 1.1 units per 0.05 s). I wrote a forward-kinematics script: the hound's planted paw moves 0.86 px a tick, so 1.07 b/s. In game it walked 1.07 b/s. Worth a `mobtool stride <id>` command.
6. **The hitbox rules don't cover a long body.** traps.md says a long, low model needs a ravager, and that "a box that doesn't fit any vanilla type needs a schema change". Every vanilla box has a square footprint, so any long four-legged mob (3.1 wide, 8.3 long here) "doesn't fit". Is that a schema change, or is a torso-sized box good enough? It reads as if a four-legged mob always needs Java, which contradicts "a four-legged one doesn't" a few lines above. I asked the user, who chose a ravager sized to the torso (3.75 tall, so 3.32 wide; head and tail outside the box). Say how much may stick out.
7. **Unclear: what `hitbox.width` should be.** mob-yml.md says width is "used for wall checks while moving and for the `body` damage shape, not for the box players hit". It doesn't say what to choose when it differs from the real (scaled) width. I used the model's width (3.1); the real box is 3.32.
8. **Unclear: where a bite's reach is measured from.** `range` is "from the mob's centre to the near side of the target". The skill doesn't say where the centre is on a model whose origin isn't in the middle of its length. The hound's origin is 3.6 blocks behind its jaw tip. I took the offsets from the bone pivots (jaw tip 3.6 ahead and 1.7 up); in game the bites hit.
9. **`draft`'s output headers are misleading.** It writes "from ... `VFX_CUES.md`" when there's no cue file, and its summary calls the hound "boss models". It also writes `effects:` and `attacks:` empty, which is null in YAML. I wrote `effects: {}` and `phases: []` and didn't test whether null passes.
10. **The CLAUDE.md pipeline isn't mapped to the skill.** The skill doesn't say whether CLAUDE.md step 1 (knowledge check) or step 2 (ui-layout approval) apply to a mob. I ran `mcflow kb list`, and treated the user's renders in `layouts/blightbone_hound/` as the approved layout. Steps 5 to 7 (humanize, re-verify, re-index) don't apply when no code changes; the skill could say so.

### Step 3, load

11. **`resourcepack_build_and_serve` failed: port 8765 was in use.** Another mcflow instance (another session's) was already serving packs. It serves the same `.mcflow/packs/mobs.zip`, which the failed call had already rewritten, but `server.properties` kept the old SHA-1. I updated the two SHA-1 values by hand and restarted. This is mcflow, not the skill, but the skill's pack loop has no "if serving fails" step. Two sessions sharing one test server will hit this.

### Step 6, gate

12. **Silent: how to run `gate_memory` on a mob.** The skill says "spawn, fight, kill and remove the mob repeatedly". `gate_memory` only runs a `featureCommand` as non-op bots, so they can't spawn or kill. I ran an RCON loop in the background (spawn with AI, wait 10 s, `/ie kill`, every 15 s) while the gate ran. The first run "failed" on `CombatLog$Hit` (16 → 23 → 29). **Outside:** the code (`CombatLog`, which keeps the last 50 hits for `/ie hits`): the growth was the history filling up, not a leak. After filling it to 50 the gate passed with every class flat. The skill should say how to drive the cycle and to fill the hit log first (or IE could offer `/ie hits clear`).
13. **Silent: what to compare performance against.** "A saved no-mob baseline taken with the same client state" doesn't say which bot behaviour, count or length, or whether to fight with `use_feature` (bots can't run `/ie`). I used 10 idle bots for 60 s for both runs, with the hound spawned beside them.

### Engine issues found while gating (not the hound's data)

14. **A mob killed while its chunk isn't ticking comes back alive.** With no player online, `/ie kill` returned `dead`, but the mob stayed in `/ie list` as `idle` at full health. Later `/ie kill` said "already dead" while the list still showed it `idle`. When a bot loaded the chunk, 11 stuck hounds became 13: one killed earlier (`3fe1bb01`, which `/ie kill` then reported as "no live mob") came back, plus one more. All of them died and were removed once they were killed with the chunk loaded. The milestone 5 note "a mob whose chunk unloads comes back once" doesn't cover a mob that is dead or dying. This needs Java, so I stopped there. It would affect Vaelen too.
15. **Removal spikes in IE's tick task.** The first death after a restart took 33.9 ms in one tick. Removing 12 hounds at once (after the chunk reload above) took 55.6 ms. Five at once took 2.4 ms, and single deaths 1.6 ms. The large ones followed a restart or a restore, so they may be JIT warm-up or restoring, but they're worth measuring in the load test.
16. **+2.3 ms median for one 25-bone mob with 10 bots** (21%). IE's own task stayed under 0.25 ms at p95, so the cost is mostly outside IE: BetterModel packets and the ravager itself. It's within the gate's limit. Flagged for the load test with 500 players.

## Files

- `build.json`, `mob.yml`, `decisions.md` (the user's answers, dated) and `models/` in this folder.
- `server/server.properties`: resource-pack SHA-1 updated by hand (finding 11).

## What was done about each finding (2026-12-16)

| # | Fix |
|---|---|
| 1 | `mobtool inspect` lists the bone tree with pivots and cube counts. |
| 2 | SKILL.md step 1 names the four lint errors `build` fixes. |
| 3 | traps.md has a section "No attack or death animation"; mob-yml.md says an attack may play `idle` or `walk`. `draft` writes `attacks: {}` with a `TODO` when there's no attack animation. |
| 4 | mob-yml.md: leaving `ai.death-animation` out is fine; naming a missing one is an error. `draft` notes a missing death animation. |
| 5 | New `mobtool stride`: 1.06 b/s for the hound, 1.37 for Vaelen (cue file 1.375). `draft` points at it. |
| 6 | traps.md: size the box to the torso and let the rest stick out; only a mob mostly outside any square box needs a schema change. |
| 7 | mob-yml.md: `hitbox.width` is the width that should stop at walls, usually the torso. |
| 8 | mob-yml.md: the centre is the base entity's position, the model's origin; use the jaw's pivot from `inspect`. |
| 9 | `draft`: header says "(no cue file)", "body models", and writes `effects: {}`, `attacks: {}` and `phases: []`. |
| 10 | SKILL.md maps the CLAUDE.md pipeline onto the skill. |
| 11 | SKILL.md step 3: what to do when port 8765 is taken. |
| 12 | SKILL.md step 6: how to drive `gate_memory` from RCON, and filling `/ie hits` first. |
| 13 | SKILL.md step 6: what the performance baseline must match. |
| 14 | Fixed in Java (`MobManager.forgetUnloaded`, and a second copy of a live mob is removed on load), with three MockBukkit tests. Checked on the server: an unloaded mob leaves `/ie list`, so it can't be killed there; one killed and unloaded before its corpse time ran out was removed when its chunk loaded; 10 left over from earlier runs came back as tracked mobs and were removed cleanly. |
| 15, 16 | Left for the load test (Doc.md milestone 7). |
| new | Found during the visual check: in spectator mode the hidden base entity shows as pale see-through boxes over the model. SKILL.md step 4 and traps.md now say to use creative. |
