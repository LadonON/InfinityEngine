---
title: "Keeping vanilla mobs from attacking a custom mob's base entity on Paper 26.3"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine, 2026-12-18: trader llama, iron golem and zoglin beside Vaelen before and after the fix, creeper blast and golem arrows against a plain-husk control (server/screenshots/vanilla-mobs/evidence.md); MockBukkit VanillaMobsTest; gate_performance against hounds-25-ac; gate_memory; gate_thread_safety"
sources:
  - "modules/mobs/research/Vanilla Mobs Targeting Custom Mobs on Paper 26.3.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/MobBrain.java"
date: 2026-12-18
---

# Keeping vanilla mobs from attacking a custom mob's base entity

A hidden base entity is still a husk or a ravager to every other mob. Without a fix, an iron golem took 118 health off a boss in 12 s, a zoglin 17 and a trader llama 3. Two handlers stop it.

## 1. Cancel the target

Cancel `EntityTargetLivingEntityEvent` when the target is one of your mobs. A refused attacker asks again every time it searches, so check for null and `Player` first and keep the lookup cheap.

In game, the llama, golem and zoglin left the boss alone. An ordinary husk beyond the boss was still killed with a golem beside it.

## 2. Cancel the hit

Some damage lands without your mob being the target, such as a skeleton's arrow or a creeper's blast meant for a player. In `EntityDamageEvent`, cancel when `event.getDamageSource().getCausingEntity() instanceof Mob`. The causing entity of a projectile is its shooter, so this covers arrows as well as melee.

- A player's hits, lava and arrows with no owner still land.
- Tamed wolves are mobs, so their hits should be cancelled too (not tested).
- Cancel before any handler that reacts to hits. A `MONITOR` handler with `ignoreCancelled = true` then never sees them.

## Cost

With 10 bosses and 25 bots, 10 iron golems and 10 trader llamas standing beside the bosses raised the median tick from 6.9 to 7.5 ms. That includes the attackers' own AI.

## Testing

- MockBukkit marks a test as skipped, and the build still passes, when it reaches a call it doesn't implement. Spawning through a real manager hits `setDespawnInPeacefulOverride` and `getMobGoals`. Check the skipped count, stub both, and confirm the test fails with the fix removed.
- Summon attackers with `PersistenceRequired:1b`. A zoglin with no player near was gone within 12 s, which looks like a pass.
- Put a plain husk beside the boss as a control, to prove a blast or an arrow did damage.

## Not proven

- Wardens, hoglins, nautiluses and creakings next to a boss. Their classes write the attack target themselves, so step 2 may be what stops them.
