# Scripted Mob Movement with BetterModel

Researched 2026-12-15 for Paper 26.3 (paper-api 26.3.build.277-stable), pack format 97, BetterModel 3.8.0.

Tags: [jar] = javap on `server/plugins/bettermodel-3.8.0-paper.jar` or `server/libraries/io/papermc/paper/paper-api/26.3.build.277-stable/*.jar`. [source] = BetterModel tag `3.8.0` on GitHub (toxicity188/BetterModel), including `nms/v26_R3` (the module that matches Paper 26.3; I assumed this from the folder name and did not confirm the jar loads it). [source-main] = PaperMC/Paper `main` branch, which is NEWER than 26.3 (its `TeleportFlag.Relative` names differ from the 26.3 jar), so treat it as indicative only. [javadoc] = jd.papermc.io/paper/26.3. [unproven] = needs an in-game test. Basic tracker/API facts are in `BetterModel 3.8.0 Plugin API.md`; this file only adds movement.

## Answer (short)
- The model displays are packet-only passengers of the real entity. The client moves them by riding the Husk, so moving the Husk moves the model. No per-tick display position packets are sent for an EntityTracker.
- Move the boss with `Entity#teleport(Location)` each tick from the main thread, using your own collision checks. Velocity is a poor fit for "exact distance per tick" on an AI-less mob.
- Lock facing with `tracker.bodyRotator().lockRotation(true)`, or with `tracker.rotation(Supplier)`.
- A `DummyTracker.location(...)` snaps server-side and sends teleport packets to its displays. The client smooths them over the display's interpolation duration, which is 3 ticks by default. It does apply the location's yaw.

## 1. How an EntityTracker places its displays

- Displays are mounted as passengers on the real entity, using packets only. [source `NMSImpl.kt`: `mount()` and `EntityTrackerRegistry.mountPacket` build a `ClientboundSetPassengersPacket(entity.id, [display ids] + real passenger ids)`.] `sendEntityData(registry)` also sends `ClientboundSetPassengersPacket(handle)`.
  - The server entity gets no Bukkit passengers (the packet is built by hand), so `teleport` is not blocked by passengers. [inference from source; the `getPassengers()` result is [unproven]]
- Displays are NOT repositioned per tick by BetterModel for model bones. [source: `EntityTracker.updateLocation()` runs on the tracker tick (the `BetterModel-Worker-N` thread, every 50 ms). It stores `entity.location()` and calls `display.syncPosition(loc)`. In `ModelDisplayImpl.kt`, `syncPosition` only updates two server-side `Vector3d` fields.]
  - `ModelDisplay.sendPosition` (a `ClientboundEntityPositionSyncPacket`) is only called for the "shadow" bone's display [source: `EntityTracker` constructor]. It is not used for normal bones.
  - Position and rotation of the model on the client therefore come from the vanilla mount mechanic plus the vanilla entity tracker. `pipeline.defaultPosition(vec -> entity.passengerPosition(vec).mul(-1))` offsets the display transform by the passenger attachment point. [source]
- Display teleport/position interpolation duration:
  - Every model display is created with `DATA_POS_ROT_INTERPOLATION_DURATION_ID = 3`. [source: `NMSImpl.create(...)`, `entityData[Display.DATA_POS_ROT_INTERPOLATION_DURATION_ID] = 3`]
  - Change it with `tracker.update(TrackerUpdateAction.moveDuration(int))`. [jar: `TrackerUpdateAction.moveDuration(int)` returns `TrackerUpdateAction$MoveDuration`. Source: it calls `display.moveDuration(n)`.] The saved `TrackerData` does not include it, so reapply after restore.
  - For an entity-mounted display this mainly affects display-entity teleports and rotation. The position of a passenger is computed by the client from its vehicle. Whether a passenger display's own interpolation adds extra lag is [unproven].
  - The bone's animation interpolation (`RenderedBone.interpolationDuration()`) is a separate setting. It is for transform changes, not entity movement. [jar/source]
- Smoothness of per-tick `teleport(...)` of 0.6 blocks:
  - The vanilla entity tracker sends position packets for the Husk. The mounted displays follow whatever the client renders for the Husk.
  - I could not confirm from source whether 0.6-block teleports look jittery. From memory (not a source), the client interpolates living-entity position packets over a few ticks. That is [unproven]. Test: a bot or the real client with `client_screenshot` or a recorded run, comparing teleport per tick against `setVelocity`.
  - Setting velocity does not give exact distances. The server simulates friction, gravity and collisions, and with AI off whether velocity applies at all is [unproven].
- Cheap smoothness aid: keep one `teleport` per tick with a constant step. Don't mix `teleport` and `setVelocity`.

## 2. Which rotation drives model yaw, and locking facing

