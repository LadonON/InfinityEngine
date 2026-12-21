# BetterModel 3.8.0 Plugin API

Researched 2026-12-15 for Paper 26.3, pack format 97.

Basis: `javap -p` (and `javap -v` for the class version) on `server/plugins/bettermodel-3.8.0-paper.jar`, GitHub source at tag `3.8.0` (commit af59125f), the GitHub wiki page `API-example`, and Maven Central metadata. Nothing was run. Tags: [jar] = signature confirmed with javap; [source] = read in 3.8.0 source only; [wiki] = documented; [unproven] = needs an in-game test. Source paths are under `api/src/main/java/kr/toxicity/model/api/` unless noted. Model loading and bone tags are in `BetterModel 3.8.0 Model Loading.md`.

## Answer

### 1. Maven coordinates
- [Maven Central] `io.github.toxicity188:bettermodel-bukkit-api:3.8.0` exists. `maven-metadata.xml` lists 3.7.0, 3.7.1 and 3.8.0, with latest = release = 3.8.0. The jar URL returns HTTP 200 (`https://repo1.maven.org/maven2/io/github/toxicity188/bettermodel-bukkit-api/3.8.0/bettermodel-bukkit-api-3.8.0.jar`). Same for `bettermodel-api:3.8.0`.
- Repository: `mavenCentral()` only. The README and wiki list the redlance and nucleoid repos only for the Fabric artifact. Snapshots live on GitHub Packages, which needs a token, so ignore them.
- Use `compileOnly("io.github.toxicity188:bettermodel-bukkit-api:3.8.0")`. Its POM lists `bettermodel-api:3.8.0` at compile scope, so the core API (`BetterModel`, trackers) comes in transitively. The other compile-scope dependencies are semver4j 6.1.0, dynamicuv 1.4.2, java-mesh 0.0.2, caffeine 3.3.1 and kotlin-stdlib 2.4.21. With `compileOnly` none of them reach your jar, and the plugin provides them at runtime.
- The API jar is class version 69 (Java 25) [jar: `BetterModel` `javap -v`]. Your plugin needs Java 25, which matches the project.
- Runtime: `paper-plugin.yml` in the jar has `name: BetterModel`, `main: kr.toxicity.model.paper.BetterModelPaper`, `folia-supported: true`. Declare a hard dependency on `BetterModel` in your plugin so the registry exists when you call it.
- The wiki also lists `bettermodel-api` alone as the artifact for the core API. For a Paper plugin, `bettermodel-bukkit-api` is the one the README says to use.

### 2. Entry point and listing
- All static, class `kr.toxicity.model.api.BetterModel` [jar]:
  - `Optional<ModelRenderer> model(String)` and `ModelRenderer modelOrNull(String)`
  - `Optional<ModelRenderer> limb(String)` and `limbOrNull(String)` (player-limb models, which are not saved)
  - `Collection<ModelRenderer> models()`, `Set<String> modelKeys()`, `limbs()`, `limbKeys()`
  - `Optional<EntityTrackerRegistry> registry(UUID | PlatformEntity | BaseEntity)` and the `registryOrNull(...)` variants
  - `BetterModelPlatform platform()`, `NMS nms()`, `BetterModelEventBus eventBus()`, `BetterModelConfig config()`
- `kr.toxicity.model.api.bukkit.BetterModelBukkit.platform()` [jar] returns the Bukkit platform (scheduler, adapter, event bus).
- Model key: the file name, sanitised and lowercased (see the Model Loading doc, section 12).
- Animations: `ModelRenderer.animations()` returns `Map<String, BlueprintAnimation>`, and `ModelRenderer.animation(String)` returns `Optional<BlueprintAnimation>` [jar].
  - `BlueprintAnimation` is a record with `String name()`, `AnimationIterator.Type loop()`, `float length()` and `boolean override()` [jar].
  - `length` is in seconds [source: javadoc "length of the animation in seconds"].
  - The wiki example is `BetterModel.limb("steve").flatMap(r -> r.animation("roll")).map(BlueprintAnimation::length)`.
  - Animation names are case-sensitive.

