# Particles on Paper 26.3

Researched 2026-12-18 for Paper 26.3 (build 277), pack format 97.

All "confirmed" items come from `javap` on `server/libraries/io/papermc/paper/paper-api/26.3.build.277-stable/paper-api-26.3.build.277-stable.jar` (API) and `server/versions/26.3/paper-26.3.jar` (server implementation).

## Answer

### 1. Naming particles from config
- `org.bukkit.Particle` is still a Java **enum** in 26.3 (`public final class Particle extends Enum<Particle> implements Keyed`), with `getKey()` returning a `NamespacedKey`. Confirmed.
- `Registry.PARTICLE_TYPE` also exists (`Registry<Particle>`). Confirmed. Use it for lookup by key and for listing:
  - `Registry.PARTICLE_TYPE.get(NamespacedKey.minecraft("end_rod"))` returns null if unknown. Parse config strings with `NamespacedKey.fromString(s)`, which accepts both `end_rod` and `minecraft:end_rod`. The calls themselves were not run, only the signatures were checked.
  - List valid keys by iterating `Registry.PARTICLE_TYPE` (or `Particle.values()`) and mapping to `getKey()`.
- Do not use `Particle.valueOf("END_ROD")` for config: enum names and keys differ in places, and enum names have changed between versions (section 5).
- Enum constants present in 26.3 include DUST, DUST_COLOR_TRANSITION, ENTITY_EFFECT, END_ROD, GLOW, TRAIL, FLASH, BLOCK, ITEM, FALLING_DUST, VIBRATION, SHRIEK, TINTED_LEAVES, plus new ones such as COPPER_FIRE_FLAME, NOXIOUS_GAS, NOXIOUS_GAS_CLOUD, SULFUR_CUBE_GOO, SULFUR_BUBBLES, GEYSER, GEYSER_BASE, GEYSER_PLUME, GEYSER_POOF, NAUTILUS, RED/ORANGE/YELLOW_POPLAR_LEAVES, PAUSE_MOB_GROWTH, RESET_MOB_GROWTH. Full list: `javap -p -cp <api jar> org.bukkit.Particle`.

### 2. Data types (`Particle.getDataType()`, read from the enum static initialiser)
| Particle (enum name) | Data class |
|---|---|
| DUST | `Particle.DustOptions(Color, float size)` |
| DUST_COLOR_TRANSITION | `Particle.DustTransition(Color from, Color to, float size)` (extends DustOptions) |
| ENTITY_EFFECT, FLASH, TINTED_LEAVES | `org.bukkit.Color` |
| EFFECT, INSTANT_EFFECT | `Particle.Spell(Color, float power)` |
| BLOCK, FALLING_DUST, DUST_PILLAR, BLOCK_CRUMBLE, BLOCK_MARKER | `BlockData` |
| ITEM | `ItemStack` |
| VIBRATION | `org.bukkit.Vibration` |
| TRAIL | `Particle.Trail(Location target, Color color, int duration)` (a plain class with getters, not a record) |
| DRAGON_BREATH, SCULK_CHARGE | `Float` |
| SHRIEK | `Integer` |
| GEYSER, GEYSER_PLUME | `Particle.Geyser(int waterBlocks)` |
| GEYSER_BASE, GEYSER_POOF | `Particle.GeyserBase` |
| everything else | `Void` (no data) |

Caveat: my extraction only matched `ldc` class constants in the static initialiser, so the table lists every particle that has a data class there. I did not independently cross-check each Void entry. For a safe config loader, read `getDataType()` at runtime instead of hardcoding this table.

Missing or wrong data behaviour (`CraftParticle.createParticleParam`, `CraftWorld.spawnParticle`): `Preconditions.checkArgument` throws `IllegalArgumentException` with `"missing required data %s"` when `getDataType() != Void` and data is null, and `"data (%s) should be %s"` when data is non-null and not an instance of the data type. So passing data to a Void particle also throws. Confirmed. Wrap config-driven spawns in validation at load time so a bad entry fails once, not every tick.

Note `CraftParticle.convertLegacy` runs on the data first (converts legacy forms such as old materials); not examined further.

### 3. Sending to nearby players only
Available API (confirmed signatures):
- `World.spawnParticle(Particle, x,y,z, count, offX,offY,offZ, extra, T data, boolean force)` and Location overloads. Sends to **all players in that world** within the range rule below.
- Abstract core: `World.spawnParticle(Particle, List<Player> receivers, Player source, x,y,z, int count, offX,offY,offZ, double, double, double, T data, boolean force, RandomizationType)` (the overload with a `List<Player>` also exists without the three doubles: it passes one `extra`). A null receiver list means all players in the world (CraftWorld uses `ServerLevel.players()`).
- `Player.spawnParticle(...)`: same overload set, send to that one player.
- `com.destroystokyo.paper.ParticleBuilder` (via `Particle.builder()`): `particle`, `location`, `count`, `offset(x,y,z)`, `extra(double)`, `speed(...)`, `data(T)`, `color(...)`, `colorTransition(...)`, `force(boolean)`, `randomizationType`, `receivers(Collection<Player>)`, `receivers(List)`, `receivers(Player...)`, `receivers(int radius)`, `receivers(int, boolean)`, `receivers(int, int)`, `receivers(int, int, boolean)`, `receivers(int, int, int)`, `allPlayers()`, `source(Player)`, `spawn()`, `clone()`.
  - `receivers(int)` and the other radius variants call `World.getNearbyPlayers(location, x, y, z)` (seen in bytecode), so the area is a **box**, not a sphere. `spawn()` requires `location` to be set first (`IllegalStateException("Please set location first")`).
  - The builder is mutable and `clone()`able, so you can keep one preconfigured per timeline entry and only change `location()` per tick.

