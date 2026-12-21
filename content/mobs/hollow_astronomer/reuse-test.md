# Milestone 8 reuse test: Hollow Astronomer

A session that built none of milestone 8 added the Hollow Astronomer, a flying caster with a staff, from the `complex-mobs` skill and its files. No Java was changed, and neither was the skill. Date: 2026-12-20.

Below is everything the docs got wrong or left out, by the step I was on. **Outside** marks an answer that came from somewhere other than the skill.

## Result

All ten features work from files alone. One thing falls short: bolts cost the engine more tick time than its budget allows (finding 13). The user has approved the model, the textures and all seven animations.

| Check | Result |
|---|---|
| `mobtool lint --budget 60` | 0 errors, 1 warning (`card-one-sided`) on the mob, none on the bolt |
| `/ie validate hollow_astronomer` | No errors |
| Flying | Hovers 3.0 blocks up (median, not attacking) and keeps its distance: a median of 14.2 blocks from a bot that kept being moved around (it aims for 8 to 14) |
| Ranged attack | Three homing bolts of 6 damage at 11.9 blocks/s. All three land, at 7, 12, 16 and 23 blocks. A bot that stepped 5 or 8 blocks aside late was hit by two of three; earlier or shorter steps didn't help it |
| Hit effects | Slowness II after a bolt. The sweep pushed the real player 7.2 blocks and lifted them 1.1 |
| Staff sweep | 8 damage at 4.0 and 4.8 blocks, misses at 6.5 |
| Summon | Two vexes a call, never more than four alive. They vanish when their caller dies |
| Hurt reaction | Red tint on a live hit (`hurt-tint.png`). The flinch was only seen posed (`hurt-pose-0.10.png`) |
| Boss bar | Shows the approved art, drains with health, hides beyond its range and comes back |
| Animated weapon | The star lights up during both casts, day and night. The speed of its texture animation was not timed |
| Sounds and particles | Played and logged, none over a cap in a single-mob fight. Nobody has listened to them yet |
| Spawn rule and arena | Spawns when a survival player enters, refuses a second, stays inside the arena for 90 s. Refused a respawn after 6 s, allowed one after 63 s |
| Body parts can be hit where they are | Yes, all 23 boxes, standing and in the held summon pose. Two are covered by a part in front of them from the side tested. The staff takes no damage, the head takes 1.5 times |
| The air beside them can't | 8 of 8 spots missed. Boxes are square and don't turn, so they reach up to 0.26 blocks past a thin side |
| Death | Falls to the floor, plays its animation, leaves 0 mobs, summons, models and displays |
| `gate_resource_pack mobs` | Pass (pack format 97, 3,278 models) |
| `gate_performance` against `hounds-25-ac` | Pass, see below |
| `gate_memory` | One pass, one fail that turned out not to be a leak, see below |
| `gate_thread_safety infinityengine` | Pass |

Screenshots are in `server/screenshots/hollow_astronomer/`, test scripts and raw output in `tests/`.

### Performance

25 idle bots, 60 s, client disconnected, mains power. Five mobs fought the bots in the load runs; the spawn rule never allows more than one.

| Run | Median | p95 | Worst tick |
|---|---|---|---|
| Saved baseline `hounds-25-ac` | 11.7 ms | 14.1 ms | 36.2 ms |
| No mobs, run 1 | 9.9 | 15.9 | 86.5 |
| Five astronomers, run 1 | 12.7 | 14.1 | 116.0 |
| No mobs, run 2 | 10.1 | 10.8 | 66.2 |
| Five astronomers, run 2 | 11.1 | 12.1 | 70.4 |

Five mobs cost 1.0 to 2.8 ms at the median against the control from the same session. No bot was dropped in any of the four runs. 50 bots weren't tried.

### Memory

Three runs, because my first two setups were wrong.

1. Invalid. The gate's bots had been left 3,000 blocks away by an older test. Several were kicked on joining and none met the mob.
2. Pass, no leaks, with three mobs fighting the whole time. None spawned or died, because my script for that didn't start.
3. **Fail.** Mobs spawned, fought and died throughout. The gate flagged `BetterModelHandle` and `TrackerQueue`, counted 1, 2, 3. It counts in mid-fight, and a live mob and a flying bolt each hold one.

To settle run 3 I counted again with no mobs alive: one handle. After 25 more mobs had spawned, fired and died: still one, and still one a minute later (`tests/memory_idle.txt`). So it isn't a leak.

## Findings

### Step 1, intake

1. **No shared way from 3Dixel to a `.bbmodel`.** The skill starts from a finished file. Each mob made with 3Dixel needs its own exporter. **Outside:** I wrote `art/src/export_bbmodel.py` from the earlier mobs' scripts and `modules/mobs/knowledge/bbmodel-5-structure.md`. It belongs in mobtool.
2. **Silent: what a flying mob's death has to allow for.** Gravity comes back at death, so the body falls from its hover height while the animation plays. **Outside:** `modules/mobs/knowledge/mob-movement-behaviours-26-3.md`.

### Step 2, define