### 3. Creating trackers
- Wrap a Bukkit object first. All static in `kr.toxicity.model.api.bukkit.platform.BukkitAdapter` [jar]:
  - `PlatformEntity adapt(org.bukkit.entity.Entity)`
  - `PlatformLivingEntity adapt(LivingEntity)`
  - `PlatformPlayer adapt(Player)`
  - `PlatformLocation adapt(org.bukkit.Location)`
- Entity tracker, on `ModelRenderer` [jar]. Each overload exists for `PlatformEntity` and for `BaseEntity`:
  - `EntityTracker create(PlatformEntity)`
  - `EntityTracker create(PlatformEntity, TrackerModifier)`
  - `EntityTracker create(PlatformEntity, TrackerModifier, Consumer<EntityTracker> preUpdate)`
  - `EntityTracker getOrCreate(PlatformEntity[, TrackerModifier[, Consumer<EntityTracker>]])`
  - `getOrCreate` returns the existing tracker for that model on that entity, if there is one [source: `EntityTrackerRegistry.getOrCreate(key, ...)`].
  - `create` always builds a new one and closes any previous tracker with the same model key [source: `putTracker`].
- Dummy tracker (no entity) [jar]:
  - `DummyTracker create(PlatformLocation)`
  - `DummyTracker create(PlatformLocation, TrackerModifier)`
  - `DummyTracker create(PlatformLocation, TrackerModifier, Consumer<DummyTracker>)`
  - There are also `ModelProfile` / `ModelProfile.Uncompleted` overloads, for skins on player-limb models.
  - `DummyTracker.location(PlatformLocation)` teleports it, and `DummyTracker.spawn(PlatformPlayer)` is public [jar].
  - A dummy has no entity, no registry and no PDC entry, so it is never persisted [source: `DummyTracker`, and `RenderSource` only routes entity sources through `EntityTrackerRegistry`]. Dummies vanish on restart and chunk unload logic does not apply to them.
- `TrackerModifier` is a record with exactly three booleans [jar]. `DEFAULT` is true, true, true [source].
  - `sightTrace`: when true, adds a view filter `EntityUtil.canSee(player.eyeLocation(), location())` (line-of-sight check) [source: `Tracker` constructor].
  - `damageAnimation`.
  - `damageTint`.
  - Build with `TrackerModifier.builder()` (starts from DEFAULT), then `.sightTrace(false).build()`.
  - There is no viewer-range, brightness or scale field in the modifier. Viewer range is a per-bone display property (see section 9). Scale is on the tracker (below).
- Scale [jar]: `Tracker.scaler(ModelScaler)` and `ModelScaler scaler()`.
  - `ModelScaler.value(float)` is a constant scale. `ModelScaler.entity()` is the default for entity trackers and follows the entity's scale attribute. `ModelScaler.defaultScaler()` is constant 1. `ModelScaler.composite(...)` and `multiply(float)` also exist.
  - Dummy trackers read `scaler().scale(this)`. Their default scaler is `ModelScaler.entity()` (field initialiser in `Tracker`), so set `ModelScaler.value(x)` explicitly on dummies. What `entity()` returns for a dummy is [unproven].
  - For entity trackers set it in the 3-arg `create` pre-update consumer (see section 5 for why).
- Viewer visibility for a dummy [unproven]:
  - Nothing in the `Tracker`, `DummyTracker` or `RenderPipeline.spawn` source I read finds nearby players for a dummy.
  - The wiki example creates one with no `spawn` call, and the test plugin's `RollTester` also only calls `animate` and `close`.
  - Test: create a dummy beside a bot or player and see whether it appears. If not, call `dummy.spawn(PlatformPlayer)` per viewer.
  - `RenderPipeline.spawn` returns false unless the player is registered in BetterModel's `PlayerManager` [source].

