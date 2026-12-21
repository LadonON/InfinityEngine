---
title: "What BetterModel 3.8.0 renders correctly on 26.3"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Vaelen screenshots in layouts/vaelen/milestone1/ and server/screenshots/milestone2/ (2026-12-15); Hound screenshots server/screenshots/handoff/44a49718.png, 8e523cae.png and 8ee8b28b.png, with reports in build/check7/export-live2/ and export-live3/ (2026-12-20)"
sources:
  - "modules/mobs/research/BetterModel 3.8.0 Model Loading.md"
  - "bettermodel-3.8.0-paper.jar"
  - "build/workflow_export/hound.py, hound_material"
date: 2026-12-20
---

# What BetterModel 3.8.0 renders correctly on 26.3

Proven with an unmodified 49-bone boss and two effect models of 266 and 309 bones, Blockbench format 5.0.

Works with no preprocessing:
- Cubes rotated on several axes at any angle (it splits a bone into several item models).
- Cubes far larger than the item-model element limit (a 78-unit staff, effect parts 131 units wide). No generated element falls outside −16..32.
- Zero-thickness cards textured on both sides, cut-out alpha, and faces with no texture (they're skipped).
- Position keys, rotations past 360°, and `step` scale flip-books whose frames last at least one tick.
- Body textures darken with world light. Cubes with `light_emission: 15` in the file stay bright at night.

Doesn't work:
- **`render_mode: emissive` on a texture is ignored.** Faces using it are lit like the body. Name the texture `*_e.png` instead (only the name counts), or give the cubes `light_emission`, or put "glow" in the cube name.
  Proven 2026-12-15: renaming the texture `vaelen_phase1_glow.png` to `vaelen_phase1_glow_e.png` in the `.bbmodel` (nothing else changed) made the bell crack and eye slit draw fullbright at midnight (`server/screenshots/milestone2/after-front-night.png`). The pack texture becomes `<model>_<texture>_e.png`.
- **Preserve whole-cube emissive materials when rebuilding a shipped model.** The first Hound export put only mask-marked pixels on the emissive sheet. Its muzzle lost highlights even though the handoff comparison passed at 0.222% overall difference. The Hound adapter restored the original material by putting every opaque texel on each glowing cube's textured faces onto the `_e` sheet. The corrected night capture shows the muzzle highlights again and differs from the shipped-model capture by 0.223%. Inspect the specific glow regions during handoff. The whole-screen score can pass with missing highlights.

Flip-books faster than 20 fps:
- **A frame shorter than a tick can't show; at most one frame a tick reaches the client.** Vaelen's swing streaks are authored at 50 fps (0.02 s frames): 57 of 95 frames fall between ticks. Spreading the frames one per tick (mobtool's default retime) played the 0.56 s sweep streak over 1.4 s, behind the staff. mobtool `"flip_books": "resample"` keeps the timing instead: it reads each frame's step-scale at every tick and keeps only what is on screen then (12 of 28 sweep frames, 8 of 20 toll, 19 of 47 twin). Proven 2026-12-16 with the attacks frozen mid-swing: the streak sat right behind the bell head in all three (`server/screenshots/vfx-swing/sweep-pose-top.png`, `toll-pose-side.png`, `twin-pose-top.png`). To choose which frames show, author flip-books on 0.05 s steps.

Testing tips:
- `/bm spawn <model> <entity type>` attaches a model to a new mob at the player. Turn the mob's AI off with `data merge entity ... {NoAI:1b}` for still shots.
- `/bm test <model> <animation> <player> <x y z>` plays one animation once, facing the player's yaw, then removes the model. `hold` isn't honoured.
- After teleporting a mob with no AI, wait a moment: the body turns to the new yaw gradually and the model follows the body.
- Back-to-back `client_screenshot` calls come about 0.75 s apart. They can't catch a chosen frame; a pose/freeze command is needed for that.
- **Pixels with alpha 1..25 are not drawn in game but Blockbench shows them.** Vaelen's orange visor slit and bell crack were painted at alpha 8 (out of 255) in the glow texture, so they glowed in Blockbench and were missing in game even after the `_e` rename. Raising those pixels to alpha 255 in their own colour (mobtool `textures.faint_pixels: opaque`) made both glow orange at midnight. Proven 2026-12-15: `server/screenshots/milestone2/glow-opaque-visor-night.png`.
