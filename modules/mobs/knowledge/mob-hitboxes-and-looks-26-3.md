---
title: "Hitboxes on model bones, held items and animated textures for Infinity Engine mobs on Paper 26.3"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine hitbox and look features (Doc.md 8.10 and 8.11), 2026-12-19: a 10-block test shape hit by a bot that aims like the client does, arrows and sweeps, packet counts and screenshots (server/screenshots/hitboxes-8-10/evidence.md, server/screenshots/looks-8-11/); HitPartsTest and DefinitionParserTest; gate_performance against hounds-25-ac; gate_memory; gate_thread_safety; gate_resource_pack mobs"
sources:
  - "modules/mobs/research/BetterModel 3.8.0 Hitboxes.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/engine/BetterModelEngine.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/MobBrain.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/Appearance.java"
  - "modules/mobs/tools/mobtool/mobtool/hitboxes.py"
  - "server/screenshots/hitboxes-8-10/evidence.md"
date: 2026-12-19
---

# Hitboxes on model bones, held items and animated textures

## Hitting the model where it is

- Tag a bone `b_` and BetterModel gives it a box that follows it through animation, walking and turning. On a bone that turns a lot BetterModel's own placing is up to 3.3 blocks off; Infinity Engine corrects it ([mob-flying-caster-26-3](mob-flying-caster-26-3.md)). On an arch 10 blocks long, hits landed on every part, and the air under and above it couldn't be hit by sword or arrow.
- BetterModel sizes the box from the bone's longest cube alone. Add one untextured cube that covers the whole bone, and the box fits. `mobtool build` does this for the bones listed under `hitboxes`.
- A hit arrives twice: `HitBoxDamagedEvent` names the bone, then `EntityDamageEvent` on the base entity carries the damage. Change or cancel the damage in the first, and leave phase locks, duels and invulnerability to the second.
- The base entity still has its own box. Scale it to 0.0625, the attribute's minimum, so players can't hit it.
- `setDamage` on the first event is before armor. Count damage toward breaking a part in the second event, after armor, and only if it wasn't cancelled.
- A sweep also reaches the boxes beside the one struck. Cancel `ENTITY_SWEEP_ATTACK` when the same attacker already hit this mob this tick. A sweep from hitting another mob still lands once.
- Arrows that hit a box do damage and vanish. Arrows that hit an immune part stop there and do none.
- BetterModel makes the boxes after it attaches the model, so a removed one returns with each new model (phase change, refresh, restart). Remove it again on a timer.
- A model with tagged bones gets boxes even if the mob doesn't use them. Remove them all in that case, or they take hits and cost packets.

## Cost

- Two server entities per box. A box sends each viewer about 7 movement packets a second while its bone moves and none while it is still. The 9-box shape: 25 packets a second standing with no boxes and 41 with them (only the head and horn bob); walking, 26 and 88.
- Five of those mobs (45 boxes) hunting 25 bots: median tick 7.6 and 7.5 ms with boxes, 7.5 ms without.

## Pathfinding

Paper's pathfinder sees the tiny base entity. The same mob walked through a hole 1 block wide and 1 tall with `mode: bones` and stopped at the wall with `mode: entity`.

## Held items and hidden bones

- Set the base entity's equipment, then run `TrackerUpdateAction.itemMapping()`: the `ri_` bone shows the new item at once. The invisible base entity doesn't show it as well.
- Run `togglePart` again after `itemMapping()`, which can show a hidden bone.
- Whole-texture swaps: BetterModel can't change a bone's texture. Either keep the variant as extra bones in the same model and show one set at a time, or swap models on the phase change.

## Animated textures

- A 16x64 texture with `frame_time` 20 generated `{"animation":{"interpolate":false,"frametime":20}}` and showed its four frames in order.
- The client advances textures once per drawn frame. The idle test client draws 10 a second after 10 minutes, so 20-tick frames lasted 2.0 s there, not 1.0 s. That fits the client code exactly. Timed again 2026-12-20, on an active client: 17 screenshots of the Hollow Astronomer's 8-frame star fit 19.9 texture ticks a second, a 0.80 s loop as designed. Each `client_screenshot` costs the client about 2 ticks of texture time, so shots taken back to back make the loop look like 1.02 s. Leave uneven gaps of 1 to 8 s between them.