- The model yaw comes from `Tracker.rotation()`, which is `rotator.apply(this, rotationSupplier.get())`. For `EntityTracker` the supplier is `bodyRotator::bodyRotation`. Default `rotator` is `ModelRotator.YAW`, which zeroes pitch. [source `Tracker.java` lines 121, 251-272; `EntityTracker` constructor `rotation(bodyRotator::bodyRotation)`] [jar: `Tracker.rotation(Supplier<ModelRotation>)` and `Tracker.rotator(ModelRotator)` are public final]
- `EntityBodyRotator.bodyRotation0()` order [source]:
  1. `playerMode` true: use `entity.bodyYaw()`. (`yBodyRot`.)
  2. A controlling passenger exists: use `entity.yaw()`.
  3. `entity.onWalk()` true: use `stableBodyYaw()` (body yaw clamped to within `stable` degrees, default 15, of `entity.yaw()`).
  4. Otherwise, if `entity.headYaw()` is about equal to the current body yaw: use `headYaw`. Else after `rotationDelay` ticks (default 10) it lerps toward `headYaw` over `rotationDuration` ticks (default 10), clamped to +-75 degrees of `headYaw`.
- For a Husk with all goals removed, `onWalk()` is false. `BaseEntityImpl.onWalk()` calls `Entity.isWalking()`, which for a `Mob` is `navigation.isInProgress || any running Ranged*AttackGoal` [source `Functions.kt` line 122]. So expect case 4: the model body yaw follows `entity.headYaw()` (the `yHeadRot`), with a delay of about 0.5 s and a lerp of about 0.5 s. A scripted teleport that changes yaw will therefore make the model turn late unless you tune the rotator.
  - `entity.yaw()` is `yRot`, `bodyYaw()` is `yBodyRot`, `headYaw()` is `yHeadRot` [source `BaseEntityImpl.kt` lines 52-56].
- Ways to lock facing (all public) [jar]:
  - `EntityTracker.bodyRotator()` returns `EntityBodyRotator`.
    - `boolean lockRotation(boolean)` freezes the cached body rotation and the cached head quaternion. The return value is true only if the lock state changed [source: `compareAndSet`]. Lock after the model already shows the wanted yaw, because it keeps whatever was last computed.
    - `setValue(Consumer<RotatorData>)` with `setRotationDelay(0)` and `setRotationDuration(0)` makes the body follow `headYaw` immediately. Other setters: `setStable`, `setMinBody`, `setMaxBody`, `setMinHead`, `setMaxHead`, `setHeadUneven`, `setBodyUneven`, `setPlayerMode`. `reset()` restores defaults. [jar] This data is in `TrackerData` as `body-rotator` [source], so it persists.
  - `tracker.rotation(() -> new ModelRotation(0f, lockedYaw))` replaces the supplier outright (the model body yaw is exactly that). Head bones still use `bodyRotator.headRotation()`, which is computed from `bodyRotation().y - entity.headYaw()`. So also keep `headYaw` equal to the locked yaw, or the head will look rotated. This supplier is not saved. [source]
  - `tracker.rotator(ModelRotator)` can compose, e.g. `ModelRotator.lazy(ms)`, `.then(...)`. Not needed here.
- Recommended order for "facing locked from moment T": on the main thread `entity.setRotation(yaw, 0)` (and `LivingEntity#setBodyYaw(yaw)` if wanted), `bodyRotator().setValue(d -> {d.setRotationDelay(0); d.setRotationDuration(0);})`, wait at least one tracker tick (50 ms, worker thread) so `rotation` is recomputed, then `lockRotation(true)`. Unlock with `lockRotation(false)` and `reset()`. [inference from source; the visual result is [unproven]]
- Paper API for facing [jar/javadoc]:
  - `Entity#setRotation(float yaw, float pitch)` and `setRotation(Angle, Angle)` exist. Javadoc: "Note that if the entity is affected by AI, it may override this rotation." [javadoc] [source-main: normalises the angles, then `forceSetRotation`]
  - `LivingEntity#getBodyYaw()` and `#setBodyYaw(float)` exist. [jar] [source-main: `setYBodyRot`]
  - `Entity#lookAt(x, y, z, LookAnchor)`, `Mob#lookAt(...)` also exist [jar]. Whether `setRotation` also updates `yHeadRot` [unproven].

## 3. DummyTracker.location(PlatformLocation)

- It snaps. `location(loc)` returns early if the new location `equals` the old one. Otherwise it stores it, and for each bone calls `display.teleport(location, bundler)`, then sends the bundle to all viewers. [source `DummyTracker.java`]
- Each `ModelDisplayImpl.teleport` calls `display.moveTo(x, y, z, location.yaw(), 0F)` and sends `ClientboundTeleportEntityPacket`. [source `ModelDisplayImpl.kt` line 97]
  - So position and yaw go out as a teleport packet. The client smooths it using the display's pos/rot interpolation duration (default 3 ticks [source]). Change it with `dummy.update(TrackerUpdateAction.moveDuration(n))`. Use 1 to track tighter, accepting a bit less smoothing. Which value looks best is [unproven].
