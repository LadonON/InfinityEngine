---
title: "Driving BetterModel 3.8.0 from a plugin: trackers, persistence, viewers and posing"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine milestones 3 and 4 (2026-12-15): /ie spawn, place, pose, fx, attack, remove all and three server restarts on Paper 26.3 with BetterModel 3.8.0; screenshots in server/screenshots/milestone3/ and milestone4/; /ie stats and /ie list live counts"
sources:
  - "modules/mobs/research/BetterModel 3.8.0 Plugin API.md (signatures checked with javap on bettermodel-3.8.0-paper.jar)"
  - "modules/mobs/research/Scripted Mob Movement with BetterModel.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/engine/BetterModelEngine.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/attack/AttackRunner.java"
date: 2026-12-15
---

# Driving BetterModel 3.8.0 from a plugin

Compile against `compileOnly 'io.github.toxicity188:bettermodel-bukkit-api:3.8.0'` (Maven Central) and declare `depend: [BetterModel]`. Wrap Bukkit objects with `BukkitAdapter.adapt(...)`. Call BetterModel from the main thread.

## Proven

- **A model on an entity survives restarts exactly once** if you keep your own id in the entity's PersistentDataContainer and, when the entity loads (`EntityAddToWorldEvent`, plus one scan of loaded entities at start), call `renderer.getOrCreate(BukkitAdapter.adapt(entity), modifier)`. `getOrCreate` returns the tracker BetterModel restored from its own saved data (`minecraft:bettermodel_tracker`), so you never get two. Three restarts gave 1 mob, 46 displays each time.
- **On plugin disable, close each entity's registry** (`EntityTrackerRegistry.close()`). That clears BetterModel's saved copy, so after the restart your restore code is the only owner. The entity itself stays, with your id.
- **Entity-free (dummy) trackers are not shown to anyone by themselves.** `renderer.create(PlatformLocation, ...)` produced a model nobody saw. Call `dummy.spawn(PlatformPlayer)` for each player in range and `dummy.remove(PlatformPlayer)` when they leave. Checking `isSpawned(uuid)` every 10 ticks works. A re-show of a 46-bone model costs about 0.2 to 0.4 ms of main thread once warm, but the first one after a cold start took 20 to 30 ms.
- **Dummy trackers aren't saved.** Keep props in your own file and recreate them on start.
- **`registry.close()` and `tracker.close()` remove every display.** After `/ie remove all`, BetterModel's registries and our dummies counted 0 trackers and 0 bones.
- **Pose (freeze on a moment):** BetterModel has no seek. Stop all animations, `animate(name, HOLD_ON_LAST)`, count N server ticks, then `tracker.pause(true)`. The model stays frozen (two screenshots 5 s apart matched). The frame can land one tick off because BetterModel ticks on its own 50 ms clock.
- **Don't count ticks with `tracker.task(runnable)` that re-queues itself:** every queued task runs in the same tick, so the count finishes at once and the model froze on its first frame.
- **Killing an entity that BetterModel modelled on its own (`/bm` spawn) leaves its tracker playing the death animation** until the server restarts. A plugin that owns its mobs should close the model in `EntityDeathEvent`.

- **Show a new entity-free model to nearby players the moment you create it.** If the model is already paused (a pose) when `dummy.spawn(player)` first runs, that player sees the rest pose and never the frame. Vaelen's flip-book effects then stayed invisible, because every frame is at scale 0 at rest. Showing it at creation fixed it, and a 0.5 s effect no longer loses up to 10 ticks to the sweep.
- **Moving a modelled mob along a scripted path:** `entity.teleport(location)` once per server tick, with no AI and no goals. The model displays ride the entity as passengers, so they follow its movement packets. A 0.6-block-per-tick dash looked smooth, and the measured distance matched the curve exactly (12.45 blocks at 3.0 s).
- **Facing:** the model's body follows the entity's head yaw, by default 10 ticks late with a 10-tick turn. Set `tracker.bodyRotator().setValue(d -> { d.setRotationDelay(0); d.setRotationDuration(2); })` once on attach (it is saved with the tracker). Paper has no head-yaw setter; a teleport carrying the yaw turns the head too.
- **A follow effect** is a dummy moved with `dummy.location(...)` every tick. It snaps, and the client smooths it over the display's interpolation (3 ticks by default). A dash ribbon kept up with a 0.6-block-per-tick mob.
- **Stopping one animation:** `tracker.stopAnimation(name)` stops only that one, and the model goes back to its idle. Stopping all animations is not needed to end an attack early.
- **Wall and drop checks per tick:** `World#hasCollisionsIn(BoundingBox)` on the mob's box, tested in 0.25-block pieces, plus a downward `rayTraceBlocks` for the floor. A dash stopped 0.2 blocks short of a wall. That costs well under a millisecond per tick for one mob.

## Pitfalls

- `TrackerModifier` only has `sightTrace`, `damageAnimation` and `damageTint`. Brightness, glow and view range are `tracker.update(TrackerUpdateAction...)` calls and aren't saved.
- Spawning an effect model with 100+ bones and showing it at once costs 1.5 to 2.5 ms on the main thread. Once, after a restart, it cost 14 ms (first use of that model). Effects that start in the same tick add up.
- In 26.x spawn chunks don't stay loaded, so a saved mob near spawn only comes back once a player loads its chunk. Count it then, not right after start.
