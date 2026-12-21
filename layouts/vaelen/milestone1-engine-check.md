# Vaelen, milestone 1: does BetterModel 3.8.0 render him?

Tested 2026-12-15 on Paper 26.3 with BetterModel 3.8.0. The five `.bbmodel` files were loaded unmodified. Screenshots are in `milestone1/` (1280x720). The Blockbench reference renders aren't here yet; rows marked *compare* get a final verdict once they are.

How it was run: `/bm spawn vaelen_phase1 husk` for a still idle model (AI off), and `/bm test <model> <animation> <player> <x y z>` to play one animation. Screenshots come about 0.75 s apart, so they show moments, not chosen frames.

| # | Requirement | Result | Evidence |
|---|---|---|---|
| 1 | Free cube rotation | **Pass** | 89 multi-axis cubes became 93 models for 48 parts; the armour plates sit flush, including mid-swing. `p1-idle-front-close-day`, `p1-toll-4` |
| 2 | Large cubes (78-unit staff, effect parts up to 131) | **Pass** | No generated element outside −16..32. The staff draws as one piece through every swing. `p1-toll-2`, `p1-toll-5` |
| 3 | Bone tree, rest rotations | **Pass** | Hierarchy holds in idle, attack, death and walk; nothing detaches. `p1-death-front-5` |
| 4 | Zero-thickness cards | **Pass** | Cape and drapes show from both front and back. `p1-idle-back-day` |
| 5 | Per-face and mirrored UVs | **Pass** (*compare*) | No missing or purple-and-black faces; textures land where expected. |
| 6 | Cutout alpha | **Pass** | Ragged cape edges and holes are clean cut-outs. `p1-idle-back-day` |
| 7 | Body lit normally | **Pass** | The body darkens at night like the floor. `p1-idle-front-close-night` |
| 8 | Glow texture fullbright | **Fail, as predicted** | The bell crack and eye slit are as dark as the body at night. BetterModel 3.8.0 ignores `render_mode: emissive`; the generated models have no light emission on those faces. Fix: `build` renames the glow textures to `_e` (approved). `p1-idle-front-close-night-crop-bell-head` |
| 10 | Effects unlit | **Pass at night** (*compare* for shading) | Sparks, streams and the pool stay bright while everything else is dark. Whether faces still get directional shading needs the Blockbench renders. `fx-transition-night-4`, `-5` |
| 11 | 50 fps keys | **Plays** (motion needs your eye) | All animations run smoothly at 20 samples a second as far as stills can show. Judge the motion in game. |
| 12 | Unwrapped rotations (736° boss, 1,087° effect) | **No visible break** (motion needs your eye) | The overhand swing and the transition spin show no reversed or snapped poses in stills. |
| 13 | Position keys | **Pass** | The bell drops from the staff to the ground in `death`. `p1-death-front-7` |
| 14 | Scale 0, `step` flip-books | **Pass** for frames of a tick or more | The pool grows and breaks up frame by frame. `fx-transition-night-4`, `-7`. The 3 frames lint says are lost (strike flare at 1.98 s, `pool_f5` at 2.10 s) can't be checked with stills; `build` puts them on ticks (approved). |

Rows 9 and 15–22 belong to the plugin, not the engine.

## Found along the way

- `/bm test` plays once and then removes the model, about 0.2 s after the animation ends; `death` does not hold. Holding is the plugin's job (row 15).
- The test model faces the yaw of the player it's played for.
- After a teleport, a mob with no AI takes a moment to turn its body to the new yaw, and the model follows the body. Wait before taking screenshots.
- The pack output (`plugins/BetterModel/build/`) passed `gate_resource_pack`: format 97, 3,117 models, 12,601 references.

## Verdict

BetterModel 3.8.0 renders the unmodified Vaelen correctly, except for the glow textures, which have an approved fix in preprocessing. No requirement needs an upstream patch or a custom engine.
