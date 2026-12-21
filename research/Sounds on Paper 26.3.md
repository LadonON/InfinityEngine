# Sounds on Paper 26.3

Researched 2026-12-18 for Paper 26.3 (build 277), resource pack format 97.1.

## Answer

### 1. Playing by key (confirmed in jar)
`org.bukkit.World` (paper-api 26.3.build.277, javap):
- `void playSound(Location, String, SoundCategory, float volume, float pitch)`
- `void playSound(Location, String, SoundCategory, float volume, float pitch, long seed)`
- also `Location, Sound` variants, `Entity` variants (sound follows the entity), and defaults without category.
- Adventure (World is a ForwardingAudience): `playSound(net.kyori.adventure.sound.Sound, double x, double y, double z)`, `playSound(Sound, Sound.Emitter)`, `playSound(Sound)` (this one plays at each player, not positional). Adventure `Sound` has `OptionalLong seed()`.
- Seed: yes. The `long` overloads take it. Without it Paper uses `ServerLevel.getRandom().nextLong()`. The seed picks which variant a multi-sound event plays, so a fixed seed gives the same file each time.

Unregistered keys are sent anyway (confirmed, `CraftWorld` bytecode in `versions/26.3/paper-26.3.jar`):
- `CraftWorld.playSound(Location, String, ...)` does `Identifier.parse(key)`, then `SoundEvent.createVariableRangeEvent(id)`, wraps it in `Holder.direct`, builds a `ClientboundSoundPacket`, and sends it through `PlayerList.broadcast(null, x, y, z, radius, dimension, packet)`. There is no registry check, so custom pack keys work.
- The Adventure `World.playSound(Sound, x, y, z)` path (`PaperAdventure.asSoundPacket`) looks the key up in the sound registry and, if it's missing, falls back to `createVariableRangeEvent`. That also works for custom keys.
- Neither overload has a problem with unregistered keys. The string overload is the simplest. `Identifier.parse` throws on a malformed key (uppercase, spaces), so validate the key at config load. A key with no namespace gets `minecraft:`, so write `infinityengine:foo` in full.
- Both methods call `AsyncCatcher.catchOp`, so they must run on the main thread. That fits the plan.

### 2. Checking for a vanilla key at config-load time (confirmed in jar)
- `org.bukkit.Sound` is now an **interface** (`extends OldEnum<Sound>, Keyed, Sound.Type`) with static fields (`Sound.ENTITY_RAVAGER_STEP`). `valueOf` and `values` still exist as static methods.
- `Registry.SOUNDS` and `Registry.SOUND_EVENT` both exist and are `Registry<Sound>`. `SOUNDS` is annotated `@Deprecated` (the Registry class holds `SOUNDS` as a field set from `RegistryKey.SOUND_EVENT`). Use `Registry.SOUND_EVENT`, or `RegistryAccess.registryAccess().getRegistry(RegistryKey.SOUND_EVENT)`. `RegistryKey.SOUND_EVENT` exists.
- Lookup methods: `Registry.get(NamespacedKey)`, `get(net.kyori.adventure.key.Key)`, `getOrThrow(...)`, `match(String)`. `get(key) != null` means the key is a vanilla sound. `Registry.get` takes a key like `entity.ravager.step`, not the enum name `ENTITY_RAVAGER_STEP`.
- Suggested check: parse with `Key.key(string)` (default namespace `minecraft`). If `Registry.SOUND_EVENT.get(key) != null`, it's vanilla. Else if the namespace is `infinityengine`, treat it as a custom sound and optionally warn when the pack's `sounds.json` doesn't define it. Otherwise warn "unknown sound".
- Whether `Registry.SOUNDS` is formally `@Deprecated`: the constant-pool string "Deprecated" appears next to it in javap -v output, but I did not read the annotation target directly. Using `SOUND_EVENT` avoids the question.

### 3. Who hears it (confirmed in jar)
- Radius: `volume > 1 ? 16 * volume : 16` blocks (`CraftWorld.playSound` bytecode; `SoundEvent.getRange(float)` does the same unless the event has a fixed range). Variable-range events made by `createVariableRangeEvent` have no fixed range.
- `PlayerList.broadcast(null, x, y, z, radius, dimension, packet)` sends one `ClientboundSoundPacket` to each player in the same dimension within the radius. That is one packet per listener, and the packet is built once. Cost scales with players in range, which is fine for 50-100 players.
- Category: `SoundCategory.HOSTILE` still exists. The full enum is MASTER, MUSIC, RECORDS, WEATHER, BLOCKS, HOSTILE, NEUTRAL, PLAYERS, AMBIENT, VOICE, UI. The category decides which client volume slider applies.
- The client's `attenuation_distance` in `sounds.json` (default 16) shapes the falloff curve for that file on the client. The server radius only decides who gets the packet.

