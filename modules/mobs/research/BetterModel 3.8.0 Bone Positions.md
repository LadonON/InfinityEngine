# BetterModel 3.8.0 Bone Positions

Researched 2026-12-18 for Paper 26.3, pack format 97.

Basis: `javap -p` on `server/plugins/bettermodel-3.8.0-paper.jar` (javap is at `C:/Program Files/Java/jdk-25.0.5.1/bin/javap`, not on PATH) and GitHub source at tag `3.8.0` (`api/src/main/java/kr/toxicity/model/api/...`). Nothing was run. Tags: [jar] = signature confirmed with javap; [source] = read in 3.8.0 source only; [unproven] = needs an in-game test. Builds on `BetterModel 3.8.0 Plugin API.md` and `BetterModel 3.8.0 Model Loading.md`.

## Answer

### 1. Finding a bone by name
- On `Tracker` [jar]: `RenderedBone bone(String)`, `bone(BoneName)`, `bone(Predicate<RenderedBone>)` and `Collection<RenderedBone> bones()`. The single-bone methods return null when nothing matches.
- `bone(String)` is `bone(BonePredicate.name(name))` [source]. `BonePredicate.name` is `b -> b.name().name().equalsIgnoreCase(name)` [source]. So the string form matches the tag-stripped name, ignoring case. It is a stream scan (`pipeline.stream().filter(...).findFirst()`), so cache the `RenderedBone` instead of looking up each tick.
- `bone(BoneName)` is an exact map lookup `byIdMap.get(name)` [source]. `BoneName.equals` and `hashCode` use `rawName` only [source], so `BoneName.of("raw_name_with_tags")` must be the full raw name including tags. Use the `String` overload for tag-stripped names.
- `BoneName` is a record of `tags`, `name` (tag-stripped) and `rawName` [source]. Read it with `bone.name().name()`.
- A stale reference is possible: a tracker `refresh()`/`reload()` or a model reload may create new `RenderedBone` objects [unproven]. Re-resolve after a reload or tracker recreation.

### 2. The position method
- `RenderedBone.worldPosition()` returns `org.joml.Vector3f` [jar]. The overloads are `worldPosition(BonePosition)`, `worldPosition(BoneMovement cache)` and `worldPosition(BonePosition, BoneMovement cache)` [jar].
- Javadoc: "the position relative to the tracker origin" [source]. Despite the name it is not an absolute world coordinate.
- Other methods [jar]: `hitBoxPosition()` and `hitBoxPosition(BoneMovement)` (the same calculation, but at the group's hitbox offset), `rootPosition()` (static model-space position of the root group, not animated), `worldRotation()` (Euler `Vector3f`), `rotation()` (the tracker's `ModelRotation`), `locator(BoneIKSolver)` (IK, not a position read).
- What the value includes [source, `RenderedBone$BoneStateHandler.worldPosition`]:
  1. The animated movement, linearly interpolated between the previous and current frame by `progress()`. `BoneMovement` holds the accumulated position, scale and rotation, already composed with the parent bones' transforms in `after(...)`. So it includes the current animation frame and all parent bones.
  2. The item offset and the `BonePosition.localOffset` (zero for the no-argument form), rotated by the bone's own rotation, then multiplied by the bone scale, plus `globalOffset` (zero).
  3. Plus `root.getGroup().getPosition()`, the model-space root position.
  4. Times the bone's `scale` supplier (the tracker scaler set by `tracker.scaler(...)`, throttled).
  5. Then `.rotateX(-pitch).rotateY(-yaw)` using the `ModelRotation` last stored by `rotate(...)`.
  So it includes the model's yaw (and pitch, if the rotator passes pitch) and the scale.
- Units: blocks [source, partly]. Model coordinates are converted with `toBlockScale()` when groups are built, and the result is combined with `itemStack.position()` and the scale as blocks. BetterModel's own shadow code adds it directly to a location: `shadow.syncPosition(location().add(wPos.x, wPos.y, wPos.z))` [source, `EntityTracker`]. That is strong evidence for blocks. I did not read the body of `toBlockScale` itself. [unproven] Check by logging a bone 1 block high.
- Rotation sign and axes: not independently verified. BetterModel already applies the inverse of the stored yaw and pitch. The rotation is applied inside the method, so no further yaw rotation is needed by the caller.

### 3. Formula for the world position
- BetterModel itself does this for its shadow [source, `EntityTracker`], and it is the intended use:
  `worldPos = tracker.location() + bone.worldPosition()` (x, y, z components added).
- No extra yaw rotation, no scaling and no /16 on your side. Pitch and yaw are already inside the vector, using `Tracker.rotation()` as it was at the last tracker tick.
- `tracker.location()` is `PlatformLocation` [jar]. For `EntityTracker` it is a cached `volatile` field copied from the entity's location. It updates in the tracker tick when the entity moved more than an epsilon [source: `updateLocation()`, called from `tick(_ -> updateLocation())`]. For `DummyTracker` it is the location set by `DummyTracker.location(...)`.
- The tracker origin is the entity's location, which for most entities is at the feet, so the y of a bone is relative to the feet [unproven for a given model].
- Convert to Bukkit with `BukkitAdapter` or by reading `x()/y()/z()`; I did not list the `PlatformLocation` accessor names with javap. Check them with `javap -p -cp <jar> kr.toxicity.model.api.platform.PlatformLocation`.

