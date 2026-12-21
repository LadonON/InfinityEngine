---
title: "Reviewing one animation revision at a time"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Hound walk review history, contact sheet and task approval in content/mobs/workflow_v2 (2026-12-20); ReviewTest.test_only_changed_clip_renders_and_notes_stay_with_their_version and ReviewTest.test_approval_checks_source_and_new_render_withdraws_it"
sources:
  - "modules/mobs/tools/mobtool/mobtool/review.py"
  - "content/mobs/workflow_v2/review/history.json"
date: 2026-12-20
---

# Reviewing one animation revision at a time

Run `infinity mobtool review render <task> <bbmodel> <animation>` for the clip under review. Use `--contact` with times in seconds to show specific footfalls. The Hound's second walk review added a sheet at 0.3, 0.6, 0.9 and 1.2 seconds. Its animation digest stayed the same because the requested change was to the review material.

Log a timestamped note with `infinity mobtool review note <task> <animation> <seconds> <words>`. The note stays on the revision the user saw. After the user approves the latest revision, record their words with `infinity mobtool review approve <task> <animation> <words>`. Approval checks the current model against the reviewed digest. Rendering a new revision withdraws the clip's earlier approval. Rendering another clip leaves the existing clip's review history intact.
