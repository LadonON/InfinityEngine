# Cinderwake Stage 9 test plan

Status: draft, offline. Nothing in this plan has been run on the server or client yet.

## 1. First-live checks (after approvals and shared-server confirmation)

1. Confirm no other tool is using the shared test server or client (`server_status`, then ask the user).
2. Build/export already checked offline. In live: place the arena at the planned spot only after checking it is unused, then deploy.
3. Sync, pack, gate the resource pack, and restart the server. Never `/reload`.
4. Launch the signed-in Fabric client when the user is ready, join, confirm:
   - the resource pack loads;
   - Cinderwake spawns and is visible, grounded, facing the right way, with phase 1 amber seams and eyes;
   - night visibility and no missing textures;
   - the Cinderwake Arena menu opens, shows the two separated buttons, Enter teleports to the arena entry and closes, Close dismisses the menu.
5. Compare the screenshots with the approved v3 renders and the approved menu layout.

## 2. Animation and pose checks

Use `/ie pose <iid> <animation> <seconds> <player>` for each requested animation and save screenshots:
- idle: slow chest movement, feet planted.
- walk: heavy and planted, no foot sliding; check walk-speed against 0.67 b/s.
- bite: pull back to about 0.6 s, snap at about 0.74 s.
- tail_sweep: front feet planted, tail wound for about 0.9 s, swing around 1.0 to 1.18 s.
- cinder_breath (phase 2): head lowered, throat and breath glow bright for about 1.2 s, then cone.
- phase_roar: raised-head pose at the 200 HP transition.
- death: legs buckle, chest settles, head drops and holds.

## 3. Combat checks

Use `/ie validate cinderwake`, then `/ie debug <iid> damage` and `/ie attack <iid> <attack> <player>`:
- bite: 8 damage, 3.5-block frontal reach, 3 s cooldown, both phases.
- tail_sweep: 10 damage, 5-block sweep, 6 s cooldown, both phases; check the 240-degree arc and height.
- cinder_breath: 12 damage on one hit only, 8-block frontal cone, 8 s cooldown, phase 2 only, no lingering fire and no repeated damage.
- phase change at 200 HP: `/ie phase` and real damage; model swaps at 200 HP under phase_roar, invulnerable during the swap, phase 2 orange glow visible.
- death and cleanup: `/ie kill <iid>`; death holds, body is removed after the corpse time, `/ie stats` shows nothing left; boss bar and any glow/effect disappear.
- Measure the fight with 3 bots, then 6 bots, recording bot count and behavior; test with the server difficulty noted (damage scales with difficulty).

## 4. Gates and evidence

Save under `content/mobs/cinderwake/tests/` and `server/screenshots/cinderwake/`:
- menu open, tooltip/hover, Enter result, Close result;
- spawn views front/side/back/three-quarter day and night;
- each animation's key frames;
- `/ie hits` output for each attack and phase change;
- bot smoke run with 3 then 6 bots (count, behavior, duration, result);
- `gate_resource_pack mobs`, `gate_performance` (against a same-bot-count no-mob baseline), `gate_memory`, `gate_thread_safety`;
- tick time / MSPT before, during and after;
- cleanup proof (`/ie stats`, `/ie list live`).

## 5. Load target

The project target is 50 to 100 players. Do not claim that from 3 to 6 bots. Once the single-boss fight is tuned and the shared machine state is checked, run the load runner at the project target with separate bot processes if needed, and record actual bot counts, behavior and machine state for each run.

## 6. Handoff / postmortem

Record traps with `infinity task trap`, decisions in `decisions.md`, and write the postmortem with `infinity task postmortem cinderwake --write` after the verified checkpoint. Stop before Stage 10.