### 4. Thread safety and staleness
- Bone state is guarded: `BoneStateHandler` has a `DuplexLock` (a `ReentrantReadWriteLock`), `current` and `before` are copied under the write lock, and `worldPosition` reads them under the read lock [source]. `rotation` is `volatile` [jar]. `location` in `EntityTracker` is `volatile` [jar]. `tracker.bone(...)` reads the pipeline map. `scale` and the position-modifier fields are plain (non-volatile) fields [jar], but they change rarely.
- So reading `worldPosition` from the main thread does not tear and does not need a hop. No documented thread contract exists. [unproven under load; run `gate_thread_safety`]
- Pass your own `BoneMovement` as the `cache` argument, or allocate. Do not share a cache between threads. With the no-argument form a new `BoneMovement` and `Vector3f` are allocated per call, which is not a concern for a handful of bones.
- Staleness: the animation advances on a `BetterModel-Worker-N` thread every 50 ms of wall-clock time, not aligned to the server tick. `worldPosition` blends the frame before and the current one by `progress()`, which counts ticks, not time (corrected 2026-12-18; see modules/mobs/research/BetterModel 3.8.0 Bone Tracking in Fast Swings.md). Measured: the main thread reads one frame or the next depending on the run, and in a big rotation the blended position itself is wrong (Vaelen's bell 8 blocks under the floor in overhand_toll). Infinity Engine no longer uses it where a baked path exists (`mobtool sync`).
- The tracker task shuts down when no player is viewing the tracker (`playerCount() == 0` and not for-removal) [source: `Tracker.start()`]. With no viewers in range, animations and the location do not advance, so positions freeze. For sounds this is usually fine (nobody to hear them), but a sound triggered by a timer for a far player might use stale data. [source, unproven in game]
- The result is an animation-time position, not a server-tick-exact one. An "exact tick" sound is therefore tied to when you call it. The animation phase itself (for example, which frame has the foot down) is decided by the worker clock. If the sound must line up with a keyframe, trigger it from animation events or a script, not by watching the position. I did not research animation events or sound keyframes here.

### 5. Cost
- Per call: one read-lock acquire, a `BoneMovement` lerp (a few vector operations), a few joml operations and allocations (new `BoneMovement` plus returned vector for the no-argument form). It is cheap, in the order of microseconds per bone. No measurement was made. [unproven; gate_performance]
- Cost scales with the number of bones you read, not with the model size. Call `worldPosition(cache)` with a reused `BoneMovement` per bone to avoid allocation, but copy the result before the next call because the vector is backed by the cache (javadoc: "the position vector backed by cache") [source].
- Do not call `bones()` or `bone(String)` each tick. Cache the `RenderedBone` per tracker.

## Sources
- bettermodel-3.8.0-paper.jar (javap -p): `kr.toxicity.model.api.bone.RenderedBone`, `kr.toxicity.model.api.tracker.Tracker`, `kr.toxicity.model.api.tracker.EntityTracker`.
- GitHub tag 3.8.0, `https://raw.githubusercontent.com/toxicity188/BetterModel/3.8.0/api/src/main/java/kr/toxicity/model/api/`: `bone/RenderedBone.java` (worldPosition, `BoneStateHandler`, `rotate`), `bone/BonePosition.java`, `bone/BoneMovement.java`, `bone/BoneName.java`, `tracker/Tracker.java` (`bone`, `bones`, `start`, tick handlers), `tracker/EntityTracker.java` (shadow code, `updateLocation`), `tracker/ModelRotation.java`, `tracker/ModelRotator.java`, `util/function/BonePredicate.java`, `data/renderer/RenderPipeline.java` (`boneOf`), `util/lock/DuplexLock.java`.

## Not confirmed
- Whether the unit is blocks and whether the origin is the feet: log `tracker.location()` and a bone's `worldPosition()` for a model with a known bone height, then compare with a particle spawned at the sum (or a screenshot).
- The yaw sign/axis convention: spawn the model, rotate the entity, and check that `location + worldPosition` of an asymmetric bone (a staff head) follows the visible bone. A particle at the computed point makes this easy.
- Behaviour after tracker refresh/reload: whether cached `RenderedBone` references stay valid.
- That the main-thread read is race-free under a bot swarm (`gate_thread_safety`) and the cost per call (`gate_performance`).
- `toBlockScale` body and `PlatformLocation` accessor names (not read).
- How to fire a sound on an exact animation frame (animation script or keyframe events). Not researched here.
- `gh` search was unavailable (not logged in), so I could not look for other uses of `worldPosition` in the repo beyond the one in `EntityTracker`.