### 4. Closing and removal
- `Tracker.close()` is `close(TrackerCloseReason.REMOVE)`. It runs the close handlers, cancels the tick task and calls `pipeline.despawn()` [source: `Tracker.close(reason)`]. The wiki says it removes all display entities and hitboxes and stops scheduled tasks [wiki].
- Reasons are `REMOVE` (not saved), `PLUGIN_DISABLE` (saved) and `DESPAWN` (saved) [jar, source].
- `EntityTrackerRegistry` [jar]:
  - `remove(String modelKey)` closes the tracker and saves.
  - `close()` closes every tracker, then clears the PDC if the reason is not a save-reason.
  - `close(TrackerCloseReason)`.
  - `trackers()`, `tracker(String)`, `first()`.
- When the last tracker on an entity closes with `REMOVE`, the registry closes and calls `entity.modelData(null)`, which removes the PDC key [source].
- Stale PDC trap [source]: `tracker.close()` on one of several trackers does not save. `save()` also skips writing when the serialized array is empty. So the PDC can briefly keep a removed tracker's entry until the next save. Prefer `registry.remove(modelKey)`, which saves.
- Lifecycle events [source: `core/bukkit-core/.../manager/EntityManager.kt`]:
  - `EntityRemoveFromWorldEvent` (Paper) calls `registry.despawn()`. This removes the display packets for viewers but does not close trackers or touch the PDC.
  - `EntityAddToWorldEvent` calls `BetterModel.registryOrNull(entity.wrap())?.refresh()`.
  - `EntitiesUnloadEvent` (chunk unload) calls `registry.despawn()` for each entity.
  - `PlayerQuitEvent` closes the player's registry.
  - `EntityDeathEvent` plays `TrackerExtraAnimation.DEATH` on every tracker.
  - A plugin disable runs `EntityManager.end()`, which saves and closes every registry with `PLUGIN_DISABLE`.
- Whether display packets for a dead or unloaded entity are fully cleaned up, and whether the registry map entry is ever released after a mob dies, is [unproven]. Check it with the memory gate.

### 5. Persistence (PDC)
- Key: `NamespacedKey.fromString("bettermodel_tracker")`, i.e. `minecraft:bettermodel_tracker`, type `STRING` [source: `api/bukkit-api/.../bukkit/entity/BaseBukkitEntity.java`, constant `TRACKING_ID`]. Read it with `PersistentDataType.STRING`. The value is JSON, either an array of `TrackerData` objects or a single string or object.
- Each `TrackerData` carries these fields [source: `tracker/TrackerData.java`]:
  - `id` is the model name.
  - `scaler`, `rotator`, `modifier` (`sight-trace`, `damage-animation`, `damage-tint`), `body-rotator`.
  - `hide-option`, `mark-for-spawn`.
  - Animation state is not saved.
- Only trackers whose renderer type is `GENERAL` are saved. Player-limb trackers (`PLAYER`) are not [source: `ModelRenderer.Type`].
- Save timing [source]: `registry.save()` runs after a tracker is created via `create`, on `registry.remove`, on `load`, and at plugin disable. If it is off the tick thread it is queued with `entity.platform().task(...)`. Changing `tracker.scaler(...)` or `hideOption(...)` after creation is NOT saved until another save happens. Set scaler, rotator and hideOption in the `Consumer<EntityTracker>` argument of `create`/`getOrCreate`, which runs inside the `EntityTracker` constructor before `registry.create` saves.
- Restore path [source]:
  - `EntityAddToWorldEvent` calls `BetterModel.registryOrNull(BaseEntity)`.
  - That calls `EntityTrackerRegistry.registry(entity)`, which creates the registry when `entity.hasModelData()`.
  - `create` then runs `initialLoad()`, which calls `load()`.
  - `load()` deserializes the PDC and calls `BetterModel.model(id).create(entity, modifier, parsed::applyAs)` for each entry.
  - So restore after restart or chunk load is automatic and needs no plugin code, as long as the model with that id exists. A missing model id is silently skipped.
  - `registry.reload()` (also run on `/bettermodel reload` via `EntityManager.reload`) closes and recreates each tracker from `TrackerData`.
