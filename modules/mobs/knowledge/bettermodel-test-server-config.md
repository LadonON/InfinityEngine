---
title: "BetterModel 3.8.0 on a Paper 26.3 test server, with nothing sent out"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Milestone 0 first server start (2026-12-15): log shows 'BetterModel Plugin is loaded', 'NMS version: V26_R3', 'Platform: Paper'; plugins/BetterModel/config.yml still had the pre-written values after start"
sources:
  - "bettermodel-3.8.0-paper.jar: config.yml and paper-plugin.yml (read with python zipfile)"
  - "https://modrinth.com/plugin/bettermodel (version 3.8.0, Paper build, SHA-512 checked against Modrinth's published hash)"
date: 2026-12-15
---

# BetterModel 3.8.0 on a Paper 26.3 test server, with nothing sent out

Use `bettermodel-3.8.0-paper.jar` (the Paper build, not Bukkit/Spigot). It is a Paper plugin (`paper-plugin.yml`), name `BetterModel`, data folder `plugins/BetterModel/`.

**Write the config before the first start**, so metrics and the version check never run. Copy `config.yml` out of the jar to `plugins/BetterModel/config.yml` and change:

| Key | Default | Test server |
|---|---|---|
| `metrics` | true | false |
| `version-check` | true | false |
| `pack.use-obfuscation` | true | false (readable pack file names) |
| `pack-type` | zip | folder |
| `lerp-frame-time` | 3 (5 if the key is missing) | 1 (also production) |

**`lerp-frame-time` sets how smooth animations look.** BetterModel samples each Blockbench curve every N ticks between keyframes, and the client blends in straight lines between samples. At 3, curved swings look stiff and choppy (about 7 poses a second). At 1 it samples every tick (20 a second). Proven 2026-12-15: the user compared `overhand_toll` and `phase_transition` in game before and after the change and judged 1 smooth. A restart applies it. It costs more transform packets per bone; measure that with `gate_performance`.

Also create `plugins/bStats/config.txt` with `enabled=false`; Paper's own bStats reads the same file.

On start BetterModel merges its defaults into the file (line numbers move) but keeps values already set.

Pitfalls:
- First start downloads its libraries (Kotlin stdlib, cloud, bStats, molang) from Maven Central and the vanilla client jar from Mojang. That is code it needs, not user data, but it needs internet once.
- The console command `bettermodel version` looks up the latest version online even with `version-check: false`. Don't use it as a local check.
- The generated pack goes to `plugins/BetterModel/build/` (the default `build-folder-location: BetterModel/build` is relative to the `plugins/` folder, not the server root). Models go in `plugins/BetterModel/models/`, subfolders allowed; the pack is rebuilt on every start. Proven 2026-12-15: five Vaelen models gave 3,895 files, pack format 97, and `gate_resource_pack` passed.
- Keyframes live only on the server. A change that touches animations alone (key times or values) leaves the generated pack byte-identical (same SHA-1), so it needs a restart but not a new pack for players. Proven 2026-12-15: rebuilding Vaelen with different key thinning gave the same pack SHA-1.
