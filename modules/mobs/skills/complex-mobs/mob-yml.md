# mob.yml reference

One file per mob, `content/mobs/<id>/mob.yml`. `mobtool sync` copies it to `server/plugins/infinityengine/mobs/<id>/mob.yml`. Source of truth: `define/DefinitionParser.java`. If this page and the parser disagree, the parser wins: fix this page. Where and when a mob appears, and the arena it can't leave, go in a separate file: [spawns.md](spawns.md).

Times are seconds in the file, stored as ticks (`round(s × 20)`). Distances are blocks.

**Any error disables the mob, and other mobs keep working.** `/ie validate <id>` lists every error with its key (for example `attacks.bite.timeline[1].at: still TODO`). A `TODO` left anywhere the parser reads is an error.

## Top level

| Key | Required | Meaning |
|---|---|---|
| `id` | yes | Lowercase letters, digits and `_`. Must be unique across all mobs. |
| `base` | yes | The hidden vanilla entity, any living type (`HUSK`, `RAVAGER`, ...). Its vanilla goals are removed and the plugin moves it. Pick one whose width-to-height ratio matches the model: that sets the hitbox shape. |
| `model` | yes | The built model for phase 1. Must be loaded by BetterModel (`sync`, then restart). |
| `sight-trace` | no, `false` | Keep `false`. `true` hides the model whenever its origin is outside the player's view cone, so big models vanish. |
| `display-name` | no, the mob `id` | Name shown in the boss bar or nametag. A phase can have its own (see `phases`). The boss bar shows it in capitals, cut at 27 letters; a nametag shows it as written. |
| `bar` | no | A block that makes this mob a boss and gives it a boss bar (see `bar` below). Leave it out and the mob can get a nametag instead. |
| `stats.health` | yes | > 0. |
| `stats.armor` | yes | >= 0. |
| `stats.knockback-resistance` | yes | 0 to 1. |
| `hitbox.mode` | no, `entity` | `entity`: players hit the scaled base entity. `bones`: they hit the model's hitbox bones. See "Hitboxes on bones". |
| `hitbox.height` | yes | > 0. The base entity is scaled (up to 16 times) to this height, so players can hit the model anywhere. Its width scales by the same factor, so **the real box keeps the base type's proportions**: a husk scaled to 6 tall is 1.85 wide. `/ie debug <iid> hitbox` shows the real box. |
| `hitbox.width` | yes | > 0. Used for wall checks while moving and for the `body` damage shape, not for the box players hit. Use the width of the part that should stop at walls, usually the torso; it can differ from the real box. |
| `walk-speed` | yes | Blocks per second while chasing. Match the `walk` animation's stride, or its feet slide: the cue file gives it, or `mobtool stride` measures it. |

### Hitboxes on bones

For a body no single box fits: long, arched, or with limbs that matter.

```yaml
hitbox:
  mode: bones
  width: 1.5                # still used for walls, water and the `body` shape
  height: 3.5
  parts:                    # optional; a hitbox bone not listed takes normal damage
    head: { damage: 2 }     # multiplier, 0 to 10
    shell: { damage: 0 }    # immune
    horn:
      break: { health: 40, hide: [horn], effect: horn_burst, damage-after: 1 }
```

- List the bones under `hitboxes` in `build.json` ([mobtool.md](mobtool.md)). Every model the mob wears, phases included, needs at least one. Use the bone names from your file, without the `b_` tag.
- `break.health` is the damage that part takes, after armor, before it breaks. `hide` defaults to the part itself and hides everything under it. `effect` needs `anchor: world`. `damage-after` is the multiplier once broken, if the part still shows; it defaults to `damage`.
- A broken part stays broken through a refresh or a restart. Damage toward breaking it doesn't survive one.
- A box follows its bone through any turn and swing, so list the limbs themselves. It sits on the middle of the bone's cubes and doesn't turn with them. In a very fast swing it can be up to a tick early or late.
- A hidden bone can't be hit. A sweep never adds a second hit on the same mob.
- Phase locks, duels, `invulnerable` and armor work as with `entity`.
- Damage with no part, such as fire, falls and commands, counts as 1.
- Walls: the base entity is tiny, so the pathfinder takes the mob through holes 1 block wide. Keep small gaps out of its arena.
- At most `limits.hitboxes-per-mob` (32) per model. A mob over it doesn't load.