- One model per entity: the registry key is the model name. Calling `create` again with the same model closes the old tracker and replaces it. `getOrCreate` returns the existing one. Different models can coexist on one entity, so a second, different model is not blocked.
- To prevent or detect duplicates, in order of preference:
  1. `BetterModel.registryOrNull(PlatformEntity)` / `registry(uuid)`, then `.trackers()` or `.tracker("modelName")`. Note that `registry(BaseEntity)` also loads from PDC.
  2. Read the PDC key above.
  3. Use `getOrCreate` rather than `create`.
  4. To "swap" a model, `registry.remove(oldKey)` before creating the new one (see section 8).
- There is no per-entity opt-out of persistence for `GENERAL` models. Closing with `REMOVE` clears the key, and spawning a model on an entity always writes it. If your plugin does not want BetterModel's persistence, close with `REMOVE` on your own despawn path, or accept it and rely on the automatic restore.

### 6. Playing and stopping animations
- Play, on `Tracker` [jar]:
  - `boolean animate(String name)`
  - `boolean animate(String name, AnimationModifier)`
  - `boolean animate(String name, AnimationModifier, Runnable removeTask)`
  - A `BlueprintAnimation` overload also exists.
  - They return false if the animation name is unknown.
  - `removeTask` runs when the animation is removed, i.e. when it finishes or is stopped. For the `HOLD_ON_LAST` and `LOOP` types, whether it ever fires on natural completion is not read. Do not count on it. [unproven]
- Loop override: `AnimationModifier.builder().type(AnimationIterator.Type.X).build()`. The enum is `PLAY_ONCE`, `LOOP`, `HOLD_ON_LAST` [jar]. A null type means the animation's own `loop()` is used [source: `type(defaultType)`]. `AnimationModifier.DEFAULT` and `DEFAULT_WITH_PLAY_ONCE` are constants.
- Stop: `Tracker.stopAnimation(String name)` returns boolean [jar]. A bone-filtered variant and one with a `PlatformPlayer` also exist. `Tracker.replace(String target, String animation, AnimationModifier)` swaps a running one.
- `AnimationModifier` (record) builder methods [jar]:
  - `predicate(BooleanSupplier)`, `start(int)`, `end(int)`, `priority(int)`, `type(...)`.
  - `speed(float)` and `speed(FloatSupplier)`, `override(Boolean)`, `player(PlatformPlayer)`.
  - `start` and `end` are documented as "start lerp" and "end lerp", i.e. blend ticks. They are NOT a start-time offset. In `AnimationStateHandler.TreeIterator`, `time = start / 20` is the interval before the first keyframe and `time = end / 20` the interval after the last [source].
- Built-in auto-animations (`idle`, `walk`, `spawn`, ...) start on the first spawn, as listed in the Model Loading doc, section 8. `TrackerExtraAnimation.DEATH`, `DAMAGE` and `JUMP` are `TrackerAnimation`s, used via `tracker.animate(TrackerAnimation)`. They are played by the plugin's own listeners for damage, death and jump events.
- Threading of callbacks [source]:
  - `Tracker.animate` applies the animation and, if the tracker is scheduled, calls `animationTick()` immediately on the caller's thread.
  - Normally `animationTick` runs in the tracker task on a `BetterModel-Worker-N` thread (see section 10), and `removeTask` is run from `AnimationStateHandler` inside that tick.
  - So `removeTask` can run on a BetterModel worker thread or on the calling thread. It is not guaranteed to be the main thread. Hop to the main thread before touching Bukkit.
  - Script "sync" animation scripts run via `location().task(...)` (the region scheduler) [source].

