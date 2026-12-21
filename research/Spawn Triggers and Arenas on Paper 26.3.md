# Spawn triggers and arenas on Paper 26.3

Researched 2026-12-19 for Doc.md 8.8, with `javap` on the Paper 26.3 build 277 server jar. What was then proven in game is in modules/mobs/knowledge/mob-spawns-26-3.md.

- `Block.isBlockIndirectlyPowered()` is the server's `hasNeighborSignal`. It reads blocks up to 2 away, so it can touch a neighbouring chunk. Check that those chunks are loaded first.
- It doesn't report a lever, button or wire as powered by itself. Read the block's own data (`Powerable`, `AnaloguePowerable`) for those.
- `World.getTime()` is `getFullTime() % 24000`, from the world's default clock.
- MockBukkit 4.134.1 doesn't implement `isBlockIndirectlyPowered`, and a test that reaches it is skipped without failing.

## Not checked

- Worlds whose dimension type uses another clock than the overworld's.
