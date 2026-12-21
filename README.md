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

Install Node.js 18+, Git, and Python 3.12+. Run this from the directory where you want the workspace.

```sh
npx --yes --package=https://codeload.github.com/LadonON/InfinityEngine/tar.gz/7060fa13f5fa59363edec6e24e135063eed89c22 infinityengine-setup
```

The installer clones the project into `InfinityEngine`, creates a Python virtual environment, installs mcflow and the indexing tools, and configures Codex. Choose another coding tool or folder with the options below.

```sh
npx --yes github:LadonON/InfinityEngine --target claude --dir MyMinecraftProject
```

Targets are `codex` (default), `claude`, `other`, and `both`. An existing InfinityEngine workspace at the destination is reused. Other existing folders are left alone.

Activate the environment before using the CLI.

```sh
cd InfinityEngine
. .venv/bin/activate
infinity doctor
```

On Windows PowerShell, use `cd InfinityEngine` and `.\.venv\Scripts\Activate.ps1` before `infinity doctor`. Substitute your chosen folder if you used `--dir`.

Development also needs Java 25+, ffmpeg, and the separate 3Dixel skill for mob art. The installer leaves Paper and Minecraft to you. See the [development guide](docs/development.md) for manual setup and the Minecraft EULA steps.

For in-game testing, place your Paper 26.3 JAR in `server/` and run `infinity server setup`. After accepting the [Minecraft EULA](https://aka.ms/MinecraftEULA), run `infinity server setup --accept-eula` and `infinity client install`. Launch the matching Fabric client from your Minecraft launcher.

## Install on a server

Download the JAR, matching pack ZIP, and `SHA256SUMS` from [Releases](https://github.com/LadonON/InfinityEngine/releases). Install them on Paper 26.3 with Java 25+ and BetterModel 3.8.0. The [bundle guide](docs/install-bundle.md) covers pack hosting, arena coordinates, upgrades, and rollback.

## Create a mob

1. Put your Blockbench models in `assets/mobs/<id>/` and configure `content/mobs/<id>/build.json`.
2. Run `infinity mobtool build <id>` and `infinity mobtool draft <id>`. Review the generated `mob.yml`.
3. Use `infinity mobtool sync <id>` with a local test server. After restarting it, run `infinity mobtool pack` to copy BetterModel's generated pack.
4. Add the mob and model names to `bundle.json`, then run `infinity bundle`. The output is in `build/bundle/`.

The [mob tool guide](modules/mobs/skills/complex-mobs/mobtool.md) explains the model settings. [DocV2.md](DocV2.md) contains the project plan.

## License

Project code and original assets use the [MIT license](LICENSE). See [third-party notices](THIRD_PARTY_NOTICES.md) for other components.
