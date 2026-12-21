# mobtool reference

Python, in `modules/mobs/tools/mobtool/`. Run `infinity mobtool <command>` from anywhere in the workspace (Pillow is needed for the texture checks). Each command prints a summary and writes JSON to `build/mobtool/` unless `--json` says otherwise. Its own tests: `python -m unittest discover tests`.

## Commands

| Command | Does | Exit code |
|---|---|---|
| `inspect <file>` | The bone tree with pivots and cube counts, textures, animations, lengths, loop flags, key counts, extents. | 0 |
| `lint <file>... [--budget N]` | Everything BetterModel or Minecraft will get wrong, as `error`, `warn` or `info` with a code. | 1 if any error |
| `build <id>` | Reads `assets/mobs/<id>/` as set in `content/mobs/<id>/build.json` and writes `content/mobs/<id>/models/`. Removes built models that `build.json` no longer names. Same input, same output. | 3 if a model is over `budget_limit` |
| `draft <id>` | A first `content/mobs/<id>/mob.yml` (or `mob.draft.yml` if one exists) from the built models and the cue file. Unknowns are `TODO`. | 0 |
| `stride <file> [--animation walk] [--bones name...]` | The `walk-speed` at which the walk cycle's planted feet don't slide: follows each foot through the bone chain and measures how far it moves while on the ground. Feet are the end bones that reach the model's lowest point. | 1 if no feet or no such animation |
| `sync <id>` | Built models into `server/plugins/BetterModel/models/<id>/`, and `mob.yml` into the plugin's `mobs/<id>/`. Restart afterwards. | 0 |
| `pack [--name mobs]` | BetterModel's generated pack into `resourcepacks/<name>/`, plus packs named in `content/mobs/pack.json`, then checks no element falls outside -16..32. | 1 if out of bounds |

`inspect` and `lint` also report hitbox bones with their sizes, and animated textures with their frames, frame time and loop length.

With no cue file, `draft` leaves `walk-speed` as a `TODO` that points at `stride`, and writes `attacks: {}` with a `TODO` when the model has no attack animation.

It takes a model with no `idle` animation for a projectile when another model has one, and lists it under `projectiles`. If the mob doesn't fire it, move it to `effects`. `hurt`, `stagger` and `enrage` go under `reactions`. Check both guesses.

If `mob.yml` already exists, `draft` writes `mob.draft.yml` beside it instead, so filled-in values are never lost. Compare the two by hand.

## From 3Dixel to a .bbmodel

`mobtool/dixel.py` writes a 3Dixel model and its animations as a `.bbmodel`: the turn to face north, thinned keys, a glow sheet named `*_e`, and animated textures. It needs numpy as well as Pillow. The mob's own script only supplies its bones, parts and poses:

```python
sys.path.insert(0, str(WORKSPACE / "modules/mobs/tools/mobtool"))
from mobtool.dixel import Exporter, FlipBook

out = Exporter("my_mob", BONES)
clips = [out.animation("idle", idle_poses, 2.0, "loop"), out.animation("hurt", hurt_poses, 0.5, "once", only=("head",))]
out.write(ART / "blockbench/my_mob.bbmodel", REST, clips, {"star": FlipBook(star_parts, frames=8, frame_ticks=2)})
```

Poses are one per frame at 50 a second. The module's docstring gives the shape of `BONES`, `REST` and a pose. `content/mobs/hollow_astronomer/art/src/export_bbmodel.py` is a worked example; its `box_*` bones are from before the engine placed boxes on turning bones correctly, so don't copy those. Lint what comes out.

## What `build` does, in order

Bones listed under `hitboxes` are first tagged `b_` and given an undrawn cube named `hitbox_fit` that covers all their cubes, because BetterModel sizes a box from one cube only. The report prints each box's size in blocks.

Every step keeps the look:

