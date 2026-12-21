# Blightbone Hound: decisions

Answered by the user on 2026-12-16, during the milestone 7 reuse test.

## Animations

The model has only `idle` (4.0 s) and `walk` (1.2 s). No attack or death animation.

- PLACEHOLDER attack: `bite` plays `idle` once, with damage on the idle's first jaw snap (1.76-1.92 s). Replace it when the model gets a real `bite`.
- No death animation: the hound dies without one and is removed after the corpse time.

## Stats ("mini-boss" preset)

| | Value |
|---|---|
| Health | 160 HP |
| Armor | 8 |
| Knockback resistance | 0.9 |
| `bite` | 9 damage, range 0-4 blocks, cooldown 2.5 s |

AI ranges, turn speed, recover and corpse time are the schema defaults.

## Hitbox

RAVAGER scaled to the top of the back (3.75 blocks), so the box is about 3.3 wide. It covers the torso; the head and tail stick out. The model is 3.1 x 4.3 x 8.3 blocks, and no vanilla type has a long footprint.

## Walk speed

1.07 blocks per second, measured: the planted paw in `walk` moves 0.86 px a tick back along the body.

## Textures (built copy only)

- Glow texture renamed to `blightbone_hound_glow_e.png`.
- 2,591 faint glow pixels (alpha 8) made opaque in their own colour.

## Skull glow (2026-12-17)

In game the skull and jaw glow bone-coloured at night, with a few green flecks on the teeth; the render shows them green. The user chose to keep it as it is.
