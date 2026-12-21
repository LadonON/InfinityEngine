# InfinityEngine development setup

For an existing Paper server, start with [the bundle installation guide](install-bundle.md). For automated workspace setup, use the [NPX quick start](../README.md#quick-start). The instructions below cover manual installation.

Open a terminal in the folder containing `mcflow.toml`. Use Python 3.12 or newer with Pillow and NumPy installed. Put mcflow and ffmpeg on PATH. The Minecraft tests need Java 25 or newer and Paper 26.3. See [AGENTS.md](../AGENTS.md) for server setup and the shared-server rules.

```sh
pipx install git+https://github.com/LadonON/mcflow.git@v0.1.0
python -m pip install Pillow numpy
python modules/core/tools/infinity/install.py
```

Select a number at the prompt, or append a flag to the last command.

| Choice | Flag | What the installer manages |
|---|---|---|
| 1. Codex | `--target codex` | Skill links in `.agents/skills` and agent definitions in `.codex/agents` |
| 2. Claude Code | `--target claude` | Module links in `.claude/skills` and `.claude/agents` |
| 3. Other | `--target other` | Local CLI only, including for Freebuff |
| 4. Both | `--target both` | Codex and Claude Code in the same checkout |

Every choice installs the `infinity` launcher beside mcflow. Use `--to PATH` to choose another directory on PATH. Keep the checkout in place because the launcher runs its source directly. Run the installer again to switch targets. It leaves the other tool's files in place. Unattended runs reuse `.mcflow/infinity-target` and default to both on first use. The choice controls link generation and validation. Existing client configuration files stay available.

Start your coding tool from this folder after installation. Codex uses [AGENTS.md](../AGENTS.md) and [.codex/config.toml](../.codex/config.toml) in a trusted workspace. Claude Code uses [CLAUDE.md](../CLAUDE.md) and [.mcp.json](../.mcp.json). Keep the shared Markdown sources in `.claude` even on Codex-only machines. No Claude login is needed for Codex.

For Other, point the tool at AGENTS.md. Read shared skills and agents under `.claude/skills` and `.claude/agents`, plus each module's `skills` and `agents` directories. If the tool supports MCP, configure `toktoken serve` and `mcflow server mcp` from the workspace root. Otherwise run the CLI directly. The installer leaves Freebuff settings alone.

## Check the installation

Run `infinity tools install` if TokToken is missing. For mob art, 3Dixel is supplied separately. Register an existing copy with `infinity modules link --skill "3dixel=PATH_TO_FOLDER"` using the directory containing SKILL.md. Codex and Claude module checks report a missing copy until it is registered.

```sh
infinity modules check
infinity doctor
infinity kb validate
python -m unittest discover -s modules/core/tools/infinity/tests
```

After changing module skills or agents, run `infinity modules link` and reopen the coding session. See [the V2 milestones](../DocV2.md#5-milestones) for the development plan.

## Build a bundle

Run `infinity bundle` from the workspace. It builds the plugin, then writes the JAR, matching pack ZIP, and `SHA256SUMS` to `build/bundle/`. Use `--jar <path>` to assemble an already built Gradle JAR. `bundle.json` lists the included content and the pinned BetterModel version.
