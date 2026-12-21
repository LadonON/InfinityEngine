"""The tags BetterModel reads at the start of a bone's name."""
from __future__ import annotations

# [source] BetterModel 3.8.0 BoneTags. See modules/mobs/research/BetterModel 3.8.0 Model Loading.md.
BONE_TAGS = {
    "h": "follows the head", "hi": "follows the head, with children",
    "b": "becomes a hitbox", "ob": "becomes a hitbox",
    "p": "becomes a seat", "sp": "becomes a sub-seat",
    "tag": "becomes a nametag", "mtag": "becomes a mob nametag", "ptag": "becomes a player nametag",
    "glow": "renders fullbright",
    "li": "holds the left-hand item", "pli": "holds the left-hand item",
    "ri": "holds the right-hand item", "pri": "holds the right-hand item",
    "cape": "becomes a cape",
    **{t: "maps a player limb" for t in
       ("ph", "pra", "prfa", "pla", "plfa", "phip", "pw", "pc", "prl", "prfl", "pll", "plfl")},
}


def split_tags(name: str) -> tuple[list[str], str]:
    """BetterModel's BoneTagRegistry.parse: leading tags, then the rest as the name.

    Lowercased; at least one part always stays as the name, so "h_glow" is tag h, name glow.
    """
    parts = name.lower().split("_")
    while parts and parts[-1] == "":
        parts.pop()
    tags: list[str] = []
    for part in parts:
        if part in BONE_TAGS and len(tags) < len(parts) - 1:
            tags.append(part)
        else:
            break
    return tags, "_".join(parts[len(tags):])
