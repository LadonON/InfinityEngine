---
title: "Reading Blockbench 5.0 .bbmodel files"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "modules/mobs/tools/mobtool tests/test_mobtool.py (20 tests) and mobtool inspect on five real format 5.0 files (assets/mobs/vaelen/*.bbmodel)"
sources:
  - "https://github.com/JannisX11/blockbench js/formats/bbmodel.js (see modules/mobs/research/Blockbench bbmodel File Format.md)"
  - "modules/mobs/research/BetterModel 3.8.0 Model Loading.md (how BetterModel reads the same fields)"
date: 2026-12-15
---

# Reading Blockbench 5.0 .bbmodel files

A `.bbmodel` is JSON. In `meta.format_version` "5.0":

- **`groups`** is a flat list of group (bone) properties: `uuid`, `name`, `origin`, `rotation`, `visibility`, `export`. No children.
- **`outliner`** holds only the tree: a group node is `{uuid, isOpen, children}`; a cube is a bare uuid string. Build `uuid -> group` from `groups`, then walk `outliner`. In 4.x there is no `groups`; the outliner nodes carry the properties themselves, so merge both.
- **`elements`**: `type` (missing means cube), `from`, `to`, `origin`, `rotation` (degrees), `inflate`, `faces`. Each face is `{uv: [u1, v1, u2, v2], texture: <index into textures> | null}`. UVs are in the texture's `uv_width` x `uv_height` space. `visibility` and `shade` are only written when false.
- **`textures`**: `name`, `width`, `height`, `uv_width`, `uv_height`, `render_mode`, and `source` as a `data:image/png;base64,` URI.
- **`animations`**: `name`, `loop` (`once` | `loop` | `hold`), `length` (seconds), `snapping`, and `animators` keyed by bone uuid (or `"effects"`). Each keyframe has `channel` (`rotation` | `position` | `scale`), `time` (seconds), `interpolation` (`linear` | `catmullrom` | `bezier` | `step`) and `data_points: [{x, y, z}]`.

Pitfalls:
- `data_points` values are **strings** (`"0.0"`), and may be Molang. Parse numbers yourself; keep anything that isn't a number as text.
- A keyframe can have two data points (before and after). BetterModel 3.8.0 uses only the first [source].
- Rotations are not wrapped: real files reach 1,086.85 degrees. Never normalise them.
- Before 5.0, position and rotation keys have flipped axes; Blockbench converts them on load. Real files checked here were all 5.0, so the flip is unproven.
- Key times "at 50 fps" are on a 0.02 s grid but not baked every frame; count keys, don't assume 50 per second.

## Finding where a bone's point is during an animation (proven on Vaelen, 2026-12-15)

To place an effect under a point of the model (a spear tip, a foot) at a given time, transform the point through its bone chain:

- Rotation keyframes are used as written (degrees, no sign flips), as the matrix Rz·Ry·Rx about the group's `origin`.
- Position keyframes add as written, in pixels (16 per block).
- Interpolation was linear in these files.
- Blockbench's front is north (−z) and its +x is the model's right, so forward = −z/16 and right = +x/16.

Vaelen's spear tip computed this way (6.45 ahead, 0.94 right at 2.71 s) matched a top-down in-game screenshot to within 0.1 block. Several sign conventions put the tip on the ground at the right moment, so check the sideways sign with a top-down `/ie pose` screenshot.
