# Boss Bars on Paper 26.3

Researched 2026-12-19 for Paper 26.3 (paper-api 26.3.build.277-stable), pack format not needed (no resource pack for the plain bar).

## Answer

### Which API to use

- Use Adventure `net.kyori.adventure.bossbar.BossBar` with `player.showBossBar(bar)` and `player.hideBossBar(bar)`. It comes from `adventure-api` 5.2.0, which Paper 26.3 bundles (`server/libraries/net/kyori/adventure-api/5.2.0/adventure-api-5.2.0.jar`). `Player` extends `net.kyori.adventure.audience.Audience` and `BossBarViewer`.
- `org.bukkit.boss.BossBar` still exists (not the class itself deprecated), but its `show()` and `hide()` are `@Deprecated(since="1.9")`, and `Player#activeBossBars()` only returns Adventure bars shown with `showBossBar`. Its title is a legacy `String`, not a Component. Use Adventure for new code.
- Compile-safe imports: `net.kyori.adventure.bossbar.BossBar`, `net.kyori.adventure.text.Component`, `net.kyori.adventure.text.format.NamedTextColor` (if coloured names are wanted). No extra dependency is needed: Paper API exposes Adventure (the plugin already uses `Component` elsewhere if needed).

### Creating and changing a bar

- `BossBar.bossBar(Component name, float progress, BossBar.Color color, BossBar.Overlay overlay)` creates one; the `ComponentLike` overload has the same name. A five-argument overload takes `Set<BossBar.Flag>`.
- `name` is a `Component` (translatable, coloured, MiniMessage-serialised if wanted), not a `String`. Change it with `bar.name(Component)`.
- `progress` is a float from 0.0 to 1.0 inclusive. Anything outside throws `IllegalArgumentException` (`BossBarImpl.checkProgress`). Clamp health/max to 0..1 before setting it: `Math.clamp(health / max, 0f, 1f)`.
- `BarColor`: `PINK`, `BLUE`, `RED`, `GREEN`, `YELLOW`, `PURPLE`, `WHITE`.
- `Overlay`: `PROGRESS` (solid, no notches), `NOTCHED_6`, `NOTCHED_10`, `NOTCHED_12`, `NOTCHED_20`.
- `Flag`: `DARKEN_SCREEN`, `PLAY_BOSS_MUSIC`, `CREATE_WORLD_FOG`. A bar created without flags has all three off. Paper's `BossBarImplementationImpl` creates a vanilla `ServerBossEvent` whose `darkenScreen`, `playBossMusic` and `createWorldFog` fields start false, so a new Adventure bar does not darken the screen or add fog.
- Bars are mutable and Paper registers an internal `BossBar.Listener` (`BossBarImplementationImpl`) on the bar the first time it has a viewer. Calling `bar.name(...)`, `bar.progress(...)`, `bar.color(...)` or `bar.overlay(...)` sends the update packet to every current viewer automatically. No manual refresh packet is needed.
- Return values of `name(...)`, `progress(...)` etc. are the bar itself (chainable).

### Per-player viewing

- `player.showBossBar(bar)` adds that player as a viewer. `player.hideBossBar(bar)` removes them. To show a bar to only one player (the duel target), show it only to that player; other players never see it.
- `bar.viewers()` returns the current `BossBarViewer`s (players shown this bar), or an empty set when never shown / after the last viewer is hidden.
- `player.activeBossBars()` returns an unmodifiable view of the Adventure bars currently shown to that player (`CraftPlayer` keeps a `Set<BossBar>` and adds/removes it in `showBossBar`/`hideBossBar`).
- One `BossBar` object can hold many viewers and one `ServerBossEvent` broadcasts every change to all of them. For different health/colour per boss, use one `BossBar` per live mob.

### Lifecycle (what the server does and does not do)

- `CraftPlayer.showBossBar` calls `BossBarImplementationImpl.playerShow`, which creates one vanilla `ServerBossEvent` per bar the first time a viewer is added, adds the `ServerPlayer` to its `players` set and sends the add packet. `hideBossBar` calls `removePlayer` (sends the remove packet) and, when the last viewer leaves, removes the bar listener and drops the `ServerBossEvent`.
- Nothing in Paper's server code clears `CraftPlayer.activeBossBars` or removes a player from `ServerBossEvent.players` on death, respawn, world change or quit. The only callers of `activeBossBars`, `showBossBar` and `hideBossBar` in `paper-26.3.jar` are `CraftPlayer` itself; `ServerBossEvent` is only referenced by its own users (WitherBoss, Raid, EnderDragonFight, CustomBossEvent, `CraftBossBar`, `BossBarImplementationImpl`). The plugin must call `hideBossBar` itself.
- Quit: `PlayerList.remove` does not touch boss bars. The `ServerBossEvent.players` set holds `ServerPlayer` objects by reference (`HashSet`, `remove(ServerPlayer)` uses identity/equals of the object). If the plugin does not call `player.hideBossBar(bar)` while quitting (same player object from `PlayerQuitEvent`), the bar keeps a stale `ServerPlayer` and the listener, a leak seen by `gate_memory` if the plugin keeps the bar. Hide from the quitting player in `PlayerQuitEvent` (or store viewers and hide from each on quit), and do the same for all online viewers on plugin disable.
- Respawn: `PlayerList.respawn` in Paper 26.3 reuses the same `ServerPlayer` object in place (`restoreFrom` on the same instance), so the server-side viewer set remains valid. Whether the client still draws the bar after the respawn screen is not confirmed; test in game and, if it does not, hide and re-show in `PlayerRespawnEvent`.
- World change: `PlayerList.respawn`/teleport events do not clear boss bars; a boss in another world should not show a bar, so update viewers each tick (or on teleport) and hide when the player leaves range or world.
- Death of the mob: the plugin must hide the bar from every viewer and drop it; nothing removes it automatically. Player death does not hide the bar on the server side.

