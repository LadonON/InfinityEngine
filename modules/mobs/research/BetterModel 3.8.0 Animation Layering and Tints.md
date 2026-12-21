# BetterModel 3.8.0 Animation Layering and Tints

Researched 2026-12-18 for Paper 26.3, pack format 97.

Basis: BetterModel GitHub source at tag `3.8.0` (read in full for the classes below), cross-checked with `javap -p` / `-c` on `server/plugins/bettermodel-3.8.0-paper.jar` for every signature and for `EntityTracker.damageTint()`. The jar signatures match the source. Nothing was run in game. Tags: [jar] = confirmed with javap; [source] = read in 3.8.0 source only; [unproven] = needs an in-game test. Source paths are under `api/src/main/java/kr/toxicity/model/api/` unless noted. No official wiki page covers layering; a third-party mirror (mintlify) describes `override` differently from the code, so I ignored it. The code is the authority.

## Answer

### 1. Layering: does B replace A, run alongside it, or queue?

Short answer: **per bone, the highest-priority animation wins, and among equal priorities the newest wins. B replaces A on every bone it controls. There are no blended channels.** [source: `animation/AnimationStateHandler`, `util/collection/PriorityMap`, `bone/RenderedBone.addAnimation`]

- State is per bone. Each `RenderedBone` has its own `AnimationStateHandler` with a `PriorityMap<String, TreeIterator>` of running animations keyed by name. Each tick the handler walks that map in descending priority and plays the first entry whose `predicate` is true and which still has frames. Only one animation drives a bone at a time. No blending between A and B except the `start`/`end` lerp ticks (below). [source]
- Equal priority: `PriorityMap.put` inserts before existing entries of equal priority (`while next.priority > priority`), so **the newest animation goes first**. `animate("hurt")` at the default priority 0 therefore interrupts an attack at priority 0. [source]
- Higher priority: if A has a higher `priority` than B, A stays current while it has frames. B is **not played alongside or merged**; it simply waits in the map and starts only when A has finished (A is removed, the loop falls through to B). So a higher-priority attack makes a later hurt play after the attack, late, not over it. [source: `updateAnimation`, the `else { return false; }` branch for `currentIterator == next` while a keyframe is running]
- If B has higher priority than A: when B takes over, `currentIterator.clear()` is called on A. `AnimationIterator.clear()` sets `PlayOnce.index = Integer.MAX_VALUE` (so A is finished) and resets `Loop`/`HoldOnLast` to index 0. [source]
- What happens to A when B ends or is stopped:
  - A is `PLAY_ONCE`: it is **dropped, not resumed**. After B ends, the loop reaches A, `hasNext()` is false, A's `removeTask` runs and A is removed. The attack is cancelled, not paused. [source: `updateKeyframe`]
  - A is `LOOP` or `HOLD_ON_LAST` (idle, walk, a held pose): it **restarts from its first keyframe** once B is gone. [source]
  - `stopAnimation(B)` does the same: it removes B from every bone, forces an update, and whatever is next in the map plays. It does **not** run B's `removeTask` (`animators.remove(name)` only). It does not "resume" a PLAY_ONCE A. [source: `AnimationStateHandler.stopAnimation`]