### `held` and `hidden`

```yaml
held: { right: iron_sword, left: { item: shield, item-model: infinityengine:bone_shield } }
hidden: [flame]            # bones not shown until an attack shows them
```

An item shows on the model's `ri_` (right) or `li_` (left) bone. It is only for looks and is never dropped. List bones named in `hidden`, `show`, `hide` and `break.hide` under `keep` in `build.json`, or `build` may fold them into another bone.

## `bar` (boss bar; all keys optional)

A mob with a `bar:` block is a boss: it gets a boss bar (art defined in `layouts/boss_bar.layout.md`) instead of a nametag. A mob without one gets the nametag below when its model has a nametag bone.

| Key | Default | Meaning |
|---|---|---|
| `range` | 48 | Blocks; players this close see the bar. Above 0 and at most 128. Leaves range, dies, logs off or changes world: the bar goes away. |
| `duel-only` | `false` | `true`: only the player the boss is fighting (its current target) sees the bar. |
| `colours` | crimson `#C0392B` for phase 1, violet `#8E44AD` for later phases | Phase number to hex colour: `1: "#c0392b"`. Any other key in `bar` is an error. |

The bar updates when the phase, the number of lit health slots (20, one per 5 %), the colour or the name changes, not every tick.

### Nametag

A mob without `bar:` shows two lines above its model when the model has a bone tagged `mtag`, `tag` or `ptag` (the first one found): the name in white, then `health / max` rounded, green above 50 %, yellow from 25 % to 50 %, red below. It updates when the rounded health, colour or name changes and is cleared when the mob dies. Adding or removing `bar:` and running `/ie refresh` switches live mobs between the two. No tagged bone: no nametag. The bone must sit clear above the model: the nametag is a depth-tested `TextDisplay` and model parts in front of it hide it.

## `ai` (every key optional)

| Key | Default | Meaning |
|---|---|---|
| `duel` | `false` | Fights one player: keeps one target, ignores and doesn't hurt anyone else. |
| `aggro-range` | 24 | Notices a player this close. |
| `leash-range` | 48 | Gives up on a target this far away. |
| `turn-speed` | 180 | Degrees per second while winding up an attack. |
| `recover` | 0.8 | Seconds it stands still after an attack. |
| `death-animation` | `death` | Played and held on death. Leave the key out and the model has no `death`: the mob dies without an animation and is removed after `corpse` seconds. Naming an animation the model doesn't have is an error. |
| `corpse` | 3 | Seconds the last death frame stays before the mob is removed. |

### Behaviours

Each is a block under `ai`; leave one out and the mob doesn't do it. Any other key under `ai` is an error. `speed` is a multiple of `walk-speed`, above 0 and at most 3, default 1. Home is where the mob was spawned, or last put with `/ie move`; it survives restarts.

| Block | Keys (default) | What it does |
|---|---|---|
| `targeting` | `pick` (required): `nearest`, `last-attacker`, `lowest-health` or `random`; `stick` (5) | Picks a target again every `stick` seconds. Without the block, the mob takes the nearest player and keeps them until they leave or die. `last-attacker` remembers a hit for 10 s and then falls back to nearest. An error with `duel: true`. |
| `keep-distance` | `range: [min, max]` (required), `strafe` (0), `switch` (3) | Comes closer beyond `max`, backs off inside `min`. In between it circles at `strafe` times walk speed, changing side about every `switch` seconds. An error with `mode: fly`. |
| `retreat` | `below` (required, share of health), `seconds` (required), `cooldown` (20), `speed` | Runs from its target, then fights on. It turns to fight early if it is cornered for half a second. |
| `wander` | `radius` (required), `pause` (`[2, 6]`), `speed` | With no target, walks to random spots within `radius` of home. |
| `patrol` | `points: [[x, y, z], ...]` (required, offsets from home), `pause` (2), `speed`, `order` (`loop`, or `back` for there and back) | With no target, walks the points. A point it can't reach is skipped. Not together with `wander`. |
| `return-home` | `range` (required), `heal` (0.1, share of full health per second), `speed` | The mob never moves itself further than `range` from home. It drops a target that goes further, and players standing further out can't hurt it. Then it walks home, taking no damage, and heals while it has no target. `range` must reach as far as it wanders or patrols. |
| `move` | `mode` (`walk`), `jump` (0, at most 4), `height` (3), `climb` (3 blocks a second), `circle` (6), `animation` (`walk`) | How it gets about (below). |

