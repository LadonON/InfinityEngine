"""Infinity Engine boss bar art: original pixel art and layout mockups.

The same geometry runs in three places: the font glyphs the resource pack
carries, the string the plugin builds, and the mockups in layouts/.
The layout spec is layouts/boss_bar.layout.md.

Run from the workspace root:
    python plugins/infinityengine/tools/bossbar_art.py pack      # font, atlas and transparent vanilla sprites
    python plugins/infinityengine/tools/bossbar_art.py mockups
    python plugins/infinityengine/tools/bossbar_art.py all
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
LAYOUTS = ROOT / "layouts"
PACK = ROOT / "resourcepacks" / "infinityengine"
GLYPH_TABLE = ROOT / "plugins" / "infinityengine" / "src" / "main" / "resources" / "bossbar-glyphs.txt"

# ---- font codepoints (shared with ui/BossBarText.java through GLYPH_TABLE) ----

CELL_W, CELL_H = 183, 19       # every glyph cell; art is left-aligned and top-aligned by bar row
ASCENT = 10                    # glyph top = titleY(3) + 7 - ascent = 0
SPACE_BASE = 0xE000
SPACE_MIN, SPACE_MAX = -250, 250
FRAME_CP, FILL_CP, GEM_CP = 0xF000, 0xF001, 0xF002
TEXT_BASE = 0xF100
WHITE = (255, 255, 255, 255)

# ---- geometry (GUI pixels, 1 font unit = 1 GUI pixel) ----------------------

BAR_W, BAR_H = 182, 19
FILL_W, FILL_H = 8, 5
FILL_CELL_H = 7           # height of a fill glyph cell; art sits in rows 2..6
FILL_TOP = 12             # art row of the fill inside the bar
FILL_LEFT = 2             # first slot left edge inside the bar
FILL_PITCH = 9            # 8 px of art plus the bitmap advance's 1 px
SEGMENTS = 20
TITLE_Y = 3               # the client draws a boss bar title at barY - 9
TITLE_ASCENT = 10         # glyph top = TITLE_Y + 7 - ascent = 0 for the frame
FILL_ASCENT = 0           # glyph top = TITLE_Y + 7 = 10; art rows 2..6 -> 12..16
TOTAL_ADVANCE = 183       # 182 px of frame plus the bitmap advance's 1 px

# ---- colours ---------------------------------------------------------------

OUTLINE = (26, 18, 16, 255)
HIGHLIGHT = (138, 111, 82, 255)
SHADOW = (74, 56, 42, 255)
PANEL = (36, 27, 22, 255)
PANEL_LINE = (44, 33, 27, 255)
TROUGH = (20, 15, 13, 255)
SLOT = (45, 35, 29, 255)
SLOT_SHADE = (25, 18, 15, 255)
IVORY = (239, 226, 196, 255)
RIVET = (217, 199, 163, 255)
PHASE1 = (192, 57, 43)      # crimson
PHASE2 = (142, 68, 173)     # violet


def frame() -> Image.Image:
    """The 182 x 19 backdrop glyph: outline, bevel, name panel and 20 empty slots."""
    im = Image.new("RGBA", (BAR_W, BAR_H), (0, 0, 0, 0))
    px = im.load()
    for y in range(BAR_H):
        for x in range(BAR_W):
            corner = (x in (0, BAR_W - 1)) and (y in (0, BAR_H - 1))
            if corner:
                continue
            if x in (0, BAR_W - 1) or y in (0, BAR_H - 1):
                px[x, y] = OUTLINE
            elif y == 1 or (x == 1 and 1 < y < BAR_H - 2):
                px[x, y] = HIGHLIGHT
            elif y == BAR_H - 2 or x == BAR_W - 2:
                px[x, y] = SHADOW
            elif (y & 1) == 0:
                px[x, y] = PANEL
            else:
                px[x, y] = PANEL_LINE
    # recessed name panel, rows 2..11
    for x in range(8, 174):
        px[x, 2] = SHADOW
        px[x, 11] = SHADOW
    for y in range(3, 11):
        px[8, y] = SHADOW
        px[173, y] = SHADOW
    # bone rivets
    for cx in (4, 177):
        px[cx, 2] = RIVET
        px[cx, 3] = RIVET
    # trough outline and 20 slots
    for x in range(FILL_LEFT - 1, FILL_LEFT + SEGMENTS * FILL_PITCH):
        px[x, FILL_TOP - 1] = OUTLINE
        px[x, FILL_TOP + FILL_H] = HIGHLIGHT
    for i in range(SEGMENTS):
        x0 = FILL_LEFT + i * FILL_PITCH
        px[x0 - 1, FILL_TOP - 1] = OUTLINE
        px[x0 - 1, FILL_TOP + FILL_H] = HIGHLIGHT
        for x in range(x0, x0 + FILL_W):
            for y in range(FILL_TOP, FILL_TOP + FILL_H):
                px[x, y] = SLOT_SHADE if y == FILL_TOP else SLOT
    return im


def fill_segment() -> Image.Image:
    """An 8 x 7 glyph cell whose rows 2..6 are the white fill (tinted in game)."""
    im = Image.new("RGBA", (FILL_W, FILL_CELL_H), (0, 0, 0, 0))
    px = im.load()
    for x in range(FILL_W):
        for row in range(FILL_H):
            y = row + 2
            if row == 0:
                px[x, y] = (255, 255, 255, 255)
            elif row == FILL_H - 1:
                px[x, y] = (176, 176, 176, 255)
            else:
                px[x, y] = (235, 235, 235, 255)
    return im


def gem() -> Image.Image:
    """A 5 x 5 phase accent gem, white so the phase colour tints it."""
    im = Image.new("RGBA", (5, 5), (0, 0, 0, 0))
    rows = [".XXX.", "XXXXX", "XXXXX", "XXXXX", ".XXX."]
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c == "X":
                im.putpixel((x, y), (255, 255, 255, 255))
    return im


# ---- the project's 5 x 7 pixel font (original) -----------------------------

GLYPHS = {
    "A": [".XXX.", "X...X", "X...X", "XXXXX", "X...X", "X...X", "X...X"],
    "B": ["XXXX.", "X...X", "X...X", "XXXX.", "X...X", "X...X", "XXXX."],
    "C": [".XXXX", "X....", "X....", "X....", "X....", "X....", ".XXXX"],
    "D": ["XXXX.", "X...X", "X...X", "X...X", "X...X", "X...X", "XXXX."],
    "E": ["XXXXX", "X....", "X....", "XXXX.", "X....", "X....", "XXXXX"],
    "F": ["XXXXX", "X....", "X....", "XXXX.", "X....", "X....", "X...."],
    "G": [".XXXX", "X....", "X....", "X.XXX", "X...X", "X...X", ".XXXX"],
    "H": ["X...X", "X...X", "X...X", "XXXXX", "X...X", "X...X", "X...X"],
    "I": ["XXXXX", "..X..", "..X..", "..X..", "..X..", "..X..", "XXXXX"],
    "J": ["..XXX", "...X.", "...X.", "...X.", "...X.", "X..X.", ".XX.."],
    "K": ["X...X", "X..X.", "X.X..", "XX...", "X.X..", "X..X.", "X...X"],
    "L": ["X....", "X....", "X....", "X....", "X....", "X....", "XXXXX"],
    "M": ["X...X", "XX.XX", "X.X.X", "X.X.X", "X...X", "X...X", "X...X"],
    "N": ["X...X", "XX..X", "X.X.X", "X..XX", "X...X", "X...X", "X...X"],
    "O": [".XXX.", "X...X", "X...X", "X...X", "X...X", "X...X", ".XXX."],
    "P": ["XXXX.", "X...X", "X...X", "XXXX.", "X....", "X....", "X...."],
    "Q": [".XXX.", "X...X", "X...X", "X...X", "X.X.X", "X..X.", ".XX.X"],
    "R": ["XXXX.", "X...X", "X...X", "XXXX.", "X.X..", "X..X.", "X...X"],
    "S": [".XXXX", "X....", "X....", ".XXX.", "....X", "....X", "XXXX."],
    "T": ["XXXXX", "..X..", "..X..", "..X..", "..X..", "..X..", "..X.."],
    "U": ["X...X", "X...X", "X...X", "X...X", "X...X", "X...X", ".XXX."],
    "V": ["X...X", "X...X", "X...X", "X...X", "X...X", ".X.X.", "..X.."],
    "W": ["X...X", "X...X", "X...X", "X.X.X", "X.X.X", "X.X.X", ".X.X."],
    "X": ["X...X", "X...X", ".X.X.", "..X..", ".X.X.", "X...X", "X...X"],
    "Y": ["X...X", "X...X", ".X.X.", "..X..", "..X..", "..X..", "..X.."],
    "Z": ["XXXXX", "....X", "...X.", "..X..", ".X...", "X....", "XXXXX"],
    "0": [".XXX.", "X...X", "X..XX", "X.X.X", "XX..X", "X...X", ".XXX."],
    "1": ["..X..", ".XX..", "..X..", "..X..", "..X..", "..X..", ".XXX."],
    "2": [".XXX.", "X...X", "....X", "...X.", "..X..", ".X...", "XXXXX"],
    "3": ["XXXX.", "....X", "....X", ".XXX.", "....X", "....X", "XXXX."],
    "4": ["...X.", "..XX.", ".X.X.", "X..X.", "XXXXX", "...X.", "...X."],
    "5": ["XXXXX", "X....", "XXXX.", "....X", "....X", "X...X", ".XXX."],
    "6": [".XXX.", "X....", "X....", "XXXX.", "X...X", "X...X", ".XXX."],
    "7": ["XXXXX", "....X", "...X.", "..X..", "..X..", "..X..", "..X.."],
    "8": [".XXX.", "X...X", "X...X", ".XXX.", "X...X", "X...X", ".XXX."],
    "9": [".XXX.", "X...X", "X...X", ".XXXX", "....X", "....X", ".XXX."],
    " ": [".....", ".....", ".....", ".....", ".....", ".....", "....."],
    ",": [".....", ".....", ".....", ".....", ".....", "..X..", ".X..."],
    ".": [".....", ".....", ".....", ".....", ".....", "..X..", "..X.."],
    "-": [".....", ".....", ".....", "XXXXX", ".....", ".....", "....."],
    ":": [".....", "..X..", "..X..", ".....", "..X..", "..X..", "....."],
    "'": ["..X..", "..X..", ".....", ".....", ".....", ".....", "....."],
    "!": ["..X..", "..X..", "..X..", "..X..", "..X..", ".....", "..X.."],
    "%": ["XX..X", "XX.X.", "...X.", "..X..", ".X...", ".X.XX", "X..XX"],
    "/": ["....X", "....X", "...X.", "..X..", ".X...", "X....", "X...."],
    "(": ["...X.", "..X..", ".X...", ".X...", ".X...", "..X..", "...X."],
    ")": [".X...", "..X..", "...X.", "...X.", "...X.", "..X..", ".X..."],
}


def text_width(text: str) -> int:
    return sum(6 for _ in text) - 1 if text else 0


def draw_text(im: Image.Image, text: str, x: int, y: int, colour: tuple[int, int, int, int],
              shadow: bool = False) -> None:
    """Draw pixel-font text one GUI pixel per texel. In the bar, x is the glyph left edge."""
    if shadow:
        for dx, dy in ((1, 1),):
            for i, ch in enumerate(text):
                gx = x + i * 6 + dx
                gy = y + dy
                for ry, row in enumerate(GLYPHS[ch]):
                    for rx, c in enumerate(row):
                        if c == "X":
                            im.putpixel((gx + rx, gy + ry), (40, 40, 40, 255))
    for i, ch in enumerate(text):
        gx = x + i * 6
        for ry, row in enumerate(GLYPHS[ch]):
            for rx, c in enumerate(row):
                if c == "X":
                    im.putpixel((gx + rx, y + ry), colour)


# ---- layout rules shared with the plugin -----------------------------------

def lit_segments(progress: float) -> int:
    progress = max(0.0, min(1.0, progress))
    return sum(1 for i in range(SEGMENTS) if progress > i / SEGMENTS)


def name_left(name_width: int) -> int:
    """Name left edge inside the bar; the panel is x 9..172, centred."""
    return (BAR_W - name_width) // 2


def paint_bar(bar: Image.Image, name: str, progress: float, colour: tuple[int, int, int]) -> None:
    """Compose a bar at 1 GUI px per pixel: frame, tinted gems, name, fill."""
    bar.alpha_composite(frame())
    tint = white_tinted(gem(), colour)
    bar.alpha_composite(tint, (6, 4))
    bar.alpha_composite(tint, (BAR_W - 11, 4))
    draw_text(bar, name, name_left(text_width(name)), 4, IVORY)
    lit = white_tinted(fill_segment(), colour)
    for i in range(lit_segments(progress)):
        bar.alpha_composite(lit, (FILL_LEFT + i * FILL_PITCH, FILL_TOP - 2))


def white_tinted(img: Image.Image, colour: tuple[int, int, int]) -> Image.Image:
    """What the game does to a white glyph glyph tinted by a text colour."""
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    src, dst = img.load(), out.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = src[x, y]
            if a:
                w = r / 255.0
                dst[x, y] = (int(colour[0] * w), int(colour[1] * w), int(colour[2] * w), a)
    return out


def scaled(canvas: Image.Image, img: Image.Image, x: int, y: int, scale: int) -> None:
    canvas.alpha_composite(img.resize((img.width * scale, img.height * scale), Image.NEAREST),
                           (x * scale, y * scale))


def bar_state(name: str, progress: float, colour: tuple[int, int, int]) -> Image.Image:
    bar = Image.new("RGBA", (BAR_W, BAR_H), (0, 0, 0, 0))
    paint_bar(bar, name, progress, colour)
    return bar


def blank_screen() -> Image.Image:
    """A plain 1280 x 720 backdrop standing in for the game world."""
    im = Image.new("RGBA", (1280, 720), (34, 39, 48, 255))
    px = im.load()
    for y in range(720):
        shade = int(34 + 10 * y / 720)
        for x in range(1280):
            px[x, y] = (shade, shade + 5, shade + 14, 255)
    return im


def mockup_bar(state: str, filename: str) -> None:
    screen = blank_screen()
    if state == "full":
        bar = bar_state("VAELEN, THE TIDE", 1.0, PHASE1)
    elif state == "phase1":
        bar = bar_state("VAELEN, THE TIDE", 0.65, PHASE1)
    else:
        bar = bar_state("VAELEN, THE DROWNED", 0.28, PHASE2)
    gui_w = 427
    x_gui = gui_w // 2 - 91
    scaled(screen, bar, x_gui, 0, 3)
    screen.convert("RGB").save(LAYOUTS / filename)


def mockup_compare() -> None:
    screen = Image.new("RGBA", (1280, 720), (34, 39, 48, 255))
    rows = [
        ("FULL HEALTH, PHASE 1", bar_state("VAELEN, THE TIDE", 1.0, PHASE1)),
        ("65% HEALTH, PHASE 1", bar_state("VAELEN, THE TIDE", 0.65, PHASE1)),
        ("28% HEALTH, PHASE 2", bar_state("VAELEN, THE DROWNED", 0.28, PHASE2)),
        ("0% HEALTH, PHASE 1", bar_state("VAELEN, THE TIDE", 0.0, PHASE1)),
    ]
    y = 20
    for label, bar in rows:
        draw_text_scaled(screen, label, 40, y, (190, 196, 206, 255), 2, False)
        screen.alpha_composite(bar.resize((BAR_W * 3, BAR_H * 3), Image.NEAREST), (40, y + 30))
        y += 170
    screen.convert("RGB").save(LAYOUTS / "boss_bar-mockup-compare.png")


def mockup_nametag() -> None:
    screen = blank_screen()
    # stand-in for a mob and its floating name/health; vanilla text is 1 font px = 1 GUI px
    # (3 screen px at GUI scale 3). The mockup uses the project pixel font as a stand-in.
    cx = 640
    name = "BLIGHTBONE HOUND"
    hp = "82 / 100"
    nw = text_width(name) * 3
    hw = text_width(hp) * 3
    nx = cx - nw // 2
    draw_text_scaled(screen, name, nx, 280, (255, 255, 255, 255), 3, True)
    draw_text_scaled(screen, hp, cx - hw // 2, 280 + 12 * 3, (85, 255, 85, 255), 3, True)
    # dark block stand-in for the mob body, labelled in the spec as a placeholder
    for yy in range(380, 520):
        for xx in range(cx - 110, cx + 110):
            screen.putpixel((xx, yy), (78, 70, 62, 255) if (xx + yy) % 7 else (92, 84, 74, 255))
    screen.convert("RGB").save(LAYOUTS / "boss_bar-mockup-nametag.png")


def draw_text_scaled(im: Image.Image, text: str, x: int, y: int, colour: tuple[int, int, int, int],
                     scale: int, shadow: bool) -> None:
    layer = Image.new("RGBA", (text_width(text) + 2, 9), (0, 0, 0, 0))
    draw_text(layer, text, 0, 1, colour, shadow)
    im.alpha_composite(layer.resize((layer.width * scale, layer.height * scale), Image.NEAREST), (x, y))


# ---- the resource pack font and the glyph table the plugin reads -----------------

def cell_frame() -> Image.Image:
    cell = Image.new("RGBA", (CELL_W, CELL_H), (0, 0, 0, 0))
    cell.alpha_composite(frame(), (0, 0))
    return cell


def cell_fill() -> Image.Image:
    cell = Image.new("RGBA", (CELL_W, CELL_H), (0, 0, 0, 0))
    cell.alpha_composite(fill_segment(), (0, FILL_TOP - 2))
    return cell


def cell_gem() -> Image.Image:
    cell = Image.new("RGBA", (CELL_W, CELL_H), (0, 0, 0, 0))
    cell.alpha_composite(gem(), (0, 4))
    return cell


def cell_text(ch: str) -> Image.Image:
    cell = Image.new("RGBA", (CELL_W, CELL_H), (0, 0, 0, 0))
    for ry, row in enumerate(GLYPHS[ch]):
        for rx, c in enumerate(row):
            if c == "X":
                cell.putpixel((rx, 4 + ry), WHITE)
    return cell


def actual_width(cell: Image.Image) -> int:
    """Rightmost opaque column + 1, the same measure the client's bitmap font uses."""
    px = cell.load()
    for x in range(cell.width - 1, -1, -1):
        for y in range(cell.height):
            if px[x, y][3]:
                return x + 1
    return 0


