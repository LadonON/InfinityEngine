# Bitmap Fonts on 26.3

Researched 2026-12-19 for Paper 26.3 (client 26.3, pack format 97).

Sources inspected: the client jar at `C:/Users/Landon/AppData/Roaming/.minecraft/versions/fabric-loader-0.20.1-26.3/fabric-loader-0.20.1-26.3.jar` (it holds the bundled 26.3 client classes and assets) with `javap -p -c`, and `server/versions/26.3/paper-26.3.jar` / `adventure-api-5.2.0.jar` for the server side. The workspace's `resource-packs` skill mentions `knowledge/font-glyph-title-ui.md` and `knowledge/player-head-text-object.md`, but neither file exists in `knowledge/` or `modules/*/knowledge/`, so nothing was copied from them.

## Answer

### 1. Font definition files and providers

- Font definitions are JSON files found by `FileToIdConverter.json("font")` in `FontManager`: `assets/<namespace>/font/<name>.json`, selected by font id `<namespace>:<name>`. A resource pack can add its own namespace file or override `minecraft:default`. `FontDescription.CODEC` maps a font string to `FontDescription.Resource(Identifier)`; `FontDescription.DEFAULT` is `minecraft:default`.
- Top level: `{"providers": [ ... ]}`. Each entry has a `type` string. Providers seen in 26.3: `bitmap`, `space`, `ttf`, `unihex`, `reference`. `reference` has `{"type": "reference", "id": "<ns>:<font>"}` and an optional `filter` (for example `{"uniform": false}`, as used in `minecraft:default`).
- Bitmap provider fields (`BitmapProvider$Definition` codec):
  - `type`: `"bitmap"` (required)
  - `file`: texture id, required; the loader prefixes `textures/`, so `"infinityengine:font/bossbar.png"` reads `assets/infinityengine/textures/font/bossbar.png`.
  - `height`: int, optional, **default 8**. Glyph height in font units (1 unit = 1 GUI pixel at GUI scale 1 on normal text). Also sets the scale: `scale = height / cellHeightPx`.
  - `ascent`: int, required. Validation rejects `ascent > height` (`validate`: throws an error when `ascent` is greater); `ascent` may be 0 or negative (only `> height` is checked, no lower bound).
  - `chars`: required, an array of strings (rows); every row must have the same length, rows and the first row must not be empty (`validateDimensions`). Each character is one codepoint in the grid; a codepoint of 0 (`\u0000`) leaves that cell unused. Duplicate codepoints log "Codepoint '{}' declared multiple times in {}" and the later one wins.
- Space provider (`SpaceProvider$Definition`): `{"type": "space", "advances": {"\uF000": 0.25, "\uF010": -0.25}}`. Keys are codepoints, values are floats in font units; negative values are allowed. A space glyph has no texture and only advances the cursor (`EmptyGlyph` with `GlyphInfo.simple(advance)`). Vanilla uses it for the normal space (4 units) and ZWNJ (`\u200c`, 0).

### 2. Selecting the font and using it in a boss bar

- Font is a text style property: Adventure `Style.font(Key)`, so `Component.text(...).style(s -> s.font(Key.key("infinityengine", "bossbar")))` or per child component. Vanilla JSON style field is `"font": "<ns>:<name>"`. On the client, `Font.getGlyph(codepoint, style)` reads `style.getFont()` and gets a glyph from that font's set; `Font.width` walks the same styles through `StringSplitter.stringWidth`, so a custom-font glyph contributes its own advance to the width.
- Boss bar name is an Adventure `Component` and uses the same text path: `BossHealthOverlay.extractRenderState` takes `event.getName()` (`Component`), measures with `minecraft.font.width(component)` and draws with `GuiGraphicsExtractor.text(font, component, x, y, -1)`. So a custom font in the boss bar name is honoured by the client.
- Boss bar title is **one line** drawn with normal GUI text scale (not the title-screen x4). Draw position (GUI px, before GUI scale): `x = guiWidth / 2 - width / 2` (integer divisions), `y = barY - 9`, where `barY` starts at 12 for the first bar and each later bar adds `10 + font.lineHeight` = 19. `width` is `Mth.ceil(StringSplitter.stringWidth(component))`. Newlines are not split: the component is passed straight to `prepareText`, so use one line only.
- The boss bar title call passes `drawShadow = true`. Shadow colour rules (`Font$PreparedTextBuilder.getShadowColor`): if the style has a shadow colour, it is used (0 means none: `hasShadow()` is `shadowColor != 0`, vanilla `Style.NO_SHADOW = 0`); otherwise if `drawShadow` it uses `ARGB.scaleRGB(colour, 0.25f)`; otherwise 0. Disable the shadow on glyph art with Adventure `style.shadowColor(ShadowColor.none())` (`ShadowColor.none()` has value 0; `StyleSetter.shadowColor(ARGBLike)` exists on both `Style` and `Style.Builder` in adventure-api 5.2.0). Paper serializes this as `shadow_color` in `AdventureCodecs`.

