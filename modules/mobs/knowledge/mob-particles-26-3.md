---
title: "Mob particles on Paper 26.3: baked bone paths, trails along a swing and a per-mob cap"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine Particles feature (Doc.md 8.2), 2026-12-18: end_rod trails on Vaelen's bell in pendulum_sweep and overhand_toll, screenshots from the side, front and straight above (server/screenshots/particles/, verifier-visual PASS); bell sound positions from baked paths matching the posed model and keyframe math at yaw 90; MockBukkit ParticlePlayerTest, BonePathsTest, DefinitionParserTest; mobtool PathTests; gate_performance runs against hounds-25-ac with and without particles and with the cap at 40; gate_memory; gate_thread_safety"
sources:
  - "research/Particles on Paper 26.3.md"
  - "modules/mobs/research/BetterModel 3.8.0 Bone Tracking in Fast Swings.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/fx/ParticlePlayer.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/fx/ParticleSender.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/engine/BonePaths.java"
  - "modules/mobs/tools/mobtool/mobtool/paths_cmd.py"
date: 2026-12-18
---

# Mob particles on Paper 26.3

## Bone positions: bake them, don't read them live

BetterModel 3.8.0's `RenderedBone.worldPosition()` is wrong in fast swings: through Vaelen's overhand_toll slam it put the bell 8 blocks under the floor while the client drew it on the floor, and the main thread reads one worker frame or the next depending on the run.

Bone positions computed from the `.bbmodel` keyframes match what the client draws. That held for hound paws at yaw 0 and 90 and for Vaelen's feet and bell. So compute them ahead of time:

- For every bone a mob config names, sample its pivot through every animation 4 times a tick, in blocks (pixels / 16), and save the samples as JSON next to the config (`mobtool sync` writes `content/mobs/<id>/paths/<model>.json`).
- In the plugin, interpolate linearly between samples at a fractional animation tick, then turn the offset into the world. Blockbench models face -z, so for the mob's yaw: `wx = -x·cos(yaw) + z·sin(yaw)`, `wz = -z·cos(yaw) - x·sin(yaw)`, y unchanged.
- This only works for keys whose curve you reproduce. Bake linear and step keys; skip bones with Catmull-Rom, Bezier, molang, `rotation_global` or quaternion interpolation anywhere up the parent chain, and fall back to BetterModel's position for those.
- Re-bake after any model change. Stale paths are silently wrong.

## Spawning

- `new ParticleBuilder(particle).location(at).receivers(players).count(n).offset(s, s, s).speed(v).data(d).force(true).spawn()`. `extra()` is deprecated for removal in 26.3; `speed()` sets the same field.
- Without `force(true)` the server sends only within 32 blocks. To match the model's view range, choose receivers yourself (`World.getNearbyPlayers(at, range)`) and force.
- Each spawn is one packet per receiver, however large `count` is.
- Wrong or missing data throws `IllegalArgumentException` at spawn time. Check `Particle.getDataType()` when loading config: `DustOptions`, `DustTransition`, `Color`, `BlockData` and `ItemStack` cover dust, colour, block and item particles.

## Trails along a swing

A sword or staff can turn 100° in one tick, so one point a tick draws dots, not an arc. Emit 4 points a tick, interpolated between the last tick's animation time and this one's, and read the baked path at each fractional tick. In screenshots from above, Vaelen's 0.4 s end_rod trail draws a smooth circle about 4 blocks across, ending at the bell.

Tie the trail to the attack that started it, and end it when the attack is cancelled or the mob is gone.

## Cost

- A trail is 4 spawns a tick. Vaelen's 0.4 s trail at count 2 is 66 particles.
- 5 Vaelens swinging every 7 s with 25 bots: 4,860 particles in 100 s.
- Server median was 11.2 and 12.7 ms with particles, and 10.8 and 8.8 ms without, in the same scene. The spread between identical runs is as large as the difference, so particles cost at most about 2 ms there. The client rendered the particles on the same machine.
- Cap the spawns per mob per second. Counting each spawn's `count` and clearing the budget every 20 ticks held at 40 a second (1,670 capped in one run) with no change in tick time.
