---
title: "Hit effects on Paper 26.3: knockback, launch, potions and fire on a custom mob's hit, applied only when it lands"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine Hit effects feature (Doc.md 8.3), 2026-12-18: Vaelen's sweep and toll on the real client in survival (RCON position traces, effect and fire NBT, screenshots in server/screenshots/hit-effects/, verifier-visual PASS), with a bystander bot beside the duel target; MockBukkit OnHitTest and DefinitionParserTest; gate_performance against hounds-25-ac; gate_memory; gate_thread_safety"
sources:
  - "research/Hit Effects on Paper 26.3.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/attack/HitWatch.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/attack/OnHitLedger.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/attack/AttackRunner.java"
date: 2026-12-18
---

# Hit effects on Paper 26.3

## Knowing whether the hit landed

`LivingEntity#damage(double, DamageSource)` returns nothing. Paper fires `EntityDamageEvent` inside the call, so you can find out like this:

1. Set a "watching" field to the target.
2. Call `damage()`.
3. In a `MONITOR`, `ignoreCancelled = true` listener, mark the hit as landed if the event's entity is the watched one.
4. Clear the field in a `finally` block.

It's all on the main thread, so a plain field is enough.

Things that affect what counts as landed:

- **Shield blocks:** don't treat `getFinalDamage() <= 0` as "blocked". Resistance V (which the mcflow test client carries) and full armour also bring the final damage to 0, yet vanilla still knocks the player back. A shield block is the case where the deprecated `DamageModifier.BLOCKING` modifier applies and is non-zero, and the final damage is 0. That modifier has no replacement in 26.3, so suppress the deprecation warning on that one method.
- **Invulnerability frames:** damage during a player's invulnerability ticks never reaches the event, so it doesn't count as landed. That's correct.

## Knockback and launch

- **Direction:** `knockback(strength, dx, dz)` takes the direction the blow came from, and the target moves the opposite way.
  - Away from the mob: `(mob - target)`.
  - Toward the mob (a pull): the negation.
  - Along the mob's facing: `(-facing.x, -facing.z)`.
- **Order:** call it after `damage()`, which already applied vanilla's 0.4 away from the attacker. Yours adds to that. Measured: `knockback 1.0` along the facing moved the player 5.9 blocks along it, plus about 0.7 sideways away from the mob, on both sides.
- **Up:** `knockback` lifts at most about 0.4 on the ground, so it can't launch anyone. Set the climb directly instead: `setVelocity(v.setY(max(v.y, s)))`. Measured: `s = 0.8` lifted the player 3.97 blocks, and they landed about 0.9 s later.
- **Resistance and shields:** `setVelocity` ignores knockback resistance and `knockback` doesn't. Neither checks shields or game mode, so check those yourself.

## Potions and fire

- **Looking up the effect:** use `Registry.MOB_EFFECT.get(NamespacedKey.fromString(key))`. `getByKey` is deprecated. Validate keys at load time with the same call, so a typo is a config error and not a null at hit time.
- **Visibility:** `new PotionEffect(type, ticks, amp)` is ambient, which shows faint beacon-style particles. For a curse the player should see, use `new PotionEffect(type, ticks, amp, false, true, true)`.
- **Stacking:** `addPotionEffect` keeps whichever of the old and new effects is stronger or longer.
- **Fire:** `setFireTicks` sets the value outright, so use `max(getFireTicks(), new)` to avoid cutting short a longer burn. In NBT, `Fire: 72s` means 72 ticks: the `s` marks a short integer.

## Once per target per window

Keep a per-attack-run map from window index to the set of target UUIDs already given the effects. Effects are due only when all three hold:
- the damage landed
- the mob is still alive after the damage (it may die to Thorns in the same exchange)
- `set.add(uuid)` returns true

This holds even when the damage window itself hits every tick. In a duel, the target filter that decides who takes damage decides who gets on-hit effects too, so a bystander next to the duel target gets nothing.

## Testing traps

- MockBukkit 4.134.1: `damage(double)` and `damage(double, Entity)` don't fire `EntityDamageEvent`. Use `damage(double, DamageSource)` in any test that relies on the damage listener.
- Check short effects right after the hit. 3 s of slowness from a 2.7 s blow is gone by 5.7 s, and a check after a screenshot can come too late and look like a failure.
- The client HUD's effect icon for Slowness on 26.3 is a ball and chain. The inventory screen lists active effects if you need to confirm which icon is which.
