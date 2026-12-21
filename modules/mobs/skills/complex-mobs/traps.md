# Traps, limits and symptoms

## Bone and texture names

BetterModel reads meaning into names. `mobtool lint` flags each of these; the code is in brackets.

- The first part of a bone name, before `_`, can be a tag [`bone-tag`]: `h` and `hi` follow the head, `b` and `ob` become hitboxes, `p` and `sp` seats, `tag` and `mtag` nametags, `glow` fullbright. `b_arm` becomes a hitbox, not an arm. To make hitboxes on purpose, list the bones in `build.json` and let `build` tag them. Bones called `hitbox` or `shadow` are special too [`bone-special-name`].
- Any cube with "glow" in its name is fullbright, even on the body texture [`cube-glow-name-body-texture`].
- Duplicate bone names (case-insensitive) stop an animated model loading [`duplicate-bone-animated`]. `build` renames them consistently.
- `render_mode: emissive` is ignored [`texture-render-mode-ignored`]. A glow texture must be named `*_e`. `build` renames it with `"rename_emissive": true`.
- Pixels with alpha 1 to 25 are never drawn, though Blockbench shows them [`faint-pixels`]. `build` clears them or makes them opaque (`faint_pixels`). Ask the user which.
- Textures must be embedded in the `.bbmodel` [`texture-not-embedded`]. `-` in a texture name isn't exported; `global_` is shared between models [`texture-name-prefix`].
- Cards textured on one side vanish from behind [`card-one-sided`]. UVs outside the texture are dropped [`uv-outside`].
- A hitbox bone's box never turns with the mob, and the part players click is square, so a long bone gets a poor fit [`hitbox-lopsided`]. Split a long body into segments about as long as they are wide.
- An animated texture is a column of square frames, with the UV size of one frame [`animated-texture-size`, `texture-tall-still`] and a `frame_time` in ticks [`animated-texture-time`].
- Ids in a `.bbmodel` must be real UUIDs. A script that writes `g_head` gets `Invalid UUID string` in the server log, and the model doesn't load.
- Elements outside -16..32 after BetterModel shrinks a bone break the model. `pack` checks the generated pack for this.

## Animation

- At most one frame a tick reaches the client: BetterModel samples 20 times a second and the client blends between. A flip-book frame shorter than 50 ms can't show [`flipbook-frame-lost`]; see `flip_books` in [mobtool.md](mobtool.md).
- Keys after the animation's end, or for bones that don't exist, are errors or warnings [`key-after-end`, `animator-unknown-bone`]. Global rotation and quaternion interpolation aren't supported [`animator-mode`]. Molang expressions are flagged [`molang`].
- A turn of more than 180° within one tick blends the short way round and spins backwards [`spin-too-fast`].
- Sound, particle and timeline keys in the file are ignored. Cues belong in `mob.yml` [`effect-keys`].
- `idle`, `walk` and `spawn` start by themselves. Don't start them from a timeline. An attack may still use one as its `animation` (below).
- Don't name an animation `damage`. BetterModel plays it by itself on every hit, cutting the current attack's animation short, and its own setting doesn't stop it [`animation-damage`]. Name it `hurt` and set `reactions.hurt.animation`.
- A `hurt` animation with keys on every bone hides the attack it plays over. Key only the bones that flinch (head, torso); the arms then keep swinging.
- Play attacks in place. Movement in an attack comes from `motion` in `mob.yml`, and walking from `walk-speed`. Root motion baked into the animation makes the model drift from its hitbox.

## What the engine can't do yet

Each of these needs a schema change that every mob gets (the rule in SKILL.md). Tell the user before starting one.

