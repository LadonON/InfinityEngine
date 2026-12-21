# BetterModel 3.8.0 Nametags

Researched 2026-12-19 for Paper 26.3, pack format 97.

Basis: `javap -c -p` on `server/plugins/bettermodel-3.8.0-paper.jar`. Code was read; nothing was run. The pack format is not involved (no texture or font).

## Answer

### 1. What `tag`, `mtag` and `ptag` bones do

- `BoneTags` has `TAG` (`tag`), `MOB_TAG` (`mtag`) and `PLAYER_TAG` (`ptag`) (from `BoneTags.java`, javap).
- `EntityTracker` constructor builds `CREATE_NAMETAG_PREDICATE = BonePredicate.tag(TAG, MOB_TAG, PLAYER_TAG).notSet()` and calls `Tracker.createNametag(predicate, consumer)` once at tracker creation (`EntityTracker` constructor offset 176-190). `notSet()` is `State.NOT_SET` (`applyAtChildren`), and `Packed.test` only checks the tag predicate, so the nametag is made for each bone that has one of those three tags (not its children). A model with no such tag gets no nametag object.
- For each matching bone, `RenderedBone.createNametag` calls `BetterModel.nms().createNametag(bone, consumer)` once and stores the `ModelNametag` on the bone.
- The consumer (`EntityTracker.lambda$new$7`) sets `alwaysVisible`:
  - `ptag` -> `true` (sent to every viewer of the tracker, no range or cone check).
  - `mtag` -> `false` (vanilla name-visibility rule: same world, distance <= 5 blocks, and the nametag position inside a 10 degree cone of the player's view; `EntityUtil.isCustomNameVisible`, `IN_POINT_THRESHOLD = Math.toRadians(10)`).
  - plain `tag` -> `entity instanceof BasePlayer`, so on a mob's entity it is `false` too (same as `mtag`). The difference between `tag` and `mtag` only matters for player entities.
- The consumer then calls `nametag.component(entity.customName())`. For a non-player entity `BaseEntity.customName()` returns the custom name only when the entity has one **and** `isCustomNameVisible()` is true; otherwise `null` (`BaseEntityImpl.customName` in `v26_R3`). `ModelNametagImpl.component(null)` sets the TextDisplay text to `Component.empty()`, and `send()` returns at once while the text is empty. So a `tag`/`mtag`/`ptag` bone shows nothing by default on an IE mob unless the entity has a visible custom name or the plugin sets the text.

### 2. How it is drawn, and the API to set the text

- `ModelNametagImpl` (NMS version `v26_R3`) creates an NMS `Display$TextDisplay` object that is not a Bukkit entity and is never added to the world. It is sent to each viewer as packets (`ClientboundAddEntityPacket`, `ClientboundSetEntityDataPacket`, `ClientboundEntityPositionSyncPacket`) and removed with `ClientboundRemoveEntitiesPacket`.
- It is placed at the bone's hitbox position in world space (`RenderedBone.getGroup().getHitboxPosition().localOffset()` + `bone.worldPosition(...)`), billboard `CENTER`, position interpolation 0 (`DATA_POS_ROT_INTERPOLATION_DURATION_ID` = 0). It follows the bone each tick (so a bone tagged `h`/`hi` makes a head-tracking nametag).
- `Tracker.createNametag` wraps the creation callback and registers a `perPlayerTick` handler on the tracker: for every viewer it calls `nametag.teleport(tracker.location())` and `nametag.send(player)` each tracker tick. The entity's own player (when the tracker's source entity is the player with the same UUID) is skipped. That is one position sync per viewer per tick plus entity data only when the TextDisplay data is dirty.
- Public API (`javap -p`):
  - `Tracker.bone(String)` / `Tracker.bone(BoneName)` / `Tracker.bones()` -> `RenderedBone`, matched on the bone's stripped name (for `mtag_boss`, the name is `boss`).
  - `RenderedBone.getNametag()` -> `kr.toxicity.model.api.nms.ModelNametag` (null if the bone was not tagged or the tracker had no such bone).
  - `RenderedBone.createNametag(Predicate<RenderedBone>, Consumer<ModelNametag>)` -> boolean, to create one by hand on a bone without a tag.
  - `ModelNametag.component(net.kyori.adventure.text.Component)` sets the text.
  - `ModelNametag.alwaysVisible(boolean)` toggles the 5-block/10-degree rule.
  - `ModelNametag.teleport(PlatformLocation)`, `send(PlatformPlayer)`, `remove(PacketBundler)` are normally called by BetterModel; a plugin only needs `component(...)` and `alwaysVisible(...)`.
