# Infinity Engine V2 milestones 1–7

Paper 26.3, 20 December 2026. Paths starting with `build/` or `server/` are relative to the workspace root.

| Milestone | Evidence |
|---|---|
| 1. Modules | Doctor checked two modules. All 23 core tests passed. The original agent exercise is in [dry_run_crate](../dry_run_crate/task.json). |
| 2. Review | [Walk v2](review/walk_v2_contacts.png) shows the requested four contacts. The approved digest matches the shipped model. [Review history](review/history.json) |
| 3. Export | The hound adapter in `build/workflow_export/hound.py` preserves the original whole-cube emissive material. The export passed lint with no warnings. Build retained 139 cubes and all 1,179 keys without repairs. The measured walk speed was 1.06 blocks/s against 1.07 configured. All six staff impacts fell within their configured windows. The dash uses a separate movement curve. [Build](../../../build/check7/build-report.json) · [Analysis](../../../build/check7/v.json) |
| 4. Handoff | Diagnostic handoff passed. The [corrected export](../../../server/screenshots/handoff/8ee8b28b.png) differed by 0.223% from the [shipped model](../../../server/screenshots/handoff/8e523cae.png). A prior export lost the muzzle highlights despite passing the 5% threshold. Both sampled pixels now match. The [attack recording](../../../build/check7/live/video/fight.mp4) produced 43 samples on four sheets. Four stillness flags arose in a sequence that included deliberate poses. The standard approval check and final client run remain pending. |
| 5. Fight | The [earlier survival fight](../../../build/fight2/fight.md) took 104.475 seconds, with 508 strikes, 10 bot deaths and no gaps in the hit log. The new [arena run](../../../build/check7/live/evidence.md) exercised all six attacks, the phase change and death with a creative camera. |
| 6. Load | A fresh 50-bot test with one Vaelen held 19.9985 TPS and added 0.133 ms per tick to the plugin task. The prior [100-bot run](../../../build/mobtool/load/vaelen/100-idle-1797792606898106500.json) held 19.9983 TPS. Both used 46 displays over 30 seconds with idle viewers. |
| 7. Engine | All 245 Java tests ran without failures or skips. Six spawn tests now cover previously skipped paths. The spawn-state writer finishes before test cleanup. All 97 mobtool tests passed. All three deployed definitions validated. The Astronomer's intentionally wide turn still carries an advisory. Its projectile expires after three seconds. |

## Server gates

The mixed run used five hounds and five Vaelens with 25 idle bots for 60 seconds. The first run failed with bots spread across arenas and an extra Astronomer. The second passed after gathering the bots. The third kept ten mobs and 355 displays throughout. All 25 bots joined and none dropped. The saved baseline records the scenario but omits coordinates.

| Tick times in ms | Median | p95 | Worst |
|---|---:|---:|---:|
| Idle | 1.0 | 1.1 | 28.7 |
| hounds-25-ac | 11.7 | 14.1 | 36.2 |
| [First run](../../../build/check7/load/perf1.json) | 15.6 | 20.8 | 163.6 |
| [Relocation](../../../build/check7/load/perf2.json) | 7.4 | 11.9 | 56.1 |
| [Controlled run](../../../build/check7/load/perf3.json) | 7.3 | 8.9 | 49.4 |

| [Memory](../../../build/check7/load/memory.json) | Warmup | First sample | Final |
|---|---:|---:|---:|
| Heap in MB | 398 | 403 | 397 |
| Listeners | 47 | 47 | 47 |
| Scheduled tasks | 4 | 4 | 4 |

[Thread safety](../../../build/check7/load/thread.json) found no issues across 86 files and 6,356 log lines. The combined pack passed all 13,089 reference checks. The HUD directory is an input to that pack. The original pack SHA-1 was restored after the comparison.

Cleanup reused the shared test double and sorted imports. The snapshot check preserved 245 passing tests and the public API of 177 classes. The subsequent build, test run and deployment passed. The server had no live test mobs or bots at the final definition check.