- `removeTask` of an interrupted animation fires late: A's `removeTask` runs only when the handler next reaches A after B has finished, not at the moment of interruption. If attack-end logic hangs off `removeTask`, it will fire after the hurt animation, not when the stagger starts. For immediate bookkeeping, track the interruption yourself. [source]
- Built-in auto animations [source + jar: `tracker/TrackerBuiltInAnimation`, played once on a tracker's first start, in sorted order `idle`, `idle_fly`, `spawn`, `walk`, `walk_fly`]: all priority 0, `start`=6 lerp ticks. `idle`, `idle_fly`, `walk`, `walk_fly` are `LOOP` with predicates (`onWalk`, `onFly`); `spawn` is `PLAY_ONCE`. Because they sit at priority 0, any animation you play later at priority 0 is newer and wins; when it ends, the loops restart from their first keyframe according to their predicates. A PLAY_ONCE attack at priority 0 therefore shows on top of idle and walk, and a priority above 0 is only needed to protect it from another later priority-0 animation (hurt or the built-in `damage`).
- `AnimationModifier` is a record, and its builder has exactly these fields [jar, source]:

| Field / builder method | Type | Meaning |
|---|---|---|
| `predicate(BooleanSupplier)` | nullable, throttled per tick | Animation only counts as active while true. Default null = always. |
| `start(int)` | ticks, default 1 | Blend-in lerp: interval before the first keyframe (`time = start / 20`). |
| `end(int)` | ticks, default 0 | Blend-out lerp: if greater than 0, one extra "return to previous pose" frame of this length plays at the end. |
| `priority(int)` | default 0 | Higher wins. Ties: newest wins. |
| `type(AnimationIterator.Type)` | nullable | `PLAY_ONCE`, `LOOP`, `HOLD_ON_LAST`. Null uses the animation's own loop mode. |
| `speed(float)` / `speed(FloatSupplier)` | default 1 | Playback speed. |
| `override(Boolean)` | nullable | Overrides the model's per-animation `override` flag. See section 2. |
| `player(PlatformPlayer)` | nullable | Plays the animation for one viewer only (per-viewer state). |

  - Also `mergeNotDefault(AnimationModifier)`, `build()`, `toBuilder()`, and the constants `DEFAULT` and `DEFAULT_WITH_PLAY_ONCE`. Constructors: `(int start, int end[, ...])` and a full 8-argument canonical one. [jar]
  - Quirk: `toBuilder()` and `mergeNotDefault()` do **not copy `priority`** [source]. If you rebuild a modifier through `toBuilder()`, set `priority` again.
  - `Tracker.replace(target, animation, modifier)` swaps a running animation in place, keeping the old entry's priority slot and `removeTask`, and merges the modifier over the old one. [source]
- Separate channels/layers: none. The only layering tools are `priority` and the model's `override` flag below. [source]

### 2. Can an animation affect only some bones?

Yes, with the model's `override` flag. [source: `bone/RenderedBone.addAnimation`, `data/blueprint/BlueprintAnimation`]
- For every bone, `addAnimation` checks whether the animation has keyframes for that bone (`animator.animator().get(bone name)`).
  - Bone has keyframes: the animation is added to the bone and takes over.
  - Bone has no keyframes and `modifier.override(blueprint.override())` is **false** (the default): the bone still gets the animation, with an **empty (rest-pose) track**. That makes B take over every bone, so bones B doesn't animate snap back to rest while B plays. This is the normal behaviour.
  - Bone has no keyframes and the effective `override` is **true**: the bone is skipped (unless an ancestor bone matched, in which case it inherits the match and gets the empty track). A skipped bone keeps playing whatever it was playing before, e.g. A's pose.
- `BlueprintAnimation.override()` is a record component filled from the model file (a `override` boolean on each animation in the Blockbench `.bbmodel`, Blockbench's "Override" animation property) [source: `data/raw/ModelAnimation`, javadoc "whether this animation should override others"]. The `AnimationModifier.override(Boolean)` builder method overrides it at play time, so code can force the partial-bone behaviour: `AnimationModifier.builder().override(true)...`. Naming is confusing: `true` means "touch only my own bones"; `false` means "take over everything".
- So to let a hurt flinch play over an attack on some bones only (for example head and chest), the hurt animation should have keyframes only on those bones and be played with `override(true)` (or flagged in the model). The other bones then keep playing the attack. A child of a flinched bone also takes the flinch's empty track if it has no keys of its own. [source] How this looks on screen with a mix of attack and flinch bones is [unproven].
- Bone-specific stopping: `Tracker.stopAnimation(Predicate<RenderedBone> filter, String name[, PlatformPlayer])` stops an animation on a bone subset only. There is no bone-subset overload of `animate`; subset behaviour comes only from the keyframes and `override` above. [jar, source]
- Script animations (model event scripts) are skipped when the effective override is true or a `player` is set [source: `BlueprintAnimation.script`].

### 3. TrackerModifier `damageAnimation` and `damageTint`

Both are booleans in `TrackerModifier(sightTrace, damageAnimation, damageTint)`, `DEFAULT` = all true [jar, source]. They are saved in `TrackerData` (`damage-animation`, `damage-tint`). Build with `TrackerModifier.builder().damageAnimation(false).damageTint(false).build()`.

What triggers them [source: `core/bukkit-core/.../manager/EntityManager.kt`, `EntityDamageEvent` handler at MONITOR priority, `ignoreCancelled = true`]:
- Any non-cancelled Bukkit `EntityDamageEvent` on the entity, for any damage cause (not just melee). The handler runs on the main thread. For each tracker on that entity it calls `animate(TrackerExtraAnimation.DAMAGE)` and then `damageTint()`. It is a Bukkit event, not a packet.
- Whether damage that is "cancelled but still displayed" or zero damage triggers it: cancelled events do not; zero damage that is not cancelled does. [source]
- Side effect, unrelated to flags: a damage event whose damager is riding a hitbox of the victim and `canBeDamagedByRider()` is false is cancelled by BetterModel. [source]

`damageAnimation`:
- Plays the animation **named `damage`** (not `hurt`). `TrackerExtraAnimation.DAMAGE = TrackerAnimation.builder("damage")...modifier(_ -> AnimationModifier.DEFAULT_WITH_PLAY_ONCE)`. [jar: `TrackerExtraAnimation.DAMAGE` field exists; source for the name and modifier]
- Modifier: `PLAY_ONCE`, priority 0, `start`=1, `end`=0. The `TrackerAnimation` priority field (0) is only used for sorting; `TrackerAnimation.play` passes just the modifier, so the animation priority is 0. [source: `tracker/TrackerAnimation.play`]
- If the model has no animation called `damage`, `animate` returns false and nothing happens (no error). [source]
- **`damageAnimation(false)` does NOT stop the `damage` animation.** The `EntityManager` damage handler calls `animate(TrackerExtraAnimation.DAMAGE)` without reading the flag. The only place the flag is read is `TrackerBuiltInAnimation.WALK`, where `speed(tracker.modifier.damageAnimation() ? property.walkSpeed : null)` decides whether the walk animation's speed follows the entity's movement speed. [source: `tracker/TrackerBuiltInAnimation.java`; jar: `TrackerBuiltInAnimation` bytecode calls `TrackerModifier.damageAnimation()`; a scan of every class in the jar finds the string `damageAnimation` only in `TrackerBuiltInAnimation`, `TrackerModifier` and `TrackerModifier$Builder`.] So the flag is misnamed for our purposes. To avoid the built-in reaction: do not author an animation called `damage` in the model (then `animate` returns false and nothing plays), or call `stopAnimation("damage")` after it. Setting it to false also removes walk-speed scaling, which is probably unwanted.
- The built-in damage animation, being priority 0 and newest-first, **interrupts any priority-0 attack on every bone** (if it has `override` false) or on its own bones (if flagged `override`). An attack played with `priority(1)` or higher would delay it until the attack ends instead.

`damageTint`:
- `EntityTracker.damageTint()` [jar, source]: returns at once if `modifier().damageTint()` is false. Otherwise, if the counter `damageTint` (an `AtomicLong`, initial -1) is below 0, it sets it to 10 and queues `update(TrackerUpdateAction.tint(damageTintValue()))` on the tracker's next tick.
- Colour: `damageTintValue`, default `0xFF8080` (light red), settable with `EntityTracker.damageTintValue(int rgb)`, readable with `damageTintValue()`. [jar, source]
- Duration: a tick handler registered in the `EntityTracker` constructor does `if (damageTint.getAndDecrement() == 0) update(TrackerUpdateAction.previousTint())` every tracker tick (50 ms). From 10 that is about 10 to 11 ticks, roughly 0.5 s. [source]
- Retrigger: while the counter is 0 or above, further hits do not restart or extend it; a hit during the 0.5 s window is ignored. The counter goes back below 0 after it has run down. [source]
- Tint is applied to all bones (`BonePredicate.TRUE`). How: `RenderedBone.tint` swaps the display item for one whose `CUSTOM_MODEL_DATA` **colors are multiplied by the tint rgb** (`NMSImpl.tint`, v26_R1; rgb 0xFFFFFF leaves colours alone). It needs the model's items to have tintable colours in custom model data. Whether the pack BetterModel generates has them for our model is [unproven]. Test: damage a modelled mob and screenshot within 0.3 s.
- Turn it off: `TrackerModifier.builder().damageTint(false)` at creation. The flag is also in the saved tracker data, so it persists. `EntityTracker.cancelDamageTint()` only sets the counter to -1: it stops the scheduled reset but **does not restore the colour** [source]. If you cancel, send `update(tint(0xFFFFFF))` yourself.
- Trigger manually: `entityTracker.damageTint()` (public). It does nothing when the modifier flag is false. For a tint that works regardless of the flag, use `update(TrackerUpdateAction.tint(rgb))`, see section 4. [jar]

### 4. TrackerUpdateAction

`sealed interface TrackerUpdateAction extends BiPredicate<RenderedBone, BonePredicate>`. All static factories [jar]:

| Factory | Effect on each matched bone's display |
|---|---|
| `brightness(int block, int sky)` | `display.brightness(block, sky)` |
| `glow(boolean)` | glowing outline flag |
| `glowColor(int rgb)` | glow outline colour |
| `viewRange(float)` | display view range |
| `tint(int rgb)` | item tint, multiplies custom-model-data colours (see section 3). Skipped if the bone is already that tint. |
| `previousTint()` | restores the **previous** tint (one step of history, see below) |
| `enchant(boolean)` | enchant glint on the item |
| `togglePart(boolean)` | show or hide the part (`display.invisible(!value)`) |
| `itemStack(TransformedItemStack)` | set the displayed item |
| `itemMapping()` | apply the item mapping |
| `billboard(PlatformBillboard)` | billboard mode |
| `moveDuration(int)` | interpolation (move) duration in ticks |
| `composite(TrackerUpdateAction...)` | several at once (also `a.then(b)`) |
| `perBone(Function<RenderedBone, TrackerUpdateAction>)` | a different action per bone |
| `none()` | no-op |

Applied with `Tracker.update(action)` (all bones), `update(action, Predicate<RenderedBone>)` or `update(action, BonePredicate)`. `update` calls `forceUpdate(true)` when a bone matched. [jar, source] Each is a plain display change sent to viewers; none is saved in `TrackerData`.

Tint for N ticks, then reset:
- There is **no duration argument**. A timed tint needs a second call from you after N ticks.
- What resets it: `previousTint()` restores `previousTint`, a single field that holds whatever the tint was just before the last change (initial 0xFFFFFF) [source: `RenderedBone.tint`]. It is not "the original colour". Sequence `tint(red)` then `tint(blue)` then `previousTint()` gives red, not white. Calling `previousTint()` twice flips between the last two values.
- Safe pattern: set `tint(rgb)`, then after N ticks call `tint(0xFFFFFF)` explicitly. `0xFFFFFF` restores the base colours. Use this instead of `previousTint()` when your effect may overlap the built-in damage tint.
- The built-in damage tint uses the same mechanism and the same two fields on the bone. Overlaps with your own tint are therefore a race: if your flash and the built-in one both run, the last `previousTint()` or `tint()` wins. Either turn off `damageTint` in the modifier and own the flash, or do not tint yourself.
- Where to run the N-tick delay: Bukkit scheduler (main thread) is fine; `update` is safe from any thread (section 5). A tracker `tick` handler counting ticks also works but runs on the BetterModel worker.

### 5. Threads

- `animate`, `stopAnimation`, `replace`, `update`, `damageTint`: callable from the main thread, which is what the damage listener does. `animate` and `stopAnimation` mutate the per-bone state under `synchronized (animators)`; the state handler fields are volatile, and per-bone tint changes go through `itemLock`. [source] No documented thread contract. Calling from the main thread, as the project already does, is safe.
- `Tracker.animate`/`stopAnimation`/`replace` run `animationTick()` immediately on the calling thread when the tracker is scheduled [source]. That is why an `animate` call can immediately change the model without waiting for the next worker tick.
- The tracker tick (tint reset countdown, animation advance, `removeTask` of finished animations) runs on a `BetterModel-Worker-N` thread (see `BetterModel 3.8.0 Plugin API.md`, section 10). `removeTask` can run there, so do not touch the Bukkit world in it; hop to the main thread. [source]
- The damage tint's first `update(tint(...))` is queued with `tracker.task(...)`, which runs on the worker thread at the next tracker tick. [source]

### Decisions this answers

- **Can a `hurt` reaction play over an attack, or only when idle?** Plain `animate("hurt")` at priority 0 plays immediately and replaces any priority-0 animation (idle, walk, attack) on every bone it has a track on. If the attack was PLAY_ONCE it is dropped and not resumed. To keep the attack running, play the attack at a higher priority (hurt then waits and plays after, so a late hurt). To play hurt on a few bones while the attack continues on the rest, author the hurt animation with keys only on those bones and play it with `override(true)`. [source; visual result [unproven]]
- **Built-in damage tint or our own flash?** The built-in one is a fixed 0xFF8080 for about 0.5 s that cannot be shortened, is ignored on repeat hits during the window, and resets via `previousTint`. It needs `damageTint(true)` and tintable colours in the model items. For a custom length or colour: `damageTint(false)` and call `update(tint(rgb))` then `update(tint(0xFFFFFF))` after N ticks on your own schedule. Or set `damageTintValue(rgb)` to just change the colour. [source]
- **How a stagger interrupts an attack:** the simplest working version is `animate("stagger", AnimationModifier.builder().type(PLAY_ONCE).priority(10).build())` (newest or higher priority wins on all bones), plus your own state flag for the attack ending. If the attack's `removeTask` ends your attack logic, remember it fires after the stagger ends (section 1). To end the attack at once, call `stopAnimation("attack")` (no `removeTask` is run) and clean up yourself. [source]

## Sources
- BetterModel GitHub tag 3.8.0, raw files at https://raw.githubusercontent.com/toxicity188/BetterModel/3.8.0/ : `api/src/main/java/kr/toxicity/model/api/animation/{AnimationStateHandler, AnimationModifier, AnimationIterator, AnimationOverrideState}.java`, `.../util/collection/PriorityMap.java`, `.../tracker/{Tracker, EntityTracker, TrackerBuiltInAnimation, TrackerAnimation, TrackerExtraAnimation, TrackerModifier, TrackerUpdateAction}.java`, `.../bone/RenderedBone.java`, `.../data/blueprint/BlueprintAnimation.java`, `.../data/raw/ModelAnimation.java`, `.../data/renderer/RenderPipeline.java`, `core/bukkit-core/src/main/kotlin/kr/toxicity/model/bukkit/manager/EntityManager.kt`, `nms/v26_R1/src/main/kotlin/kr/toxicity/model/bukkit/nms/v26_R1/NMSImpl.kt` (`tint`).
- bettermodel-3.8.0-paper.jar (javap -p, -c): `animation.AnimationModifier`, `AnimationModifier$Builder`, `AnimationOverrideState`, `tracker.EntityTracker` (`damageTint`, `damageTintValue`, `cancelDamageTint`, `damageTint` counter initial value and the 10 in the bytecode), `tracker.TrackerExtraAnimation`, `tracker.TrackerUpdateAction` (all static factories).
- Existing notes: `modules/mobs/research/BetterModel 3.8.0 Plugin API.md`, `modules/mobs/knowledge/bettermodel-plugin-api-26-3.md`.
- Third-party doc mirror, not relied on (disagrees with code): https://www.mintlify.com/toxicity188/BetterModel/concepts/animations

## Not confirmed
- That `damageAnimation(false)` leaves the `damage` animation playing (read from source and bytecode, not run). Test: a model with a `damage` animation, a tracker with `damageAnimation(false)`, damage the mob, and look.
- On-screen result of a hurt animation with `override(true)` over a running attack on different bones, and of a priority-ordered hurt after a longer attack. Test: bot or `/ie` command that plays attack, then calls `animate` with each modifier 5 ticks in, with screenshots.
- That the pack BetterModel generates for our model has colour-tintable custom-model-data items, so `tint(...)` and the built-in damage tint show. Test: `update(tint(0xFF0000))` on a spawned model, screenshot.
- The exact tick when the tint resets (10 or 11 ticks, order of tick handlers and queued tasks). Test: take screenshots at known times, or watch the log of a handler.
- Whether a `HitBox` entity being damaged (the player attacks the hitbox, not the mob) reaches the model's `damage` trigger. The handler uses `entity.uniqueId` for the tracker lookup (the hitbox's own UUID) and the victim UUID only for the rider check. Test: hit a modelled mob from a real client and see if the tint and `damage` animation run.
