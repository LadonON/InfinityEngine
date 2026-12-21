---
title: "Running BetterModel bosses under load on Paper 26.3"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Milestone 6 load test and milestone 7 reuse test, 2026-12-16: gate_performance runs with 1, 5 and 10 Vaelen bosses and 5 hounds (2026-12-17), removal timing with 10 and 30 bots watching, JFR with 1 ms sampling against 10, 25 and 50 mineflayer bots, /ie stats sampled every 5 s, JFR recordings, comparison of animating on and off the model's thread, 2026-12-19 (server/screenshots/ranged/evidence.md), TrackerQueueTest, MockBukkit tests MobSpawnTest, StepClockTest, TickTimerTest and DisplayCapTest; screenshots in server/screenshots/milestone6/; background sending, 2026-12-20: content/mobs/hollow_astronomer/tests/tick_cost.txt, SendQueueTest; 2026-12-20 controlled mixed-arena gate in build/check7/load/perf3.json"
sources:
  - "bettermodel-3.8.0-paper.jar"
  - "paper-api-26.3.build.277"
  - "content/mobs/workflow_v2/verification.md and build/check7/load/perf1.json, perf2.json, perf3.json, perf.jsonl"
date: 2026-12-20
---

# Running BetterModel bosses under load on Paper 26.3

## Proven

