---
title: "Cinderwake Arena menu and custom item models on Paper 26.3"
minecraft_versions: ["26.3"]
pack_format: 97
paper_api_version: "26.3"
verified_by: "Cinderwake Stage 9, 2026-12-20: gate_resource_pack mobs pass (pack format 97, 730 itemDefinitions, 13,401 references); real client screenshot server/screenshots/cinderwake/arena-menu-open.png; bot opened the menu and clicked slots 11 and 15 (server/screenshots/cinderwake/tests evidence); MockBukkit ArenaMenuTest; gate_performance, gate_memory and gate_thread_safety passed"
sources:
  - "plugins/infinityengine/src/main/java/dev/infinityengine/ui/ArenaMenu.java"
  - "plugins/infinityengine/tools/arena_menu_mockup.py"
  - "resourcepacks/infinityengine/assets/infinityengine/items/arena_enter.json"
  - "resourcepacks/infinityengine/assets/infinityengine/models/item/arena_enter.json"
  - "content/mobs/cinderwake/tests/live-checks.md"
  - "https://minecraft.wiki/w/Items_model_definition"
  - "https://www.minecraft.net/en-us/article/minecraft-java-edition-1-21-4"
date: 2026-12-20
---

# Cinderwake Arena menu and custom item models on Paper 26.3

## Custom item icons (verified in game)

For pack format 97 (Minecraft 26.3), an item model is chosen by the `item_model` component. The files are:

- `assets/<ns>/items/<id>.json`:
  ```json
  {"model": {"type": "minecraft:model", "model": "<ns>:item/<name>"}}
  ```
- `assets/<ns>/models/item/<name>.json`:
  ```json
  {"parent": "minecraft:item/generated", "textures": {"layer0": "<ns>:item/<name>"}}
  ```
- `assets/<ns>/textures/item/<name>.png` (16 x 16 here).

In Java, `ItemStack` with `Material.PAPER`, `ItemMeta#setItemModel(NamespacedKey.fromString("<ns>:<id>"))`, `meta.displayName(Component...)` and `meta.lore(List<Component...>)` showed the custom icon, name, lore and hover tooltip in the vanilla container screen. Turn off italic with `decoration(TextDecoration.ITALIC, false)` on both name and lore. `gate_resource_pack` checked the item definitions and references and counted `itemDefinitions`; the real client drew the icons with no missing-model box.

Put the files in `resourcepacks/infinityengine/` (not directly in `resourcepacks/mobs/`). `content/mobs/pack.json` lists `resourcepacks/infinityengine` under `merge`, so `infinity mobtool pack` copies them into the generated pack after rebuilding from BetterModel's pack without conflicts.

## Container menu pattern

- `Bukkit.createInventory(holder, 27, Component.text("Cinderwake Arena"))` with a private `InventoryHolder` per open menu. Identify menu clicks with `event.getView().getTopInventory().getHolder() instanceof Menu`; `event.getInventory().getHolder()` is not enough for bottom-inventory clicks.
- Cancel both `InventoryClickEvent` and `InventoryDragEvent` for menu views. Then act only on `event.getRawSlot() == 11` (Enter) and `== 15` (Close), so clicks in the player inventory and empty slots are inert.
- `player.openInventory(menu)` for open; `player.teleport(target)` returns a boolean. Move the player first and call `player.closeInventory()` only when the teleport returns true; send a red message and keep the menu open on failure. No per-player map is needed because the open view holds the marker holder; closing the view drops it.
- Command registration: add the command and a permission with `default: true` to `plugin.yml`; register the same object as executor, tab completer and listener in `onEnable`. The menu code ran on the main thread; `gate_thread_safety` found nothing and `gate_memory` showed the marker holder and listener count constant across cycles.

## Pack serve port trap

If `resourcepack_build_and_serve` fails with `listen EADDRINUSE 127.0.0.1:8765`, a local `mcflow-server` node process is already serving the packs folder; the new `.mcflow/packs/mobs.zip` has still been written. Compute its SHA-1, set both `resource-pack=` (with the new `sha1=`) and `resource-pack-sha1=` in `server/server.properties`, restart the server, and join. Do not kill the existing node process.

## MockBukkit details used by ArenaMenuTest

- `MockBukkit.createMockPlugin()` returns a JavaPlugin whose `getConfig()` defaults work for missing keys (tested through `ArenaMenu.enter`).
- `player.performCommand` is not reliable for commands that are only declared in the real plugin.yml on a mock plugin; call the executor directly for unit tests.
- `player.getOpenInventory().title()` returns the Adventure title component; `ConsoleCommandSenderMock.nextComponentMessage()` returns the last message. Real clicking and teleport were proven in game with the mineflayer bot and the real client.

## Proof limits

- 10 bots (menu open/close) was the largest load run; the 50 to 100 player load target is not proven by these gates.
- The client window during the check was 854 x 480; the item icons were still rendered and clickable.
