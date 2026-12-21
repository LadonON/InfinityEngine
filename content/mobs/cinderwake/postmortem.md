# Postmortem for cinderwake

Task opened 2026-12-20. [Task log](task.json)

## Time by stage

Times run from job start to report or failure. Jobs can overlap. Older jobs without stage labels are grouped by agent.

| Stage or agent | Finished jobs with timing | Total recorded time |
|---|---:|---:|
| models | 1 | 0s |
| review | 1 | 0s |
| config | 1 | 0s |
| plan | 1 | 0s |
| handoff | 1 | 0s |
| menu | 1 | 0s |
| live-tests | 1 | 1s |
| record | 1 | 0s |

## Jobs

| Job | Stage or agent | Agent | Status | Recorded time |
|---:|---|---|---|---:|
| 1 | models | modeller | checked | 0s |
| 2 | review | renderer | checked | 0s |
| 3 | config | integrator | checked | 0s |
| 4 | plan | arena-tester | checked | 0s |
| 5 | handoff | recorder | checked | 0s |
| 6 | menu | integrator | checked | 0s |
| 7 | live-tests | arena-tester | checked | 1s |
| 8 | record | recorder | checked | 0s |

## Review cycles

| Item | Versions | Revisions | Latest version |
|---|---:|---:|---|
| bite | 1 | 0 | v1, approved |
| cinder_breath | 1 | 0 | v1, approved |
| death | 1 | 0 | v1, approved |
| idle | 1 | 0 | v1, approved |
| phase_roar | 1 | 0 | v1, approved |
| tail_sweep | 1 | 0 | v1, approved |
| walk | 1 | 0 | v1, approved |

## Findings

- Live client and bot checks passed for the arena menu, phase change, cinder_breath one-hit damage and death cleanup.
- Performance passed against the 10-bot baseline with no regression; memory and thread-safety gates passed.
- 50-100 player load target was not run; largest swarm was 10 bots.
- Pack serve port 8765 was already held by a local mcflow-server node process; updating server.properties to the new zip SHA-1 and restarting worked.

[Decisions](decisions.md)

[Review history](review/history.json)
