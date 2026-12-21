# Boss bar and nametag layout (Doc.md 8.9)

Status: **approved 2026-12-19** (proposed 2026-12-19; no user sketch was supplied).
Decisions from the user at approval: custom font-glyph art (not the plain vanilla bar); bars go to players in range (configurable, default 48 blocks); nametags for normal mobs use BetterModel's nametag bones.
The mockups come from `plugins/infinityengine/tools/bossbar_art.py`, the same code and art the resource pack and plugin will use.

Mockups (1280 x 720, GUI scale 3):

- `boss_bar-mockup-full.png`: one bar at full health, phase 1.
- `boss_bar-mockup-phase1.png`: the same bar at 65 % health.
- `boss_bar-mockup-phase2.png`: phase 2 name, 28 % health, violet colour.
- `boss_bar-mockup-compare.png`: full, 65 %, phase 2 at 28 %, and 0 %.
- `boss_bar-mockup-nametag.png`: the nametag for a normal mob (name and health).

## How it is drawn

- **Boss bar:** one Adventure `BossBar` per live mob, created with colour `WHITE`, overlay `PROGRESS` and progress `0.0`, so the client draws none of its own pixels. Its name is one Adventure `Component` in the custom font `infinityengine:bossbar`, a bitmap font in the resource pack. All the visible art (frame, name, phase gems and health fill) is glyphs in that font. The pack also carries transparent `182 x 5` textures at `assets/minecraft/textures/gui/sprites/boss_bar/white_background.png` and `white_progress.png`; only white bars are hidden, so the Ender Dragon (pink), Wither (purple) and raids (red) keep their vanilla bars.
- **Font space:** positioning uses the same custom font's `space` provider. A `space` glyph exists for every whole advance from -250 to 250 font units, built by the generator.
- **Size:** the smallest supported window is 1280 x 720 at GUI scale 3, which is 427 x 240 GUI pixels. All boxes below are in GUI pixels; the client scales them by 3 on screen. One font unit is one GUI pixel.
- **Anchor:** the client stacks boss bars from the top of the screen. For the n-th bar from the top (n starts at 0): the client's title line starts at y = 3 + 19n and its own bar at y = 12 + 19n, both centred at x = guiWidth / 2 (the bar box starts at x = guiWidth / 2 - 91). The frame glyph has ascent 10, so its top lands at (3 + 19n) + 7 - 10 = 19n and it is 19 high. One bar takes exactly 19 GUI pixels, the same as the client's own spacing, so stacked bars never overlap.

## Bar box

The bar is 182 x 19 GUI pixels at x = guiWidth / 2 - 91 (122 at 427 wide), y = 19n.
Left edge 0, right edge 182, top 0, bottom 19 (relative to the bar box).

| Element | Box (x, y, w, h) | Colour |
|---|---|---|
| Outline | 1 px around the frame, corners clipped by 1 px | `#1A1210` |
| Bevel, top and left | row 1 and column 1 | `#8A6F52` |
| Bevel, bottom and right | row 17 and column 180 | `#4A382A` |
| Panel | the rest of the frame | `#241B16`, every other row `#2C211B` |
| Name recess edge | x 8 and x 173, y 2..11; row 2 and row 11 from x 8..173 | `#4A382A` |
| Bone rivets | (4, 2), (4, 3), (177, 2), (177, 3) | `#D9C7A3` |
| Trough line | row 11, x 1..180 | `#1A1210` |
| Trough base line | row 17, x 1..180 (drawn over the bevel) | `#8A6F52` |
| Health slots | 20 slots, each 8 x 5 at x = 2 + 9i (i = 0..19), y = 12..16 | `#2D231D`, top row `#19120F` |
| Phase gems | 5 x 5 at (6, 4) and (171, 4) | phase colour, see below |
| Boss name | glyphs 5 x 7, 6 px advance, rows y 4..10, centred in the frame | ivory `#EFE2C4` |
| Health fill | a lit slot has its 8 x 5 fill at x = 2 + 9i, y = 12 | phase colour, top row `#FFFFFF`, middle `#EBEBEB`, bottom `#B0B0B0` (tinted) |

## Boss name