- Yaw: yes. The dummy's rotation supplier is `new ModelRotation(location.pitch(), location.yaw())` and the default `rotator` (`YAW`) zeroes pitch. [source `DummyTracker` constructor] So the location's yaw rotates the model, and its pitch is ignored.
- It is `synchronized` and sends packets directly. Call it from the main thread, in the same tick as the boss teleport, so effect and boss stay in step. [source + [unproven] for exact packet ordering]
- Because it is "snap + 3-tick client interpolation", a dummy and a teleported Husk both lag about the same. That is not confirmed visually. [unproven]
- `PlatformLocation` is built with `BukkitAdapter.adapt(Location)` [jar, from the earlier doc]. Allocate a new one each tick. I did not check whether `PlatformLocation` is a mutable class.
- Effects with the "follow" anchor: no built-in follow API for dummy-on-entity was found in `DummyTracker`. Call `location(...)` per tick yourself. [source]

## 4. Paper 26.3 API to move a Mob exactly

All in `paper-api-26.3.build.277-stable.jar` [jar] unless marked.

- `Entity#teleport(Location)` [jar]; `Entity#teleport(Location, TeleportFlag...)` is a default method. `teleport(Location, TeleportCause, TeleportFlag...)` is the abstract one. `Entity#teleportAsync(...)` also exists. Use the sync form on the main thread.
- `io.papermc.paper.entity.TeleportFlag` flags [jar]:
  - `TeleportFlag.EntityState`: `RETAIN_PASSENGERS`, `RETAIN_VEHICLE`, `RETAIN_OPEN_INVENTORY`.
  - `TeleportFlag.Relative`: `VELOCITY_X`, `VELOCITY_Y`, `VELOCITY_Z`, `VELOCITY_ROTATION`, `X`, `Y`, `Z`, `YAW`, `PITCH`. (Newer Paper `main` renames the position ones `POSITION_X/Y/Z`; do not use those names on 26.3.)
- What `teleport` does [source-main, not 26.3]:
  - Fails (returns false) if the entity is dead or invalid.
  - Builds a `TeleportTransition` with velocity `Vec3.ZERO`, so the entity's velocity is zeroed unless the relative VELOCITY flags are passed.
  - Uses the given yaw and pitch from the Location.
  - It has no collision check. You must do it yourself.
  - With `Relative.X/Y/Z` the Location is treated as an offset. For a non-player passenger those are removed. Use this for "move by dx, dy, dz" (not unit-tested here). [unproven on 26.3]
  - Re-read the 26.3 tag of `CraftEntity.java` to confirm it matches. I did not fetch that tag.
- `Entity#setVelocity(Vector)`: "Sets this entity's velocity in meters per tick" [javadoc]. It is physics driven. The distance moved per tick is not exact (friction, gravity, block collision applied by the server). Not recommended for exact motion.
- `Mob#getPathfinder().moveTo(...)`, `stopPathfinding()` [jar] use the navigation. It cannot give exact per-tick distance, and BetterModel would then see `navigation.isInProgress` and switch to walk mode in the rotator. Don't use for a scripted attack.
- `Mob#setAware(boolean)`, `LivingEntity#setAI(boolean)`, `setCollidable(boolean)` [jar]. Whether `setAI(false)` is needed alongside removed goals is [unproven]. The goal removal alone means the pathfinder and body rotation do not interfere, but vanilla gravity and knockback still apply.
- Client jitter from a teleport every tick: [unproven]. See section 1.
- `LivingEntity#getBodyYaw/setBodyYaw` exist [jar]. `Entity#getYaw` exists [jar].

## 5. Collision checks usable each tick

[jar] signatures; behaviours marked where read.

- `RegionAccessor#hasCollisionsIn(BoundingBox)` (so `World#hasCollisionsIn`). Javadoc summary: "Checks if the world collides with the given boundingbox." [javadoc summary only; the detail text was cut off]. Companions: `collidesAt(Location)` and `wouldCollideUsing(BoundingBox)` [jar]. Their semantics are not read. [unproven for entity collisions vs. blocks only]
  - Cheap pattern: take `entity.getBoundingBox()` ([jar] `Entity#getBoundingBox()`), call `.shift(dx, dy, dz)` for the next step, then `world.hasCollisionsIn(box)`. If it is true, shorten the step (binary search or fixed substeps of 0.15 to 0.2 so a 0.6 step cannot skip a wall).
