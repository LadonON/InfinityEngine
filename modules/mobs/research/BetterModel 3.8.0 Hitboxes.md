# BetterModel 3.8.0 Hitboxes, Held Items and Animated Textures

Researched 2026-12-19 for Paper 26.3, pack format 97.

Basis: `javap -c -p` on `server/plugins/bettermodel-3.8.0-paper.jar`, the Paper 26.3 server jar and the 26.3 client jar. What was also checked in game is in `modules/mobs/knowledge/mob-hitboxes-and-looks-26-3.md`.

## Hitbox bones

- `BoneTags.HITBOX` covers `b` and `ob`. A bone named `hitbox` gets a box too.
- Each box is two server entities. `HitBoxImpl` extends ArmorStand, is invisible and takes the damage. `HitBoxInteraction` extends Interaction, rides it, and is what a player clicks. They are created on a later tick than the model is attached.
- BetterModel sizes the box from one cube: the longest by diagonal among those directly in the bone, textured or not. It ignores that cube's rotation and inflate. Cubes in child bones don't count.
- The clickable box is square: `(x + z) / 2` wide and `y` tall. The server box never turns with the mob.
- `HitBoxImpl.hurtServer` fires `HitBoxDamagedEvent` (cancellable, `setDamage`) on BetterModel's event bus, then calls the base entity's `hurtServer`. `EntityDamageEvent` follows on the base entity as for any hit. Knockback, potions and fire also go to the base entity.

## Where a box goes when its bone turns

- The display entity gets `pivot + turn * offset`. The box gets `turn * (pivot + offset)` (`RenderedBone$BoneStateHandler.worldPosition`), and `BoneMovement.lerp` loses the parents' turns. The two agree only for small turns.
- Infinity Engine corrects this after each box tick. Measurements are in `modules/mobs/knowledge/mob-flying-caster-26-3.md`.

## Sweeping attacks

`Player.doSweepAttack` takes every living entity in the struck entity's box grown by 1, 0.25, 1, skips marker armour stands, and needs each one within 3 blocks of the attacker. Hitbox stands are not markers, so a sweep can hit the boxes next to the one struck.

## Showing, hiding and held items

- `TrackerUpdateAction.togglePart(boolean)` with a bone predicate shows or hides single bones.
- Bones tagged `li_` and `ri_` draw the base entity's off-hand and main-hand item. `TrackerUpdateAction.itemMapping()` reads the equipment again, and can show a bone that was hidden.

## Animated textures

- A texture is animated when its image is taller than its UV size. BetterModel writes a `.mcmeta` with only `frametime` and `interpolate`. Minecraft cuts the image into square frames from the top.
- There is no API to change a bone's texture. A different texture needs other bones in the same model, or another model.
- The client advances animated textures in `Minecraft.runTick`, outside its tick loop: once per drawn frame in which at least one tick passed. Below 20 fps they run slow. `FramerateLimitTracker` limits a client with `inactivityFpsLimit: afk` to 30 fps after 1 minute without input and 10 fps after 10 minutes.

## Model files

BetterModel parses every id as a `java.util.UUID`. A model with made-up ids fails with `Invalid UUID string` and doesn't load.
