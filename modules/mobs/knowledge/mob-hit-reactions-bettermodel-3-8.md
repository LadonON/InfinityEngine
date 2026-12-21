---
title: "Reactions to being hit with BetterModel 3.8.0 on Paper 26.3: layered flinch, own tint, stagger and enrage"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine Reactions feature (Doc.md 8.4), 2026-12-18: Vaelen on the real client (screenshots and RCON traces in server/screenshots/reactions/, verifier-visual PASS); MockBukkit ReactionsTest and DefinitionParserTest; gate_performance against hounds-25-ac; gate_memory; gate_thread_safety"
sources:
  - "modules/mobs/research/BetterModel 3.8.0 Animation Layering and Tints.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/engine/BetterModelEngine.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/MobBrain.java"
date: 2026-12-18
---

# Reactions to being hit with BetterModel 3.8.0

## A flinch over the current animation

`tracker.animate(name, AnimationModifier.builder().type(PLAY_ONCE).override(true).build())` plays an animation on top of whatever is running. Bones the flinch has keyframes for take its pose. Bones it doesn't key keep the animation underneath. Seen in game: a flinch that keys Vaelen's upper body but not his feet, played over his walk loop, held the body in the flinch pose while the feet kept stepping.

- Key only the bones that should flinch. An animation that keys every bone hides the one underneath.
- Don't reuse `idle` or `walk` as the flinch. Running animations are keyed by name, so playing one again replaces BetterModel's built-in loop.
- Don't name an animation `damage`. BetterModel plays it by itself on every hit, and `damageAnimation(false)` doesn't stop it.

## Your own hit tint

- Turn off BetterModel's flash with `TrackerModifier.builder().damageTint(false)`. It is fixed at 0xFF8080, lasts about 0.5 s, and ignores repeat hits. For trackers created before the change, `tracker.damageTintValue(0xFFFFFF)` makes the flash invisible.
- Tint with `tracker.update(TrackerUpdateAction.tint(rgb))`. The action has no duration, so on the main-thread tick send `tint(0xFFFFFF)` when the time is up. Re-arm the timer on each hit. Multiplying a dark texture by #ff6060 reads as dark red.
- Do the reactions in an `EntityDamageEvent` listener at `MONITOR` with `ignoreCancelled = true`. Hits that a shield blocks, another plugin cancels, or that your own `HIGH` handler cancels (a phase change starting, invulnerability during it, a lethal hit turned into a death pose) never reach it. That is also why those can't stagger.

## Stagger

Poise is the damage summed over a sliding window of ticks. When it reaches the threshold:

1. End the attack's run, its damage windows and every effect it started, including world effects.
2. Stop its animation.
3. Reset the sounding animation to idle, or the stopped attack's sound cues keep playing.
4. Hold the mob still for the stagger time.

In game, a toll staggered 2.85 s in went from 2 effects and 169 displays to 0 effects and 46 displays (the body alone) in the hit's tick.

## Enrage that speeds up the walk

- Multiply the walk step, the pathfinder speed and the walk animation's speed by the same factor, with `AnimationModifier.builder().speed(float)`. Otherwise the feet slide. Measured: 1.369 b/s before and 1.780 b/s at ×1.3, for an authored 1.375.
- Footstep sounds have to follow the animation's own clock. Convert server ticks to animation ticks (`floor(ticks × speed)`), and play every cue tick passed since the last server tick, because at a speed above 1 one server tick can pass two animation ticks.
- Check the health share every tick instead of on damage, so a mob hurt before a restart or by command still enrages. Wait until it isn't attacking or reacting, so an enrage animation never cuts a swing short.

## Traps found

- **A husk base gets attacked by vanilla mobs.** A wandering trader's llamas spat at Vaelen (a husk under the model) every 2 s: `PROJECTILE`, `minecraft:spit`, 0.62 after armor. That kept re-triggering the tint and slowly drained his health. Infinity Engine now blocks this (`vanilla-mobs-ignore-custom-mobs-26-3.md`). Log `event.getCause()` and `getDamageSource().getDamageType()` when a mob loses health for no clear reason.
- Vanilla damage immunity (10 ticks) cancels a hit no bigger than the last one. RCON's `damage` then says "Target is invulnerable to the given damage type", and that hit never reaches the reaction handler.
