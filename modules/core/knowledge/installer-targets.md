---
title: "Selecting Codex, Claude Code or local development in an InfinityEngine checkout"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "CodexTest.test_install_targets and CodexTest.test_install_prompt_and_launcher on Windows, Python 3.14"
sources:
  - "modules/core/tools/infinity/install.py"
  - "modules/core/tools/infinity/tests/test_infinity.py"
date: 2026-12-20
---

# Installer targets

The launcher and the workspace have separate destinations. The installer puts the launcher in the directory selected by `--to` and stores the tool choice in the checkout's `.mcflow/infinity-target`. Keep the launcher path and the tool name in separate variables.

When changing targets, scope stale-link cleanup and checks to the selected tool. The Windows test switched from Other to Codex, Both and Claude, then back to Other. Claude left the Codex links in place and ignored a local edit to a generated Codex agent. Other passed module checks without managing either tool's files.
