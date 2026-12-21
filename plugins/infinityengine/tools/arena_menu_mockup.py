"""Render the proposed Cinderwake Arena menu mockup from original procedural pixel art.

Usage: python plugins/infinityengine/tools/arena_menu_mockup.py
Writes layouts/cinderwake_arena-mockup-open.png, -hover.png and -compare.png.
All art here is original: no Minecraft textures or fonts are copied.
"""
import json
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / "layouts"
PACK = ROOT / "resourcepacks" / "infinityengine" / "assets" / "infinityengine"
S = 3                      # GUI scale
W, H = 1280, 720
GW, GH = 427, 240          # GUI pixels at 1280 x 720 and scale 3

# Original 16x16 icons, drawn pixel by pixel.
ENTER_ICON = [
    "................",
    "..############..",
    ".#GGGGGGGGGGGG#.",
    ".#GCCCCCCCCCCG#.",
    ".#GCCCCCCCCCCG#.",
    ".#GCCCCCCCCCCG#.",
    ".#GCCAAAAAACCG#.",
    ".#GCCAYYYYACCG#.",
    ".#GCCAYYYYACCG#.",
    ".#GCCAYYYYACCG#.",
    ".#GCCAAAAAACCG#.",
    ".#GCCCCCCCCCCG#.",
    ".#GCCCCCCCCCCG#.",
    ".#GCCCCCCCCCCG#.",
    "..#GGGGGGGGGG#..",
    "................",
]
CLOSE_ICON = [
    "................",
    "..############..",
    ".#SSSSSSSSSSSS#.",
    ".#SSSSSSSSSSSS#.",
    ".#SSRRSSSSRRSS#.",
    ".#SSSRRSSRRSSS#.",
    ".#SSSSRRRRSSSS#.",
    ".#SSSSSRRSSSSS#.",
    ".#SSSSSRRSSSSS#.",
    ".#SSSSRRRRSSSS#.",
    ".#SSSRRSSRRSSS#.",
    ".#SSRRSSSSRRSS#.",
    ".#SSSSSSSSSSSS#.",
    ".#SSSSSSSSSSSS#.",
    "..#SSSSSSSSSS#..",
    "................",
]

PALETTE = {
    ".": None,
    "#": (40, 34, 30),
    "G": (138, 111, 82),
    "C": (38, 30, 25),
    "A": (255, 154, 38),
    "Y": (255, 214, 120),
    "S": (46, 42, 42),
    "R": (201, 57, 43),
}


def icon_image(rows):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            col = PALETTE[ch]
            if col:
                px[x, y] = (*col, 255)
    return img


def font(size):
    for name in ("consolab.ttf", "DejaVuSans-Bold.ttf", "arialbd.ttf"):
        for folder in ("C:/Windows/Fonts", "/usr/share/fonts/truetype/dejavu"):
            path = Path(folder) / name
            if path.exists():
                return ImageFont.truetype(str(path), size)
    return ImageFont.load_default()


F_TITLE = font(8 * S)
F_TOOL = font(7 * S)
F_SMALL = font(5 * S)


def rect(draw, box, fill=None, outline=None, width=1):
    x0, y0, x1, y1 = [v * S for v in box]
    if fill:
        draw.rectangle((x0, y0, x1 - 1, y1 - 1), fill=fill)
    if outline:
        draw.rectangle((x0, y0, x1 - 1, y1 - 1), outline=outline, width=width * S)


def slot_box(index):
    col, row = index % 9, index // 9
    return 134 + col * 18, 53 + row * 18, 134 + col * 18 + 18, 53 + row * 18 + 18