**BetterModel animates on wall-clock time, not server ticks.** Its trackers run on `BetterModel-Worker` threads every 50 ms of real time, whatever the TPS. A plugin that counts server ticks for hit windows, cues and motion falls behind at low TPS. At `tick rate 10` a slam due at 2.68 s hit at 5.29 s, after the staff had already landed (`tps10-slam-3.1s.png`). Counting 50 ms wall-clock steps and catching up the missed ones (Infinity Engine's `StepClock`, at most 100 steps per tick) puts the hit back at 2.75 s (`tps10-slam-fixed.png`). Run one step per tick until two steps are owed, or ordinary 45/55 ms tick jitter alternates 0 and 2 steps.

**Mark a husk-based boss persistent in all three ways.** `setPersistent(true)` only saves it with its chunk. Without `Mob.setPersistenceRequired(true)`, vanilla deletes a hostile mob as soon as no player is within 128 blocks, so the boss vanished when its player teleported away. `setDespawnInPeacefulOverride(TriState.FALSE)` keeps it on Peaceful. `setRemoveWhenFarAway` is deprecated in 26.3.

**A mob spawned with no player near can unload without `EntityRemoveFromWorldEvent`.** When its chunk loads again, a new `Entity` object arrives through `EntityAddToWorldEvent` while the plugin's map still holds the old, invalid one. Code that skips "already known" ids leaves the reloaded husk untracked, with vanilla AI. Replace the entry when the stored entity is no longer valid.

**Call BetterModel 3.8.0's `animate` and `stopAnimation` on the model's own thread.** While a model is scheduled, both also run its animation tick on the calling thread, without a lock. From the main thread that overlaps the model's own 50 ms tick, and two things break:

- The packet list changes while Netty is sending it. The player is kicked with `EncoderException: java.util.ConcurrentModificationException`.
- The viewer list is cleared while it's being read, and `AnimationBundler.send` throws a NullPointerException ("handler is null"). An earlier version of this entry blamed half-connected viewers. That was wrong.

Queue the change with `tracker.task(...)` if `tracker.isScheduled()`, and run it directly if not (nobody sees the model, so its thread is stopped and a queue would only grow). Catch exceptions inside the task, because one that escapes ends the model's repeating task. The animation starts up to 50 ms later. Infinity Engine does this in `TrackerQueue`. Compared on 2026-12-19, 14,399 attack starts with 12 bots each: called from the main thread, 1 such kick and 2 exceptions; queued, none of either.

**Per-viewer packet cost** (JFR `NetworkSummary`, one viewer):

| Scenario | Packets/s | Rate |
|---|---|---|
| No boss | about 340 | 3 kB/s |
| One idle boss | about 1,250 | 26 kB/s |
| One boss attacking with effects | about 1,830 | 53 kB/s |
| Five bosses in view | 5,600 to 6,000 | 170 to 215 kB/s |

BetterModel sends a transform for every display part to every viewer each 50 ms. `lerp-frame-time: 2` made no difference to the count when the animations have dense keys.

**Infinity Engine's own main-thread cost**, from `/ie stats` (the whole tick task, per server tick):

| Bosses fighting | Bots | p50 | Average | p95 |
|---|---|---|---|---|
| 1 | 10 | — | 0.10 ms | — |
| 5 | 10 | 0.03 to 0.07 ms | 0.24 to 0.42 ms | 1.0 to 1.9 ms |
| 10 | 10 | 0.07 ms | 0.38 ms | 1.5 ms |
| 5 | 25 | 0.02 ms | 0.17 ms | 0.8 ms |
| 5 | 50 | 0.02 to 0.08 ms | 0.18 to 0.50 ms | 0.8 to 2.6 ms |

The average is misleading on its own. One 40 ms GC pause inside the task adds 0.4 ms to a 100-tick average, so read the p50 and p95. The p95 ticks are effect spawns, which send a whole model to every viewer at once, so they grow with the number of viewers. With 1 ms JFR sampling, IE's time is spread across walking (`Ground.step`), target checks and hit strikes, with no single hotspot.

**A per-mob display cap that drops the smallest effects first works, and it rarely fires at 360 with Vaelen's current models.** Infinity Engine counts the mob's own models plus its live effects, using BetterModel's flattened bone count per model (slam 114, shockwave 153, transition 253, swings 9 to 20, boss 46). A new effect over the cap ends that mob's smaller effects; if only bigger ones are left, the new one is skipped. In game, a phase change started right after a slam ended the slam and kept the transition at 345 displays (`server/screenshots/milestone6/cap-transition-kept.png`). In normal 5-boss fights the cap never fired, because no attack overlaps effects past 360. So the cap bounds the worst case, but it doesn't reduce steady-state traffic: that is the 46 body parts streaming to every viewer.

**Tick-time comparisons between gate runs vary by up to 40% on this machine.** A no-boss 25-bot run measured a 16.9 ms median, against 11.7 ms for the same run with 5 bosses fighting. For a plugin's own cost, use its own timer, not the server's median.

- **BetterModel 3.8.0's `max-sight` only works together with sight-trace.** `EntityUtil.canSee` returns true at once when the global `sight-trace` is false. Otherwise it checks world, then `max-sight`, then `min-sight`, then the view angle. The `Tracker` constructor installs it as the pipeline's `viewFilter` only when the tracker's `TrackerModifier.sightTrace()` is true. So with IE's per-model `sight-trace: false`, `max-sight` is ignored, and turning it on also brings back the view-cone hiding [source: javap of `EntityUtil` and `Tracker` in BetterModel 3.8.0].
- **A distance-only filter works through `tracker.getPipeline().viewFilter(Predicate<PlatformPlayer>)`.** `RenderPipeline.viewFilter` ANDs a predicate onto the existing one, and `viewedPlayer()` (who gets animation packets) applies it. A player who fails it keeps the spawned displays, frozen in their last pose. Once the player passes again, full animation resumes with no respawn. Measured with the real client, one idle boss: 1,120 to 1,250 packets/s at 25 blocks either way; at 70 blocks 1,118 without the filter and about 290 with it, against 252 with no boss (JFR `NetworkSummary`). Screenshots: `server/screenshots/milestone6/animrange-*.png`.

- **50 bots disconnecting in one tick stall the server for about 1 to 1.4 s.** Paper's early-warning watchdog (`watchdog.early-warning-delay: 500` in `paper-global.yml`, test server only) dumped the main thread inside `PlayerList.remove` → `NearbyPlayers.removePlayer` while the swarm's bots all left. It happens with `animation-range` on or off, and no plugin code is in the stack. `gate_performance` shows it as `worstTick` only when its last 5-second sample covers the end of the swarm, so a lone ~1.4 s worst tick after a 50-bot run is this, not a regression. Catch long ticks this way: lower the early-warning delay to 500 ms (the watchdog checks about once a second) and read `logs/latest.log`, then restore 10000/5000.
- **An entity whose unload Paper never reports must be dropped by the plugin, model and all.** A mob spawned where no player is can unload before Paper fires `EntityAddToWorldEvent`, and then no `EntityRemoveFromWorldEvent` comes either. Its Java object stays, `isValid()` false. A plugin that keeps it in a live list can "kill" it there, while the saved copy on disk stays alive and loads back later (found in the milestone 7 reuse test: 11 stuck hounds became 13). BetterModel doesn't hear of the unload either and keeps the tracker: `gate_memory` showed `BetterModelHandle` growing by one per such mob (2, 5, 8). Fix: at the start of each tick, drop entries whose entity isn't valid and close their trackers (`EntityTrackerRegistry.close()`), as on plugin disable; the copy that loads back gets a new tracker. With that, `gate_memory` stayed flat while mobs kept spawning in unloaded chunks, and a mob killed then unloaded before removal is removed when it loads (MockBukkit tests in `MobSpawnTest`).

**Removing a model costs main-thread time per viewer, so spread removals across ticks.** IE removes a dead mob through `EntityTrackerRegistry.remove(name)`, which saves the registry and closes the tracker; the close despawns every bone for every player who can see it. With no players near, 12 hounds removed in one tick cost 2.5 to 4.3 ms. With 10 bots watching, the same 12 cost 22 to 44 ms in one tick, nearly all of it in the close (timed per removal: usually 0.1 to 0.5 ms, with outliers of 3 to 29 ms). IE now removes at most 2 mobs per tick (`MobBrain.REMOVALS_PER_TICK`, test `mobsThatDieTogetherAreRemovedAFewPerTick`). Over 10 runs of 12 deaths with 10 watchers the worst tick became 1.7 to 19 ms (36 ms once, the first run after a restart). One removal with 30 bots watching still costs up to 15 ms now and then. A trace (2026-12-17) found the time isn't spent in BetterModel code. With each step of the close timed separately, the slow step moved around from run to run: sometimes the despawn, sometimes the close, and once just counting the 30 viewers, a trivial loop, took 40 ms. A JFR recording with 1 ms Java and native sampling caught 3 samples in about 30 ms of slow closes, all in ordinary short code. No GC pause or safepoint overlapped any of them, and there were no lock or park events. The server thread was simply not running: Windows had taken it off the CPU while total CPU load was 12 to 37%. The test machine is a laptop (Intel Core Ultra 7 268V, mixed fast and low-power cores) that also runs the bots. The stalls appeared only when removals sent packets to many players: no stall in 2,400 IE ticks with 30 bots and no removals, and none with removals and no players. Battery power is not the cause: on mains power, single removals with 30 watchers still reached 1.2 to 20.8 ms (10 runs), and 12 deaths with 10 watchers 3.8 to 10.6 ms (6 runs, against 1.7 to 19 ms on battery). Treat removal outliers on this machine as OS scheduling, not code cost, and recheck on server hardware with the bots on another machine before acting on them.

**Hounds at scale (25 idle bots, 60 s, `gate_performance`).** No mobs: 12.0 ms median tick on battery (baseline `hounds-25`), 11.7 ms on mains power (`hounds-25-ac`). Five Blightbone Hounds in view (125 displays): 14.1 ms on battery and 13.8 ms on mains, +2.1 ms both times. An `/ie spawn` takes 1.7 to 4.4 ms for a hound and 3.2 to 7.5 ms for Vaelen, timed as the RCON round trip.

**Check bot locations and live mobs before measuring a mixed arena.** On 2026-12-20, a 25-bot mixed run with scattered bots and a leftover Astronomer failed the median tick-time gate at 15.6 ms (`perf1.json`). The rerun passed at 7.4 ms after gathering the bots (`perf2.json`). The controlled 60-second run kept five Hounds, five Vaelens and 355 displays throughout, and all 25 idle bots stayed connected. It measured 7.3 ms median, 8.9 ms p95 and a 49.4 ms worst tick (`perf3.json`). That gate used the historical `hounds-25-ac` baseline. The measurements describe the test scenes and do not isolate a change in plugin cost.

**Send from one background thread.** Every packet sent from the main thread wakes the viewer's network thread. With model projectiles, trails and sounds that wake-up was most of the engine's tick time. `SendQueue` collects the tick's model moves, particles and sounds, and one thread sends them. Bukkit calls stay on the main thread; only BetterModel calls and packets already built run off it.

- Waking the sender each tick cost 0.14 to 0.44 ms itself. It looks at the queue every 5 ms instead.
- Queuing the particles alone didn't help. Finding nearby players by scanning all entities, and sounds still sent from the main thread, had to go too.
- Showing, moving and closing one model must all go through the queue, or it can be shown after it was closed.

| 25 bots, Hollow Astronomers fighting | Average | p50 | p95 | Worst tick |
|---|---|---|---|---|
| 1, sent from the main thread | 1.57 ms | | | |
| 5, sent from the main thread | 3.39 ms | 2.37 ms | 8.02 ms | |
| 1, sent in the background, two runs | 0.62 and 0.11 ms | 0.35 and 0.06 ms | 1.67 and 0.38 ms | 23.7 and 4.0 ms |
| 5, sent in the background, two runs | 0.87 and 0.30 ms | 0.25 and 0.12 ms | 3.37 and 0.78 ms | 17.7 and 14.7 ms |

The second run was on a server that had been up longer, with the real client connected as a 26th viewer. Single ticks still reach 15 to 24 ms, mostly vanilla's `player.damage()` (3 to 23 ms for a landed hit with 25 watchers) and spawning vexes. Script and output: `content/mobs/hollow_astronomer/tests/tick_cost.py`, `tick_cost.txt`.

**Mobs from `/ie spawn` are saved with their chunk.** A script that spawns one where no player is, then removes it a second later, can miss: the chunk has unloaded, `/ie remove` finds nothing, and the mob returns when the chunk loads. That left 16 casters in the test arena and spoiled a measurement. Force-load the chunk first.

## Not proven here

- **Freezes while players join, when the processor is short.** Paper's main thread waits without a time limit for the joining player's network thread (`Connection.syncAfterConfigurationChange`). With a laptop's processor running slow (capped at about 6 W under full load), ten mobs hunting 25 bots froze the server in 8 of 8 runs, three of them also held to fewer cores. Earlier the same day, the same scene passed 4 of 4 at higher speed. Infinity Engine's code isn't in that wait. Not known: what sets the cap, and whether real players on a production server ever hit it. Check the machine's sustained speed before trusting a load run (`server/screenshots/join-freeze/evidence.md`, 2026-12-19).

- **50 bots in view of 5 bosses.** About 30 of 50 mineflayer bots dropped (disconnected or timed out), and the 5-second p95 tick reached 80 ms. All bots run in one Node process behind ViaBackwards, and that process can't consume about 300,000 packets/s. One earlier run ran out of Netty direct memory (2 GB). Real clients may cope, but 200 kB/s per player near five bosses is a real cost. The display cap doesn't change it (see above). With bosses spread into separate arenas and IE's `animation-range: 48`, runs dropped 0 to 3 bots against 0 to 8 with it off, but single runs on this machine are too noisy to call it a fix.
- **The real game client on the same machine slows the server.** With the client connected and rendering, the no-boss 10-bot median went from 9.9 ms to 15.1 ms, and 25-bot runs began dropping bots. Compare runs only with the same client state.
- Client frame rate (the user measures it with F3).
