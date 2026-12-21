# Summoned mobs on Paper 26.3

Researched 2026-12-19 for Doc.md 8.7, with `javap` on the Paper 26.3 build 277 server jar. What was then proven in game is in modules/mobs/knowledge/mob-summons-26-3.md.

- `finalizeSpawn` (gear, jockeys) runs before the consumer passed to `World#spawn`.
- `Entity.persist = false` (`setPersistent(false)`) is also respected when the entity rides another one: `saveAsPassenger` skips it.
- `shouldBeSaved` doesn't read `persist`, so a plugin that asks it gets the wrong answer.
- `setShouldBurnInDay` exists on `Zombie`, `AbstractSkeleton` and `Phantom`.

## Not checked

- A summon riding a saved vehicle across a restart. The riding rule above is from the code only.
- Mobs that a vanilla summon makes itself, such as an evoker's vexes. Nothing counts them.