`move.mode`:

- `walk`: on the floor. `jump` is the highest ledge it hops onto while moving.
- `fly`: always moving forward, `height` blocks up, circling its target (or home) at `circle` blocks.
- `hover`: hangs `height` blocks up and moves any way. `keep-distance` works with it.
- Either way, the mob falls to the floor when it dies, while its death animation plays. Animate the collapse in place, with no drop of its own, and time the landing (a thud, the body folding) to the fall: about 0.5 s from 3 blocks up.
- `swim`: swims freely in water and walks on land. It climbs out after a target on the bank.

`height` is measured from the floor, or from the target if that is higher. `animation` plays while it moves; list it as `loop` under `animations`.

## `animations`

`<name>: once | loop | hold`. This overrides the loop flag in the file. **An animation not listed plays once.**

- List `walk: loop`. The plugin plays `walk` itself while chasing, with this mode, so an unlisted `walk` stops after one stride.
- BetterModel starts `idle`, `walk` and `spawn` by itself on entity models. Don't play them from a timeline.
- Attacks and phase changes: `once`. Death: `hold`.

## `sounds`

The sounds of animations that aren't attacks (`idle`, `walk`, phase changes, `death`), by animation:

```yaml
sounds:
  walk:
    - { at: 0.3, sound: entity.ravager.step, volume: 0.5, bone: left_front_paw }
```

- A looping animation plays its sounds again each time round, counted from when it started, so footsteps stay on the stride. A sound at the loop's very end (1.19 s of a 1.2 s walk) plays on its first tick.
- An attack's animation can't be listed here; put its sounds in the attack's `timeline`. A mob whose placeholder attack plays `idle` can't have idle sounds.
- `idle` sounds play while the mob stands, from when its model appeared; they stop while it walks, attacks, changes phase or is posed.