### 3. Glyph geometry and advance math (confirmed)

- Image split (`BitmapProvider$Definition.load`): `cellWidth = imageWidth / rowLength`, `cellHeight = imageHeight / rowCount`; cells are evenly sized; an image that does not divide exactly leaves a remainder (make it divide evenly).
- `scale = height / cellHeight` (JSON `height` over cell pixel height).
- Actual width (`getActualGlyphWidth`): scans the cell's columns from right to left across all rows; `actualWidth` = rightmost column that has any non-zero luminance or alpha, plus 1. An all-transparent cell gives 0.
- Advance = `int(0.5 + actualWidth * scale) + 1` (truncated to int after adding 0.5, then +1). With `scale = 1`, a glyph of opaque width `W` advances `W + 1`.
- Drawn quad size in font units: width `cellWidth * scale`, height `height` (the full cell, including transparent padding); left bearing 0.
- Vertical position: `GlyphBitmap.getTop() = 7 - bearingTop`, and for a bitmap glyph `bearingTop = ascent`. `BakedSheetGlyph` draws the glyph's top at `y + up` where `up = getTop()` and `y` is the draw anchor passed to `Font.prepareText`. So **glyph top = textY + 7 - ascent**, and bottom = top + `height` (font units = GUI px at scale 1). This matches the skill's "glyph top = textY + 7 - ascent".
- Horizontal placement: each glyph is drawn at the running cursor `x` (in font units), then the cursor advances by its advance. `space` glyphs move the cursor by their float advance (negative allowed). Characters with width 0 (for example ZWNJ as a zero-advance space) can be used as no-op separators.
- Because `Font.width` sums the same advances, the boss bar centring (`guiWidth/2 - width/2`) depends on the sum of every glyph advance, including negative spaces. Keep the total advance the same on every update, or the bar shifts horizontally.
- A working cell rule for a 1:1 atlas (`height = cellHeight`, `scale = 1`): give each cell one fully transparent column at the right, so an opaque piece of width `W` sits in a `W + 1` cell and advances exactly `W + 1`; the drawn quad is `W + 1` wide and the transparent column overlaps the next glyph by 1 px.

### 4. Vanilla boss bar geometry and drawing order (for custom bar art)

- `BossHealthOverlay.extractRenderState`: first `nextStratum()`, then for each bar at `x = guiWidth / 2 - 91`, `barY` (12, then +19 per bar): `extractBar(...)`, then the title text.
- `extractBar`: draws the background sprite (`minecraft:textures/gui/sprites/boss_bar/<colour>_background.png`) at `(x, barY)` sized `182 x 5` GUI px, then, if `progress > 0`, the progress sprite (`<colour>_progress.png`) at `(x, barY)` with width `Mth.lerpDiscrete(progress, 0, 182)` and height 5. The colour is `BossEvent.getColor().ordinal()` (PINK, BLUE, RED, GREEN, YELLOW, PURPLE, WHITE); a notched overlay sprite is drawn on top only when the overlay is not `PROGRESS`.
- The title is drawn **after** the bar sprites, so glyphs in the title can paint over the vanilla bar region (`x` centre − 91 .. + 91, rows `barY .. barY + 4`). With `textY = barY - 9 = 3`, a glyph with `ascent = 10` has top at 0 and can span rows 0..17 if `height` is 18 (`ascent <= height` holds: 10 <= 18). A glyph with `ascent = 0`, `height = 8` draws rows 10..17, covering the vanilla 12..16 bar rows. `ascent` may also be negative, e.g. `ascent = -2, height = 5` puts the top at row 12.
- Since the title is one line, text and bar art can share the line vertically: text glyphs with a normal ascent (top at row 3) sit above bar glyphs with a lower top, while horizontal placement uses spaces (positive and negative) so the total advance stays 182 for every health value.
- GUI scale multiplies everything: at 1280x720 with "Auto" the GUI is 427x240 and the bar is 182 GUI px = 546 screen px wide; tests should also check at other scales.

### 5. Tinting and shadows

