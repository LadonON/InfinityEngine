# Spawn rules and arenas

`spawns/<id>.yml` brings a mob in where and when you want, separate from `mob.yml`, so one mob can appear in many places. The file name is the id: lowercase letters, digits and `_`. The files go in the plugin's `spawns/` folder (`server/plugins/infinityengine/spawns/` on the test server). A bad file disables only itself and lists its errors in `/ie spawns`.

## Example

```yaml
mob: vaelen                          # required: an id from mob.yml
where: { world: world, point: [3000, 150, 3000], yaw: 90 }
when: { player-enters: arena }       # player-enters, timer, redstone; leave out for command only
count: 1                             # mobs per trigger, 1 to 12
limit: 1                             # alive at once, 1 to 50
respawn: 20                          # seconds a dead one's place stays empty, 0 for none
conditions: { time: night, players: { min: 1, max: 4, within: 20 } }
arena: [[2992, 150, 2992], [3008, 160, 3008]]
```

## Keys

| Key | Values |
|---|---|
| `mob` | Required. The id of the mob to bring in. |
| `where` | Required. `world` plus one of: `point: [x, y, z]` with optional `yaw`; `box: [[x, y, z], [x, y, z]]`; or `center: [x, y, z]` with `radius` (1 to 64). Every side of a box is 1 to 256 blocks. In a box or radius mobs scatter over floors found from the top (radius: from 4 above to 8 below the center) and face a random way. A radius can land on a roof up to 4 blocks above the center, so use a box indoors. `count` above 1 needs a box or radius. |
| `when` | `player-enters: <radius>` or `player-enters: arena` or `player-enters: [[x, y, z], [x, y, z]]`; `timer: <seconds>`; `redstone: [x, y, z]` (fires when the block goes from unpowered to powered; the block can itself be a lever, button or wire, or be powered by a neighbour; one already powered at load doesn't fire). Leave it out to spawn only with the command. |
| `count` | Mobs each trigger brings in, 1 to 12, default 1. |
| `limit` | Alive at once, including mobs on their way and dead ones waiting to respawn, 1 to 50, default `count`. |
| `respawn` | Seconds a dead mob's place stays empty, 0 to 2,592,000, default 0. Wall-clock time: it keeps counting while the server is down. Changing it doesn't shorten a delay already running. |
| `conditions` | `time: day` (23000 to 13000 world ticks), `night` (13000 to 23000), or `[from, to]` (may wrap past midnight); `players: { min, max, within }` counts living players in survival or adventure within `within` blocks (default 32) of `where`. |
| `arena` | A box `[[x, y, z], [x, y, z]]`. Mobs from this spawn can't leave it: dashes, leaps, blinks, pathfinding and knockback stop at its edge; a player more than 1 block outside isn't targeted, and their hits do nothing; portals and boats are cancelled. Infinity Engine mobs they summon are held in too, but vanilla ones are only placed inside and can walk out. It must hold the mob's whole hitbox, and an exact point must fit inside. |

An unknown key or bad value is an error naming the file and key.

## Commands

| Command | Does |
|---|---|
| `/ie spawns [list [page]]` | Every spawn with its triggers, count, limit, alive count and any error. |
| `/ie spawns info <id>` | World, place, triggers, count, limit, respawn, arena, alive, respawning, and what the last trigger did (`last`). |
| `/ie spawns enable <id>`, `disable <id>` | Turns it on or off. Already spawned mobs stay. Disabled spawns stay disabled after a restart. |
| `/ie spawns trigger <id> [--force]` | Sets it off by hand. `--force` skips conditions, the respawn delay and being disabled, but never the limit. |

## Test it

1. Put the spawn file in `server/plugins/infinityengine/spawns/`, then `/ie refresh` (or `server_restart`). `/ie spawns` lists it, or its errors.
2. `/ie spawns trigger <id>`: the reply gives `on-their-way` and `refused`. `/ie spawns info <id>` shows `alive` and `last`.
3. Test a player trigger by moving the player in and out with `/tp`. Only the moment of entering counts: someone who stays inside doesn't set it off again, so to fight again after the `respawn` delay they must leave and come back (or add a `timer`). A player already inside when the file loads, is edited or is enabled does count as entering.
4. Test an arena: fight it at the edge, or `/ie move` it outside and read the refusal.
5. Spawned mobs are never saved: a chunk unload or a restart clears them, and the next trigger brings new ones. `/ie refresh` keeps them, and an edited `arena` applies to them at once. What survives a restart is which spawns are off and the respawn deadlines (`spawn-state.yml`, written by the plugin, not by hand).

Proven details are in `modules/mobs/knowledge/mob-spawns-26-3.md`. `limits.spawns` (default 200) caps how many files load.
