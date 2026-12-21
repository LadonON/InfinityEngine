# Cinderwake Stage 9 handoff

Date: 2026-12-20. Task: `cinderwake` (module `mobs`).

**Status: approvals received ("All is approved"); menu implemented and verified; live checks and gates completed.** See `tests/live-checks.md`, `postmortem.md` and `tests/screenshots/` for the live evidence. The sections below are the original first blocked-checkpoint handoff and are kept for history.

## Work completed offline

1. Read the user's brief and the Cinderwake turnaround sheet.
2. Created the new task `content/mobs/cinderwake/task.json` and `brief.yml`.
3. Copied the reference image to `content/mobs/cinderwake/art/cinderwake-reference.png` and recorded that path in `brief.yml`.
4. Built the 3Dixel draft model, textures and all seven requested animations, exported phase 1 and phase 2 `.bbmodel` files through the shared exporter, built them and ran lint and stride.
5. Rendered the review page and static/phase 2 previews.
6. Wrote the draft `mob.yml`, spawn file, arena plan, test plan and the proposed arena menu layout spec + mockups.
7. Recorded user decisions separately from assistant implementation choices in `decisions.md`.

## Links to review

- **Animation review page:** `content/mobs/cinderwake/review/index.html`
  - Day/night GIFs and frame sheets: `idle`, `walk`, `bite`, `tail_sweep`, `cinder_breath`, `phase_roar`, `death` (v1). Orange frames mark draft hit windows.
- **Static model renders:** `content/mobs/cinderwake/art/v3_preview.png`, `art/v3_views.png`, `art/v3_closeup.png`
- **Phase 2 glow preview:** `content/mobs/cinderwake/review/phase2_preview.png`, `review/phase2_views.png`
- **Reference sheet:** `content/mobs/cinderwake/art/cinderwake-reference.png`
- **Menu spec:** `layouts/cinderwake_arena.layout.md`
- **Menu mockups:** `layouts/cinderwake_arena-mockup-open.png`, `layouts/cinderwake_arena-mockup-hover.png`, `layouts/cinderwake_arena-mockup-compare.png`
- **Offline check results:** `content/mobs/cinderwake/offline-checks.md`
- **Test plan:** `content/mobs/cinderwake/test-plan.md`
- **Arena plan:** `content/mobs/cinderwake/arena-plan.md`

## Offline check summary

- Bounds: **5.32 blocks wide x 3.86 high x 9.38 long** with wings folded; rest lowest y = 0.00.
- 84 3Dixel parts; 91 cubes and 23 bones exported; **21 bones** after `mobtool build` (budget 60, ok).
- **0 mixels**; lint on both phase models: **0 errors, 0 warnings, 12 info**.
- Walk: all four feet detected; **walk-speed 0.67 b/s** from stride. Front and hind feet currently report different planted times/speeds: review item for the walk draft.
- Lowest points in animations are at or above ground except death at **-0.56 units** (about 0.035 block): to fix after draft review.
- Phase 2 uses a second `.bbmodel` (same geometry/animations, bright orange emissive sheet); existing phase swap supports it with no Java change for the dragon.
- Draft `mob.yml`, spawn and arena files are written and reviewed by hand, but none has been synced, packed or validated live (no YAML parser is installed offline).

## Exact approvals needed before implementation continues

1. **Model and textures:** approve the v3 charcoal/copper shapes and palette as the first draft (or list changes: wings, horns, seams, plates, proportions).
2. **Animations:** approve each v1 animation (`idle`, `walk`, `bite`, `tail_sweep`, `cinder_breath`, `phase_roar`, `death`) or give notes with timestamps. Confirm the phase 2 bright orange glow variant.
3. **Menu layout spec and mockup:** approve title "Cinderwake Arena", 27-slot container, "Enter arena" in slot 11, "Close" in slot 15, three empty slots between, original icons and hover tooltip. Confirm Enter teleports to the arena entry and closes the menu after a successful teleport; confirm Escape/outside click closes it; confirm the opening command name.
4. **Draft implementation choices** in `decisions.md` that were not specified by the user: base RAVAGER, boss bar and colours, hitbox 2.5 x 4.0, bite arc radius 3.5 / angle 90, tail sweep arc radius 5 / angle 240, cinder breath arc radius 8 / angle 60, hit windows, phase-2 hidden `breath_glow`, `swap-at: 0.95`, {5200, 150, 5200} spawn point, respawn 30 s, placeholder vanilla sounds.

## Server and client confirmations needed

1. Confirm **no other tool or session** (for example Claude Code) is using the shared test server or game client.
2. Confirm I may start/restart the test server, place the 32 x 32 arena at the planned location, and use the server for syncing, packing and live tests.
3. Confirm you will launch the signed-in Fabric Minecraft client when I ask for real-client checks.
4. Confirm the arena location check first: after the server is confirmed free I will inspect `[5200, 150, 5200]` and pick an unused spot if it is occupied.
5. Confirm I may add the mcflow menu implementation (Java and resource-pack entries) after the layout is approved. The dragon itself stays data/config only.

## Blocked / not verified

- `mobtool sync`, `mobtool pack`, resource-pack gate/serve/deploy, arena setup.
- Real-client checks: pack load, spawn, all animations, each attack, phase change, death and cleanup.
- Menu implementation and in-game menu checks.
- Bot smoke tests (planned 3 then 6 bots), performance/memory/thread-safety gates, 50-100 player load runs, postmortem.

Stage 9 resumes after the approvals and server/client confirmations above. Stage 10 has not been started.
