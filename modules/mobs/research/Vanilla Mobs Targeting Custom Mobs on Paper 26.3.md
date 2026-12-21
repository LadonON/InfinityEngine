# Vanilla Mobs Targeting Custom Mobs on Paper 26.3

Researched 2026-12-18 for Paper 26.3 build 277. No resource pack involved.

Question: how to stop vanilla mobs from attacking the hidden base entity (husk, ravager) of an Infinity Engine mob.

## Answer

### Two layers are needed

Cancelling the target event stops most attackers, but not all of them. A damage check has to cover the rest.

### Targeting

- `Mob.setTarget(LivingEntity, TargetReason)` fires `EntityTargetLivingEntityEvent`. If it is cancelled, the method returns false and the mob keeps the target it had.
- `setTarget` returns before firing when the new target equals the current one, so cancelling does not affect a mob that already has the target.
- A null reason skips the event. In the entity classes, only `NeutralMob` passes one.
- `NearestAttackableTargetGoal.start()` calls `setTarget`. After a cancel, `TargetGoal.canContinueToUse()` finds no target and ends the goal, unless the mob already had another target. The mob searches again later, so the event repeats while the two stay close. The handler has to be cheap.
- Mobs with a brain (piglins and others) start attacks through `StartAttacking`, which fires the same event and leaves the attack memory unset when it is cancelled.
- These classes write the `ATTACK_TARGET` memory themselves: `Warden`, `Zoglin`, `HoglinAi`, `NautilusAi` and `Creaking`. Whether each one fires the event first was not traced, so treat them as able to get past it.

### Who attacks which base

Read from the classes given to each mob's target goals:

| Base | Attacked on sight by |
|---|---|
| Husk (a `Zombie`) | Trader llama (`Zombie`), iron golem and snow golem (any `Enemy`; the iron golem skips creepers), wither (`LivingEntity`) |
| Ravager (an `Enemy`) | Iron golem, snow golem, wither |

Wolves do not hunt zombies or ravagers on sight: their list is animals, turtles and skeletons. A tamed wolf attacks what its owner attacks (`OwnerHurtTargetGoal`), and that goes through the same event.

### Damage without a target

Skeleton arrows and creeper blasts aimed at a player can still hit a boss standing in the way. `EntityDamageEvent.getDamageSource().getCausingEntity()` gives the shooter, so the check needs the causing entity as well as the direct one.

## Sources

- Paper 26.3 server jar, `javap -p -c`: `Mob.setTarget`, `NearestAttackableTargetGoal.canUse/start/findTarget`, `TargetGoal.canContinueToUse`, `StartAttacking`, and the `registerGoals` method of every class that uses `NearestAttackableTargetGoal`.

## Not confirmed

- How a warden, hoglin, nautilus or creaking behaves next to a boss.

Confirmed in game on 2026-12-18 (trader llama, iron golem, zoglin), with the cost measured under load: see `modules/mobs/knowledge/vanilla-mobs-ignore-custom-mobs-26-3.md`.