### 4. Resource pack custom sounds
- Pack format for 26.3: `version.json` inside `versions/26.3/paper-26.3.jar` has `pack_version: resource_major 97, resource_minor 1` (data 121.0). The client jar wasn't in the launcher folder (only `26.3.json`), so I could not cross-check against it.
- `assets/<namespace>/sounds.json` schema (Minecraft Wiki, https://minecraft.wiki/w/Sounds.json, not checked against client code):
  - Top level: object whose keys are event names (e.g. `boss.roar`), played as `infinityengine:boss.roar`.
  - Per event: `sounds` (array of strings or objects), `replace` (bool, default false), `subtitle` (translation key, optional).
  - Per sound entry: `name` (path under `assets/<ns>/sounds/` without `.ogg`, may carry a `namespace:` prefix), `type` (`file` default, or `event`), `volume` (>0, default 1), `pitch` (>0, default 1), `weight` (int, default 1), `stream` (bool, default false, for long files), `attenuation_distance` (int, default 16), `preload` (bool, default false).
  - The wiki warns that one invalid entry can make the whole `sounds.json` ignored.
- Files: `.ogg`. The wiki says mono files attenuate with distance and stereo files don't, so use mono for positional mob sounds. The wiki doesn't state the codec. Minecraft uses Ogg Vorbis (general knowledge, not confirmed here). No whitespace in names; use lowercase `[a-z0-9_/.-]`.
- Different namespaces don't conflict. Each namespace has its own `assets/<ns>/` tree and its own `sounds.json`. Events in the same namespace across packs merge by event name, and `replace` decides add vs replace. This is from the wiki's `replace` and namespace description; I did not test two real packs.

### 5. Pitch and volume limits
- Server side (jar): no clamping. `CraftWorld.playSound` passes the floats straight into `ClientboundSoundPacket`. Only the range formula uses volume.
- Client side (wiki, https://minecraft.wiki/w/Commands/playsound): pitch is 0.0 to 2.0, and values under 0.5 act as 0.5, so the effective range is 0.5 to 2.0. Volume must be at least 0; above 1 it doesn't get louder, it only multiplies the audible range.
- The `pitch` and `volume` in `sounds.json` entries multiply the values from the packet.
- Suggested config validation: pitch within 0.5 to 2.0 and volume at least 0, with a warning outside that.

## Sources
- paper-api-26.3.build.277-stable.jar (server/libraries/io/papermc/paper/paper-api/...): `org.bukkit.World`, `org.bukkit.Sound`, `org.bukkit.SoundCategory`, `org.bukkit.Registry`, `io.papermc.paper.registry.RegistryKey` (javap)
- adventure-api-5.2.0.jar: `net.kyori.adventure.sound.Sound.seed()`, `Audience.playSound` (javap)
- server/versions/26.3/paper-26.3.jar: `org.bukkit.craftbukkit.CraftWorld.playSound` (all overloads), `io.papermc.paper.adventure.PaperAdventure.asSoundPacket`, `net.minecraft.sounds.SoundEvent.getRange`, and `version.json` (javap -c, jar read)
- https://minecraft.wiki/w/Sounds.json
- https://minecraft.wiki/w/Commands/playsound

## Not confirmed
- Pack format cross-check against the client: no client jar in `.minecraft/versions/26.3/` (JSON only). The server `version.json` says 97.1. A `pack.mcmeta` with `min_format`/`max_format` should be checked with `gate_resource_pack`.
- Client-side pitch clamp and Vorbis codec requirement: from the wiki and memory, not read from client code. An in-game test with `/playsound infinityengine:x master @s ~ ~ ~ 1 3` would show the clamp.
- Pack merging of two real packs, and whether the client logs a warning for a missing custom sound (it plays nothing): test in game with a deliberately wrong key.
- Whether `Registry.SOUNDS` carries `@Deprecated`: unread. Compile once and look for a warning.
- Listener count: confirmed `PlayerList.broadcast` takes radius and dimension, but I did not read its body. The "one packet per player in range" statement is from its signature and standard behaviour.