### 7. Freezing at an exact time (pose)
- No seek API: `AnimationModifier` has no start-time offset (its `start` is blend-in ticks), and `TreeIterator.next()` starts at the animation's first keyframe. I found no `setTime` anywhere in `Tracker` or `RenderedBone` [jar `javap`, source].
- `boolean Tracker.pause(boolean)` exists [jar]. It sets `tickPause`, and `animationTick()` returns immediately while paused, so animations stop advancing [source]. It returns true if the state changed. Other tick handlers (rotation, location) still run.
- Speed 0: `AnimationModifier.speed(0f)` is allowed. In the code I read it is applied as `time = nxt.time() / speedValue()`, a division by zero, so 0 is not a safe "freeze". Behaviour is not read. [unproven] Do not use it. A tiny positive speed would only slow it.
- Closest mechanisms, best first:
  1. Author a dedicated one-keyframe pose animation in Blockbench (a keyframe at t=0, length 0.05 s or one tick) and play it with `type(HOLD_ON_LAST)`. The model holds the final frame with no pause. Pick the pose by animation name.
  2. `animate(name, modifier)`, wait N ticks (50 ms each), then `pause(true)`. This is racy because the tracker loop ticks on its own thread. Also, pausing stops every running animation on that tracker, not only the one you want.
  3. Use `Tracker.update(TrackerUpdateAction...)` to drive the display directly. This is not a pose system.
- Whether a `HOLD_ON_LAST` animation of a 1-tick pose renders and holds correctly under a 20 Hz tracker is [unproven].

### 8. Swapping the model and item remapping
- No swap API exists. `Tracker.renderer()` is read-only, and the pipeline is fixed at construction [jar].
- To swap on a live entity without respawning the vanilla entity:
  1. Remove the old tracker. `registry.remove("oldModel")` closes and saves, and `Tracker.close()` closes without saving. If it is the last tracker, the PDC key is cleared.
  2. Create the new one with `newModel.create(entity, modifier, preUpdate)`. The base entity (the Husk) is not touched, only the display packets and displays are rebuilt, so viewers see a respawn of the model displays.
  3. Create the new tracker first if you want the PDC to stay populated, since `create` saves. Then close the old one by key. The two coexist briefly, and each model name is its own key, so this is allowed.
- Item remapping per bone:
  - `TrackerUpdateAction.itemStack(TransformedItemStack)` [jar] and `TrackerUpdateAction.itemMapping()` [jar] set the displayed item.
  - Apply them per bone with `tracker.update(action, BonePredicate.name("bone"))`.
  - The `BonePredicate` factories are `name(String)`, `tag(BoneTag...)`, `derivedFrom(Class)`, `from(Predicate)`, plus the constants `TRUE` and `FALSE` [jar]. `name`, `tag` and `derivedFrom` return a `BonePredicate.Builder`. Call `.build()` or a similar finaliser on the builder, but I did not read the Builder's terminal method. [unproven]
  - Another overload takes `Predicate<RenderedBone>`, which avoids the builder.
  - Remapping is a runtime item swap on display packets. It is not the same as changing the model.

### 9. Brightness, view range and glow
- Per-display actions, all via `Tracker.update(action[, predicate])` [jar]:
  - `TrackerUpdateAction.brightness(int block, int sky)` is applied to each bone's display with `display.brightness(block, sky)` [source: record `Brightness`]. Use `brightness(15, 15)` for full brightness.
  - `TrackerUpdateAction.glow(boolean)`, `glowColor(int rgb)`, `viewRange(float)`.
  - `tint(int)`, `previousTint()`, `enchant(boolean)`, `billboard(PlatformBillboard)`, `moveDuration(int)`, `togglePart(boolean)`.
  - `composite(...)`, `perBone(Function<RenderedBone, TrackerUpdateAction>)`.
- `update(action)` uses `BonePredicate.TRUE` (all bones). `update(action, Predicate<RenderedBone>)` and `update(action, BonePredicate)` target bones. `update` sets `forceUpdate(true)` when it matched [source].
- So per-bone glow is `tracker.update(TrackerUpdateAction.glow(true), bone -> bone.name().name().equals("x"))`. `RenderedBone.name()` is a `BoneName`. The tag-stripped `BoneName.name()` was used by `BonePredicate.name` according to the Model Loading doc. The bone is matched by tag-stripped name there, so be careful with the lambda.
- The `bone-name glow tag` and `_e` texture suffix are baked into the generated pack, as described in the Model Loading doc. The runtime glow here is the display "glowing" outline flag, not the same thing as fullbright.
- Brightness and viewRange are not part of `TrackerData`, so they are not saved. Re-apply on restore, for example with a `CreateEntityTrackerEvent` listener.
- Brightness persistence across `tracker.refresh()` is [unproven].