- `World#rayTraceBlocks(Location, Vector dir, double max, FluidCollisionMode, boolean ignorePassable)` [jar] (also a `Position` overload with a block `Predicate`). Good as a swept test from the boss centre. Rays are thin, so also check the box. Edge and corner clipping is possible. [unproven]
- `Block#isPassable()`, `isCollidable()`, `isSolid()`, `getCollisionShape()`, `getBoundingBox()` [jar]. Fine for single-block checks, but `hasCollisionsIn` is simpler for a body-sized box.
- Ground and drop checks:
  - `RegionAccessor#getHighestBlockYAt(int x, int z, HeightMap)` [jar]. It gives the highest block by heightmap, which is wrong under roofs or caves. Prefer the next point.
  - Better: `world.rayTraceBlocks(Location above target point, new Vector(0,-1,0), maxDrop, FluidCollisionMode.NEVER, true)` [jar] and compare `hit.getHitPosition().getY()` with the current feet Y. A null result means a drop deeper than `maxDrop`.
  - Or `hasCollisionsIn(box.shift(0, -maxDrop, 0))` on a thin footprint box under the next position.
- Thread: these are world reads and must run on the main (region) thread. Do not run them from a BetterModel worker callback. [Paper rule; see the other doc, section 10]
- I did not measure cost. Per-tick cost for one boss is trivial. `gate_performance` will show it. [unproven]

## Suggested design (not proven)
1. Main-thread BukkitScheduler task, one step per tick: compute curve distance d(t) (<= 0.6), take the step direction, shrink the step via `hasCollisionsIn` plus the drop ray, `husk.teleport(newLoc)`, then for each effect `dummy.location(adapt(newLocOffset))`.
2. At the facing-lock moment: `setRotation`, rotator delay/duration 0, wait one tick, `bodyRotator().lockRotation(true)`.
3. Keep `isWalking()` false: no navigation, no ranged goals.
4. Test with the bots/client and compare smoothness against `moveDuration(1)` and the default 3 on the dummy.

## Sources
- bettermodel-3.8.0-paper.jar (javap -p): `EntityTracker`, `DummyTracker`, `Tracker` (`rotation`, `rotator`, `update`), `EntityBodyRotator` and `$RotatorData`, `ModelRotator`, `TrackerUpdateAction.moveDuration`, `ModelDisplay`.
- paper-api-26.3.build.277-stable.jar (javap -p): `org.bukkit.entity.Entity`, `LivingEntity`, `Mob`, `org.bukkit.World`, `RegionAccessor`, `block.Block`, `io.papermc.paper.entity.TeleportFlag` and nested classes, `com.destroystokyo.paper.entity.Pathfinder`.
- https://raw.githubusercontent.com/toxicity188/BetterModel/3.8.0/ : `api/src/main/java/kr/toxicity/model/api/tracker/{EntityTracker,DummyTracker,Tracker,EntityBodyRotator,ModelRotator,ModelRotation,TrackerUpdateAction}.java`, `nms/v26_R3/src/main/kotlin/kr/toxicity/model/bukkit/nms/v26_R3/{ModelDisplayImpl,NMSImpl,BaseEntityImpl,Functions}.kt`.
- https://raw.githubusercontent.com/PaperMC/Paper/main/paper-server/src/main/java/org/bukkit/craftbukkit/entity/{CraftEntity,CraftLivingEntity}.java (main branch, newer than 26.3).
- https://jd.papermc.io/paper/26.3/org/bukkit/RegionAccessor.html and `.../entity/Entity.html` (partial reads).

## Not confirmed
- Visual smoothness of per-tick 0.6-block `teleport` on the real client, and whether `setVelocity` is better. Test: `client_screenshot` sequence or screen recording while the boss runs the curve; compare with a bot's logged positions.
- That the plugin loads the `v26_R3` NMS module on this server (read from source folder names only). Check the server log at BetterModel start-up.
- Whether `setRotation` also changes `yHeadRot` for a Husk with no AI, and the exact result of `lockRotation(true)` at the chosen yaw. Test: set yaw, wait, lock, teleport, screenshot from the side.
- Real CraftEntity.teleport behaviour on 26.3 (I read `main`). Fetch the 26.3 tag of `CraftEntity.java`, or test that velocity resets and that a non-zero Location pitch/yaw is applied.
- Semantics of `hasCollisionsIn`, `collidesAt` and `wouldCollideUsing` (blocks only vs. entities and world border). Read the full javadoc or the `CraftRegionAccessor` source.
- Whether a dummy with `moveDuration(1)` follows the boss tighter or looks choppy compared with 3.
- Whether `PlatformLocation` instances may be reused, and whether the equality check in `DummyTracker.location` can skip needed updates.
- Whether `setAI(false)` is needed for the Husk to ignore knockback and gravity while scripted.
