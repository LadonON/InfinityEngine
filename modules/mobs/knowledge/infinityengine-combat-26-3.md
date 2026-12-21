---
title: "Boss combat on Paper 26.3 with BetterModel 3.8.0: hitbox scale, walk speed, damage, phase swap and death"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine milestone 5 (2026-12-16): Vaelen against mineflayer bots on Paper 26.3 with BetterModel 3.8.0; /ie hits, /ie list live, /ie stats, data get entity, attribute get; screenshots in server/screenshots/milestone5/; gate_performance baseline m5-no-boss; 34 unit tests"
sources:
  - "paper-api-26.3.build.277-stable.jar (javap): DamageSource, DamageSource$Builder, Pathfinder, Damageable, EntityDamageEvent"
  - "bettermodel-api-3.8.0.jar (javap): ModelRenderer.getOrCreate(entity, modifier, Consumer), ModelScaler, TrackerUpdateAction.togglePart"
  - "modules/mobs/research/BetterModel 3.8.0 Plugin API.md, sections 2 and 8"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/MobBrain.java"
date: 2026-12-16
---

# Boss combat on Paper 26.3 with BetterModel 3.8.0

## Proven

- **Give a model-sized hitbox with the `SCALE` attribute, and pin the model's scale.** A husk scaled to height 6 gets a 6.0 x 1.85 box players can hit anywhere. BetterModel's default entity scaler (`ModelScaler.entity()`) follows that attribute and would grow the model too, so set `tracker.scaler(ModelScaler.defaultScaler())` inside the `getOrCreate(entity, modifier, consumer)` callback, where BetterModel saves it with the tracker. The model kept its normal size (`chase-side-1.png`).
- **`getHeight()` lags a scale change by a tick, and `EntityAddToWorldEvent` fires inside `world.spawn(...)`.** Together they made setup run twice on spawn and square the scale (3.08 became 9.47: an 18.5-block box). Measure the unscaled height once, before scaling, save it in the entity's PersistentDataContainer, and ignore the add event while your own spawn is running.
- **Ground walking speed grows with the square of `MOVEMENT_SPEED`**: blocks per second ≈ 31.92 × speed². Speed 0.2075 walked 5.8 blocks in about 4.2 s (≈1.38 b/s, target 1.375) behind `getPathfinder().moveTo(target, 1.0)`.
- **BetterModel plays `walk` by itself while the pathfinder moves the entity**, and goes back to `idle` when it stops. No plugin call needed.
- **`player.damage(amount, DamageSource.builder(DamageType.MOB_ATTACK).withCausingEntity(mob).withDirectEntity(mob).build())` scales with difficulty.** On Easy, 12 became 7 and 9 became 5.5 (`amount / 2 + 1`). Normal applies the amount as written; Hard is 1.5×.
- **A phase threshold that can't be skipped:** in `EntityDamageEvent` (priority HIGH), compare `getHealth() - getFinalDamage()` with the threshold; if it crosses, cancel the event, `setHealth(threshold)` and start the change. A 1,000-damage hit at 600 HP stopped at exactly 300 and started one change; a second 1,000 during the change was cancelled. `/damage` reports "Target is invulnerable" for cancelled hits; that is expected.
- **Swap models mid-animation with a hidden second tracker.** Put the next phase's model on the same entity (a different model name is a separate registry key), hide it with `tracker.update(TrackerUpdateAction.togglePart(false))`, start the same animation on both, then at the swap tick `togglePart(true)` on the new one and `registry.remove(old)`. Screenshots during the change showed one model, never two, and `/ie stats` counted 1 tracker and 46 displays after it. Whether the swap moment flickers in motion has not been judged yet.
- **Lethal hits as a held death pose:** cancel the lethal `EntityDamageEvent`, play `death` with `HOLD_ON_LAST`, and remove the entity yourself after the animation plus a hold. Mark the entity in its PersistentDataContainer first, so a restart mid-pose removes it instead of reviving it. After removal: 0 mobs, 0 trackers, 0 displays; no hits were logged after death.
- **A mob whose chunk unloads comes back once.** A bot timed out, the chunk unloaded with the boss in it, and when the bot rejoined the boss was restored exactly once (1 husk, 1 tracker, 46 displays) and resumed chasing.

- **Drive a mob model's yaw from the plugin, not from the base entity.** With the default rotator, the model follows the entity's head and body yaw. Vanilla AI turns those by itself, and a teleport turns only part of them, so attacks, effects and hit shapes (aimed by the plugin) pointed one way while the model faced another. `tracker.rotation(() -> new ModelRotation(0, yaw))`, with `yaw` a volatile field set on the main thread, makes the model face exactly that. In game, the yaw the plugin set and the direction the spear pointed matched, and the slam effect landed under the staff head. Set it on every tracker you create, because the supplier isn't saved with the tracker.
- **Walk a big mob by teleporting it straight ahead, not with the pathfinder.** The pathfinder speeds up, slows down and zigzags between block centres, so the model slid sideways and its feet skated. A step of walk-speed / 20 blocks along the facing every tick (floor-following, walls checked), playing `walk` yourself, kept x within 0.02 blocks over a 14-block chase at about 1.4 b/s. The authored walk cycle's planted foot also moves at 1.375 b/s (1.1 units per 0.05 s), so the feet don't slide. Use the pathfinder only to get round something in the way. BetterModel's automatic `walk` only plays while the pathfinder is navigating, so a teleport walk must start and stop `walk` itself.
- **The walk speed that keeps feet planted can be measured from the keyframes.** Follow each foot bone's pivot through its parent chain (rotation X, then Y, then Z, about each bone's pivot, plus position keys), find the stretch where it is within 0.6 px of its lowest point, and divide how far it moves along the ground by that time. `mobtool stride` does this. It gives Vaelen 1.373 b/s (cue file 1.375) and the Blightbone Hound 1.06 b/s; the hound, set to 1.07, walked 1.07 b/s in game (milestone 7 reuse test; how it looks is not yet checked).
- **Aim with the blow, not the body.** Vaelen's lunge thrusts 1.0 to 2.0 blocks to the right of his facing (measured from the keyframes). He faced the player and the spear went past beside them. Turning by `-asin(side / distance)` for a line, or `-atan2(side, forward)` for an impact point, lines the blow up with the target: a 22.0° correction at 4 blocks, measured in game. A target standing still was hit, and one that stepped 3 blocks aside after the wind-up was missed.

## Not proven here

- Husks turning into zombies in water are stopped by cancelling `EntityTransformEvent`, but no water test has been run.
- The cost of creating the hidden phase model under load: one sample showed a 3.9 ms peak in Infinity Engine's tick task around a phase change. Measure it in the load test.