### 10. Threading
- The tracker loop is a shared `ScheduledExecutorService` with `availableProcessors * 2` daemon threads named `BetterModel-Worker-N`. Each tracker schedules `scheduleAtFixedRate(..., 50, 50, MILLISECONDS)` [source: `Tracker.java`, `TRACKER_TICK_INTERVAL = 50`]. It is not the Bukkit main thread.
- The scheduler self-cancels when `playerCount() == 0` and the tracker is not `forRemoval`. It restarts on the next spawn. A paused tracker keeps its task.
- Tick handlers (`frame`, `tick`, `schedule`, `perPlayerTick`) run on that worker thread. `Tracker.task(Runnable)` queues a runnable onto the next tracker tick, also on that worker thread [source]. It is not a main-thread hop.
- Region/main-thread hop, from the Bukkit platform: `BetterModelBukkit.platform().scheduler()` returns `BukkitModelScheduler`, and `entity.platform().task(runnable)` runs on the entity's region [source]. `BukkitAdapter.isTickThread()` and `isRegionSafe()` exist [jar].
- Which calls need the main thread [source plus inference, [unproven] for the exact guarantees]:
  - `ModelRenderer.create/getOrCreate` for an entity: should be called on the main thread (or the entity's region thread on Folia). The `EntityTracker` constructor reads the entity's location and queues hitbox creation through `entity.platform().task`, and `EntityTrackerRegistry.create` writes PDC through `runSync`, which hops to the entity's thread when off-thread. Creating off-thread is therefore tolerated for the PDC write, but reading entity state is not guaranteed safe.
  - Anything that touches the Bukkit entity itself (equipment, attributes, PDC reads) must be on the main thread, as usual.
  - Calls that are designed for any thread: `Tracker.animate`, `stopAnimation`, `update`, `pause`, `close`, `registry` lookups. The registry uses `ConcurrentHashMap`, `AtomicBoolean` and a read-write lock [source]. The method docs do not state a thread contract, and I did not find one.
  - `DummyTracker.location(...)` is synchronized and sends packets through the pipeline.
- The safe pattern: call BetterModel from the main thread, and treat every callback (`removeTask`, `handleCloseEvent`, tick handlers) as running on a BetterModel worker or any thread, hopping back via the Bukkit scheduler before touching the world.

### 11. Is the vanilla entity hidden automatically?
- Yes, per viewer, through packets. `EntityTracker.hideOption` defaults to `EntityHideOption.DEFAULT` = equipment, fire, visibility and glowing all true [jar `EntityHideOption`, source].
  - `EntityTrackerRegistry.PlayerChannelCache.spawn()/hide()` composites the options of the spawned trackers and calls `BetterModel.nms().hide(channelHandler, registry, ...)` [source].
  - The effect, per `EntityHideOption`'s fields, is that the viewer's client gets entity metadata and equipment packets that hide the real mob's visibility, equipment, fire and glow.
  - I did not read `NMS.hide` in the v26 NMS package. So that it sets the invisible flag specifically is inferred from the field name. [unproven]
- The server-side entity is not made invisible. Only what viewers receive is changed [source]. Server-side effects (hit sounds, AI, pathfinding, collisions) are unchanged.
- To keep the vanilla body visible, set `hideOption(EntityHideOption.FALSE)`, or a custom one via `EntityHideOption.builder()`, in the pre-update consumer. Both are saved in `TrackerData`.
- Hitboxes are created automatically for bones named `hitbox`, `b_*`, `ob_*`, bounding-box elements and seats (Model Loading doc, section 1).
- A tracker whose hitbox bone interacts through an `Interaction` entity gets `HitBox` entities spawned server-side. That is part of the model, not the base entity.
- Potion effects: `GLOWING` and `INVISIBILITY` changes call `updateBaseEntity()` on trackers [source: `EntityManager.kt`].

## Sources
- Maven Central: https://repo1.maven.org/maven2/io/github/toxicity188/bettermodel-bukkit-api/maven-metadata.xml, `.../bettermodel-api/maven-metadata.xml`, `.../bettermodel-bukkit-api/3.8.0/bettermodel-bukkit-api-3.8.0.pom`, `.../bettermodel-api/3.8.0/bettermodel-api-3.8.0.pom`. HEAD on both 3.8.0 jars returned 200 (no download). `BetterModel/maven-metadata.xml` (different artifact) tops out at 1.11.0 and is not what you want.
- bettermodel-3.8.0-paper.jar (javap -p, `-v` for class version): `BetterModel`, `bukkit.BetterModelBukkit`, `bukkit.platform.BukkitAdapter`, `manager.ModelManager`, `data.renderer.ModelRenderer`, `tracker.{Tracker, EntityTracker, DummyTracker, EntityTrackerRegistry, TrackerModifier, TrackerModifier$Builder, EntityHideOption, TrackerCloseReason, ModelScaler, TrackerUpdateAction, TrackerExtraAnimation}`, `animation.{AnimationModifier, AnimationModifier$Builder, AnimationIterator$Type}`, `data.blueprint.BlueprintAnimation`, `entity.BaseEntity`, `util.function.BonePredicate`. `paper-plugin.yml` read from the jar.
- GitHub tag 3.8.0 (https://raw.githubusercontent.com/toxicity188/BetterModel/3.8.0/): `api/src/main/java/kr/toxicity/model/api/{tracker/Tracker, tracker/EntityTracker, tracker/DummyTracker, tracker/EntityTrackerRegistry, tracker/TrackerData, tracker/TrackerUpdateAction, tracker/TrackerModifier, tracker/ModelScaler, tracker/EntityHideOption, tracker/TrackerCloseReason, animation/AnimationModifier, animation/AnimationStateHandler, data/blueprint/BlueprintAnimation, data/renderer/ModelRenderer, data/renderer/RenderSource, data/renderer/RenderPipeline}.java`, `api/bukkit-api/src/main/java/kr/toxicity/model/api/bukkit/entity/BaseBukkitEntity.java`, `core/bukkit-core/src/main/kotlin/kr/toxicity/model/bukkit/manager/EntityManager.kt`, `test-plugin/src/main/java/kr/toxicity/model/test/RollTester.java`.
- Wiki: https://raw.githubusercontent.com/wiki/toxicity188/BetterModel/API-example.md (https://github.com/toxicity188/BetterModel/wiki/API-example).

## Not confirmed
- Whether a `DummyTracker` becomes visible to nearby players on its own or needs `spawn(PlatformPlayer)`. Test: create one next to a bot and look (screenshot).
- `NMS.hide` internals: that `visibility=true` sets the invisible flag on viewers' copy of the Husk. Test: spawn a Husk with a tracker and screenshot it from the client, with the model bone hidden.
- Speed 0 behaviour, and whether a 1-keyframe `HOLD_ON_LAST` pose animation holds at the right pose. Test: author a pose animation, play it, screenshot after 5 s.
- Whether `removeTask` fires for `HOLD_ON_LAST` and `LOOP` types on the worker thread. Test: log `Thread.currentThread().getName()` inside it.
- Thread-safety of creating a tracker from an async thread (not needed, since the plan is the main thread). Run `gate_thread_safety`.
- Stale PDC after closing one of several trackers, and release of the registry map entry after a mob dies. Test: kill a modelled Husk, restart, and check the PDC and `EntityTrackerRegistry.registries()` size (`gate_memory`).
- That runtime brightness set through `update(...)` survives `refresh()`, a viewer re-spawn and chunk reloads. Test: set brightness, leave and re-enter view range, screenshot in a dark room.
- The exact terminal method of `BonePredicate.Builder`. Check with `javap -p -cp <jar> 'kr.toxicity.model.api.util.function.BonePredicate$Builder'`.
- The exact fate of the base entity's vanilla hitbox, collisions and sounds when hidden (server-side unchanged per source, not run).
