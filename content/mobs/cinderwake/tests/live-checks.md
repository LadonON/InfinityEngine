# Cinderwake Stage 9 live checks (2026-12-20)

Server: local Paper test server, Minecraft 26.3 / pack format 97. Shared server and client were confirmed free by the user ("All is approved") before any live action. Nothing was uploaded anywhere.

## Build, sync and pack

- `infinityengine` 0.3.0 built in 6.5 s and deployed to `server/plugins/infinityengine.jar`; no build problems.
- `infinity mobtool sync cinderwake`: 2 models copied, `mob.yml` copied, bone paths written for `cinderwake_phase1` and `cinderwake_phase2`.
- `infinity mobtool pack`: 4,288 files, 3,380 models, merged `resourcepacks/infinityengine`, 0 conflicts, 0 elements outside -16..32, 0 missing sounds.
- `gate_resource_pack mobs`: **pass**, packFormat 97 = expected 97; checked fonts 1, models 3,380, itemDefinitions 730, references 13,401. Two `minecraft:` references were not checked because no client jar was found.
- Port 8765 was already held by the local `mcflow-server` node process. `resourcepack_build_and_serve mobs` rewrote `.mcflow/packs/mobs.zip` (new SHA-1 `64fe73d727e891134712a8f4cca5fc83af78ae97`) and then failed with `EADDRINUSE`. I wrote that SHA-1 into `resource-pack=` and `resource-pack-sha1=` in `server/server.properties` and restarted the server; the real client joined and loaded the pack. The node process was not killed.
- Server started in 10 s with no problems. Log: `Loaded 4 mobs, 0 disabled, 0 props, bone paths for 7 models`; `Loaded 2 spawns, 0 with errors`.
- `/ie validate cinderwake`: `valid: true`, errors `[]`, warnings `[]`.
- `/ie info cinderwake`: health 400, 0 phases? no: 1 phase change at 200 HP to `cinderwake_phase2` under `phase_roar` (swap-at 0.95 s, invulnerable), hitbox 2.5 x 4.0, 21 bones, animations idle 2.4 loop, walk 1.8 loop, bite 1.6, tail_sweep 2.4, cinder_breath 2.6, phase_roar 2.4, death 2.8 hold; attacks bite 8 @ 0.70-0.85 arc range 0-3.5 cooldown 3 s, tail_sweep 10 @ 1.00-1.20 arc range 0-5 cooldown 6 s, cinder_breath 12 @ 1.30-1.40 arc range 0-8 cooldown 8 s phase 2 only; ambient tint `#ff8080 for 0.5s`.

## Arena setup

- Location checked before building: `execute if block` showed air at center y=150, corners y=149 and top y=165 after `forceload add 5184 5184 5216 5216`; clearing y=150..166 over x/z 5184..5216 returned `No blocks were filled`.
- Built a 32 x 32 floor at x/z 5184..5215: `fill ... 5184 148 5184 5215 149 5215 stone_bricks` = 2,048 blocks; polished blackstone border at y=150: 32 + 32 + 30 + 30 = 124 blocks. Floor top y=150.
- Spawn file `content/mobs/cinderwake/spawns/cinderwake.yml` updated to point `[5200.5, 150, 5200.5]` yaw 180, arena box `[[5184,150,5184],[5216,166,5216]]`, respawn 30, `player-enters: arena`. Copied to `server/plugins/infinityengine/spawns/cinderwake.yml`. `/ie spawns info cinderwake` loads with alive 0, last nothing yet.
- Spawn triggers on a living survival/adventure player entering the box. In creative mode it stayed `last: nothing yet`; after `/gamemode survival Doom_950` it fired `player-enters: 1 on their way` and spawned the first Cinderwake.

## Menu (real client and bot)

- Real client joined as `Doom_950`, loaded the pack without missing textures. `client_screen` after `/arena menu`: ContainerScreen title `Cinderwake Arena`, slots 11 `Enter arena` (paper, 1) and 15 `Close` (paper, 1), custom icons drawn from `infinityengine:arena_enter` and `infinityengine:arena_close` item models.
- Screenshot: `server/screenshots/cinderwake/arena-menu-open.png` (copied to `tests/screenshots/`). The client window is 854 x 480, not 1280 x 720; layout matches the approved spec at that window size.
- Bot `MenuBot` joined at world spawn (survival). `/arena menu` opened window id 1, title `Cinderwake Arena`, type `minecraft:generic_9x3`, items at slots 11 and 15 with names `Enter arena` and `Close` (italic disabled, white). Click slot 11: window null, position became `[5200.5, 150, 5188.5]`, yaw 0. Reopened `/arena menu` and clicked slot 15: window null, no teleport.
- Menu permission `infinityengine.arena` default true; `/arena` and `/arena menu` both open it; non-player sender gets `Only a player can open the arena menu.`

## Live model, animations and combat