3. **Hitboxes on bones that turn a lot are in the wrong place.** This is the most important one. During the summon, the right hand's box was 2.1 blocks off on average and 3.3 at worst, while the drawn hand was right. traps.md warns that BetterModel's bone positions are metres off in a fast swing, but only about sounds and particles. The 8.10 check used one shallow turn and missed it. I got round it in files: invisible `box_*` bones that follow the limb but never turn. The right hand is now 0.03 blocks off on average in the summon and 0.06 in the bolt cast. In the one fastest tick of the cast the limbs still trail by up to 1.1 blocks and the staff by 2.2. I tested three explanations and none fits, so the cause is unknown.
4. **A folded bone breaks other names in `mob.yml`.** The build merged `staff_top` into `staff`, and `/ie validate` then failed on a death sound that named it. The docs mention `keep` only for bones that are hidden, shown or broken off.
5. **Bolts fired together do the damage of one.** With `count: 3`, all three landed on the same tick, and a hurt player is immune for 10 ticks. The `beam` row in mob-yml.md says so; the `projectile` row, where `count` is, doesn't. I fire them 0.4 to 0.7 s apart instead, so they land 11 or 12 ticks apart.
6. **An arena can't hold vanilla summons.** It holds the mob. Its vexes can fly out. spawns.md doesn't say so.
7. **The warning about a homing bolt's turning circle only shows in `/ie info`.** `/ie validate` says nothing. Here it reads "turns in a circle 10.6 blocks wide". The bolts still hit at 7 blocks.
8. **`draft` guesses two things wrong.** It lists the bolt's model as a phase and `hurt` as an attack.

### Step 3, load

9. **Port 8765 was taken again.** The skill covers it, and its steps work. Two sessions sharing the server hit it on every pack change.

### Step 4, look

10. **Posing by animation name doesn't show the attack.** Step 4 says `/ie pose <iid> <animation>`. Shown bones, sounds and particles only run when you pose by attack name (`star_bolts`, not `cast_bolt`), so the star looks as if it never lights.
11. **`/ie debug <iid> hitbox` is a toggle.** It lists the boxes only when it switches on. If there are no `parts`, run it again.

### Step 5 and 6, test and gate

12. **Silent: test bots get in their own way.**
    - Survival bots trigger spawn rules. Disable the rule while testing something else.
    - Bots don't move when knocked back. Measure knockback on the real client.
    - Bots that log in thousands of blocks from the origin are kicked for "sending too many packets". The world spawn is now near 3000, 3000, so this hits every new bot name. Send bots back near the origin before they leave.
    - `/ie kill` can't reach a mob in an unloaded chunk. Keep the chunk loaded while driving `gate_memory`.

## Engine issues found

These need Java, so I stopped there.

13. **Homing bolts cost the main thread too much.** With five mobs and 25 bots, the engine's own tick task averages 4.3 to 7.0 ms and takes 11 to 16 ms in its slow ticks (p95). With one mob it averages 1.5 to 2.6 ms, p95 7 to 9 ms. `Doc.md` section 6 asks for under 1 ms with five bosses. In a profile, over half the engine's time was in `Ranged$Bolt.tick`, and most of that was waking the network thread: each bolt sends each nearby player its own packets every tick. Taking the bolt's particles away saved only about 0.5 ms. Batching a tick's packets per player looks like the place to start. The server as a whole still passes its gate.
14. **Hitboxes on turning bones** (finding 3). The engine already bakes exact bone paths for sounds. Using those to place the boxes would remove the need for extra bones.

## Not checked

- The animated texture's normal speed, open since 8.11.
- How the motion feels and how the sounds sound. I only see still frames.
- Anything above 25 bots.

## Files

- In this folder: `brief.yml`, `decisions.md`, `build.json`, `mob.yml`, `models/`, `spawns/`, `art/`, `review/` and `tests/`.
- `assets/mobs/hollow_astronomer/`: the exported models (new files only).
- `server/plugins/infinityengine/spawns/hollow_astronomer.yml`: the live spawn rule.
- `server/server.properties`: resource-pack SHA-1, updated by hand in two places (finding 9).
- In the test world: a smooth stone floor at y 149, from 4979 to 5021 east and 4960 to 5021 south.

## Fixed afterwards (2026-12-20)

- **Findings 3 and 14, hitboxes:** the engine now places each box itself. With boxes on the limbs, the listed parts average 0.03 to 0.08 blocks off. The cause and the numbers are in `modules/mobs/knowledge/mob-flying-caster-26-3.md`.
- **Finding 13, bolts:** sending moved to a background thread. Five mobs and 25 bots average 0.87 and 0.30 ms in two runs, against 3.39 ms on the old jar the same day.
- **Findings 1, 4 to 8, 10 to 12:** mobtool has a shared 3Dixel exporter, `draft` guesses projectiles and reactions right, `/ie validate` returns warnings, and the skill's docs cover the rest. Findings 2 and 9 are covered there too.
- **Memory:** three more gate runs with the combat log full found no leaks. The gate still says fail, because one or more bots were kicked on joining (finding 12).
- **Animated texture:** runs at its normal speed, a 0.80 s loop (`server/screenshots/hollow_astronomer/star-timing-*.png`, `star-gap-*.png`).
- **Sounds:** the user heard them all and approved them. `tests/sound_check.py` plays them, each named on screen.
