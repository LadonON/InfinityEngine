# Vaelen: decisions from the milestone 0 checkpoint

Answered by the user on 2026-12-15. `mobtool draft` and `build` follow these. Items marked OPEN are still waiting on an answer.

## Stats (TODO-BALANCE placeholders)

Damage is in health points before armour (a player has 20).

| | Damage | Range | Cooldown | Phases |
|---|---|---|---|---|
| Boss health | 600 HP | | | |
| Phase 2 threshold | 300 HP (50%) | | | |
| `pendulum_sweep` | 8 | 5 blocks, 180° arc in front | 4 s | 1, 2 |
| `overhand_toll` | 12 | 4 blocks ahead, 2-block impact radius | 6 s | 1, 2 |
| `lunge_thrust` | 9 | 7 blocks forward | 5 s | 1, 2 |
| `ringing_shockwave` | 10 | 8-block radius around him | 12 s | 2 |
| `twin_beat` | 6, then 12 | 5 blocks | 7 s | 2 |
| `tidewake_dash` | 10 | 16-block path | 10 s | 2 |

Rules that hold through any rebalance:
- `twin_beat`'s second hit always does more damage than its first. The counterplay is waiting for the second hit.
- The shockwave in `phase_transition` does little or no damage.

## Movement

- Dash: 16 blocks, stops at walls. It only starts when its first blocks are over the flooded aisles (a gliding charge across water). If the arena is under about 24 blocks across, the dash is 12 blocks. OPEN: arena size and where the flooded aisles are.
- No `spawn` animation: SPAWN goes straight to `idle`. Possible entrance later: beats 1–3 of `phase_transition` in reverse (kneel, rise, one bell toll).

## Effects

- `transition` effect: anchored to the world at the spot where it started. Vaelen stays in place for the whole transition, and the shockwave comes from the staff slam.
- Lost transition frames: `build` moves them onto ticks. The Toll-beat flare must show for at least 3 frames; no frame of it may be lost.
- Bone budget: favour quality, up to about 1.5× the 60-bone budget (90). Above that, simplify parts that don't change the outline first. OPEN: the parts named (hood card, inner mantle cards, rivets) belong to the boss model, not the effects. See the checkpoint reply.
- Test bone counts with the real number of players near the fight. OPEN: that number.

## Textures (processed copy only; originals in assets/ are never edited)

- Glow textures are renamed to end in `_e`, because BetterModel 3.8.0 ignores `render_mode: emissive` [source].
- Faint glow pixels (alpha 8; 72 in phase 1, 84 in phase 2) are deleted. Then check a close-up of the bell. If the crack looks broken or dotted, make those pixels solid in the darkest glow tone instead, because the crack is the soul's only visible glow.

## Other

- Packs or plugins to merge with: none. OPEN: does the production server already run a resource pack?
- Dash curve: use Doc.md's curve as written (the source isn't available).
- Knowledge entries: don't share for now.
- BetterModel `lerp-frame-time: 1` (default 3) makes animations play smoothly; the user confirmed it in game on 2026-12-15. Use it in production too, and check its cost in the load test (milestone 6).

## Build (milestone 2)

- Key thinning tolerance is 0.001 (px, degrees, scale), not Doc.md's starting 0.25 px / 0.5° / 0.01. Reason: with `lerp-frame-time: 1`, BetterModel samples each curve every tick anyway [source, not measured], so lossy thinning would save file size only, not packets, while risking visible drift. The lossy build was tested in game and changed nothing visible, but it bought nothing either.
- The hairline gaps between cape segments as the cape sways come from the original rig: an A/B in game showed them on the untouched model too (`server/screenshots/milestone2/ab-cape-*.png`). Fixing them is a Blockbench change (overlap the segments slightly).
- Effect budgets raised to their current counts (slam 96, shockwave 116, transition 195) instead of simplifying. On 2026-12-15 the user reported the client frame rate held steady with the effects and the boss on screen. The client was capped at 30 fps, so this shows no drop below 30, not the full headroom. The milestone 6 load test decides it for the server and for many players watching. Per-split budgets go under `budgets` in build.json.
- Faint glow pixels (alpha 8) are made opaque in the built copy, not deleted, so the orange visor and bell crack match Blockbench. The user asked for the glow on 2026-12-15. The originals in assets/ are unchanged.

## Plugin core (milestone 3)

- mob.yml now has placeholder values so Vaelen loads: base HUSK, health 400, armour 10, hitbox 2.0 x 6.0, transition effect anchored to the world. Each is marked PLACEHOLDER in the file until the user sets real numbers. Attacks and phases still carry TODOs; they're read from milestone 4 on.
- `/ie pose` plays the animation up to the moment and then freezes it, because BetterModel 3.8.0 can't jump to a time. Posing at 8 s takes 8 s, and the frame can be one tick (50 ms) off.
- Showing a model to a player for the first time after a cold start cost 20 to 30 ms of main-thread time once. Measure it in the milestone 6 load test; if it shows under load, spread the first showings over several ticks.

## Timelines, movement and effects (milestone 4)