Range rule (`ServerLevel.sendParticles(ServerPlayer, overrideLimiter, x, y, z, packet)`): the packet goes to a player only if the player is in the same level and `player.blockPosition().closerToCenterThan(Vec3(x,y,z), force ? 512.0 : 32.0)`. Confirmed. **Without `force`, particles never reach players more than 32 blocks away, so `animation-range: 48` needs `force=true` plus your own receiver list limited to 48.** With `force=true` the server limit becomes 512.

`force` maps to the packet's `overrideLimiter` (CraftWorld passes force as the first boolean, `alwaysShow` is hard-coded false). What `overrideLimiter` does on the client (ignoring the client's particle-count limiter / particle setting) is client-side behaviour that I could not read (no client jar available); unverified.

Recommended pattern: build the receiver list yourself (players in the mob's world with distance squared to the mob, or to the emit point, at most 48^2; `world.getNearbyPlayers(loc, 48)` shape unverified) and call the receivers overload with `force=true`.

Cost per call: the server builds **one** `ClientboundLevelParticlesPacket` and sends the same instance to each qualifying receiver (loop in `sendParticlesSource`: one `connection.send` per receiver). It also calls `CraftPlayer.canSee(entity)` per receiver when a source entity is given. So cost is O(receivers) sends per call, not O(count). Confirmed.

Threading: `spawnParticle` reads `ServerLevel.players()` and enqueues packets. No thread guarantee in the code; treat as main-thread only (the project's thread-safety gate assumes Bukkit API on main). Not verified by running off-thread.

### 4. Packet and count/speed semantics
`ClientboundLevelParticlesPacket` is a record with: `ParticleOptions particle`, `boolean overrideLimiter`, `boolean alwaysShow`, `double x,y,z`, `float xDist,yDist,zDist` (the offsets), `float xMaxSpeed,yMaxSpeed,zMaxSpeed`, `int count`, `RandomizationType randomizationType` (DEFAULT, ALTERNATIVE, ALTERNATIVE_WITH_SPEED). Confirmed from the class. **26.3 has separate per-axis max speeds**, unlike the old single `maxSpeed`; the older `extra` overloads populate all three with one value.

One packet carries the whole `count`. The client does the expansion. The standard vanilla semantics (client-side, not readable here, unverified): `count > 0` spawns `count` particles randomly spread in a gaussian around the point scaled by `offset` and each gets random velocity scaled by `speed`; `count == 0` spawns exactly one particle and the `offset` fields are used as the direction/velocity (and for colour on some particles), with `speed` as a multiplier. Paper's own Javadoc for `RandomizationType` was not fetched. Verify with a test in game before relying on count=0 as a velocity mode.

Practical consequence for a trail emitting every tick: one call per tick per mob is one packet per receiver; the cost scales with receivers x emit calls, not with count. A per-mob-per-second cap should count calls (packets), then also cap `count` per call.

### 5. Changes from 1.21.x to 26.3 (what the jar shows)
- Enum names are the Mojang names: the jar has DUST and ENTITY_EFFECT (the old REDSTONE and SPELL_MOB names are from memory, unverified) (jar has DUST, ENTITY_EFFECT, DUST_COLOR_TRANSITION, TRAIL). Old names will not compile or resolve.
- `Particle.Trail` exists with (Location target, Color color, int duration); `Particle.TRAIL` is the particle that travels toward a target, not a "trail behind a point" effect. For a glowing staff tip the trail form should emit repeated normal particles (END_ROD, GLOW, DUST) each tick.
- `RandomizationType` and the `spawnParticle(..., double extra, double?, ..., RandomizationType)` overloads are new vs old releases.
- Old `spawnParticle` overloads with `Object data` are now generic `<T>`.
- The `alwaysShow` field exists in the packet but Bukkit's `World.spawnParticle` always sends false.
- Whether the enum is "deprecated for registry" in docs: not found, Particle is still the enum.

## Sources
- paper-api-26.3.build.277-stable.jar: `org.bukkit.Particle` and nested classes, `org.bukkit.Registry.PARTICLE_TYPE`, `org.bukkit.World.spawnParticle`, `org.bukkit.entity.Player.spawnParticle`, `com.destroystokyo.paper.ParticleBuilder` (javap -p / -c)
- paper-26.3.jar: `org.bukkit.craftbukkit.CraftWorld.spawnParticle`, `org.bukkit.craftbukkit.CraftParticle.createParticleParam`, `net.minecraft.server.level.ServerLevel.sendParticlesSource` / `sendParticles` (32.0 vs 512.0 constants), `net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket` (javap -p -c)
- Local paths: `C:\Users\Landon\Documents\Projects\InfinityEngine\server\libraries\io\papermc\paper\paper-api\26.3.build.277-stable\` and `...\server\versions\26.3\paper-26.3.jar`

## Not confirmed
- Client-side behaviour of count > 0 vs count == 0, `speed`, `overrideLimiter` and `alwaysShow` (no client jar in `~/.minecraft/versions/26.3/`, only the json). Check with the in-game client: spawn DUST with count 0 and an offset, and with count 20, and take screenshots; also check with the client's particle setting at Decreased/Minimal.
- Thread safety of `spawnParticle` off the main thread (assume unsafe).
- Exact shape of `World.getNearbyPlayers(Location, double)` (sphere or box) and whether `ParticleBuilder.receivers(int)` filters spectators/vanished players. Test with players at 47 and 49 blocks diagonally.
- The data-type table lists only data classes found in the static initialiser; confirm at runtime via `getDataType()`.
- Whether any ParticleBuilder/PlayerRegistry behaviour differs when the mob's world differs from the viewer's.
- Paper docs and Javadoc pages were not fetched; everything above is from bytecode.
