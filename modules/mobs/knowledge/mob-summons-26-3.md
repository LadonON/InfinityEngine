---
title: "Temporary summoned mobs on Paper 26.3: never saved, linked to a summoner, no loot"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine Summons feature (Doc.md 8.7), 2026-12-19: labelled in-game checks over RCON with a control for loot and xp (server/screenshots/summons/checks.txt); MockBukkit SummonsTest; gate_performance against hounds-25-ac; gate_memory with summons cycling; gate_thread_safety"
sources:
  - "research/Summoned Mobs on Paper 26.3.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/Summons.java"
date: 2026-12-19
---

# Temporary summoned mobs on Paper 26.3

## Never saved

- `setPersistent(false)` keeps the mob out of the chunk's save, so a chunk unload or a restart clears it. Seen in game for both, with the summoner coming back alone.
- Also call `setPersistenceRequired(true)` on a vanilla mob. It is a different flag: without it, vanilla despawns the mob when no player is near.
- Keep the link to the summoner in memory, by an id that survives a plugin refresh. A link to a mob that isn't saved has no reason to be saved.

## Spawning a vanilla mob with its usual gear

- `world.spawn(location, class, true, consumer)`: `true` runs vanilla's start-up, which gives a skeleton its bow.
- The consumer runs after that start-up. In it, remove a jockey's mount (`getVehicle()`, then `leaveVehicle()`), or a second mob arrives that nobody counts.
- Set `SPAWN_REINFORCEMENTS` to 0, `setCanPickupItems(false)`, and `setShouldBurnInDay(false)` on `Zombie`, `AbstractSkeleton` and `Phantom`.
- Cancel `EntityTransformEvent`, or a slime splits.
- Clear drops and xp in `EntityDeathEvent`. Test xp with a player's hit, because `/kill` gives none. Control: 8 ordinary zombies left 8 items and 25 orbs, and the summons left nothing.

## Removing an entity while its chunk loads

Paper refuses `entity.remove()` inside `EntityAddToWorldEvent` while the chunk is changing status, and logs "currently prevented from being removed". The entity then comes back at every load. Put it on a list and remove it on the next tick.

## Cost

- A mob with a BetterModel model took 8 to 20 ms of one tick to spawn, and a vanilla zombie up to 4 ms. Spawn one per tick from a queue, and count the queue toward the limits.
- With 25 bots, the worst tick was 65 and 90 ms in two runs, and 59 ms with the same mobs spawned by command.

## Portals

A summon teleported to another dimension keeps its Bukkit entity object. Comparing its world with the summoner's every 5 ticks was enough to clear it.