### Thread safety and cost

- `BossBarImplementationImpl.playerShow/playerHide` and every bar setter call `ServerPlayer.connection.send(...)` directly. Call them on the main thread only, like every other Bukkit/Paper player API. `gate_thread_safety` will flag calls off the main thread if detected.
- Updating a bar sends one packet per viewer per changed field. Update on damage/phase changes, not every tick.
- `showBossBar` is cheap after the first time (one packet), but the first `playerShow` for a bar creates a `ServerBossEvent` (one object per bar, not per viewer). Keeping one bar per boss and hiding it when it has no viewers is the intended pattern.
- There is no Paper `BossBarProgressEvent` class in this API build (the only classes under `org/bukkit/boss/` are `BossBar`, `KeyedBossBar`, `BarColor`, `BarFlag`, `BarStyle`, `DragonBattle`, `DragonBattle$RespawnPhase`). No event cost per update.

### Per-boss bar plan (what the decision needs)

- One Adventure `BossBar` per live mob that needs a bar, created on spawn or on first viewer, with `name = Component`, progress = health/max (clamped), colour from phase, overlay `PROGRESS` (or `NOTCHED_10`).
- Track viewers per mob (a `Set<UUID>` or compare against `bar.viewers()`), show when a player comes within range (and matches the duel-target rule), hide when they leave range, change world, quit or die, and hide all on mob death/remove/plugin disable.
- Update only on damage, phase change and name change. On `/ie refresh` or reload, rebuild or update the bars and re-show to current viewers.
- Use `Component` names; add `NamedTextColor` if the bar title needs a colour (the bar's own `Color` only tints the bar, not its title text).

## Sources

- `server/libraries/io/papermc/paper/paper-api/26.3.build.277-stable/paper-api-26.3.build.277-stable.jar`: `org.bukkit.boss.BossBar` (`@Deprecated since="1.9"` on `show()`/`hide()`), `BarColor`, `BarStyle`, `BarFlag`, `Server.createBossBar`, `Player.activeBossBars` (javap).
- `server/libraries/net/kyori/adventure-api/5.2.0/adventure-api-5.2.0.jar`: `net.kyori.adventure.bossbar.BossBar`, its `Color`/`Overlay`/`Flag`, `Audience.showBossBar`/`hideBossBar`, `BossBarImpl.checkProgress` (javap -c).
- `server/versions/26.3/paper-26.3.jar`: `io.papermc.paper.adventure.BossBarImplementationImpl` (`playerShow`, `playerHide`, `maybeBroadcast`, `viewers`), `org.bukkit.craftbukkit.entity.CraftPlayer` (`showBossBar`, `hideBossBar`, `activeBossBars`), `net.minecraft.server.level.ServerBossEvent` (`addPlayer`, `removePlayer`, `broadcast`), `PlayerList.respawn` (in-place respawn), `net.minecraft.world.BossEvent` (javap -c).
- https://docs.papermc.io/adventure/bossbar (PaperMC docs: constructing a BossBar, automatic updates on mutation).
- https://jd.papermc.io/paper/26.3/org/bukkit/boss/BossBar.html (show/hide deprecated since 1.9) and https://jd.papermc.io/paper/26.3/org/bukkit/entity/Player.html (`activeBossBars` note: only Adventure bars shown via `showBossBar`).
- https://github.com/PaperMC/Paper/blob/main/paper-server/src/main/java/io/papermc/paper/adventure/BossBarImplementationImpl.java (same implementation as the jar).

## Not confirmed

- Whether a bar survives the respawn screen on the 26.3 client when not hidden. Paper 26.3 reuses the `ServerPlayer`, so only the client side is in question. Check in game: kill a player while a bar is shown, respawn, see whether the bar returns. If not, hide and re-show in `PlayerRespawnEvent`.
- Whether a bar survives a relogin (new `CraftPlayer`/`ServerPlayer`) without explicit hiding. Server-side it does not re-add the new player, and the old viewer stays in the server set unless hidden; test a relogin and check `/ie stats` / memory for a leaked viewer, and always hide on `PlayerQuitEvent`.
- Exact `size`/`Title` layout of the stock bar (128 px wide, GUI scale) for the mockup: the vanilla bar is drawn by the client and cannot be restyled except by colour/overlay/flags; custom art needs font glyphs or a custom packet, which this research does not cover.

## Proven in game (2026-12-19, Doc.md 8.9, `server/screenshots/ui889/`)

- Multiple Adventure boss bars shown at the same time stack: with two bosses in range the first bar was at y 0..56 px and the second below it at y 57..115 px (19 GUI px lower, GUI scale 3).
- Hiding on `PlayerQuitEvent` is safe and leaves no viewer: a bot that left with a bar shown left `bar-viewers` at 1 (the real client only), and the log had no errors.
- A dead player's bar goes away: `bar-viewers` dropped from 2 to 1 when the viewing bot was killed, before it respawned out of range.
- The white-bar vanilla sprites can be overridden in a pack with transparent ones (see `research/Bitmap Fonts on 26.3.md`).