- There is no tracker or bone method that updates the nametag text. `component(...)` is the only path. `CustomName` changes on the Bukkit entity after tracker creation are not read again.

### 3. Two lines, colours, and updating on damage

- The nametag text is one Adventure `Component`, so colours, bold/italic and decoration work as usual. A second line is part of the same component: a newline in the text (`Component.text("Boss\n20 / 100")` or `Component.newline()` between parts). The TextDisplay renders multi-line text (standard `Display$TextDisplay` behaviour) [unconfirmed in game].
- Updating on damage without recreating the tracker: call `ModelNametag.component(newComponent)`. `ModelNametagImpl.component` calls `TextDisplay.setText(...)`, which marks the entity data dirty; on the next per-player tick `send()` packs dirty data (`SyncedEntityData.packDirty()`) and sends `ClientboundSetEntityDataPacket`. Players who have not yet received the nametag get the current text with the add packet. [unconfirmed in game: that a changed component reaches already-spawned viewers on the next tick and that an empty component hides the nametag again on live viewers.]
- `alwaysVisible(false)` is re-evaluated per player in `send()` (`EntityUtil.isCustomNameVisible(player.location(), location)`), so range/cone visibility updates by itself; `alwaysVisible(true)` sends to every viewer of the tracker.
- Hiding the model for one player with `Tracker.hide(player)` calls `RenderPipeline.hide(player)` only; `Tracker` has no nametag call in `hide`/`show`, so a hidden tracker's nametag is not hidden by it (it keeps sending per-player ticks while the tracker lives) [confirmed by reading `Tracker.hide` bytecode; not run].

### 4. Interaction with Infinity Engine

- IE's `BetterModelEngine` wraps the `EntityTracker` in `ModelEngine.Handle`; nothing outside that class imports BetterModel. Showing a name and health above mobs through BetterModel needs a new `ModelEngine.Handle` method (for example `nametag(String bone, Component text, boolean alwaysVisible)` or `setNametag`), implemented in `BetterModelEngine` using `tracker.bone(name)` -> `getNametag()` -> `component(...)` and `alwaysVisible(...)`. `ModelEngine` stays the only BetterModel boundary.
- IE's `animation-range` is a `Tracker.getPipeline().viewFilter(...)` (`BetterModelEngine.limitAnimationRange`). The nametag send loop is on `Tracker.perPlayerTick`, not the pipeline view filter, so `animation-range` does **not** stop nametag packets. Distance and cone hiding come only from `alwaysVisible` (5 blocks) or BetterModel's own viewer set for the tracker.
- `EntityHideOption.DEFAULT` in 3.8.0 is all `true` (`equipment`, `fire`, `visibility`, `glowing`): IE does not set a hide option, so the base entity's own visibility is handled elsewhere (`MobManager.prepare` leaves the mob visible but scaled to its hitbox; no `setInvisible` or `EntityHideOption` call exists in IE). Setting `entity.customName(...)` with `customNameVisible` would add vanilla's own nametag above the base entity in addition to BetterModel's virtual one; if the nametag is wanted, the plugin should set the text through `ModelNametag.component(...)`, not through the base entity's custom name.
- Cost: one virtual TextDisplay per tagged bone per tracker, not counted in `Tracker` displays or IE `/ie stats` `displays`. Per viewer per tick it is one position sync packet, plus one data packet when the text changes. For a boss with one nametag bone and a viewer in range that is about 20 extra packets per second per viewer (same order as one display part).
- The nametag is created for the tracker even with empty text, and has no range of its own other than BetterModel's viewer set; it goes away when the tracker closes (the `RenderedBone.remove` path calls `nametag.remove`).

