# Cinderwake offline checks (2026-12-20)

All checks here are offline. No test-server, client, bot, gate or load action was run; the shared server and client were left untouched.

## Reference and brief

- Reference copied to `content/mobs/cinderwake/art/cinderwake-reference.png` (1672 x 941) and recorded in `brief.yml` as `reference: content/mobs/cinderwake/art/cinderwake-reference.png`.
- Task created with `infinity task new cinderwake --module mobs`; current state: no approvals, no live jobs.

## Model draft (v3)

- 3Dixel source: `art/src/model.py`, animations: `art/src/anims.py`, exporter: `art/src/export_bbmodel.py`.
- Rest bounds: width **5.32 blocks**, height **3.86 blocks**, length **9.38 blocks** with wings folded (brief target roughly 5 x 4 x 9). Rest lowest point y = 0.00.
- **84 parts** in the 3Dixel rest model; export writes **91 cubes** and **23 bones**; `mobtool build` folds 2 never-moving bones and leaves **21 bones** per phase model (budget 60, ok).
- `mixels = 0` in rest and in all 7 evaluated animations.
- Lowest point per animation (3Dixel units; 16 = 1 block): idle 0.15, walk 0.47, bite 0.00, tail_sweep 0.11, cinder_breath 0.00, phase_roar 0.19, **death -0.56** (about 0.035 block below the rest ground plane; flag for fixing after the draft review).
- Phase 2 variant: separate `.bbmodel` with identical geometry and animations, only the emissive sheet changes from amber to bright orange. Rendered preview in `review/phase2_preview.png` and `review/phase2_views.png`.

## Export, build and lint

- `python content/mobs/cinderwake/art/src/export_bbmodel.py` wrote:
  - `art/blockbench/cinderwake_phase1.bbmodel` (553 KB, 91 cubes, 23 bones, 7 animations)
  - `art/blockbench/cinderwake_phase2.bbmodel` (553 KB, 91 cubes, 23 bones, 7 animations)
- `infinity mobtool build cinderwake`:
  - phase 1: 23 -> 21 bones (budget 60, ok), keys 2616 -> 2616, max error 0.0 px / 0.0 deg
  - phase 2: 23 -> 21 bones (budget 60, ok), keys 2616 -> 2616, max error 0.0 px / 0.0 deg
  - report: `build/mobtool/cinderwake.build.json`
- `infinity mobtool lint content/mobs/cinderwake/models/cinderwake_phase1.bbmodel content/mobs/cinderwake/models/cinderwake_phase2.bbmodel --budget 60`:
  - both models: **0 errors, 0 warnings, 12 info**
  - info highlights: `idle` and `walk` auto-start on entity models; 3 bones wider than 48 units are shrunk then scaled (body 60, checked by pack later); 7 glow cubes are fullbright; fastest turn per tick 24.1 degrees (bite body/neck); 28 free-angle cubes and 21 multi-axis cubes; two tall-still textures; 598 keys share ticks (expected at 50 fps).
  - report: `build/mobtool/lint.json`
- `infinity mobtool stride content/mobs/cinderwake/models/cinderwake_phase1.bbmodel --animation walk`:
  - front right lands 0.87 s, planted 1.78 s, moves 22.84 px, 0.802 b/s
  - front left lands 0.37 s, planted 0.98 s, moves 11.31 px, 0.721 b/s
  - hind right/left land 0.73/0.23 s, planted 0.73 s, move 7.31 px, 0.626 b/s
  - **walk-speed: 0.67 b/s** (median), written into draft `mob.yml`.
  - Note: the front and hind feet report different planted times and speeds in the draft; this is a review item for the walk animation, not yet tuned.

## Review renders

- `content/mobs/cinderwake/review/index.html`: all 7 animations at v1, day and night GIFs plus numbered frame sheets.
- Hit windows marked in the review renders: bite 0.70-0.84 s, tail_sweep 1.00-1.18 s, cinder_breath 1.28-1.42 s.
- Render command log: `review/render-log.txt`.
- Phase 2 preview: `review/phase2_preview.png`, `review/phase2_views.png`.
- Static v3 renders: `art/v3_preview.png`, `art/v3_views.png`, `art/v3_closeup.png`.

## Draft configuration and arena files (not deployed)

- `build.json`, `mob.yml`, `spawns/cinderwake.yml`, `arena-plan.md`, `test-plan.md` are present; `build.json` parses as JSON. The YAML files were reviewed by hand; no YAML parser is installed offline and none was validated against the server schema or synced to the server.
- `mob.yml` uses the brief's combat numbers, 0.67 b/s walk speed, placeholder vanilla sounds, hidden `breath_glow` for the phase 2 cone, and a phase swap at 200 HP with `swap-at: 0.95`.
- Assistant choices pending user review are listed in `decisions.md`: base RAVAGER, boss bar, hitbox 2.5 x 4.0, bite arc 3.5/90 deg, tail sweep arc 5/240 deg, cinder breath arc 8/60 deg, hit windows, spawn location `[5200, 150, 5200]`, respawn 30 s, menu container layout and button behavior.

## Not run / blocked

- `mobtool sync`, `mobtool pack`, `gate_resource_pack`, resource pack serve, deploy, server restart, arena build commands.
- Real-client pack load, spawn, animations, menu, attacks, phase change, death and cleanup checks.
- Bot smoke runs, performance/memory/thread-safety gates, load runs, postmortem.
- Reasons: user asked for this work to stay offline until model, textures, animations and menu layout are reviewed, and the shared server/client are not yet confirmed free.