def write_pack() -> None:
    """Writes the font atlas, its JSON and the transparent vanilla white-bar sprites, plus the plugin's table."""
    cells: list[tuple[str, int, Image.Image]] = [
        ("FRAME", FRAME_CP, cell_frame()),
        ("FILL", FILL_CP, cell_fill()),
        ("GEM", GEM_CP, cell_gem()),
    ]
    glyph_rows: list[tuple[int, int, int]] = []
    for i, ch in enumerate(GLYPHS):
        cell = cell_text(ch)
        cp = TEXT_BASE + i
        cells.append(("TEXT", cp, cell))
        glyph_rows.append((ord(ch), cp, actual_width(cell) + 1))

    atlas = Image.new("RGBA", (CELL_W * len(cells), CELL_H), (0, 0, 0, 0))
    for i, (_, _, cell) in enumerate(cells):
        atlas.alpha_composite(cell, (i * CELL_W, 0))
    textures = PACK / "assets" / "infinityengine" / "textures" / "font"
    textures.mkdir(parents=True, exist_ok=True)
    atlas.save(textures / "bossbar.png")

    chars = "".join(chr(cp) for _, cp, _ in cells)
    advances = {chr(SPACE_BASE + (adv - SPACE_MIN)): float(adv)
                for adv in range(SPACE_MIN, SPACE_MAX + 1)}
    font = {"providers": [
        {"type": "bitmap", "file": "infinityengine:font/bossbar.png", "height": CELL_H, "ascent": ASCENT,
         "chars": [chars]},
        {"type": "space", "advances": advances},
    ]}
    fonts = PACK / "assets" / "infinityengine" / "font"
    fonts.mkdir(parents=True, exist_ok=True)
    (fonts / "bossbar.json").write_text(json.dumps(font, ensure_ascii=True, separators=(",", ":")),
                                        encoding="utf-8")

    # Transparent overrides for the white vanilla bar only; other colours keep their vanilla sprites.
    sprites = PACK / "assets" / "minecraft" / "textures" / "gui" / "sprites" / "boss_bar"
    sprites.mkdir(parents=True, exist_ok=True)
    blank = Image.new("RGBA", (182, 5), (0, 0, 0, 0))
    for name in ("white_background.png", "white_progress.png"):
        blank.save(sprites / name)

    GLYPH_TABLE.parent.mkdir(parents=True, exist_ok=True)
    lines = ["# Generated by plugins/infinityengine/tools/bossbar_art.py pack; do not edit by hand.",
             f"SPACE {SPACE_MIN} {SPACE_MAX} {SPACE_BASE}",
             f"FRAME {FRAME_CP}", f"FILL {FILL_CP}", f"GEM {GEM_CP}"]
    lines += [f"GLYPH {ch:04X} {cp} {advance}" for ch, cp, advance in glyph_rows]
    GLYPH_TABLE.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"wrote {len(cells)} glyphs to {PACK.relative_to(ROOT)} and {GLYPH_TABLE.relative_to(ROOT)}")


def main(argv: list[str]) -> int:
    if len(argv) != 2 or argv[1] not in ("mockups", "pack", "all"):
        print("usage: bossbar_art.py mockups|pack|all")
        return 2
    if argv[1] in ("pack", "all"):
        write_pack()
    if argv[1] in ("mockups", "all"):
        LAYOUTS.mkdir(exist_ok=True)
        mockup_bar("full", "boss_bar-mockup-full.png")
        mockup_bar("phase1", "boss_bar-mockup-phase1.png")
        mockup_bar("phase2", "boss_bar-mockup-phase2.png")
        mockup_compare()
        mockup_nametag()
        print("wrote 5 mockups to layouts/")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
