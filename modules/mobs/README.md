# mobs

Complex mobs: bosses, animated creatures, props and effect models, from a 3Dixel model to a fight on the server. The plan is in `DocV2.md`.

| Folder | What it has |
|---|---|
| `skills/complex-mobs` | Putting a model in the game, the `mob.yml` reference, and [traps.md](skills/complex-mobs/traps.md) |
| `agents/` | `modeller`, `integrator`, `arena-tester` |
| `tools/mobtool` | Checks and prepares `.bbmodel` files. Run it with `infinity mobtool` |
| `knowledge/` | What's proven about BetterModel and mobs on this Paper version |
| `research/` | What's been looked up but not proven |

The mobs themselves are in `content/mobs/<id>/`. The server code is in `plugins/infinityengine`, in the `mob`, `attack` and `define` packages.

Models and animations are made with the user's 3Dixel skill, which lives outside this workspace and is linked as `mobs-3dixel`. Never edit it. What it can and can't hand over is in [3Dixel to BetterModel](research/3Dixel%20to%20BetterModel.md).

Tests for mobtool: `python -m unittest discover -s tests`, from `modules/mobs/tools/mobtool`.
