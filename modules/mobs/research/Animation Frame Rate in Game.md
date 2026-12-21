# Animation frame rate in game (Vaelen, BetterModel 3.8.0, Paper 26.3)

Question: do Vaelen's animations play in game as smoothly as Blockbench shows them at 60 fps?

## How playback works

- Vaelen's animations are keyed at 50 fps in the .bbmodel files.
- BetterModel samples them once per server tick: 20 poses a second (`lerp-frame-time: 1` in `server/plugins/BetterModel/config.yml`, already the lowest setting).
- Each pose goes to the client as an item display transformation. The client blends from one pose to the next on every frame it draws, so motion runs at the player's own frame rate (60 fps on a 60 fps client).
- What a player can lose is detail between two 50 ms poses: the client draws a straight blend (slerp for rotation) where Blockbench draws the real curve.

## Measured (2026-12-16)

`fpsq.py` (scratchpad) sampled every bone of every animation at 60 Hz. It compared the Blockbench orientation with the slerp between the 20 Hz poses and recorded the angle between them. Both models give the same numbers.

| Animation | Worst difference | Frames more than 2° off |
|---|---|---|
| idle | 0.0° | 0% |
| walk | 3.4° | 0.19% |
| pendulum_sweep | 25.6° (left_hand, 1.68 s) | 0.84% |
| overhand_toll | 6.9° | 0.41% |
| lunge_thrust | 12.6° | 0.61% |
| ringing_shockwave | 6.8° | 0.21% |
| twin_beat | 25.4° (left_hand, 1.28 s) | 0.72% |
| tidewake_dash | 2.9° | 0.04% |
| phase_transition | 2.8° | 0.03% |
| death | 5.0° | 0.06% |

The large values are single peaks during the fastest hand snaps, where the hand turns about 100° in one tick, so a fraction of the snap's curve falls between two poses. Everything else stays within a few degrees.

Per-channel Euler comparison is misleading here: the staff passes through gimbal lock in pendulum_sweep and gives a false 58°. Compare quaternions.

## Not verified

- Watching the motion in game at 60 fps. Screenshots can't judge it, and the user's client was capped at 30 fps earlier (decisions.md).
- The interpolation duration BetterModel puts on each update was not read from packets.

## Options if the snaps look soft

1. Leave it. Recommended: it affects under 1% of frames, about 17 ms each.
2. Have the animator place the extreme pose of each snap on a 0.05 s boundary so a server pose lands on it. This changes the source animation, which is the user's to do.
3. Nothing on the server can send more than 20 poses a second to a vanilla client; going past that would need a client mod.