- Pack loaded on real client; screenshots: front idle day, side idle day, side idle night, bite impact, tail sweep impact, phase 2 roar front day, phase 2 cinder breath impact, death pose, after-death cleanup, arena spawn entry day.
- Night check: model stays visible at midnight; amber throat/eye seams read; no missing textures.
- Phase 1 AI fight against survival bot `MenuBot` and creative `Doom_950`: `/ie hits` showed `tail_sweep` 10, `bite` 8, no `cinder_breath` (5 hits on Doom_950 while creative, then 3 hits on MenuBot: tail_sweep 10, bite 8, bite 8). Boss bar `Cinderwake, the Kiln Drake` showed at range.
- `/ie phase 8c55c23e 2`: from 1 to 2, health 200; state recover; boss bar changed to phase 2 orange; phase 2 model showed bright orange throat/chest and same silhouette; screenshot `phase2-roar-front-day.png`. Posed `cinder_breath` at 1.35 s with `/ie pose`: bright `breath_glow` at the lowered head, screenshot `phase2-cinder-breath-impact.png`.
- Phase 2 AI with survival Bot at 5.3 blocks in front: `/ie hits` tick 4783 `cinder_breath` 12 damage, health 13 -> 1; total hits 10, no repeated cone hit or lingering damage after it.
- `/ie kill 8c55c23e`: state dead, death animation played; screenshot `death-pose.png` shows buckled legs and dropped head; boss bar gone. After 7 s: `/ie stats` mobs 0, effects 0, attacks 0, bars 0, bar-viewers 0, trackers 0, displays 0; `/ie list live` empty; screenshot `after-death-cleanup.png`. Spawn showed `respawning:[8]` then cleared; after 30 s and a player entering, new mob spawned (`82a06cfa`, health 400).
- Second controlled pose run: idle, bite at 0.75 s, tail_sweep at 1.1 s with screenshots.
- Three-bot fight smoke (MenuBot, ArenaBot1, ArenaBot2 teleported into arena, all survival; Doom_950 creative): a manually spawned Cinderwake `81e0cdb6` plus the spawn-triggered `b2d56833` were alive at once (manual spawn bypasses the spawn limit; this was a test artifact). Over 18 s `/ie hits 81e0cdb6` showed 5 hits: tail_sweep 10 (ArenaBot1), bite 8 kill (ArenaBot1), tail_sweep 10 (MenuBot), bite 8 (MenuBot), tail_sweep 10 kill (MenuBot). Two bots died and respawned at world spawn; ArenaBot2 was not hit. Both mobs were then killed and all bots disconnected.
- MenuBot earlier died once to two bites and respawned at world spawn; this is expected on death, not a menu fault.
- Server logs after live checks: no exceptions or ERROR lines from the plugin. One `Netty NIO IO` WARN (`Failed to deliver packet ... StacklessClosedChannelException`) occurred when the memory gate disconnected bots; no plugin stack trace.

## Gates

- **Performance** (`gate_performance`, baseline `cinderwake-load`, 10 bots, behavior `use_feature`, featureCommand `/arena menu`, featureClose `sneak`, 30 s):
  - Baseline run: pass; idle median 6.4 ms, p95 11.5 ms; load median 10.7 ms, p95 19.3 ms, worst tick 105.4 ms; 10 joined, 72 menu opens/closes, 0 kicks.
  - Same run with Cinderwake live (`e5f2809a` spawned with AI near the creative player): pass; idle median 6.1 ms, p95 6.4 ms; load median 10.3 ms, p95 15.3 ms, worst tick 77.9 ms; 10 joined, 73 menu opens/closes, 0 kicks; regression -0.4 ms (-3.74%) against baseline.
- **Memory** (`gate_memory infinityengine`, botsPerCycle 2, cyclesPerStep 1, cycleSeconds 5, featureCommand `/arena menu`, featureClose `sneak`): pass, leaks [], problems []; cycles 3; heap used 561 / 559 / 561 MB; `ArenaMenu` 1 / 1 / 1, `ArenaMenu$Menu` 1 / 1 / 1, `RegisteredListener` 49 / 49 / 49, `CraftTask` 4 / 4 / 4, all shown classes constant. A first attempt with larger cycles hit the client's MCP request timeout after it had finished and disconnected its bots; the shorter rerun returned the result above.
- **Thread safety** (`gate_thread_safety infinityengine`): pass; 87 files scanned, 0 static findings; 735 log lines, 0 runtime findings.
- **Resource pack**: `gate_resource_pack mobs` pass (see above).

## MCP server and tests

- `infinity humanize snapshot infinityengine`: 248 passing tests, 179 public classes; `check`: unchanged.
- `toktoken index:update .`: 25 changed/new files indexed (4 changed, 21 added).

## Not run / limits

- 50 to 100 player load target was **not** run. The largest swarm here was 10 bots (menu open/close behavior); the fight smoke used 3 bots.
- Real mouse clicking in the client was not automated; the real client showed the menu and the bot clicked both slots. Escape key close was not separately recorded (the bot tested Close and Enter-close; the window closed normally).
- Menus/UI screenshot uses the client's 854 x 480 window, not the 1280 x 720 layout reference.
- No third-party service, upload or spark profile was used.