- Every glyph instance carries the style colour (`GlyphInstance.color` from `Style.getColor`, or the call's colour when none) and a shadow colour. `BakedSheetGlyph.renderChar` draws the shadow pass at `(+shadowOffset, +shadowOffset)` first (default `GlyphInfo.getShadowOffset()` = 1.0), then the glyph. Setting `shadowColor` to none removes the shadow pass.
- Render type depends on the image format: `BitmapProvider`'s `isColored()` is `image.format().components() > 1`. A normal RGBA PNG (4 components) is "colored" and uses `GlyphRenderTypes.createForColorTexture` (`RenderTypes.text`, `GUI_TEXT`); a single-component image uses `createForGrayscaleTexture` (`RenderTypes.textGrayscale`, `GUI_TEXT_GRAYSCALE`). Both pass the style colour into the vertex data (`BakedSheetGlyph.render(..., int color, ...)`). Whether `GUI_TEXT` multiplies an RGBA PNG's RGB by the style colour is not confirmed from bytecode alone; list it under Not confirmed and test in game with white art and a red style colour.

## Sources

- 26.3 client jar (`C:/Users/Landon/AppData/Roaming/.minecraft/versions/fabric-loader-0.20.1-26.3/fabric-loader-0.20.1-26.3.jar`):
  - `net.minecraft.client.gui.font.FontManager` (`FONT_DEFINITIONS = FileToIdConverter.json("font")`, `FontDefinitionFile.CODEC` providers list, `MISSING_FONT`)
  - `net.minecraft.client.gui.font.FontManager$FontDefinitionFile`, `net.minecraft.client.gui.font.providers.GlyphProviderType`
  - `net.minecraft.client.gui.font.providers.BitmapProvider$Definition` (codec fields/defaults, `load`, `getActualGlyphWidth`, `validate`, `validateDimensions`), `BitmapProvider$Glyph`, `BitmapProvider$Glyph$1` (`isColored`, `getBearingTop`)
  - `net.minecraft.client.gui.font.providers.SpaceProvider*` / `com.mojang.blaze3d.font.SpaceProvider` and `$Definition` (map codec, `EmptyGlyph`)
  - `net.minecraft.network.chat.FontDescription` (`CODEC`, `DEFAULT`, `$Resource`)
  - `net.minecraft.client.gui.Font` (`getGlyph`, `prepareText`, `width`), `Font$PreparedTextBuilder` (`accept`, `getShadowColor`, `addGlyph`), `net.minecraft.client.StringSplitter.stringWidth`
  - `com.mojang.blaze3d.font.GlyphBitmap` (`getTop`, `getBottom`, `getRight`), `com.mojang.blaze3d.font.GlyphInfo` (`getAdvance`, `getShadowOffset`)
  - `net.minecraft.client.gui.font.FontTexture.add`, `net.minecraft.client.gui.font.glyphs.BakedSheetGlyph` (`top`, `left`, `renderChar`), `BakedSheetGlyph$GlyphInstance` (`hasShadow`, `activeRight`), `net.minecraft.client.gui.font.GlyphRenderTypes` (`createForGrayscaleTexture`, `createForColorTexture`), `EmptyGlyph`
  - `net.minecraft.client.gui.components.BossHealthOverlay` (`extractRenderState`, `extractBar`, static sprite arrays `boss_bar/<colour>_background|_progress.png`, `boss_bar/notched_*`)
  - `net.minecraft.client.gui.GuiGraphicsExtractor.text(Font, Component, int, int, int)` (calls the overload with `drawShadow = true`)
  - `net.minecraft.network.chat.Style` (`getShadowColor`, `withShadowColor`, `withoutShadow`, `NO_SHADOW = 0`, `getFont`)
  - `assets/minecraft/font/default.json` and `assets/minecraft/font/include/space.json` (vanilla JSON examples)
- `adventure-api-5.2.0.jar`: `net.kyori.adventure.text.format.Style` / `StyleSetter` (`font(Key)`, `shadowColor(ARGBLike)`), `ShadowColor` / `ShadowColorImpl` (`none()` = value 0)
- `server/versions/26.3/paper-26.3.jar`: `io.papermc.paper.adventure.AdventureCodecs` (`shadow_color`, `font` style fields)
- `.claude/skills/resource-packs/SKILL.md` (proven pack format 97 and font-glyph summary; no linked entry files exist in this workspace)

## Proven in game (2026-12-19, Doc.md 8.9, `server/screenshots/ui889/`)

- A bitmap font under `assets/infinityengine/font/` loads and a boss bar name in that font shows its glyphs; the bar box matched the approved mockup (x 366..911, y 0..56 at 1280x720, GUI scale 3).
- `style.shadowColor(ShadowColor.none())` removes the glyph shadow in the boss bar title.
- An RGBA white PNG is tinted by the style colour: white fill glyphs with colour `#C0392B` showed the three fill shades tinted crimson, and with `#8E44AD` tinted violet.
- Negative space advances work (range -250..250); the cursor moved back over the frame and glyphs drew on top of earlier ones. Every state's total advance must match (183 units), or the centred title shifts.
- Overriding `white_background.png` and `white_progress.png` under `assets/minecraft/textures/gui/sprites/boss_bar/` with transparent images hides the vanilla white bar; with boss bar colour `WHITE`, overlay `PROGRESS` and progress 0 no vanilla bar shows through the art.

## Not confirmed

- Whether `ascent` negative values are accepted by the client (the codec and validation allow it; only `ascent > height` is rejected). If the in-game test shows a problem, use `ascent >= 0` with the glyph top at row 10 or lower. (The 8.9 atlas uses ascent 0, so this was not needed.)
- Exact effect of `Mth.lerpDiscrete(progress, 0, 182)` rounding at fractional health (progress steps by 1/182 = about 0.55%); for custom glyph bars the plugin computes its own filled width from health, so the vanilla progress only matters if the vanilla bar is left visible.
- The AI-tell of newlines in the boss bar name: untested; the code path does not split on newlines, so treat the name as one line.
