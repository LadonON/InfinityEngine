# InfinityEngine

Build custom Minecraft experiences with Paper plugins, resource packs, animated mobs, and arena menus. The included bundle provides Vaelen, Blightbone Hound, Cinderwake, and the Cinderwake Arena menu.

## Install on a server

Download the plugin JAR, matching pack ZIP, and `SHA256SUMS` from [Releases](https://github.com/LadonON/InfinityEngine/releases). You need Paper 26.3, Java 25 or newer, and BetterModel 3.8.0.

Follow the [bundle installation guide](docs/install-bundle.md) to configure BetterModel and pack hosting, start the server, and check the included mobs. The arena menu needs coordinates for your own world.

## Create your own content

1. Clone this repository and follow the [development setup](docs/development.md). Install mcflow and choose your coding tool in the installer.
2. Use an existing mob under `content/mobs/` as a starting point. Its `mob.yml` defines stats, animations, attacks, and phases. Its `build.json` describes how to build the model.
3. Place original Blockbench models under `assets/mobs/<id>/` and configure `content/mobs/<id>/build.json`. Run `infinity mobtool build <id>` and `infinity mobtool draft <id>`, then review the generated mob definition. See the [mob tool guide](modules/mobs/skills/complex-mobs/mobtool.md).
4. Follow the development guide to set up a local test server. Use `infinity mobtool sync <id>` to copy the built models and definition into it. Restart the server to let BetterModel generate its pack, then run `infinity mobtool pack` to copy that pack into the workspace.
5. Add the mob and its model names to `bundle.json`, then run `infinity bundle`. The matching JAR and pack are written to `build/bundle/`. The bundle currently supports the `arena-menu` feature.

The [development guide](docs/development.md) covers checks and coding-tool setup. [DocV2.md](DocV2.md) contains the project plan.

## Requirements and limits

Server operators need the versions listed above. Development also uses Python 3.12+, Pillow, NumPy, mcflow, and ffmpeg. In-game testing requires the mcflow Fabric client mod and a locally configured test server. Supply your own Paper JAR and accept the Minecraft EULA before starting that server.

The project targets servers with 50 to 100 concurrent players. Check the [installation guide](docs/install-bundle.md) before deploying an upgrade.

## License

Project code and original assets are available under the [MIT license](LICENSE). Third-party components retain their own licenses. See [third-party notices](THIRD_PARTY_NOTICES.md).