def draw_background(img):
    draw = ImageDraw.Draw(img)
    for y in range(H):
        t = y / H
        r = int(22 + 20 * (1 - abs(t - 0.55)))
        g = int(19 + 13 * (1 - abs(t - 0.55)))
        b = int(20 + 10 * (1 - abs(t - 0.55)))
        draw.line((0, y, W, y), fill=(r, g, b))
    # faint furnace glow behind the GUI
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for rr, a in ((360, 10), (300, 14), (240, 18), (180, 22)):
        gd.ellipse((W // 2 - rr, H // 2 - rr * 0.65, W // 2 + rr, H // 2 + rr * 0.65),
                   fill=(255, 120, 30, a))
    img.alpha_composite(glow)


def draw_panel(img):
    draw = ImageDraw.Draw(img)
    # dim arena silhouettes, original procedural shapes
    for k in range(9):
        x = 60 + k * 145
        draw.polygon([(x, 640), (x + 55, 720), (x - 20, 720)], fill=(16, 15, 17, 255))
    # GUI panel
    rect(draw, (126, 37, 302, 203), fill=(48, 42, 38), outline=(18, 14, 12), width=2)
    rect(draw, (129, 40, 299, 200), fill=(36, 31, 28), outline=(92, 75, 58), width=1)
    # title
    title = "Cinderwake Arena"
    tw = draw.textlength(title, font=F_TITLE)
    draw.text((W / 2 - tw / 2, 44 * S), title, font=F_TITLE, fill=(239, 226, 196))


def draw_slots(img, hover=None):
    draw = ImageDraw.Draw(img)
    for i in range(27):
        x0, y0, x1, y1 = slot_box(i)
        hot = i == hover
        rect(draw, (x0, y0, x1, y1), fill=(28, 26, 28) if not hot else (46, 40, 36),
             outline=(14, 12, 12) if not hot else (255, 174, 66), width=1)
        rect(draw, (x0 + 1, y0 + 1, x1 - 1, y1 - 1), outline=(58, 52, 48) if not hot else (255, 214, 120), width=1)
    # inert player inventory rows (not part of the menu buttons)
    for row in range(4):
        for col in range(9):
            x0, y0 = 134 + col * 18, 121 + row * 18
            rect(draw, (x0, y0, x0 + 18, y0 + 18), fill=(27, 25, 27), outline=(15, 13, 13), width=1)
    # buttons: Enter arena in slot 11, Close in slot 15, three empty slots between
    for index, rows in ((11, ENTER_ICON), (15, CLOSE_ICON)):
        x0, y0, _, _ = slot_box(index)
        ic = icon_image(rows).resize((16 * S, 16 * S), Image.Resampling.NEAREST)
        img.alpha_composite(ic, ((x0 + 1) * S, (y0 + 1) * S))
    if hover is not None:
        x0, y0, x1, y1 = slot_box(hover)
        # tooltip box to the right of the hovered slot, kept inside the window
        tx, ty = x1 + 4, y0 - 6
        label = "Enter arena" if hover == 11 else "Close"
        sub = "Teleport to the arena entry" if hover == 11 else "Dismiss the menu"
        box = (tx, ty, tx + 156, ty + 30)
        rect(draw, box, fill=(25, 19, 30), outline=(94, 64, 158), width=1)
        draw.text((tx * S + 3 * S, ty * S + 2 * S), label, font=F_TOOL, fill=(255, 255, 255))
        draw.text((tx * S + 3 * S, ty * S + 13 * S), sub, font=F_SMALL, fill=(190, 190, 200))


def draw_notes(img):
    draw = ImageDraw.Draw(img)
    lines = [
        "GUI 176 x 166, scaled 3x",
        "Title: Cinderwake Arena",
        "Slot 11 (row 2, col 3): Enter arena",
        "Slot 15 (row 2, col 7): Close",
        "Slots 12-14 empty: 3-slot gap",
        "Lower 4 rows: inert inventory",
    ]
    y = 40
    for ln in lines:
        draw.text((16, y), ln, font=F_SMALL, fill=(188, 178, 164))
        y += 14 * S // 2


def make(state):
    img = Image.new("RGBA", (W, H), (18, 17, 19, 255))
    draw_background(img)
    draw_panel(img)
    draw_slots(img, hover=11 if state == "hover" else None)
    draw_notes(img)
    if state == "hover":
        draw = ImageDraw.Draw(img)
        x0, y0, x1, y1 = slot_box(11)
        draw.rectangle(((x0 + 1) * S - 3, (y0 + 1) * S - 3, (x1 - 1) * S + 2, (y1 - 1) * S + 2),
                       outline=(255, 214, 120), width=2 * S)
    return img.convert("RGB")


def write_item_assets():
    """Write the same 16 x 16 icons and their item-model files into the project pack."""
    (PACK / "textures" / "item").mkdir(parents=True, exist_ok=True)
    (PACK / "models" / "item").mkdir(parents=True, exist_ok=True)
    (PACK / "items").mkdir(parents=True, exist_ok=True)
    for name, rows in (("arena_enter", ENTER_ICON), ("arena_close", CLOSE_ICON)):
        icon_image(rows).save(PACK / "textures" / "item" / f"{name}.png")
        (PACK / "models" / "item" / f"{name}.json").write_text(json.dumps({
            "parent": "minecraft:item/generated",
            "textures": {"layer0": f"infinityengine:item/{name}"},
        }, indent=2) + "\n", encoding="utf-8")
        (PACK / "items" / f"{name}.json").write_text(json.dumps({
            "model": {"type": "minecraft:model", "model": f"infinityengine:item/{name}"},
        }, indent=2) + "\n", encoding="utf-8")


def main():
    OUT.mkdir(exist_ok=True)
    open_img = make("open")
    hover_img = make("hover")
    open_img.save(OUT / "cinderwake_arena-mockup-open.png")
    hover_img.save(OUT / "cinderwake_arena-mockup-hover.png")
    compare = Image.new("RGB", (W * 2, H))
    compare.paste(open_img, (0, 0))
    compare.paste(hover_img, (W, 0))
    compare.save(OUT / "cinderwake_arena-mockup-compare.png")
    write_item_assets()
    print("wrote mockups to", OUT, "and item assets to", PACK)


if __name__ == "__main__":
    main()
