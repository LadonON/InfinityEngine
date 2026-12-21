# Postmortem for workflow_v2

Task opened 2026-12-20. [Task log](task.json)

## Time by stage

Times run from job start to report or failure. Jobs can overlap. Older jobs without stage labels are grouped by agent.

| Stage or agent | Finished jobs with timing | Total recorded time |
|---|---:|---:|
| renderer | 3 | 5h 47m 16s |
| modeller | 1 | 3m 01s |
| integrator | 1 | 4m 13s |
| load-tester | 2 | 5h 54m 39s |
| arena-tester | 2 | 5h 40m 49s |

## Jobs

| Job | Stage or agent | Agent | Status | Recorded time |
|---:|---|---|---|---:|
| 1 | renderer | renderer | checked | 7m 21s |
| 2 | modeller | modeller | checked | 3m 01s |
| 3 | integrator | integrator | checked | 4m 13s |
| 4 | load-tester | load-tester | checked | 5h 38m 33s |
| 5 | arena-tester | arena-tester | checked | 5h 38m 34s |
| 6 | renderer | renderer | checked | 5h 38m 34s |
| 7 | arena-tester | arena-tester | checked | 2m 15s |
| 8 | load-tester | load-tester | checked | 16m 06s |
| 9 | renderer | renderer | checked | 1m 21s |

## Review cycles

| Item | Versions | Revisions | Latest version |
|---|---:|---:|---|
| idle | 1 | 0 | v1, approval pending |
| walk | 2 | 1 | v2, approved |

## Findings

- Three jobs were reported together at 18:59 after starting at 13:20. Those intervals include delayed reporting. The separately logged live diagnostic took 2m 15s and the final load checks took 16m 06s.
- The Hound walk needed one review revision to show all four paw contacts. The approved walk digest was unchanged. Idle day and night renders still await review.
- The initial Hound export lost muzzle highlights even though its screenshot diff passed. Whole-cube emissive mapping restored the highlights, with a 0.223% difference in the corrected comparison. The standard approval check and final client run remain pending.
- The earlier Vaelen survival fight ended in 104.475s with 508 strikes and zero hit-log gaps. The creative-camera diagnostic exercised six attacks, phase two and death. Its pose stills leave impact alignment unverified.
- The first mixed load gate included an extra mob and scattered bots. The controlled run kept 25 idle bots, five hounds, five Vaelens and 355 displays for 60s. Median and p95 tick times were 7.3 ms and 8.9 ms. The 50- and 100-bot runs each measured one idle Vaelen for 30s.

[Verification evidence](verification.md)

[Decisions](decisions.md)

[Review history](review/history.json)
