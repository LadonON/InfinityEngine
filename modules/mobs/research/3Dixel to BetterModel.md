# 3Dixel to BetterModel

Researched 2026-12-19 for Paper 26.3 and BetterModel 3.8.0.

Read: all of the user's 3Dixel skill (`SKILL.md`, `core/`, and the hound, knight and dragon example animations), and the exporters of three finished 3Dixel projects: Vaelen, the Blightbone Hound and the Void Worm. Run: 3Dixel's renderer and the flesh-hound walk check, and mobtool's `inspect` and `lint` on one exported model from each project.

## Answer

**3Dixel gets a model as far as code and pictures. It has no exporter.** The skill tells Claude to export to Blockbench and says how, but `core/` holds only `kit.py` (parts and textures), `render.py` (pictures) and `anim.py` (an idle loop). Each finished project wrote its own export script: `to_blockbench.py` for Vaelen (17 kB), a version adapted from it for the hound (12 kB), and a separate `export_bbmodel.py` for the worm (13 kB).

**The route works.** Vaelen and the hound came this way and run in game. The worm has never been loaded by BetterModel; mobtool's lint finds no errors or warnings in it.

### What 3Dixel already does

| Need | In 3Dixel | Missing |
|---|---|---|
| Model and textures | Boxes, pivots and textures painted in code, with rules for each kind of creature | |
| Stills | Preview, three views, close-ups, turntable | |
| Animation pictures | GIF and numbered frame sheet (`anim.loop`), side by side as a rule | Times in seconds, a block grid, a player for scale, hit markers, one review page |
| Lighting | One fixed light; a dark scene and bloom in examples | Minecraft's day and night light |
| Model checks | `mixels`, ground level, two-angle flicker check, all as rules or small functions | Bones, names, glow, budget: those are BetterModel's side |
| Motion checks | What to print per frame: pops, ground, loop seam, foot speed, arm reach (section 13) | Code that does it for any model; today each project writes it |
| Versions | `model_vN.py` kept beside the model, pictures named `vN` | Notes and approvals per animation |
| Handoff | Says to give the ground speed, dash curve and loop modes | A file format for them |

### What an export has to do

A 3Dixel part is `from`, `to`, a texture per face and a list of rotations. It has no bone. The exporter supplies:

1. **Bones:** name, parent, pivot and parts for each. Every part of a bone must move as one piece; Vaelen's and the hound's scripts measure this and print any part that drifts.
2. **Axes.** 3Dixel models face +z, Blockbench and BetterModel -z. Vaelen and the hound turn every position and rotation by `diag(-1, 1, -1)`. The worm puts a 180° rest rotation on its root bone instead. Use the first: it's the one proven in game.
3. **Rotation order.** 3Dixel's matrix is X·Y·Z, Blockbench's is Z·Y·X, so angles go through the matrix and never copy across.
4. **Unwrapped angles.** Pick the angles closest to the frame before, or spins jump.
5. **Keys.** Bake every frame at 50 per second, then keep the fewest straight lines within 0.06° and 0.02 units.
6. **Textures.** Pack the faces into sheets, with glowing parts on their own sheet and a pixel of repeated edge around each face.

### What goes wrong in today's exports

| Fault | Seen in | Now | In the shared exporter |
|---|---|---|---|
| Glow sheet marked `emissive` but not named `_e`, so BetterModel ignores it | Vaelen, hound | `mobtool build` renames it | Name it `_e` |
| Glow pixels written with alpha 8, which Minecraft doesn't draw | Vaelen (72), hound (2,591) | `mobtool build` makes them solid or deletes them | Write them solid |
| Attacks exported as looping | Vaelen | `mob.yml` overrides it | Play once, as the 3Dixel skill says |

### What can't make the trip

Only what bones do (turn, move, scale) reaches the game. These don't:

- textures repainted per frame: the hound's dripping slime, a blade's shine, a pulsing glow;
- bloom, dark scenes and fog, which belong to the picture;
- parts rebuilt per frame, such as a dragon's wing membrane pinned to its body. They need bones of their own, or a hinge that looks right.

More than 20 poses a second never show either. The client blends between ticks.

### Cost

BetterModel's cost is per bone with cubes, not per cube: Vaelen's 110 cubes are 49 such bones. 3Dixel's rules count cubes. So the bone budget has to be given to the modeller as its own number.

## Sources

- The user's 3Dixel skill, linked here as `.claude/skills/mobs-3dixel`
- The user's Models folder: `vaelen/src/to_blockbench.py`, `blightbone-hound/src/to_blockbench.py` and `check_bbmodel.py`, `void-worm/src/export_bbmodel.py`
- `infinity mobtool inspect` and `lint` on `vaelen_phase1.bbmodel`, `blightbone_hound.bbmodel` and `void_worm.bbmodel`
- `modules/mobs/knowledge/bettermodel-rendering-26-3.md` (glow naming and faint pixels, proven in game)

## Not confirmed

- A model at 3Dixel's `density=2` (the ember knight) has never been exported. Half-unit sizes should be fine, since BetterModel scales bones. Check with a test export.
- The worm's root turned by a rest rotation, in game.
- The 3Dixel skill tells Claude to run a `visual-taste` skill "if installed". It isn't installed in this workspace or for this user.
