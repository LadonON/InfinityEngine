---
title: "Boss bars and nametags for Infinity Engine mobs on Paper 26.3"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine HUD feature (Doc.md 8.9), 2026-12-19: in-game checks with the real 26.3 client (server/screenshots/ui889/evidence.md, verify-session.txt, bar-65.png, bar-phase2-28.png, bar-stack.png, final-nametag.png); BossBarTextTest and DefinitionParserTest; gate_resource_pack mobs, gate_thread_safety infinityengine, gate_memory infinityengine, gate_performance against hounds-25-ac; rechecked the same day after fixes: MobHudTest, fix-checks.txt and fix-*.png in the same folder"
sources:
  - "plugins/infinityengine/src/main/java/dev/infinityengine/ui/MobHud.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/ui/BossBarText.java"
  - "plugins/infinityengine/tools/bossbar_art.py"
  - "research/Boss Bars on Paper 26.3.md"
  - "research/Bitmap Fonts on 26.3.md"
  - "modules/mobs/research/BetterModel 3.8.0 Nametags.md"
  - "server/screenshots/ui889/evidence.md"
date: 2026-12-19
---

# Boss bars and nametags on Paper 26.3

## One boss bar, drawn with font glyphs

- An Adventure `BossBar` in colour `WHITE` with overlay `PROGRESS` and progress 0 draws no vanilla fill; the whole bar is the title, one line in the pack font `infinityengine:bossbar`.
- The title is a string of private-use glyphs: frame, corner rivets, phase gems, 20 health slots (white, grey, dark, tinted by the phase colour) and 5x7 capitals. Negative advances from a `space` provider in the same font (range -250 to 250) move the cursor back so the fill and letters draw over the frame.
- Every state must end at the same advance: 183 units (182 GUI pixels plus the bitmap font's 1 unit gap). The client centres the title, so a different total shifts the whole bar. `BossBarTextTest` checks the total for each state.
- Slot `i` (0 to 19) is lit when `health / max > i / 20`. On the real client 390/600 lit 13 slots and 168/600 lit 6.
- Tinting works: a white glyph with `color(phaseColour)` renders as the three fill shades tinted. `ShadowColor.none()` removes the text shadow. The frame box in game matches the mockup pixel for pixel (x 366..911 at scale 3, 19 GUI px tall).
- The pack ships transparent `white_background.png` and `white_progress.png` under `assets/minecraft/textures/gui/sprites/boss_bar/`, so the unused vanilla white fill doesn't show behind the art. Other vanilla bar colours are untouched.
- `tools/bossbar_art.py pack` writes the atlas, `font/bossbar.json`, the transparent sprites and the plugin's `bossbar-glyphs.txt` from one source. The class and the pack must come from the same run.

## Viewers

- Each tick, per boss with a `bar:` block, check every online player: same world, alive, within `bar.range` (default 48, at most 128) and, with `duel-only`, the boss's current target. Show or hide the bar on change. The art is rebuilt only when phase, lit slots, colour or name changes, not when health changes within a slot.
- Hide on death (`getHealth() <= 0` is caught by the alive check), on leaving range or world, and on `PlayerQuitEvent`; once a viewer's `Bukkit.getPlayer` is null the slot is dropped too. On mob death the bar is hidden at once, before the corpse is removed.
- In game: two bars stack 19 GUI px apart, the second below the first.

- `/ie refresh` re-creates each mob under the same id, so HUD state kept by id can outlive a change of kind. Compare the kind (bar or nametag) each tick and replace the state when it changed.

## Nametags on BetterModel bones

- Bones tagged `tag`, `mtag` or `ptag` are BetterModel's nametag bones. The first one found on the model gets a `ModelNametag`; `alwaysVisible(true)` shows it to every viewer of the model, not only players close by and looking at it.
- In game the nametag is a virtual `TextDisplay` with the client font and drop shadow, at BetterModel's fixed display scale (smaller than x3 pixel-font mockups), and it is depth-tested: model parts in front of it hide it. The tagged bone must sit clear above the model. On the hound a bone at head height was hidden by the head; at 76 units a spike still clipped it from some angles; at 95 units it was clear.
- `nametag.component(text)` updates the text in place. Set it when the rounded health, the colour or the name changes. The colour must be compared on its own: 50.4 and 49.6 of 100 both read "50 / 100".
- `component(Component.empty())` does **not** hide a nametag from players who already see it. While the text equals `Component.empty()`, BetterModel 3.8.0 sends nothing, so the old text stays. Send a text that draws nothing but isn't equal to it: `Component.text("", NamedTextColor.WHITE)`.
- BetterModel never resends a nametag to a player who left view distance (or logged off) and came back: it takes the nametag away with the model but still counts the player as having it. It forgets a player only when `send(player)` runs while the nametag isn't always visible and is over 5 blocks away. On `ModelSpawnAtPlayerEvent`, queue this on the model's thread with `tracker.task(...)`: `alwaysVisible(false)`, `teleport` 1000 blocks up, `send(player)`, `alwaysVisible(true)`. The next tick sends it afresh.
- Judge nametags by screenshot. A counter of what the plugin sent said 0 while the name was still on screen.
- Two lines: white `display-name`, then `round(health) / round(max)`, green above 50 %, yellow from 25 % to 50 %, red below 25 %.
- A mob with a `bar:` block never gets a nametag. A model with no tagged bone gets none (no plugin-side `TextDisplay`).

## Costs measured

- `gate_performance` against `hounds-25-ac`, 25 idle bots, 60 s, two bars shown to the client: median 8.9 ms against 11.7 ms baseline, p95 16.0 against 14.1 ms, worst tick 59.2 against 36.2 ms, 0 bots dropped; idle median 3.6 ms.
- The same 25 bots all watching five mobs whose health changes twice a second: 9.8 ms median with five bars (125 viewers), 4.7 to 7.8 ms with five nametags. The plugin's whole tick task averaged 0.2 ms and 0.04 to 0.3 ms.
- No leaks: `gate_memory` with 5 bots joining and leaving around two bosses showed no bar or viewer left behind.