- The dash curve is written as `[seconds, blocks]` pairs, not the `1.84: 0.1` map in Doc.md 5.3. Bukkit's YAML reads a `.` in a key as a path separator, so `1.84` can't be a key.
- Every attack animation plays in place; only `tidewake_dash` moves him (16.3 blocks, from the Doc.md curve). `lunge_thrust` steps about one block inside the animation itself, so it has no curve.
- The dash stops at walls and at drops deeper than 3 blocks, and its effect ends on the same tick. The arena edge isn't checked yet: there are no arenas until milestone 5's chase and leash. A slide mode (`on-blocked: slide`) is parsed but the mover doesn't slide along walls yet; it stops either way.
- The phase-transition effect isn't tied to anything yet: phases are milestone 5. It lines up with `phase_transition` when both start together (`/ie pose <id> phase_transition 2` with `/ie fx vaelen:transition ... --pose 2`).
- The weapon-hit effect is anchored to its target. It starts on damage, which is milestone 5. The target anchor is built (it spawns at the target's chest, facing along the blow) but is only exercised by then.
- Damage entries in each attack's timeline still say TODO. They are skipped until milestone 5, so they don't disable Vaelen.
- Slam offsets moved under the spear tip at your request: overhand_toll 6.45 forward / 0.94 right (cue file said 6.25 / -0.06), twin_beat 6.45 / 0.86 (cue file said 6.31 / -0.06). Worked out from the staff bone's keyframes at the cue time and confirmed from a top-down pose screenshot. VFX_CUES.md itself is unchanged.
- VFX trimmed at your request (2026-12-15): Vaelen keeps only the ground slam (overhand_toll, twin_beat), the bell shockwave (ringing_shockwave) and the phase transition. The dash ribbon effect and the weapon-hit spark are removed from mob.yml, along with the tidewake_dash cue. VFX_CUES.md and the vaelen_vfx_dash model are untouched, so either can come back by restoring the effect and its cue.

## Combat, phases and AI (milestone 5)

- **Vaelen is a duel boss (decided 2026-12-16).** `ai.duel: true` in mob.yml: he locks onto one player and keeps them until they die, log off or get more than 48 blocks away; only that player can be hit by his attacks, and hits from anyone else do nothing. It is a general mob.yml switch, not Vaelen-only code.
- Health is 600 with phase 2 at 300, from the milestone 0 answers. Damage, ranges and cooldowns are the milestone 0 numbers, still TODO-BALANCE. Armour 10 is still a placeholder.
- Damage scales with server difficulty, like any vanilla mob attack: the test server is on Easy, where 12 lands as 7. On Normal the numbers in mob.yml apply as written. OPEN: should boss damage ignore difficulty?
- Hit windows were worked out from the staff's path in each animation (its tip speed and position), then checked in game with /ie hits: overhand_toll 2.66–2.76 s, pendulum_sweep 1.62–1.82 s, lunge_thrust 2.08–2.30 s, twin_beat 1.28–1.42 s and 3.86–3.96 s, ringing_shockwave 2.40–2.60 s, tidewake_dash 1.84–3.6 s.
- An attack's range is measured from his centre to the near side of the target, the same as its damage shape, so he never starts an attack that can't reach.
- Cooldowns count from the end of the attack. He stands for 0.8 s after each attack.
- Phase 2 takes over at 2.0 s into phase_transition, under the toll flare, and he can't be hurt during the change. A hit that would carry him past 300 HP stops at 300.
- Death plays `death`, holds the last frame for 3 s, then removes him. No drops.
- The tidewake dash starts at 6–18 blocks for now. OPEN, as before: it should only start over the flooded aisles, once an arena exists.

## Fixes after the first fight (2026-12-16)

- One yaw now drives his model, his hit shapes and his effects. Before, the model followed the base husk's head, which vanilla turned on its own, and he snapped to the player at each effect cue and each step of motion, so the blow followed you while the model didn't.
- He walks straight at you at 1.375 b/s, the speed his walk cycle's feet are authored for, and turns on the spot (180°/s) when you're more than 45° off. The pathfinder is used only round obstacles.
- He aims so his first blow lines up with you: the lunge thrusts 1.5 blocks to his right, so he turns about 22° left at 4 blocks. He stops aiming 0.3 s before the blow, so stepping aside then dodges it.
- The lunge strip now follows the spear's measured path: 5.8 long, 1.2 wide, 1.5 to his right (was 7 × 1.5 down his middle). Its range is now [2, 5.5].
- For the model revamp: the lunge thrust (2.4–2.7 blocks up) and both sweeps (2.2–3.1 up) pass above a standing player's head (1.8), and the lunge points 10–60° to his right of his facing. Hits still land, because the shapes run from his feet up. Pointing thrusts straight ahead at chest height would look truer.

## Swing streaks (2026-12-16)

- Added the user's `vaelen_vfx_swing` model, split into one model per attack. Each one rides with him (follow) and is lit by the world, as the cue file asks: pendulum_sweep at 1.50 s, overhand_toll at 2.44 s, twin_beat at 1.10 s.
- Its frames are 0.02 s long, shorter than the server's 0.05 s tick, so only the frame on screen at each tick is kept (`flip_books: resample` in build.json). The timing matches the staff; about 40% of the frames show.
- The two boss models and the other effects in the revamp are byte-identical to the previous files, so nothing else changed.

## Ranged attacks (Doc.md 8.5, 2026-12-18)

- `bell_bolt` is a placeholder: 16 blocks a second, 7 damage, 2 s of slowness, a 2.5-block burst for 5. It plays the `lunge_thrust` animation and borrows the slam effect as its model. The AI uses it at 7 to 20 blocks, in both phases. OPEN: does Vaelen keep a ranged attack, and with what model and numbers?
- `test_wave`, `test_strike` and `test_beam` are only for testing. The AI never picks them. Delete them once a real mob uses those kinds.
