# Vaelen effects: when and where to spawn them

Each effect is its own model with its own texture. All of them face the same way as Vaelen (north in Blockbench), so spawn them with **his yaw**. Positions are given relative to his feet, in blocks: *forward* = the way he faces, *right* = his right hand side.

All animations play once (`once`) at 50 fps. Remove the effect entity when its animation ends. Every cube is unlit (`light_emission 15`, no shading) and the textures are fully opaque cut-outs, so no alpha blending is needed.

| Effect model | Animation | Start it when Vaelen's animation reaches | Spawn at (forward, right, up) | Length | Attach |
|---|---|---|---|---|---|
| `vaelen_vfx_dash` | `tidewake_dash` | `tidewake_dash` at **1.84 s** (the moment he pushes off) | 0, 0, 0 | 2.50 s | **ride with him** |
| `vaelen_vfx_impact` | `ground_slam` | `overhand_toll` at **2.71 s** | 6.25, -0.06, 0 | 2.20 s | fixed in the world |
| `vaelen_vfx_impact` | `ground_slam` | `twin_beat` at **3.93 s** (second blow) | 6.31, -0.06, 0 | 2.20 s | fixed in the world |
| `vaelen_vfx_impact` | `bell_shockwave` | `ringing_shockwave` at **2.40 s**; it holds all three rings (0, 0.88, 1.76 s) | 1.44, 0.25, 0 | 2.50 s | fixed in the world |
| `vaelen_vfx_impact` | `weapon_hit` | whenever his staff damages a player | at the player's chest | 0.50 s | fixed in the world; turn it to face along the blow |
| `vaelen_vfx_transition` | `phase_transition` | `phase_transition` at **0 s** (start both together) | 0, 0, 0 | 5.60 s | at his feet |
| `vaelen_vfx_swing` | `swing_sweep` | `pendulum_sweep` at **1.50 s** | 0, 0, 0 | 0.56 s | **ride with him** |
| `vaelen_vfx_swing` | `swing_toll` | `overhand_toll` at **2.44 s** | 0, 0, 0 | 0.40 s | **ride with him** |
| `vaelen_vfx_swing` | `swing_twin` | `twin_beat` at **1.10 s** (covers both strikes) | 0, 0, 0 | 2.96 s | **ride with him** |

Notes
- The impact model holds three animations; each one hides the parts of the other two, so one model covers all three.
- The swing model draws faint air streaks behind the staff head during his four fast strikes. Unlike the other effects it is **not fullbright**: it is lit by the world like the boss, so do not give it a brightness override. Each animation hides the other two's pictures; play one per copy.
- The dash effect is only his light: a gold ribbon trailing the bell and gold streaks rushing past. It fades out by itself as he brakes. If the plugin stops the dash early, end the effect at the same moment.
- Flip-book frames are switched with step keyframes on scale (0 to 1). Some renderers blend scale between keys; if a frame looks stretched, make sure the plugin uses the keyframe interpolation stored in the file (`step`).

## Walking

`walk` (in both boss files) is a 1.6 s loop played in place. Move him forward at **1.375 blocks per second** (0.069 blocks per tick) while it plays, or his feet will slide. Play it faster or slower together with the speed if you need a different pace (e.g. 1.25x speed = 1.72 blocks/s).
