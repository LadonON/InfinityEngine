---
title: "Hitboxes on bones that turn, and volleys that all count, for Infinity Engine mobs on Paper 26.3"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine milestone 8 checkpoint, 2026-12-20: Hollow Astronomer, box positions compared with the exported keyframes over two attacks (content/mobs/hollow_astronomer/tests/live_boxes.txt) and, after the engine fix, with boxes on the limbs themselves (turning_boxes.txt, BoxPlaceTest), a bot hitting every part and the air beside it (hit_parts.txt, hit_parts_summon.txt, hit_parts_limbs.txt), bolts at four distances (bolts.txt) and against a bot stepping aside (homing.txt)"
sources:
  - "content/mobs/hollow_astronomer/reuse-test.md"
  - "content/mobs/hollow_astronomer/art/src/export_bbmodel.py"
  - "content/mobs/hollow_astronomer/mob.yml"
date: 2026-12-20
---

# Hitboxes on bones that turn, and volleys that all count

## Hitboxes on bones that turn

BetterModel 3.8.0 puts the box of a strongly turning bone far from where the client draws the bone: in a staff-raising cast, 2.1 blocks off on average for the right hand and 3.3 at worst. The client draws a bone's cubes at `pivot + turn * offset`. BetterModel computes `turn * (pivot + offset)`, with a `turn` that leaves out the bones above (`RenderedBone$BoneStateHandler.worldPosition`, `BoneMovement.lerp`).

Infinity Engine now moves each box itself, at the end of the box's own tick (`BoxPlace`, `BetterModelEngine.placeBox`). With boxes on the limbs themselves, the hand, staff tip and ring averaged 0.03 to 0.08 blocks off over three attacks (`turning_boxes.txt`). In a first run of the same jar, single samples in the fastest moments were up to 2.28 blocks off, and in the last run up to 0.76. The worst ones mostly fit the bone's position less than a tick away. One in the sweep didn't fully, and that isn't explained. With the summon pose held, a bot hit all 23 boxes (`hit_parts_limbs.txt`).

So list the real limbs under `hitboxes`. The Hollow Astronomer still has the 17 invisible `box_*` bones it needed before the fix. They work, and its worst sample is now 0.39 blocks or less. Cover a long thin part with several small boxes, because boxes don't turn.

When moving a box yourself:

- Use the server's own `Entity.setPos`. Bukkit's `teleport` fires an event and sends every viewer a full position.
- Take the box's height from `getBoundingBox()`. `getHeight()` gives the armour stand's own height, which puts every box off by the same amount.

Each box costs two server entities, and a mob has at most 32.

## Space out a volley

A hurt player is immune for 10 ticks. Three projectiles fired together landed on one tick and did the damage of one. Fired at 1.1, 1.8 and 2.2 s they landed 11 or 12 ticks apart at 7, 12, 16 and 23 blocks, and each did its damage. A gap of 0.55 s wasn't enough while the staff was moving: the second bolt caught up and landed 8 ticks after the first.

## Homing in game

At 12 blocks a second and 130 degrees a second, from 15 blocks away, all three bolts hit a player who stepped 3 to 8 blocks aside early. Stepping 5 or 8 blocks aside 0.8 to 0.9 s after the first bolt made one of three miss.
