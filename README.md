<div align="center">
  <img src="docs/assets/infinityengine-mark.svg" width="112" alt="InfinityEngine portal logo">
  <h1>InfinityEngine</h1>
  <p>Build custom Minecraft experiences with animated mobs, resource packs, and Paper plugins.</p>
  <p>
    <a href="https://github.com/LadonON/InfinityEngine/actions/workflows/bundle.yml"><img src="https://github.com/LadonON/InfinityEngine/actions/workflows/bundle.yml/badge.svg" alt="Build and release bundle"></a>
    <a href="https://github.com/LadonON/InfinityEngine/releases"><img src="https://img.shields.io/github/v/release/LadonON/InfinityEngine" alt="Latest release"></a>
    <a href="LICENSE"><img src="https://img.shields.io/github/license/LadonON/InfinityEngine" alt="MIT license"></a>
    <img src="https://img.shields.io/badge/Paper-26.3-4696D5" alt="Paper 26.3">
    <img src="https://img.shields.io/badge/Java-25%2B-ED8B00" alt="Java 25 or newer">
  </p>
  <p>
    <a href="#quick-start">Quick start</a> ·
    <a href="#install-on-a-server">Server install</a> ·
    <a href="docs/development.md">Development guide</a> ·
    <a href="docs/install-bundle.md">Bundle guide</a>
  </p>
</div>

InfinityEngine includes Vaelen, Blightbone Hound, Cinderwake, and the Cinderwake Arena menu. Create your own mobs with Blockbench models and YAML definitions, then build a matching plugin and resource pack.

## Quick start

Install Node.js 18+ and Python 3.12+. Run this from the directory where you want your workspace.

```sh
npx --yes --package=https://codeload.github.com/LadonON/InfinityEngine/tar.gz/03c673e4e18fcce896b09c0d06237837e8bf9bfa infinityengine-setup
```

The command downloads a pinned workspace archive. The wizard asks for your project name and primary coding agent, installs mcflow and the indexing tools, and shows the remaining Paper and Minecraft setup steps. Setup does not require Git.

For unattended setup, pass the project name, agent, and an optional destination.

```sh
npx --yes --package=https://codeload.github.com/LadonON/InfinityEngine/tar.gz/03c673e4e18fcce896b09c0d06237837e8bf9bfa infinityengine-setup --name "My Minecraft Project" --target claude --dir my-minecraft-project
```

Targets are `codex`, `claude`, `other` (CLI only), and `both`. The project name becomes the folder name unless you pass `--dir`. Run setup inside an existing InfinityEngine workspace to reuse it.

The wizard prints the commands for opening your workspace and checking your tools.

```sh
cd InfinityEngine
. .venv/bin/activate
infinity doctor
```

In PowerShell, use `.\.venv\Scripts\Activate.ps1` to activate the environment. Replace `InfinityEngine` with your workspace folder if you chose a different name.

Development also needs Java 25+, ffmpeg, and the separate 3Dixel skill for mob art. The installer leaves Paper and Minecraft to you. See the [development guide](docs/development.md) for manual setup and the Minecraft EULA steps.

For in-game testing, place your Paper 26.3 JAR in `server/` and run `infinity server setup`. After accepting the [Minecraft EULA](https://aka.ms/MinecraftEULA), run `infinity server setup --accept-eula` and `infinity client install`. Launch the matching Fabric client from your Minecraft launcher.

## Install on a server

Download the JAR, matching pack ZIP, and `SHA256SUMS` from [Releases](https://github.com/LadonON/InfinityEngine/releases). Install them on Paper 26.3 with Java 25+ and BetterModel 3.8.0. The [bundle guide](docs/install-bundle.md) covers pack hosting, arena coordinates, upgrades, and rollback.

The [Paper build matrix](https://github.com/LadonON/InfinityEngine/actions/workflows/paper-matrix.yml) compiles version-specific plugin JARs for Paper releases from 1.21.4 through 26.4.1. All builds use Java 25, which BetterModel 3.8.0 requires. The matching resource pack and release tests target Paper 26.3.

## Create a mob

1. Put your Blockbench models in `assets/mobs/<id>/` and configure `content/mobs/<id>/build.json`.
2. Run `infinity mobtool build <id>` and `infinity mobtool draft <id>`. Review the generated `mob.yml`.
3. Use `infinity mobtool sync <id>` with a local test server. After restarting it, run `infinity mobtool pack` to copy BetterModel's generated pack.
4. Add the mob and model names to `bundle.json`, then run `infinity bundle`. The output is in `build/bundle/`.

The [mob tool guide](modules/mobs/skills/complex-mobs/mobtool.md) explains the model settings. [DocV2.md](DocV2.md) contains the project plan.

## License

Project code and original assets use the [MIT license](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for other components.
