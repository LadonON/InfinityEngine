# dry_run_crate: in-game checks (2026-12-19)

**Nothing here was run. Every check is NOT DONE, and there are no results or screenshots.**

Reasons, used in the tables:

- **R1**: the test server, RCON, the game client and bots were off limits; another session was using them.
- **R2**: there is no built model. `content/mobs/dry_run_crate/models/` doesn't exist, so these checks couldn't run even with the server free.
- **R3**: `mob.yml` still has `TODO`s (`base`, `model`, `stats`, `walk-speed`, `ai.aggro-range`), which disable the mob.

Source column: **skill** means the command form is in `modules/mobs/skills/complex-mobs/`. **source** means the skill doesn't have it, or not for props, and it was read from `IeCommand.java`. Vanilla commands and tool calls not in the skill are marked **added**.

## Names to fill in

| Name | Value |
|---|---|
| `<model>` | The built model's name. Not known yet. |
| `<pid>` | The prop id that `/ie place` returns |
| `<player>` | The client's player name, from `list` |

`/ie` and vanilla commands go through `server_command`.

## Test pad

The brief says `arena: none`, so this is only a floor to stand the crate on. It is in the air away from spawn and inside one chunk. The coordinates are my choice and unchecked; make sure the area is empty first. The crate stands on one raised block because `/ie cam` would otherwise put the player's feet in the floor.

```
forceload add 1000 1000
fill 995 198 995 1006 198 1006 minecraft:stone
setblock 1000 199 1000 minecraft:stone
```

## Before placing

| # | Check | Command | Expected | Source | Status |
|---|---|---|---|---|---|
| 1 | Model reaches the server | `infinity mobtool sync dry_run_crate`, then `server_restart` | The model is listed, no BetterModel error in `server_logs` | skill | NOT DONE: R1, R2 |
| 2 | Pack is in bounds and valid | `infinity mobtool pack`, then `gate_resource_pack mobs` | Nothing outside -16..32; the gate passes | skill | NOT DONE: R1, R2 |
| 3 | Pack is served, client joins | `resourcepack_build_and_serve mobs`, then `client_join` | Joined with the pack | skill | NOT DONE: R1, R2 |
| 4 | Starting counts | `/ie stats`, `/ie list live` | Write down `props`, `trackers`, `displays` | skill | NOT DONE: R1 |

## Placing and looking

| # | Check | Command | Expected | Source | Status |
|---|---|---|---|---|---|
| 5 | Prop places, idle looping | `/ie place <model> world 1000.5 200 1000.5 0 1 idle` | An id, and `bones` above 0 | source | NOT DONE: R1, R2 |
| 6 | It is live | `/ie list live` | A row with `kind: prop`, `shown: true` | skill | NOT DONE: R1, R2 |
| 7 | Creative, not spectator | `gamemode creative <player>` | Done before any screenshot | skill | NOT DONE: R1 |
| 8 | Five sides by day | `time set noon`; `/ie cam <pid> front 3 <player>`, `client_screenshot`; repeat for `back`, `left`, `right`, `top` | Plain planks, darker edges, no missing or purple-black texture | skill (distance 3 and noon are mine) | NOT DONE: R1, R2 |
| 9 | Five sides at night | `time set midnight`, then as 8 | No part glows | skill | NOT DONE: R1, R2 |
| 10 | Size | Place a vanilla block beside it, `setblock 1002 200 1000 minecraft:oak_planks`, then `/ie cam <pid> front 3 <player>`, `client_screenshot` | 1 block wide and high | added | NOT DONE: R1, R2 |
| 11 | Idle frames | `/ie pose <pid> idle 0 <player>`, `client_screenshot`; repeat at 0.5, 1.0, 1.5 and 2.0. Wait for the pose to reach its frame. | The lid moves; 0 and 2.0 match; nothing clips. A pose can land one tick off. | skill | NOT DONE: R1, R2 |
| 12 | Idle length | `/ie pose <pid> idle 2.05` | Refused; the error gives the length as 2 s | source | NOT DONE: R1, R2 |
| 13 | Idle runs again | `/ie pose <pid> off`, then `/ie play <pid> idle` | Reply has `mode: loop`, `seconds: 2` | skill; `play` from source | NOT DONE: R1, R2 |
| 14 | Feel of the rattle | The user watches it | The user's call, not judged here | skill | NOT DONE: R1, R2 |
| 15 | Survives a restart | `server_restart`, `/ie list live` | Same id and position, `shown: true`; rattle still playing when the client rejoins | source | NOT DONE: R1, R2 |
| 16 | Log | `server_logs` | No exceptions or stack traces | skill | NOT DONE: R1 |

Screenshots would go to `server/screenshots/dry_run_crate/<label>.png`, where `client_screenshot` saves them.

## Only if the crate becomes a mob

`mob.yml` is written as a mob, while the brief says prop. A placed prop doesn't use `mob.yml`. If it is to be a mob:

| # | Check | Command | Expected | Source | Status |
|---|---|---|---|---|---|
| 17 | Definition loads | `/ie validate dry_run_crate` | `valid: true`, no errors | skill | NOT DONE: R1, R2, R3 |
| 18 | Idle length and bones | `/ie info dry_run_crate` | `idle` 2 s, no attacks or effects | skill | NOT DONE: R1, R2, R3 |
| 19 | Spawns | `/ie spawn dry_run_crate world 1000.5 200 1000.5 0 --no-ai` | An id; remove the prop first | skill | NOT DONE: R1, R2, R3 |
| 20 | Hitbox | `/ie debug <iid> hitbox` | About 1 x 1 | skill | NOT DONE: R1, R2, R3 |
| 21 | Dies and clears | `/ie kill <iid>`, then `/ie stats` | Removed after the corpse time; counts back to check 4 | skill | NOT DONE: R1, R2, R3 |

## Doesn't apply

- Forced attacks, damage shapes, `/ie hits`: the brief has no attacks.
- Phases: none. Death: a prop has none; `/ie kill` takes only mobs.
- Bot fight: there is nothing to fight. Server difficulty only matters for damage.

## Clean up

Not done and not needed, because nothing was placed. After a real run:

```
/ie remove <pid>
/ie stats
fill 995 198 995 1006 200 1006 minecraft:air
forceload remove 1000 1000
```

`/ie stats` should match check 4. Don't use `/ie remove all`: it also deletes every placed prop and every other session's mobs from the server.