1. Split one model into several, one per animation (`split`). Bones only one animation uses aren't copied into the others. Use it for an effect file that holds several unrelated effects, so a hit doesn't spawn all of them.
2. Resample flip books (`"flip_books": "resample"`), or retime them (the default). A flip book is bones named `<stem>_f<n>` with step keys on scale. One frame a tick is all that reaches the client (BetterModel samples at 20 per second). Resample keeps the timing and drops frames between ticks. Retime keeps every frame and moves each onto its own tick, so the effect plays slower.
3. Drop hidden bones that stay at scale 0 in every animation (`drop_hidden`, effects only).
4. Simplify: remove bones by name pattern (`simplify`). Only with the user's yes.
5. Fold bones that never move relative to their parent.
6. Merge sibling bones with the same pivot, rest rotation and motion.
7. Thin linear keys whose removal changes no sample by more than the tolerance. `step` keys are never thinned. Angles are never wrapped (a 1,087° spin stays 1,087°).
8. Rename duplicate bone names (case-insensitive) and, with `rename_emissive`, glow textures to `*_e`.
9. Textures: pixels with alpha 1 to 25, which Minecraft never draws (MC-270998), are cleared (`"faint_pixels": "delete"`) or made fully opaque in their own colour (`"opaque"`). Ask the user which.

The report has before and after counts per model, the budget status (`ok`, `over budget, within limit`, `over limit`) and, when over, `options`: the bones that could go.

## build.json

`content/mobs/<id>/build.json`, written by hand. Vaelen's is the example.

```json
{
  "source": "assets/mobs/<id>",
  "budget": 60,
  "budget_limit": 90,
  "tolerance": { "position": 0.001, "rotation": 0.001, "scale": 0.0001 },
  "textures": { "rename_emissive": true, "faint_pixels": "opaque" },
  "models": {
    "<id>_body": { "budget": 49 },
    "<id>_vfx_hits": {
      "drop_hidden": true,
      "split": { "<id>_vfx_bite": "bite", "<id>_vfx_roar": "roar" },
      "budgets": { "<id>_vfx_roar": 96 },
      "budget_reason": "why, and the date"
    }
  },
  "simplify": { "<built model>": ["rivet_*", "inner_card_?"] }
}
```

| Key | Meaning |
|---|---|
| `source` | Folder with the originals, from the workspace root. |
| `budget`, `budget_limit` | Bones with cubes per model: the target, and the most allowed before `build` fails. Per model: `budget`, or `budgets` for split outputs. |
| `tolerance` | Largest change thinning may make: px, degrees, scale. Leave out for the defaults (0.25 px, 0.5°, 0.01). Vaelen uses near-zero values to keep every key. |
| `models` | Keyed by the original file's name without `.bbmodel`. Only files listed here are built. |
| `split` | `{ "<output model>": "<animation>" }`. |
| `drop_hidden`, `flip_books` | As above. |
| `hitboxes` | Bones players can hit, for `hitbox.mode: bones`. Per model. The box covers the bone's own cubes, not its children's, so list those too. |
| `keep` | Bones `build` must not fold or merge, because `mob.yml` names them: in `show`, `hide` or `break`, or as the `bone:` of a sound, particle, projectile or beam. Without it, `/ie validate` says the bone doesn't exist. Per model. |
| `budget_reason`, `flip_books_reason` | Free text: why a budget or option differs from the default. Write one whenever you raise a budget. |
| `simplify` | `{ "<output model>": [patterns] }`, fnmatch, case-insensitive. |

Budgets come from `Doc.md` section 6: each effect model 60 bones or fewer, and about 300 displays per mob on screen at once (body plus its effects). Vaelen's body is 49. The user allowed up to 1.5 times the budget (`budget_limit: 90`) where quality needs it. Over that, show the user the numbers and the options; raising a budget is their call, recorded with a reason.

## The cue file

`assets/mobs/<id>/VFX_CUES.md`, written by the user or the model's author. `draft` reads the first Markdown table, with these column headings (lowercase match):

| Effect model | Animation | Start it when ...'s animation reaches | Spawn at (forward, right, up) | Length | Attach |
|---|---|---|---|---|---|
| `wolf_vfx_bite` | `bite` | `pounce` at **0.85 s** | 1.5, 0, 0.6 | 0.60 s | fixed in the world |

- The start column must contain `` `<attack animation>` at **<seconds> s** ``.
- Spawn at: three numbers, blocks.
- Attach: `ride with him` becomes `follow`; `fixed in the world` becomes `world`. Anything else is left as `TODO`.
- A sentence with `**<n> blocks per second**` anywhere in the file sets `walk-speed`.

Rows `draft` can't read are written as `TODO` with the original text beside them. Fill those in by hand.
