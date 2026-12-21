# BetterModel bundle first start

Researched 2026-12-21 for Paper 26.3 build 277, pack format 97, and BetterModel 3.8.0 (Paper).

## Answer

- Keep InfinityEngine's existing `depend: [BetterModel]`. Paper loads required dependencies first and rejects a missing dependency. Its server-plugin provider calls `JavaPlugin.onLoad()` during plugin loading, and the server fires `ServerLoadEvent(STARTUP)` after enabling POSTWORLD plugins and before accepting player connections. Model files can be installed in InfinityEngine's `onLoad()`, before BetterModel scans its model directory. [Paper plugin dependencies](https://docs.papermc.io/paper/dev/plugin-yml/#depend)
- The BetterModel Paper entry point inherits from `BetterModelPlugin`. Its `onLoad()` registers the platform and initializes properties. Its `onEnable()` starts managers and registers a normal-priority startup listener. That listener synchronously calls `reload(new ReloadInfo(true, Audience.empty()))` on `ServerLoadEvent(STARTUP)` unless another integration disabled initial reload. The model manager recursively imports the `models` directory under the BetterModel data folder. No API reload call is needed when InfinityEngine installs files before this event. [Paper ServerLoadEvent](https://jd.papermc.io/paper/26.3/org/bukkit/event/server/ServerLoadEvent.html)
- The public `BetterModel.platform().dataFolder()` is available after BetterModel registers. The dependency's JavaPlugin data folder gives the same location. Put only the selected `.bbmodel` files below its `models` directory. InfinityEngine's first-tick refresh already runs after the synchronous BetterModel reload and can keep its existing testable code path.
- BetterModel has public `addReloadStartHandler`, `addReloadEndHandler` and `ModelManager.addImporter` APIs. The importer selects how a matching file is read. The existing file scan and startup hook suffice for bundle installation.
- The runtime item model IDs use the configured namespace and BetterModel's pack naming. The checked-in pack uses namespace `bettermodel` and unobfuscated filenames. A stock BetterModel config defaults to obfuscation on, so the bundle and BetterModel installation need matching options. Read the effective settings at `BetterModel.config().namespace()` and `BetterModel.config().pack().useObfuscation()`.
- `BetterModelProperties` initializes config during dependency `onLoad()`. Its `PluginConfiguration.CONFIG.create()` writes the shipped config if absent, merges keys, and reads the result. The built-in startup reload uses `skipConfig=true` so it will not reread a file rewritten by InfinityEngine's later `onLoad()`. The public config API is read-only, and `PackConfig` is an immutable record.
- The public `BetterModel.platform().reload()` uses `ReloadInfo.DEFAULT` with `skipConfig=false`. It reloads the disk config before constructing the pack zipper. Suppressing the original startup reload requires `AbstractBetterModelPlugin.skipInitialReload()`, which is a public method on the implementation class and absent from the published platform and Bukkit interfaces. Prefer preparing the matching config before first boot or generating the released pack with the stock options. Preserve operator-owned files on upgrades.

## Sources

- `server/plugins/bettermodel-3.8.0-paper.jar` (`javap -c -p` and `javap -v`): `BetterModelPaper`, `AbstractBetterModelPlugin.onLoad`, `BetterModelPlugin.onLoad`, `BetterModelPlugin.onEnable`, `BetterModelPlugin$onEnable$2.load`, `BetterModelPlugin.reload`, `BetterModelProperties.<init>`, `PluginConfiguration.create`, `ReloadInfo`, `ModelManagerImpl.loadModels` and `ModelManagerImpl$ModelPipeline`.
- The same BetterModel jar's `config.yml`, `paper-plugin.yml`, `BetterModelPlatform` and `ModelManager` API.
- `server/versions/26.3/paper-26.3.jar` (`javap -c -p`): `ServerPluginProviderStorage.processProvided` and `MinecraftServer` startup event dispatch.
- `InfinityEngine.onEnable` and the item definitions under `resourcepacks/mobs/assets/bettermodel/items/`.

## Not confirmed

- Verify the exact bundled JAR on a fresh Paper process with an empty BetterModel models folder before startup. Check that BetterModel loads both model sets on the first launch and that the real Fabric client renders them using the exact bundled pack.
- Compare item definitions from the selected first-start model set and the released pack. Repeat on upgrade with an edited operator config to prove preservation. Builds other than the pinned BetterModel 3.8.0 Paper jar need a new check.