### 5. If BetterModel nametags were not used: plugin-side option

- A Bukkit `TextDisplay` passenger on the mob's base entity works on Paper 26.3 and would be a saved entity (needs `setPersistent(false)` or removal on cleanup, persistence in PDC, and removal on death/unload). It would show to everyone in vanilla entity tracking range and needs its own per-player hide for `animation-range`, `hideOption` and the duel rule. BetterModel's virtual nametag avoids one extra real entity per mob but is only created for bones tagged `tag`/`mtag`/`ptag` (or by the plugin calling `RenderedBone.createNametag`).
- Either way, the text is updated by the plugin on damage events (IE's `HealthRules`/`MobBrain` already know when health changes); no per-tick health reads are needed.

## Sources

- `server/plugins/bettermodel-3.8.0-paper.jar`: `kr.toxicity.model.api.bone.BoneTags` (constants), `kr.toxicity.model.api.bone.RenderedBone` (`createNametag`, `getNametag`, `name`), `kr.toxicity.model.api.tracker.EntityTracker` (constructor, `CREATE_NAMETAG_PREDICATE`, `lambda$new$7`), `kr.toxicity.model.api.tracker.Tracker` (`createNametag`, `lambda$createNametag$0/1/2`, `hide`), `kr.toxicity.model.api.nms.ModelNametag`, `kr.toxicity.model.api.nms.NMS.createNametag`, `kr.toxicity.model.api.util.EntityUtil.isCustomNameVisible`/`isInPoint`, `kr.toxicity.model.api.util.function.BonePredicate` (tag, notSet, Packed), `kr.toxicity.model.api.tracker.EntityHideOption` (static defaults), `kr.toxicity.model.bukkit.nms.v26_R3.ModelNametagImpl` (constructor, `component`, `alwaysVisible`, `send`, `remove`), `kr.toxicity.model.bukkit.nms.v26_R3.BaseEntityImpl.customName`, `kr.toxicity.model.bukkit.nms.v26_R3.NMSImpl.createNametag` (javap -c -p).
- `modules/mobs/research/BetterModel 3.8.0 Model Loading.md` (bone tag parsing, `tag`/`mtag`/`ptag`), `modules/mobs/research/BetterModel 3.8.0 Plugin API.md` (trackers, `getOrCreate`, persistence).
- `plugins/infinityengine/src/main/java/dev/infinityengine/engine/BetterModelEngine.java` (view filter for `animation-range`, `attach`, `setUp`), `plugins/infinityengine/src/main/java/dev/infinityengine/mob/MobManager.java` (`prepare`).

## Proven in game (2026-12-19, Doc.md 8.9, `server/screenshots/ui889/`)

- An `mtag` bone in a real model creates a nametag; `ModelNametag.component(...)` updates the two lines on already-spawned viewers on later ticks (health 100, 45, 20 showed green, yellow, red).
- A newline in the component draws a second line with normal spacing.
- The nametag does **not** render in front of the model: it is depth-tested. Model parts in front of the bone hide it. The bone must sit clear above the model (on the hound, head height was hidden; 76 units was clipped by a spike from some angles; 95 units was clear).
- **Corrected:** setting `component(Component.empty())` does not remove the name from viewers who already see it, and viewers who leave and return never get it again. Both are proven with screenshots, with the ways around them, in `modules/mobs/knowledge/mob-hud-26-3.md`.
- The text is drawn in the client font with drop shadow at BetterModel's fixed `TextDisplay` display scale, smaller than x3 pixel-font mockups.
- `alwaysVisible(true)` shows the nametag to every viewer of the model.

## Not confirmed

- Whether the nametag packet cost (one position sync per viewer per tick) shows up in `gate_performance` at 50 players; estimate from the code only. At 25 idle bots and 2 boss bars `gate_performance` passed (median 8.9 against 11.7 ms baseline).
