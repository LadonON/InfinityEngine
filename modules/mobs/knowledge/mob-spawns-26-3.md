---
title: "Spawn rules and arenas for Infinity Engine mobs on Paper 26.3"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine Spawns feature (Doc.md 8.8), 2026-12-19: labelled in-game checks over RCON (server/screenshots/spawns/checks.txt); deployed-jar re-check with the real client (server/screenshots/spawns/verify-session.txt, verify-gate-spawned.png, verify-pack-in-arena.png); MockBukkit SpawnsTest (17 tests); gate_performance against hounds-25-ac, with 200 spawn files and 10 hounds in an arena; gate_memory with spawned mobs cycling; gate_thread_safety"
sources:
  - "plugins/infinityengine/src/main/java/dev/infinityengine/spawn/Spawns.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/define/SpawnParser.java"
  - "server/screenshots/spawns/evidence.md"
  - "server/screenshots/spawns/verify-session.txt"
date: 2026-12-19
---

# Spawn rules and arenas on Paper 26.3

## Spawn files

- One spawn per `spawns/<id>.yml` under the plugin folder, separate from `mob.yml`. The file name is the id: lowercase letters, digits and `_`.
- A bad file (invalid YAML, unknown key, missing mob, impossible arena) disables only that spawn and lists every error in `/ie spawns`; the others keep working. Unknown keys are errors, never ignored.
- Reloading (`/ie refresh`) keeps a spawn's memory when its definition did not change. An edited arena applies at once to its live mobs.

## Spawned mobs are never saved

- `setPersistent(false)`: an unload or a restart removes the spawn's mobs, and the next trigger brings fresh ones. Seen in game on both unload and reload.
- Never force-load a chunk to spawn. If the chunk is not loaded, the trigger keeps trying for 5 s (every 10 ticks) and then reports `its chunk isn't loaded`.
- Spawn at most one mob per tick across all spawns: a modelled mob took 8 to 20 ms of one tick to spawn (measured under 8.7).

## What a trigger does

- Triggers: player enters a radius or box, a timer, a redstone block switching on, and the command. Each is checked on the server tick; player-enters areas are checked every 5 ticks, one spawn per tick turn.
- A redstone trigger fires on the rising edge only: a block that is already powered at load or reload does not fire. Power can come from a neighbour two blocks away, so all four corners two blocks out must be loaded before the check, or the state is not sampled.
- Player-enters counts only living players in survival or adventure. It fires on entering, not on staying inside; leaving and coming back fires again. A player already inside when the spawn is loaded, edited or enabled counts as entering.
- A condition that fails refuses the trigger and says why in `last` (`the time is 6000, not 13000 to 23000`, `0 players within 20.0 blocks`). Day is 23000 to 13000 world ticks and night 13000 to 23000; a range may wrap past midnight.
- Count toward the limit both alive mobs and the queue owed by a trigger. A dead mob with `respawn` holds its place until its deadline passes; the deadline is wall-clock time, so it keeps counting while the server is down.
- A fixed point allows `count` 1 only: more would stand inside each other. Use a box or a center with a radius, which scatters one mob per tick over floors found from the top down.

## Arenas

- An arena is a box on the spawn. Mobs from that spawn can't leave it: the plugin moves them straight back at the edge (worst out 0.08 blocks in the wall and hole tests), and holds them against knockback and vanilla teleports.
- The server moves a mob after the plugin's tick, so a check on where it is now comes a tick late: knockback carried one 2.5 blocks out. Check one step ahead instead, at its velocity. While Paper's pathfinder drives it, use 2.5 times the velocity, because friction has already halved the value you read.
- Paper's pathfinder walks a mob closer to a wall than a custom hitbox allows. Moving it back to the nearest spot inside then fails the room check, so for less than 0.5 blocks skip that check, or the mob jumps back to an older spot.
- A mob's dashes, leaps, blinks and Paper pathfinding stop at the arena edge. A hit from a player outside the arena is ignored, and the mob drops a target that stays out.
- Cancel `EntityPortalEvent` and `EntityMountEvent` for arena mobs, or a portal or a boat takes them out of the box.
- `/ie move` refuses a position outside the arena. The arena is stored on the mob entity; a restart clears the mob, so nothing stale is left.
- The arena must hold the mob's full hitbox (`holds`), and an exact point must fit with the whole body inside.

## What survives a restart

- Only two things go in `spawn-state.yml`: which spawns are disabled, and the respawn deadlines. The mobs themselves never do.
- Write it off the main thread through a single writer thread, on a temporary file moved over the old one (`ATOMIC_MOVE`), every 20 ticks when something changed and on disable.
- On disable, remove the spawn's mobs (persistent mobs of your own stay), finish pending writes, and stop the writer.

## Cost

- Per tick: one pass over the live mobs for deaths, one timer and redstone check per active spawn, and a player-area check for one spawn per tick, every 5 ticks.
- Cap the number of files with `limits.spawns` (default 200). A file past the cap is reported as an error in `/ie spawns`.
- 200 loaded spawn files with nobody online: the plugin's whole tick takes under 0.05 ms at the median. With 25 idle bots for 60 s, about 10 hounds alive in an arena and one killed every 5 s: two runs, server median 8.3 and 8.0 ms, p95 14.4 and 15.3 ms, worst tick 99 and 85 ms, no bots dropped and no hound out of the arena.
- With 4 loaded test spawns, 25 idle bots and 60 s: server median 8.5 ms against 11.7 ms baseline, p95 13.9 against 14.1 ms, no bots dropped.
