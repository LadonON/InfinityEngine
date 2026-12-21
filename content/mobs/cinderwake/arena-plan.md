# Cinderwake test arena plan (offline draft)

Status: **planned only**. No server command has been run. The shared server is untouched until the user confirms it is free.

- Shape: 32 x 32 flat floor with a visible floor boundary (edge wall or border), no hazards or obstacles.
- Planned world location: `world`, center `[5200, 150, 5200]` (an unused spot to check after confirmation). Floor spans x 5184..5216 and z 5184..5216 at y = 150.
- Boss spawn: center `[5200, 150, 5200]`, facing the entry (yaw 180).
- Player entry: `[5200, 150, 5188]`, 12 blocks from the center, facing the boss (yaw 0).
- Camera position: `[5216, 152, 5184]` looking at the center, high enough to see the whole body and the floor edge. A second side camera may be used for animation checks.
- Boundary: raised one-block border or tinted floor edge around the 32 x 32 floor. Combat floor stays empty.
- Bots: start with 3 combat-capable bots for tuning, then 6. Record the exact bot count and behavior for every run. The project target is 50 to 100 players; that stays the load-test target and must not be described as tested by a 3-bot run.
- Reset: remove live Cinderwake instances with `/ie kill` or `/ie remove <iid>` (not `/ie remove all`), clear the arena volume back to flat floor, and re-trigger the spawn.

## Planned setup commands (do not run until cleared)

```
/forceload add 5184 5184
/fill 5184 150 5184 5216 150 5216 minecraft:stone_bricks
/fill 5184 151 5184 5216 151 5184 minecraft:polished_blackstone_bricks
/fill 5184 151 5216 5216 151 5216 minecraft:polished_blackstone_bricks
/fill 5184 151 5184 5184 151 5216 minecraft:polished_blackstone_bricks
/fill 5216 151 5184 5216 151 5216 minecraft:polished_blackstone_bricks
/setworldspawn 5200 150 5188
```

The spawn file sits at `content/mobs/cinderwake/spawns/cinderwake.yml`. Do not sync it to the server until the location is checked and the user confirms the server is free.
