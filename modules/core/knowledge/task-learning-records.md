---
title: "Recording workflow traps and reviewing stage timing"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "LearningTest in modules/core/tools/infinity/tests/test_infinity.py and generated content/mobs/workflow_v2/postmortem.md with two recorded traps"
sources:
  - "modules/core/tools/infinity/infinity/learning.py"
  - "content/mobs/workflow_v2/task.json"
  - "content/mobs/workflow_v2/review/history.json"
date: 2026-12-20
---

# Recording workflow traps and reviewing stage timing

Use `infinity task trap` with an existing task, a local module skill and a file that shows the failure or fix. Link the before and after evidence with repeated `--evidence` arguments when both are available. Reuse the trap ID within the same skill to revise its row. Existing rows outside the recorder's table stay where they are.

Label jobs with `--stage` when starting them. `infinity task postmortem` groups stage-labelled jobs together and groups older jobs by agent. The report shows elapsed time from start to report or failure. If a report was filed late, use a timestamped test run to measure the work itself. In the V2 task, three jobs had recorded intervals of over five hours because they reported together at 18:59. The separately logged live diagnostic ran for 2m 15s.

Review counts come from the saved review history. The Hound had two walk versions and one idle version. The two walk versions shared a digest because the second version added a contact sheet for review.
