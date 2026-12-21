# Mob movement and collision on Paper 26.3

Researched 2026-12-19 for Doc.md 8.6, with `javap` on the Paper 26.3 build 277 server and API jars. What was then proven in game is in modules/mobs/knowledge/mob-movement-behaviours-26-3.md.

- `World#hasCollisionsIn(BoundingBox)` calls `noCollision(AABB)` with no entity. It covers blocks, solid entities and the world border.
- `Entity#teleport(Location)` builds a transition that carries a velocity argument, which I read as zeroing the velocity. It doesn't touch gravity.
- `getGravity()` returns 0 for an entity with no gravity. `setNoGravity` is synced entity data, so the client stops predicting a fall too.
- `World#getFluidData(x, y, z).getFluidType()` returns the fluid at a block, waterlogged blocks included.

## Not checked

- Whether the no-gravity flag survives a restart. The plugin sets it on every load, so the answer doesn't matter to it.
- Boats and shulkers in a mob's way: they count as collisions by the reading above, but no test had one.