- A walking mob goes up steps of 0.6 blocks and down drops of 3 at most, and stops at walls. Higher ledges need `ai.move.jump` (mob-yml.md, "Behaviours"). No mob climbs walls or ladders.
- Strafing and backing off play the same animation as walking forward, so the feet skate. Keep `strafe` low, or use `hover`.
- A mob walks round an obstacle with Paper's pathfinder for 2 s at a time. It can end a step past its `return-home.range` before the engine stops it.
- Attack shapes are measured from the mob's feet. A mob hovering 4 blocks up misses players under it: give the shape a negative `up` offset, or make the attack a dive with a negative `rise`.
- `on-blocked: slide` is accepted but does the same as `stop`.
- `/tick freeze` hides effects that start just before it: the client never gets their first frames. Take effect screenshots with the server running.
- On-hit effects only happen when the damage lands: blocking with a shield, creative mode or another plugin cancelling the hit means no knockback, potion or fire. Test them in survival without a shield. The mcflow test client carries Resistance V, so its health doesn't drop, but on-hit still applies.
- An `up` knockback over about 1.5 can carry a player out of the arena or into fall damage; and a `pull` can drag them through the mob to the far side.
- Timelines hold effects, damage, sounds, particles and ranged attacks (projectiles, waves, strikes, beams), blinks, summons, and changes of held item and shown bones. No healing. Particles are for attack timelines only so far, not `sounds:`-style per-animation lists or effects.
- One target at a time, chosen by `ai.targeting` (with `duel: true`, the only one it fights).
- The hitbox keeps the base type's proportions. Only its height is set, and every vanilla box has a square footprint. Size it to the torso and let the head, tail and legs stick out: the milestone 7 hound is 3.1 wide and 8.3 long, on a ravager 3.75 tall (so 3.3 wide), and players hit it fine. Pick the base type whose width-to-height ratio is closest to the torso's. Only a mob where most of what players aim at falls outside any square box (a snake, a long wyrm) needs `hitbox.mode: bones` (mob-yml.md, "Hitboxes on bones").
- Enrage speeds up only the walk. `idle` keeps its speed, and attack animations always play as authored.
- Thorns armour never hurts an Infinity Engine mob. Vanilla only sets it off from its own melee and arrow code, not from damage a plugin deals (tested with Thorns 255, 2026-12-19).
- BetterModel's own red flash on hit is off; `reactions.tint` replaces it. It ignored repeat hits and couldn't change colour.
- A bone's texture can't be swapped. For a second look, add the variant as its own bones and use `show` and `hide`, or give the phase its own model.
- With `hitbox.mode: bones` the mob walks through holes 1 block wide, because Paper's pathfinder only sees the tiny base entity.
- One body model per phase. Phase changes swap the whole model at `swap-at`.
- Vanilla mobs never fight Infinity Engine mobs (the user's choice, 2026-12-18; there is no switch). They can't target the base entity, and any hit with a mob behind it is cancelled: melee, arrows, creeper blasts, tamed wolves. Players, lava, falls, commands and arrows with no owner still hurt. A summoned vanilla helper can't hurt a boss either.
- Summons are only checked for room against blocks, by hitbox. Long models (the hound is 8 blocks) overlap on a small `ring`, and again when they crowd round one target.
- Arena mobs spawned in a box or radius are only checked for room against blocks, by hitbox, like summons; a long model can overlap another on a small `count`.
- A spawn's `where` is checked only while its chunk is loaded. Nothing force-loads a chunk: the trigger reports `its chunk isn't loaded`.
- An arena can't hold a vanilla summon: it is placed inside and can walk out. Infinity Engine summons are held.
- Mobs that a vanilla summon makes itself aren't counted or cleared: an evoker's vexes outlive it.
- `/kill` on a summoner with a phase left starts that phase, so its summons stay. Use `/ie kill`.
- Damage follows server difficulty like any mob attack: on Easy, 12 lands as 7.

## No attack or death animation

Ask the user in the step 2 batch whether they'll add the missing animations. Until they do, with their yes:

- An attack can play `idle` or `walk`. Put its damage on a frame where the body strikes (a jaw snap, a lunge) and mark it `# PLACEHOLDER`. The AI goes back to `idle` once the attack ends. The hound bit this way and it worked in game.
- Leave `ai.death-animation` out. The mob dies where it stands and is removed after `ai.corpse` seconds.

A mob with no attacks at all is allowed (`attacks: {}`): it walks after its target and never hits.

## Server limits (plugin `config.yml`)

| Setting | Default | Effect |
|---|---|---|
| `limits.mobs-per-world` | 20 | More spawns are refused. |
| `limits.effects-per-world` | 60 | More effects are refused. |
| `limits.displays-per-mob` | 360 | A new effect ends the mob's smaller effects to fit, or is skipped. The body is never cut. |
| `limits.sounds-per-tick` | 32 | More sounds in one tick are skipped and counted in `/ie stats`. |
| `limits.particles-per-mob-per-second` | 400 | Counts each spawn's `count`; a trail is 4 spawns a tick. More are skipped and counted in `/ie stats`. |
| `limits.ranged-per-mob` | 12 | Projectiles, waves, strikes and beams one mob may have out. More are skipped and counted in `/ie stats`. |
| `limits.ranged-per-world` | 60 | The same, across all mobs in a world. |
| `limits.summons-per-mob` | 8 | Summoned mobs alive at once per summoner; more are skipped. |
| `limits.summons-per-world` | 20 | The same, across all summoners in a world. |
| `limits.hitboxes-per-mob` | 32 | A model with more hitbox bones is an error, and its mob doesn't load. |
| `limits.spawns` | 200 | Files in `spawns/` to load. Files past the cap show an error in `/ie spawns`. |
| `animation-range` | 48 | Players farther away see the model frozen in its last pose. |

## Sounds

- Blockbench sound keyframes don't play in game: BetterModel reads them and ignores them. `mobtool draft` copies them into `mob.yml`; `mobtool lint` notes them.
- A stereo file plays at full volume wherever the player stands. `mobtool pack` makes every file mono; an `.ogg` dropped straight into a pack by hand isn't.
- Don't read bone positions from BetterModel (`RenderedBone.worldPosition()`) for anything that matters. In a fast swing it is meters off: through Vaelen's overhand_toll slam it put the bell 8 blocks under the floor while the client drew it on the floor, and the main thread reads one of its frames or the next depending on the run. Infinity Engine reads the paths `mobtool sync` bakes; BetterModel's position is only the fallback for a bone with no path.
- Changed a model or added a `bone:` and didn't run `mobtool sync`: sounds and particles follow the old path, or fall back to BetterModel's.
- A looping animation with sounds is restarted on the server's tick at each cycle. Without that, BetterModel's loop drifts against the tick count a little every cycle and the footsteps slide off the feet.
- Only a bone with no baked path depends on a player watching: with no viewers, BetterModel stops updating its bones.

## Symptoms

| You see | Likely cause | Check |
|---|---|---|
| Pale see-through boxes over the model | The player is in spectator mode, which draws the invisible base entity | `gamemode creative` |
| Nothing at all | Model not loaded: `sync` without a restart, or BetterModel failed to read it | `/ie validate <id>`; BetterModel lines in `server_logs` |
| Nothing, only from some angles | `sight-trace: true` | Set it to `false` |
| Some parts missing | Bone hidden or not exported in Blockbench [`hidden-bone`], scale 0 at rest, a one-sided card seen from behind, or UVs outside the texture | `lint` |
| Purple and black | Texture missing from the pack, or the pack isn't served | The pack loop, all five steps; `gate_resource_pack mobs` |
| Dark at night, glow parts too | Glow texture not named `*_e` | `lint`; `rename_emissive` |
| Glow pixels missing | Alpha 1 to 25 | `faint-pixels` in `lint` |
| Spins the wrong way | A turn over 180° in one tick, or quaternion interpolation | `spin-too-fast`, `animator-mode` |
| Flicker, or frames skipped in an effect | Flip-book frames shorter than a tick | `flipbook-frame-lost`; `flip_books` |
| Stops walking after one stride | `walk` not listed as `loop` | `animations` in `mob.yml` |
| Feet slide | `walk-speed` doesn't match the stride | The cue file, or `mobtool stride` |
| Faces away while attacking | Blow lands off its facing line | Offsets from the keyframes; `lock-facing-at` |
| Stuck after death | No death animation found, or a model spawned with BetterModel's own command | `ai.death-animation`; remove `/bm` models |
| Mob doesn't load, others do | An error in its `mob.yml`, often a `TODO` | `/ie validate <id>` |
| Effect doesn't appear | Over a cap | `/ie stats`: `capped-effects`, `effects` |
| An animated texture plays too slowly | The client draws under 20 frames a second. The test client drops to 10 after 10 minutes without input | Touch a key in the game window, then look again |
| Hits miss a part of the body | The bone isn't a hitbox, or its box is too small | `/ie debug <iid> hitbox` draws the boxes; `hitbox-partial` in `lint` |
| Frozen when far away | `animation-range` working as meant | Come within 48 blocks |

## Recorded traps

| Id | Symptom | Cause | Fix | Evidence |
|---|---|---|---|---|
| `hound-emissive-cube` | The Hound's muzzle highlights disappeared even though the handoff image comparison passed. | The export split glowing faces by alpha mask while the shipped material made the whole cube emissive. | Put all textured faces of each glowing cube on the _e sheet. Compare the affected feature in the client. | workflow_v2: [report.json](../../../../build/check7/export-live2/report.json), [report.json](../../../../build/check7/export-live3/report.json), [44a49718.png](../../../../server/screenshots/handoff/44a49718.png), [8ee8b28b.png](../../../../server/screenshots/handoff/8ee8b28b.png) |
| `mixed-arena-load-scene` | The first mixed-arena gate measured 15.6 ms median and failed. | The run had bots spread across arenas and an extra Hollow Astronomer. | Gather bots in the intended area. Check live mobs and display counts before sampling. The controlled run held ten mobs and 355 displays at a 7.3 ms median. | workflow_v2: [perf1.json](../../../../build/check7/load/perf1.json), [perf3.json](../../../../build/check7/load/perf3.json), [verification.md](../../../../content/mobs/workflow_v2/verification.md) |