- The name is uppercased. Glyphs are 5 x 7 in a 6 x 9 cell; a name of n characters is 6n - 1 GUI pixels wide and its left edge is x = (182 - width) / 2, rounded down.
- Supported characters: `A-Z`, `0-9`, space, `, . - : ' ! % / ( )`. Any other character is dropped.
- No drop shadow: the component style sets `ShadowColor.none()`.
- The name comes from `mob.yml` (a new optional `display-name`; the mob id in uppercase if unset). A phase entry may set its own `display-name`, which replaces it from that phase on (the phase 2 mockup shows "VAELEN, THE DROWNED").

## Health fill

- `progress` = current health / max health, clamped to 0..1.
- Slot i is lit when `progress > i / 20`. Full health lights 20 slots, 28 % lights 6, 65 % lights 13, 0 % lights none.
- The update happens when health changes (damage, heal, phase change, `/ie refresh`), not every tick.

## Phase colours

| Phase | Colour | Hex |
|---|---|---|
| 1 or single phase (default) | crimson | `#C0392B` |
| 2 | violet | `#8E44AD` |

Both the gems and the fill use the phase colour. `mob.yml` can set the colour per phase; the two above are the defaults.

## States

- **Hidden:** no bar exists for the mob, or it has no viewers.
- **Boss:** a mob is a boss when its `mob.yml` has a `bar:` block: `range` (default 48), `duel-only` (default false) and `colours` (phase number to hex colour, defaults crimson `#C0392B` for phase 1 and violet `#8E44AD` for later phases). Mobs without `bar:` get no bar.
- **Shown:** the bar is shown to each player in the same world within `bar.range` blocks (default 48, the same as `animation-range`), unless `bar.duel-only` is set, in which case only its duel target sees it.
- **Leaving:** a player who goes out of range, changes world, dies, logs off or is kicked is hidden from the bar; the bar is not resent until they qualify again.
- **Mob dies or is removed, or the plugin disables:** hidden from every viewer; the bar is dropped.
- **Stacking:** two bosses in range stack; the second bar sits 19 GUI pixels lower with its own bar box at y = 19.

## Input

No clicks or keys. Bars open and close only by visibility rules. Commands for testing: `/ie bar <id> show|hide` not needed; `/ie spawn`, `/ie attack` and `/ie stats` cover testing.

## Nametag (normal mobs)

- Drawn by BetterModel's `ModelNametag` on a bone tagged `mtag` (or `tag`) in the model. One Adventure component with two lines:

| Line | Text | Colour |
|---|---|---|
| 1 | mob display name (as written in `mob.yml`; fallback: mob id) | white `#FFFFFF` |
| 2 | `current / max`, whole numbers, for example `82 / 100` | green `#55FF55` above 50 %, yellow `#FFFF55` from 25 % to 50 %, red `#FF5555` below 25 % |

- The nametag uses the client's normal font (not the custom pixel font) at BetterModel's fixed `TextDisplay` display scale.
- Visible to viewers of BetterModel's model, not limited to 5 blocks or a look cone (`alwaysVisible(true)`).
- Updated on spawn and when health changes, not every tick. Empty component hides it.
- A mob whose model has no tagged bone gets no nametag (no plugin-side `TextDisplay` in 8.9).

## Differences from the reference and known limits

- No reference image was supplied; this is the proposal.
- The mockup's nametag text is drawn with the project's pixel font at x3 as a stand-in, because the client's font can't be copied into mockups. In game it is the client's normal font at BetterModel's `TextDisplay` display scale (measured 2026-12-19: smaller than the stand-in), with the vanilla drop shadow.
- The nametag is a depth-tested `TextDisplay` entity, so model geometry in front of it hides it. The model's `mtag`/`tag` bone must sit clear above its head; a probe bone at the hound's head height was hidden by the head, and at 76 units a spike still clipped it from some angles. At 95 units it is clear.
- The vanilla boss bar line can hold one text line only (no newlines), so the art is one 182 x 19 glyph strip in that line with overlapping glyph passes via negative space.
- A bar with a name longer than the recess (27 characters) still centres and overflows the frame; the plugin truncates names to 27 characters.
- Hiding white bars relies on a resource pack override. Without the pack, IE bars show a plain white vanilla bar under the custom art.
- Proven in game 2026-12-19 (server/screenshots/ui889/evidence.md): overlapping glyph passes in one title line, white-glyph tinting by the phase colour, `ShadowColor.none()`, transparent vanilla white-bar sprites, stacked bars 19 GUI px apart, and `ModelNametag` text updates and clearing through `component(...)`. The bar frame matches the mockup's box and colours.