Sound entry (here, in an attack `timeline`, or under an effect's `sounds`):

| Key | Default | Meaning |
|---|---|---|
| `at` | required | Seconds into the animation or effect. |
| `sound` | required | A vanilla key (`entity.ravager.step`, checked against the server's sounds) or one from our pack (`infinityengine:<mob>.<name>`, checked by `mobtool pack`). |
| `volume` | 1 | Above 1 it is heard further: 16 blocks per unit. At most 8. |
| `pitch` | 1 | 0.5 to 2; the client clamps it. |
| `bone` | the mob's feet | Plays where that bone is, written without its tags. The position comes from the path `mobtool sync` bakes (below). |
| `every` | none | Effects only: seconds between repeats while the effect lives (a hum). |

Footstep times: `mobtool stride <body model>` prints when each foot lands. Custom sounds: put audio files in the mob's source folder under `sounds/` (`assets/mobs/<mob>/sounds/roar.wav` becomes `infinityengine:<mob>.roar`; `step_1`, `step_2` become one `step` that picks a variant). `mobtool pack` converts them to mono `.ogg` with ffmpeg and fails if a `mob.yml` names one that isn't there. `/ie sounds <id>` lists what played, on which tick of its animation.

## `effects`

`<name>: { model, animation, life, anchor }`, all required, and optional `sounds` (a list of sound entries, timed from the effect's start).

| Key | Meaning |
|---|---|
| `model` | A built effect model. |
| `animation` | The animation in that model to play once. |
| `life` | Seconds before the effect is removed, whatever the animation does. |
| `anchor` | `world`: stays where it spawned. `follow`: moves with the mob every tick and ends if its attack is cancelled. `target`: at the target. |

## `attacks`

`<name>:` with these keys.

| Key | Required | Meaning |
|---|---|---|
| `animation` | yes | Any animation of the mob's model, `idle` and `walk` included. A model with no attack animation can use one as a placeholder, if the user agrees (traps.md). |
| `range` | no | `[min, max]`: flat distance in blocks from the mob's centre to the near side of the target. The centre is the base entity's position, which is the model's origin (0, 0, 0) in Blockbench, wherever the body is. A long mob with its origin behind the head needs a larger range to bite: the jaw's pivot in `mobtool inspect`, divided by 16, says how far ahead it is. **Without it, the AI never picks the attack**; only `/ie attack` plays it. |
| `cooldown` | with `range` | Seconds, counted from the end of the attack. |
| `phases` | no, all | List of phase numbers (1 is the first) when the AI may pick it. |
| `weight` | no, 1 | Relative chance among attacks that are ready and in range. |
| `lock-facing-at` | no | Seconds; it stops turning toward the target from here. |
| `motion` | no | `[[seconds, blocks], ...]`: distance along its facing, from the start of the attack. Pairs, because YAML keys can't hold a `.`. Must end before the animation does. |
| `rise` | no | `[[seconds, blocks], ...]`: height above where the attack took off, for leaps and slams. Must end at 0, within the animation, at most 32 blocks. Negative heights (a dive) only for `mode: fly` or `hover`. A ceiling or wall stops it there. |
| `staggerable` | no, `true` | `false`: poise can't break while this attack plays (see `reactions`). |
| `on-blocked` | no, `stop` | `stop` or `slide` when motion hits a wall or drop. |
| `timeline` | no | A list. Each entry is one of: an effect, damage, a sound (see `sounds`), a particle, a projectile, a wave, a strike or a beam (see "Ranged attacks"), a blink, a summon or a change of look (all below). |

Effect entry: `{ at: <seconds>, effect: <name>, offset: [forward, right, up] }`. `offset` is optional, relative to the mob's facing.

Blink entry: `{ at: <seconds>, blink: { to: behind, distance: 4, from-effect: puff, to-effect: puff } }`. The mob vanishes and appears somewhere else, facing its target.

- `to`: `behind`, `front` or `random` (`distance` blocks from the target), `away` (`distance` blocks from where it stood, away from the target) or `home` (no `distance`). At most 32 blocks.
- The effects are optional, one for each end, and must have `anchor: world`.
- It lands on a floor with room for its hitbox, inside its `return-home.range` and arena, and never behind a wall. If the spot asked for doesn't fit, it tries other directions. If none fits it stays put, and `/ie list live` lists the blink under `skipped`.

Summon entry: `{ at: <seconds>, summon: blightbone_hound, count: 3, ring: 4, limit: 6 }`. The mob calls others to its side.

| Key | Default | Meaning |
|---|---|---|
| `at` | required | Seconds into the animation. |
| `summon` | required | A mob id from `content/mobs/`, or a vanilla mob (`minecraft:zombie`, with quotes inside `{ }`). An `arena` can't hold a vanilla one: it starts inside and can leave. |
| `count` | 1 | 1 to 12 per call. They arrive one per tick. |
| `offset` | `[0, 0, 0]` | `[forward, right, up]` from the mob's feet: the spot they gather round. At most 16 blocks away. |
| `ring` | 2; with an `offset`, 0 for one mob and 1 for more | They stand this far from that spot, spread evenly. At most 16. Only the hitbox is checked for room, so give long models a wider ring. |
| `limit` | `count` | 1 to 50: how many of this kind this summoner may have alive. A call only tops up to it. |
| `share-target` | `true` | They fight whoever the summoner fights. |
| `dies-with-owner` | `true` | When the summoner dies, Infinity Engine summons die too, and vanilla ones vanish in smoke. `false` leaves them on their own. |
| `effect` | none | An effect with `anchor: world`, played where each one appears. |

- Summons are never saved. Removing the summoner, unloading its chunk or restarting the server clears them, and the summoner comes back without them.
- They land on a floor, never behind a wall. One with no room is left out, and `/ie list live` lists it under `skipped`.
- Vanilla summons drop no loot or xp, don't burn in daylight, don't split or call reinforcements, and never fight other summons.
- `config.yml` caps them: `limits.summons-per-mob` (8) and `limits.summons-per-world` (20). An Infinity Engine summon counts toward `limits.mobs-per-world` as well. `/ie stats` shows `summons` (both kinds) and `capped-summons`.

Look entry:

```yaml
- { at: 1.0, show: flame }                    # a bone or a list
- { at: 1.0, hold: blaze_rod, hand: right }   # hand: right (default) or left; `none` empties it
- { at: 2.5, hide: [flame], keep: true }
```

`hold` also takes `item-model`. The look goes back to `held` and `hidden` when the attack ends or is interrupted. With `keep: true` the change lasts until the mob dies, or until a refresh or restart.

Damage entry:

| Key | Default | Meaning |
|---|---|---|
| `at` | required | Seconds, or `[from, to]`. Must end within the animation. |
| `damage` | required | > 0. Scaled by server difficulty, like any mob attack. |
| `shape` | required | `arc` (needs `radius`, `angle` <= 360), `circle` (`radius`), `line` (`length`, `width`), `body` (optional `radius`: the mob's own box, grown by it). |
| `height` | `hitbox.height` | How tall the shape is. |
| `offset` | `[0, 0, 0]` | `[forward, right, up]` from the mob's feet. |
| `once-per-target` | `true` | One hit per target per window. |
| `on-hit` | none | A list of things that happen to each target the window hits (below). |

`on-hit` items, one kind each:

```yaml
on-hit:
  - { knockback: 0.8, direction: up }          # away (default), facing or up
  - { pull: 0.5 }                              # toward the mob
  - { potion: slowness, seconds: 3, level: 2 }
  - { fire: 4 }                                # seconds
  - { sound: block.anvil.land, pitch: 0.6 }    # a sound entry without at or bone
  - { particle: crit, count: 10, spread: 0.3 } # a particle entry without at, bone, offset or trail
  - { effect: mark }                           # an effect with anchor: target
```

- They reach each target once per window, the first time its damage lands, even when `once-per-target: false` hits it every tick. A hit a shield takes in full, or that another plugin cancels, gets none; a hit that armour or resistance soaks up entirely still counts, as vanilla knockback does.
- Knockback and pull use Paper's knockback strength (vanilla melee is 0.4, at most 3) and add to the knockback the damage already gives. They are cut by the target's knockback resistance (netherite armour). `up` sets the climb in blocks per tick: 0.8 lifts a player about 4 blocks.
- `potion` takes any effect the server knows (`slowness`, `minecraft:wither`); `level` 1 to 10, default 1; at most 600 seconds. A stronger or longer effect the target already has is kept.
- `fire` never shortens a fire already burning; at most 60 seconds.
- Particles count against the mob's particle budget.

Particle entry (attack timelines only, for now):

```yaml
- { at: 1.50, particle: end_rod, count: 2, spread: 0.05, bone: bell, trail: 0.4 }
- { at: 1.84, particle: dust, color: "#ff8800", size: 1.5, count: 12, spread: 0.6, offset: [6, 0, 0.2] }
```

| Key | Default | Meaning |
|---|---|---|
| `at` | required | Seconds into the animation. |
| `particle` | required | Any particle the server knows (`end_rod`, `minecraft:dust`); checked when mob.yml loads. |
| `count` | 1 | 1 to 100 per spawn. |
| `spread` | 0 | Blocks each particle may land from the point, every axis. At most 8. |
| `speed` | 0 | The particle's own speed. At most 10. |
| `bone` or `offset` | the mob's feet | At a bone (its baked path), or `[forward, right, up]` from the feet. Not both. |
| `trail` | none | Seconds. Emits every tick for that long along the bone's path, 4 points a tick, so a fast swing draws an arc. Needs `bone`; must end within the animation. |
| `color`, `to-color`, `size`, `block`, `item` | | The particle's data, only the keys it takes: `dust` needs `color` (and optional `size`, 0.01 to 4); `dust_color_transition` needs `color` and `to-color`; `entity_effect`, `flash`, `tinted_leaves` need `color`; `block`, `falling_dust`, `dust_pillar`, `block_marker`, `block_crumble` need `block`; `item` needs `item`. A key the particle doesn't take is an error. Particles that need other data (`trail`, `vibration`, `shriek`...) can't be used yet. |

Particles go to the players within `animation-range`. Each mob may spawn `limits.particles-per-mob-per-second` (400) a second, counting each spawn's `count`; a trail is 4 spawns a tick. `/ie stats` shows `particles`, `capped-particles` and live `trails`.

### Ranged attacks

Projectiles are defined once, under the top-level `projectiles`, and fired from a timeline. Infinity Engine moves them itself, once per tick; they are not vanilla entities, so other plugins' projectile events don't see them. Speeds are blocks per second.

```yaml
projectiles:
  bell_bolt:
    model: vaelen_vfx_slam        # a built effect model, with its animation; or particles only
    animation: ground_slam
    particles: { particle: end_rod, count: 2, spread: 0.1, every: 0.1 }
    speed: 16
    range: 24
    radius: 0.6
    damage: 7
    on-hit: [ { potion: slowness, seconds: 2 } ]
    on-block: burst
    burst: { radius: 2.5, damage: 5 }
```

| Key | Default | Meaning |
|---|---|---|
| `model` + `animation`, `particles` | one is required | What players see. The model's animation loops. `particles` is a particle name or its keys, plus `every` (seconds between spawns, default each tick). |
| `speed` | required | At most 200. Above 80 the log and `/ie validate` warn that players will barely see it. |
| `path` | `straight` | `arc` falls like an arrow; `homing` turns toward the target. |
| `gravity` | 0.05 | `arc` only. Blocks per tick lost each tick; 0.05 is an arrow. An aimed arc works out its own launch angle, up to 45°. At 18 blocks a second it carries about 14 blocks. |
| `turn` | required for `homing` | Degrees a second. It circles for ever around a target closer than its turning circle; the log and `/ie validate` warn when that circle is over 6 blocks wide. |
| `range`, `life` | at least one | Blocks (at most 256) and seconds (at most 30). |
| `radius` | 0.3 | Hit radius, at most 4. |
| `damage` | required | To the first player in its path. Scaled by server difficulty. |
| `on-hit` | none | As for damage entries. |
| `on-block` | `stop` | `stop`, `bounce` (with `bounces`, default 1, at most 10) or `burst`. |
| `burst` | with `on-block: burst` | `{ radius, damage, effect, on-hit }`. Goes off at a block, at a player (who takes the direct hit only) and at the end of its range. It reaches through walls. |

Timeline entries:

```yaml
- { at: 2.10, projectile: bell_bolt, bone: bell, aim: target, count: 3, spread: 40 }
- { at: 2.40, wave: { speed: 8, reach: 10, width: 1, height: 1, damage: 4, particle: sweep_attack } }
- { at: 0.50, strike: { delay: 2.2, radius: 2.5, damage: 6, effect: slam } }
- { at: 1.30, beam: { bone: bell, length: 20, width: 0.8, warn: 0.8, seconds: 1.5, damage: 2, every: 0.5, track: true } }
```

| Entry | Keys |
|---|---|
| `projectile` | `bone` or `offset` (default the feet); `aim: target` (default) or `forward`; `count` (at most 12) fanned evenly across `spread` degrees. **Bolts that land together do the damage of one**: a hurt player is immune for 10 ticks. To land several, use one entry per bolt, spaced so they land 10 ticks or more apart, and check it in `/ie hits`: a gap that looks long enough may not be, because the bone they leave from moves (the Hollow Astronomer fires at 1.1, 1.8 and 2.2 s). |
| `wave` | A ring growing along the ground: `speed`, `reach`, `damage` required; `width` 1, `height` 1 (a player whose feet are above it is missed), `particle`, `offset`, `on-hit`. One hit per player. Without `particle` nobody sees it. It ignores walls. |
| `strike` | Lands where the target stood when it was called: `delay`, `radius`, `damage` required; `height` 3, `warn` (a particle; default a red dust ring), `effect` (must be `anchor: world`), `offset` (used without a target), `on-hit`. |
| `beam` | `length`, `seconds`, `damage` required; `bone` or `offset`, `width` 0.6, `warn` 0 seconds of red warning line first, `every` 0.5 (the minimum: a hurt player is immune for 10 ticks), `track` (follows the target at `ai.turn-speed`), `particle` (`end_rod`), `on-hit`. The first block stops it. It starts where the bone was when it was called and stays there. |

- Cutting the attack short (a stagger, a phase change) ends its waiting strikes and beams. Projectiles and waves already out carry on.
- Everything a mob has out ends when it dies or is removed. A projectile also ends at an unloaded chunk.
- In a duel only the duel target can be hit.
- A projectile's model is **not** counted in `limits.displays-per-mob`, and every copy draws all its parts. Keep projectile models small, above all with `count`.
- Warning lines and rings use the mob's particle budget: one spawn per block of length, every other tick for a line.
- `/ie list live` shows each one out, with its position; `/ie stats` shows `ranged` and `capped-ranged`.

### Bone paths

`mobtool sync` works out where every bone a mob.yml names (any `bone:`) is, through every animation of every model, 4 times a tick, and writes it to the plugin's `mobs/<id>/paths/<model>.json`. Sounds and particles read bone positions from there, because BetterModel's own is meters off in a fast swing (traps.md). So:

- **Sync again after changing a model or adding a `bone:`**, or the plugin uses the old path or falls back to BetterModel's position.
- A bone whose keys are Catmull-Rom, Bezier, molang, global rotation or quaternion interpolation (anywhere up its parents) gets no path: sync prints it, and `mobtool lint` reports it as `bone-path-curves`.

Measure windows and offsets from the keyframes (where the weapon is, and how fast it moves), not by eye. Pose the attack at the window's start and end and check the debug shape against the weapon.

## `phases`

A list, one entry per phase change. The mob starts in phase 1 with `model`.

| Key | Default | Meaning |
|---|---|---|
| `at-health` | required | Below `stats.health`. Damage can't skip it: a hit that would cross it stops there and starts the change. |
| `model` | required | The next phase's model. |
| `animation` | required | The change animation. **Both models must have it**, so the swap doesn't jump. |
| `effect` | no | An effect name, started with the animation. |
| `swap-at` | required | Seconds into the animation when the new model takes over. Hide it under a flash or a fast move. |
| `invulnerable` | `true` | No damage during the change. |
| `summons` | none | A list of summon entries (see `attacks`), timed along the change animation. `at` is 0 if left out. |
| `display-name` | the previous phase's, else the top-level one | Name from this phase on, in the boss bar and the nametag. |

## `reactions` (every part optional)

How the mob reacts when a hit lands. Hits that a shield blocks, another plugin cancels, or that start a phase change or the death pose don't count. Any other key is an error.

```yaml
reactions:
  hurt: { animation: hurt, cooldown: 1.5 }
  poise: { damage: 60, window: 4, animation: stagger, seconds: 1.2, cooldown: 10 }
  enrage: { below: 0.25, speed: 1.3, cooldowns: 0.7, animation: enrage, effect: enrage_aura }
  tint: { color: "#ff6060", seconds: 0.3 }
```

| Key | Default | Meaning |
|---|---|---|
| `hurt.animation` | none | Plays once over whatever is playing. Only the bones it has keyframes for move to it; the rest keep the attack or walk pose, and the attack carries on. Key only the bones that flinch. |
| `hurt.cooldown` | 1 | Seconds before the next flinch. |
| `poise.damage` | required | Damage within `window` seconds that staggers the mob. Its attack stops at once, with its damage windows and every effect it started. |
| `poise.window` | required | Seconds. |
| `poise.animation` | none | Played once while staggered. |
| `poise.seconds` | required | How long it stands staggered. No attacks, no walking. |
| `poise.cooldown` | 10 | Seconds from the stagger before poise counts again. |
| `enrage.below` | required | Share of `stats.health` (0 to 1). Once below, it stays enraged until it dies. Checked every tick, so `/ie` health changes and restarts count. |
| `enrage.speed` | 1 | Walk speed multiplier, up to 3. The walk animation and its footsteps speed up to match. Idle doesn't change. |
| `enrage.cooldowns` | 1 | Multiplies every attack cooldown and `ai.recover` (0.7 is 30% shorter). |
| `enrage.animation` | none | Played once when it enrages. If it is mid-attack it waits for the attack to end. It stands still meanwhile. |
| `enrage.effect` | none | An effect name, started when it enrages. |
| `tint.color` | `#ff8080` | The model's colours are multiplied by this after each hit. |
| `tint.seconds` | 0.5 | From the last hit. `tint: off` for none. Without `reactions`, mobs get the default tint. |

Phase changes and the death pose can never be staggered. Neither can an attack with `staggerable: false`. A mob already staggered or roaring doesn't flinch or count poise.

