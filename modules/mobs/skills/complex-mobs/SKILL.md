---
name: mobs-complex-mobs
description: Add a Blockbench model to the server as a mob, boss, prop or effect with Infinity Engine and BetterModel - intake and lint, mobtool build, mob.yml, the pack loop, posing and screenshots, forcing attacks and phases, then the gates. Use when asked to add a mob or boss, place a model, bring in a bbmodel, make a custom entity, or add an effect model, and when a mob shows up invisible, purple and black, dark at night, spinning the wrong way or stuck after death.
---

# Complex mobs

Infinity Engine (IE, `plugins/infinityengine/`) runs Blockbench mobs on BetterModel 3.8.0. A mob is data: models in `content/mobs/<id>/models/` and one `content/mobs/<id>/mob.yml`. Java is shared by every mob.

**If a mob seems to need Java, extend the schema for everyone. Never special-case one mob.** Tell the user before starting: a schema change is its own task, with tests, and goes through the full pipeline in CLAUDE.md.

The user owns `assets/mobs/**`. Never edit those files. Every fix goes into the build output, `build.json` or `mob.yml`.

Reference, read when you reach the step:

- [mob-yml.md](mob-yml.md): every `mob.yml` key, its default and its errors.
- [mobtool.md](mobtool.md): mobtool commands, `build.json`, the cue file format.
- [traps.md](traps.md): bone-name traps, what the engine can't do yet, and a symptom table.
- [spawns.md](spawns.md): `spawns/<id>.yml`, spawn rules, conditions and arenas.

`Doc.md` is the engine's design, `DocV2.md` the current plan. Vaelen (`content/mobs/vaelen/`) is the worked example: copy its shapes, not its numbers.

Run mobtool from anywhere in the workspace:

```
infinity mobtool <command> ...
```

Each command prints a summary and writes JSON under `build/mobtool/`.

How this fits CLAUDE.md's pipeline: step 1 (knowledge) is `infinity kb list` plus this skill. Step 2 (layout) is the user's Blockbench renders in `layouts/<id>/`; ask for them if there are none. A mob that only adds data (`build.json`, `mob.yml`, built models) has no code to humanize or re-index, so steps 5 to 7 apply only when mobtool or the Java changes.

**A prop that only stands there needs no `mob.yml`.** Do steps 1 and 3 with a `build.json`, then `/ie place <model> <world> <x> <y> <z> [yaw] [scale] [animation]`. It has no entity, loops its animation and survives restarts. Write a `mob.yml` only if players can hit it or it does something.

## 1. Intake

The user puts the originals in `assets/mobs/<id>/`. A model made here with 3Dixel is in `content/mobs/<id>/art/blockbench/` instead, and `build.json` points there; export it with the shared exporter ([mobtool.md](mobtool.md), "From 3Dixel to a .bbmodel"), not one written for the mob. Either way there is:

- one `.bbmodel` per body (one per phase, if the look changes);
- one `.bbmodel` per effect;
- optionally a `VFX_CUES.md` (format in [mobtool.md](mobtool.md)).

Then:

1. `infinity mobtool inspect <file>` on each file. It lists the bone tree with each pivot in model pixels (16 to a block, from the model's origin), the animations with lengths, and the extents. Note where the jaw, claws or weapon are: attack offsets come from those pivots.
2. `infinity mobtool lint <file>... --budget 60`. Every `error` stops the model loading or makes it look wrong. `build` fixes four of them: `duplicate-bone`, `duplicate-bone-animated`, `texture-render-mode-ignored` (with `rename_emissive`) and `flipbook-frame-lost` (`flip_books`). Read [traps.md](traps.md) for each code you don't recognise.
3. Check the animations. A mob that moves needs `idle` and `walk`; an attacker needs an attack animation, and a death animation is expected. If one is missing, it goes in the step 2 batch ([traps.md](traps.md), "No attack or death animation").
4. Report what the build can't fix to the user, in one batch, with the file, the bone or animation, and what you'd do. Don't edit their file.

## 2. Define

1. Write `content/mobs/<id>/build.json` by hand: the source folder, the models, budgets, splits, and texture options ([mobtool.md](mobtool.md)). Start from Vaelen's.
2. `infinity mobtool build <id>`. It writes `content/mobs/<id>/models/`. Read the before and after counts and the largest error. Exit code 3 means a model is over `budget_limit`: show the user the `options` in the report (which bones to drop or merge). Never drop visible parts on your own.
3. `infinity mobtool draft <id>` writes a first `mob.yml`. Everything the files don't say is `TODO`, with the source text beside it as a comment.
4. Fill each `TODO` from the cue file, the keyframes or the user. Ask once, in one batch: health, damage, ranges, cooldowns, phase thresholds, hitbox, and what to do about missing animations. A mob with any `TODO` left is disabled, and `/ie validate <id>` names each one.
5. Sounds: put each one on the frame it belongs to (a foot landing, a swing, a hit), the same way as damage. `mobtool stride` prints when each foot lands. Until the user supplies audio, use vanilla sounds marked `# PLACEHOLDER` (mob-yml.md, `sounds`).
6. With no cue file, `infinity mobtool stride <body model>` gives `walk-speed`: how fast the `walk` cycle's planted feet move, so they don't slide. It finds the feet itself (`--bones` names them if not). It gives Vaelen 1.37 against the cue file's 1.375, and the hound 1.06; the hound walked 1.07 in game.

Never guess a number. A placeholder is allowed only if the user agrees, and it's marked `# PLACEHOLDER` with the reason. Record what the user decides in `content/mobs/<id>/decisions.md`, dated.

## 3. Load (the pack loop)

Two tools are involved, so do all five steps every time a model changes:

1. `infinity mobtool sync <id>`, then `server_restart`. BetterModel builds its pack on start. Sync also bakes the paths of the bones mob.yml names (mob-yml.md, "Bone paths"); read the "no path" lines it prints.
2. `infinity mobtool pack`. It fails if any element is outside -16..32, which mcflow's gate doesn't check.
3. `gate_resource_pack mobs` must pass.
4. `resourcepack_build_and_serve mobs` (this restarts the server).

For release, list the approved mobs, models, and spawns in `bundle.json` and build with `infinity bundle`. Test the JAR and matching ZIP on a fresh Paper server before shipping.
5. `client_join`, then look.

Only `mob.yml` changed? `sync` then `/ie refresh` is enough (no pack rebuild); refresh reloads the bone paths too. `/ie refresh` replies when the reload is done; a `/ie validate` sent before then sees the old definitions.

If step 4 fails because port 8765 is in use, another mcflow (often another session) is serving packs from the same `.mcflow/packs/` folder, and the call has already rewritten the zip. Copy its SHA-1 into `resource-pack-sha1` in `server/server.properties`, then restart. Tell the user: two sessions are sharing one test server.

## 4. See

Use `server_command` for each step. `<id>` is the mob's id from `mob.yml`; `<iid>` is the instance id that `spawn` returns.

1. `/ie validate <id>` must return no errors. Read its `warnings` too: they load, but probably don't play as meant (a shot too fast to see, a homing bolt that can circle for ever). `/ie info <id>` lists animations with lengths, attacks and effects.
2. `/ie spawn <id> <world> <x> <y> <z> <yaw> --no-ai`. Note the `<iid>` it returns.
3. Put the player in creative, never spectator: a spectator sees the hidden base entity as a pale see-through ghost over the model. Send `/ie cam` over RCON, so its reply doesn't cover the screen. `/ie cam <iid> front 8 <player>`, then `client_screenshot`. Repeat for `back`, `left`, `right` and `top`, by day and at night (`time set midnight`).
4. For each animation, freeze it with `/ie pose <iid> <animation> <seconds> <player>` and screenshot the first frame, the middle, the moment of impact and the last frame. For an attack, pose the attack's name (`star_bolts`), not its animation's (`cast_bolt`): only then do its `show`, `hide` and `hold` entries, sounds and particles run. `/ie pose <iid> off` resumes; a prop needs `/ie play <id> <animation>` as well.
5. Effects alone: `/ie fx <id>:<effect> <world> <x> <y> <z> <yaw> --pose <seconds>`, and `/ie fx clear` after.
6. Compare with Blockbench renders at the same angles, saved under `layouts/<id>/`. Use the verifier-visual agent for the comparison.

Screenshots are single frames. Motion and feel are the user's call: ask them to watch.

## 5. Fight

1. `/ie debug <iid> damage` draws each damage window's shape with particles.
2. Force each attack: `/ie attack <iid> <attack> <player>` (or a bot's name). Check the shape lines up with the blow at the moment of impact (pose it).
3. `/ie hits <iid>` lists the hits: tick, window, target, damage, health before and after. One hit per target per window unless `once-per-target: false`.
4. Force each phase: `/ie phase <iid> <n>`. Then let the AI fight one bot: spawn without `--no-ai`, and `bot_join` a bot nearby.
5. Reactions (mob-yml.md, `reactions`): hit it and watch the tint and the flinch. Stagger it mid-attack with `damage <entity> <amount>` from the console (`entity` from `/ie list live`), over `poise.damage`: the attack stops and `/ie list live` shows `reacting: stagger`. Damage it below `enrage.below` and check `enraged: true` and a faster walk.
6. Ranged attacks (mob-yml.md, "Ranged attacks"): fire each with `/ie attack`, and read its position and speed from `/ie list live`. Check the warning can be seen from where the player stands, and that stepping out of a strike or jumping a wave avoids it.
7. Behaviours (mob-yml.md, "Behaviours"): watch `state`, `target`, `from-home` and `airborne` in `/ie list live`. With `return-home`, lead the mob past its `range` and check it turns back, can't be hurt on the way and heals.
8. Spawn rules and arenas ([spawns.md](spawns.md)): `/ie spawns` lists the files and their errors, `/ie spawns trigger <id>` sets one off, `/ie spawns info <id>` shows `alive` and `last`. Walk a player in and out for `player-enters`, and check the mob stays inside its `arena` at the edge, when dashed, and when knocked back.
9. `/ie kill <iid>`: death plays, holds for `ai.corpse` seconds, then the mob is removed. Once it is, `/ie stats` shows no trackers left for it.
10. Boss bar and nametag (mob-yml.md, `bar`, `display-name`): `/ie stats` shows `bars`, `bar-viewers` and `nametags`. Damage the mob in steps to see the lit slots, the phase colour and name change, and the nametag colours green, yellow and red. Walk out of `bar.range` and back, and kill the mob: the bar and the nametag must go. For a nametag, put the tagged bone clear above the model: it is a depth-tested `TextDisplay` and model parts in front of it hide it.

Test bots get in the way in four ways:

- A survival bot sets off spawn rules. `/ie spawns disable <id>` while you test something else, and enable it again after.
- A bot doesn't move when knocked back. Measure knockback on the real client.
- A bot that logs in thousands of blocks from the origin is kicked for "sending too many packets", and a new name starts at the world spawn. Teleport bots near the origin before they leave; if a new name is kicked, check where the world spawn is.
- `/ie kill` and `/ie remove` can't reach a mob in an unloaded chunk, and a mob from `/ie spawn` comes back when the chunk loads. Keep a player or a `forceload` there while a script drives a fight.

Damage scales with the server's difficulty, like any mob attack. Check `/ie hits` against the difficulty before calling a number wrong.

11. Hitboxes on bones (mob-yml.md, "Hitboxes on bones"): `/ie debug <iid> hitbox` draws each box and replies with its position and size. It is a toggle: a reply with no `parts` means you switched it off, so run it again. Hit every part, and check that empty air beside the body can't be hit. `/ie break <iid> <part>` breaks a part; `broken` in `/ie list live` names those that are.
12. Looks (mob-yml.md, "`held` and `hidden`"): pose the attack before and after each `hold`, `show` or `hide`, screenshot both, and check the look goes back when the attack ends.

## 6. Gate

The verify skill, on the live mob:

- `gate_resource_pack mobs`.
- `gate_performance` with the mob fighting bots, against a no-mob baseline taken the same way: the same bot count, behaviour and length (the hound used 10 idle bots for 60 s, with the mob spawned among them for the second run). Bots can't run `/ie`, so spawn with RCON.
- `gate_memory`: its bots aren't operators, so drive the mob from a background RCON loop while the gate runs: spawn with AI, wait about 10 s, `/ie kill`, repeat. Also spawn one where no player is, so its chunk unloads, and clear it after (`forceload add` its chunk, `/ie remove <iid>`, `forceload remove` the same chunk). Don't use `/ie remove all`: it also deletes every placed prop for good, and other sessions' mobs. The gate's `featureCommand` can be `/help`. First fill `/ie hits` to its 50-hit cap with a few fights: until it's full, `CombatLog$Hit` grows and looks like a leak.
- `gate_thread_safety infinityengine`.
- `/ie stats`: `displays` is the total on the server. The cap (`limits.displays-per-mob`) ends a mob's smaller effects when it would go over; `capped-effects` counts that and should stay 0 in a normal fight. For a mob that summons, `summons` should return to 0 after its death, and `capped-summons` should stay 0 in a normal fight.

Budgets are in `Doc.md` section 6. A mob over a budget goes back to the user with the numbers.

## 7. Record

New traps go into [traps.md](traps.md) and proven techniques into `modules/mobs/knowledge/` (the knowledge skill), then `infinity kb validate`. Anything this skill got wrong gets fixed here, in the reference files, in mobtool or in the schema. Don't push knowledge without the user's yes.
