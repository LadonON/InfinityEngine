---
title: "Moving scripted mobs on Paper 26.3: leaps, flying, swimming, blinks and a home range without vanilla AI"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine Behaviours feature (Doc.md 8.6), 2026-12-19: positions and states read over RCON with survival bots, and screenshots (server/screenshots/behaviours/evidence.md, verifier-visual PASS); MockBukkit BehavioursTest and DefinitionParserTest; gate_performance against hounds-25-ac; gate_memory; gate_thread_safety"
sources:
  - "research/Mob Movement and Collision on Paper 26.3.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/Shift.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/Mover.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/attack/Blink.java"
date: 2026-12-19
---

# Moving scripted mobs on Paper 26.3

The mob is a vanilla entity with its goals removed, moved by one `teleport` a tick from the main thread.

## Checked movement through air and water

- Cut the tick's movement into pieces of at most 0.25 blocks. Before each, test the hitbox at the new spot with `!world.hasCollisionsIn(box)`. Start the box 0.01 above the feet, or the floor itself counts as a collision. Then do one teleport for the whole tick.
- Check `isChunkLoaded` first: the collision test must not load chunks.
- Coming down, when the next piece doesn't fit, ray trace down and settle on the floor. Otherwise the mob stops up to 0.25 above it.

## Gravity

- Teleporting doesn't stop gravity. Call `setGravity(false)` while the plugin holds the mob up, and `true` when it lets go.
- Set gravity again every time the mob loads. I treat the flag as saved with the entity, so a restart in mid-leap would leave the mob floating. (That restart was not tested.)
- After letting go, reset `setFallDistance(0)` and cancel `FALL` damage for 5 s, or the mob is hurt by its own leap.
- Turn gravity back on at death, so a flyer falls to the floor. Seen in game: y 155 to 150.

## Leaps, jumps and flight

- A leap is two curves against time: distance along the facing, and height above take-off. Measure the height from where it took off, so collisions on the way can't add up to drift. Measured: 4 up and 8 forward peaked at exactly 4.0.
- A jump onto a ledge should rise before it goes forward, or the body hits the ledge's corner. Moving forward only from 30% to 90% of the jump works for 1 block.
- A flyer that always moves forward circles well by steering: aim 90 degrees from the line to the centre, leaning in when outside the circle and out when inside. Measured 7.04 to 7.22 on a 7-block circle at 120 degrees a second.

## Swimming

`world.getFluidData(x, y, z).getFluidType()` gives `WATER` or `FLOWING_WATER`, waterlogged blocks included. Test at 40% of the mob's height: below that line it swims, above it walks. The bank is a ledge to a swimmer, so it needs a jump of the waterline plus about 1 block to get out.

## Blink

Ray trace down for a floor, test the hitbox there, and ray trace from the target to the landing spot so the mob never lands behind a wall. Try the asked-for direction first, then turn by 30 degrees at a time.

## Home range

- Refuse a step that ends outside the circle unless it ends nearer to home than it started. A mob pushed out can then still walk back.
- Drop targets outside the circle, and cancel hits from players outside it. Otherwise players can shoot the mob from where it can't reach them.
- Store home in the entity's `PersistentDataContainer`. Read before and after a restart: the same value.
- Heal once a second, not every tick: each change sends a health update. Measured 10 hp every 20 ticks.

## Testing

- `/tick freeze` is good for a picture of a mob in mid-air, but an effect that starts just before the freeze is missing from the client's picture.
- A test pool in the sky leaves water falling after its walls are removed. Clear the column below it too.

## Cost

Ten mobs on these behaviours: the plugin's whole task took 0.10 ms a tick at the median, p95 0.23 ms.
