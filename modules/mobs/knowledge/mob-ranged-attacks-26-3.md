---
title: "Ranged attacks on Paper 26.3: plugin-moved projectiles, ground waves, strikes and beams with no vanilla entity"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine Ranged attacks feature (Doc.md 8.5), 2026-12-19: positions and damage read over RCON with a survival bot (server/screenshots/ranged/evidence.md); MockBukkit RangedTest and FlightTest; gate_performance; gate_memory; gate_thread_safety"
sources:
  - "research/Projectile Collision on Paper 26.3.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/attack/Ranged.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/attack/Flight.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/attack/WorldProbe.java"
date: 2026-12-19
---

# Ranged attacks on Paper 26.3

## Moving a projectile yourself

Once per tick on the main thread, for each projectile:

1. Work out the next position from the velocity (blocks per tick).
2. If the next position's chunk isn't loaded, end it. `rayTraceBlocks` never loads a chunk and reads an unloaded one as air [read in the jar], so nothing else would stop it.
3. `World.rayTraceBlocks(from, direction, distance, FluidCollisionMode.NEVER, true)` from the old position to the new one. The last argument skips grass and flowers.
4. Test the segment, cut at the block, against each player's bounding box grown by the hit radius. Testing the whole segment stops a fast shot passing through a player: a 4-blocks-a-tick shot still hits in RangedTest.
5. Damage the first player on the segment, with `DamageType.MOB_PROJECTILE`.

An arc in an arrow's order is move, multiply by 0.99, then subtract gravity (0.05 for an arrow). With drag there's no closed form for the launch angle, so halve the range of angles until it lands. At 0.9 blocks a tick an arc carries about 14 blocks on level ground.

A homing shot turns in a circle `2 x speed / turn` blocks wide (turn in radians per tick). It never hits a target that stays inside that circle.

## Damage timing

A hurt player is immune for 10 ticks to further hits of the same size. A beam that hits more often than every 0.5 s loses the extra hits, so raise its damage instead.

## Don't change a list while walking it

`player.damage(...)` fires its events inside the call. A listener there can hit the mob back, stagger it and cancel the attack whose shots you're looping over. With `removeIf` that throws, even for a single mob. Loop over a copy, skip anything already removed, and close a model only if the removal succeeded.

## Thorns doesn't trigger

Vanilla Thorns doesn't react to `LivingEntity#damage(double, DamageSource)`, even with the mob as causing and direct entity. Tested with Thorns 255 against a sweep, a projectile and a beam: the mob lost no health. A vanilla husk hitting the same player did. Deal the return damage yourself if you want it.

## Cost

5 bosses firing all four kinds in turn, 5 melee mobs and 25 bots: median tick 7.0 to 7.6 ms over four runs, with 1 or 2 attacks out at a time. The caps (12 a mob, 60 a world) weren't reached, so their cost isn't measured.

Model projectiles must not send from the main thread: with five casters and 25 bots that took the engine's tick to 3 to 7 ms. See [infinityengine-load-26-3](infinityengine-load-26-3.md), "Send from one background thread".

## Still unproven

- Arc, homing, bounce and burst are proven in unit tests only, against a fake world.
- Shields against these projectiles. The damage source carries the hit's location, which should make the block angle right.
