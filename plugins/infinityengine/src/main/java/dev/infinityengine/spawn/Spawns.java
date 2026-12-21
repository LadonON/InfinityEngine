package dev.infinityengine.spawn;

import dev.infinityengine.attack.WorldProbe;
import dev.infinityengine.define.Ai;
import dev.infinityengine.define.Box;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.define.SpawnDefinition;
import dev.infinityengine.define.SpawnParser;
import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.mob.MobManager;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.util.BoundingBox;

/**
 * Brings mobs in where and when spawns/*.yml says (Doc.md 8.8). Its mobs are never saved: an unload or a restart
 * clears them, and the next trigger brings fresh ones. What is kept is which spawns are off and how long dead
 * mobs' places stay empty. Never loads a chunk. Main thread only, apart from the writer.
 */
public final class Spawns implements Listener {
    /** Ticks between looks at who is in a spawn's area. */
    private static final int LOOK_EVERY = 5;
    /** Ticks a spawn that found no room or no loaded chunk keeps trying, and between tries. */
    private static final int KEEP_TRYING = 100, TRY_EVERY = 10;
    /** Per try in a box or radius: random spots looked at in the world, and drawn at all, since most may be outside the arena. */
    private static final int SPOTS = 10, DRAWS = 200;
    /** How far above and below the centre of a radius a floor may be. */
    private static final double UP = 4, DOWN = 8;
    private static final int SAVE_EVERY = 20;

    /** What a trigger did: how many mobs are on their way, and why not more, or null. */
    public record Outcome(int queued, String refused) {
    }

    /** One loaded spawn and what it remembers between ticks. */
    public static final class Active {
        private SpawnDefinition definition;
        private Set<UUID> inside = new HashSet<>();
        private long nextTimer;
        /** Null until the first look, so a block that is already powered doesn't set it off. */
        private Boolean powered;
        private int owed;
        private long owedUntil;
        private long nextTry;
        private String last = "nothing yet";

        private Active(SpawnDefinition definition, long now) {
            this.definition = definition;
            rearm(now);
        }

        private void rearm(long now) {
            inside = new HashSet<>();
            powered = null;
            nextTimer = now + definition.triggers().everyTicks();
            owed = 0;
        }

        public SpawnDefinition definition() {
            return definition;
        }

        /** What its last trigger came to. */
        public String last() {
            return last;
        }
    }

    private final MobManager mobs;
    private final DefinitionRegistry definitions;
    private final SpawnStore store;
    private final WorldProbe probe;
    private final Logger log;
    private final LongSupplier clock;
    private final LongSupplier wallClock;
    private final int most;
    private final Map<String, Active> active = new LinkedHashMap<>();
    private Map<String, List<String>> errors = Map.of();
    private final Set<String> disabled = new HashSet<>();
    private final Map<String, List<Long>> respawns = new HashMap<>();
    /** Dead mobs whose death is already counted, until they are gone. */
    private final Set<String> counted = new HashSet<>();
    private boolean restored;
    private boolean dirty;
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "InfinityEngine-spawns");
        t.setDaemon(true);
        return t;
    });

    /**
     * @param wallClock milliseconds that keep counting while the server is down, for respawn delays
     * @param most spawn files to load at most; 0 for no cap
     */
    public Spawns(MobManager mobs, DefinitionRegistry definitions, SpawnStore store, WorldProbe probe, Logger log,
            LongSupplier clock, LongSupplier wallClock, int most) {
        this.mobs = mobs;
        this.definitions = definitions;
        this.store = store;
        this.probe = probe;
        this.log = log;
        this.clock = clock;
        this.wallClock = wallClock;
        this.most = most;
    }

    public Collection<Active> all() {
        return active.values();
    }

    public Optional<Active> get(String id) {
        return Optional.ofNullable(active.get(id));
    }

    /** By spawn id, what is wrong with each file that didn't load. */
    public Map<String, List<String>> errors() {
        return errors;
    }

    public boolean enabled(String id) {
        return !disabled.contains(id);
    }

    public int alive(String id) {
        return (int) mobs.live().stream().filter(m -> id.equals(m.spawn()) && m.alive()).count();
    }

    /** Seconds until each dead mob's place opens again, soonest first. */
    public List<Long> respawning(String id) {
        long now = wallClock.getAsLong();
        return respawns.getOrDefault(id, List.of()).stream().filter(t -> t > now).sorted().map(t -> (t - now + 999) / 1000).toList();
    }

    // ---- loading

    /**
     * Replaces the spawns with what {@link SpawnStore#read} returned; the mobs they name must be loaded by now.
     * {@code saved} counts only the first time: after that, what is in memory is newer.
     */
    public void apply(Map<String, String> texts, SpawnStore.State saved) {
        if (!restored) {
            restored = true;
            disabled.addAll(saved.disabled());
            saved.respawns().forEach((id, times) -> respawns.put(id, new ArrayList<>(times)));
        }
        SpawnParser parser = new SpawnParser(definitions::get);
        Map<String, List<String>> failed = new LinkedHashMap<>();
        Map<String, Active> before = new HashMap<>(active);
        active.clear();
        texts.forEach((id, text) -> {
            String file = "spawns/" + id + ".yml";
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.loadFromString(text);
            } catch (InvalidConfigurationException e) {
                failed.put(id, List.of(file + ": not valid YAML: " + e.getMessage()));
                return;
            }
            SpawnParser.Result result = parser.parse(yaml, id, file);
            if (!result.ok()) {
                failed.put(id, result.errors());
            } else if (most > 0 && active.size() >= most) {
                failed.put(id, List.of(file + ": there are already " + most + " spawns (limits.spawns)"));
            } else {
                Active known = before.get(id);
                boolean same = known != null && known.definition.equals(result.definition());
                active.put(id, same ? known : new Active(result.definition(), clock.getAsLong()));
            }
        });
        errors = failed;
        for (MobInstance mob : mobs.live()) { // an edited arena counts for mobs already in it
            Active a = mob.spawn() == null ? null : active.get(mob.spawn());
            if (a != null && a.definition.mob().equals(mob.definition().id())) {
                mobs.arena(mob, a.definition.arena());
            }
        }
    }

    // ---- commands

    /** Turns a spawn on or off. Mobs it already brought in stay. */
    public void enable(Active a, boolean on) {
        if (on ? disabled.remove(a.definition.id()) : disabled.add(a.definition.id())) {
            a.rearm(clock.getAsLong());
            dirty = true;
        }
    }

    /**
     * Sets a spawn off by hand. {@code force} skips its conditions, its respawn delay and it being disabled, but
     * never its limit.
     */
    public Outcome trigger(Active a, boolean force) {
        return fire(a, "command", force);
    }

    // ---- every tick

    /** {@code room} is whether this tick can still take the cost of spawning a mob. */
    public void tick(boolean room) {
        long now = clock.getAsLong();
        countDeaths();
        int turn = 0;
        for (Active a : active.values()) {
            turn++;
            if (!enabled(a.definition.id())) {
                continue;
            }
            SpawnDefinition.Triggers t = a.definition.triggers();
            if (t.everyTicks() > 0 && now >= a.nextTimer) {
                a.nextTimer = now + t.everyTicks();
                fire(a, "timer", false);
            }
            if (t.redstone() != null && justPowered(a)) {
                fire(a, "redstone", false);
            }
            if (t.entering() && (now + turn) % LOOK_EVERY == 0 && justEntered(a)) {
                fire(a, "player-enters", false);
            }
        }
        if (room) {
            bringIn(now);
        }
        if (dirty && now % SAVE_EVERY == 0) {
            save();
        }
    }

    private void countDeaths() {
        for (MobInstance mob : mobs.live()) {
            if (mob.spawn() != null && mob.state() == MobInstance.State.DEAD) {
                died(mob);
            }
        }
        counted.removeIf(id -> mobs.get(id).isEmpty());
    }

    private void died(MobInstance mob) {
        if (!counted.add(mob.id())) {
            return;
        }
        Active a = active.get(mob.spawn());
        if (a != null && a.definition.respawnSeconds() > 0) {
            respawns.computeIfAbsent(mob.spawn(), id -> new ArrayList<>())
                    .add(wallClock.getAsLong() + a.definition.respawnSeconds() * 1000L);
            dirty = true;
        }
    }

    /** Vanilla death (/kill, the void) has no death pose for {@link #countDeaths} to see. LOWEST: before the mob is forgotten. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(EntityDeathEvent event) {
        mobs.of(event.getEntity()).filter(m -> m.spawn() != null).ifPresent(this::died);
    }

    /** A portal would take it out of its arena, into a world where the box means nothing. */
    @EventHandler(ignoreCancelled = true)
    public void onPortal(EntityPortalEvent event) {
        if (mobs.of(event.getEntity()).filter(m -> m.arena() != null).isPresent()) {
            event.setCancelled(true);
        }
    }

    /** So would a boat or a minecart. */
    @EventHandler(ignoreCancelled = true)
    public void onMount(EntityMountEvent event) {
        if (mobs.of(event.getEntity()).filter(m -> m.arena() != null).isPresent()) {
            event.setCancelled(true);
        }
    }

    private boolean justEntered(Active a) {
        World world = Bukkit.getWorld(a.definition.place().world());
        if (world == null) {
            return false;
        }
        Set<UUID> now = new HashSet<>();
        for (Player player : world.getPlayers()) {
            if (plays(player) && inArea(a.definition, player.getLocation())) {
                now.add(player.getUniqueId());
            }
        }
        boolean entered = !a.inside.containsAll(now);
        a.inside = now;
        return entered;
    }

    private static boolean plays(Player player) {
        return !player.isDead() && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
    }

    private static boolean inArea(SpawnDefinition d, Location at) {
        Box box = d.triggers().enterBox();
        return box != null ? box.contains(at.getX(), at.getY(), at.getZ(), 0) : near(d.place(), at, d.triggers().enterRadius());
    }

    private static boolean near(SpawnDefinition.Place p, Location at, double blocks) {
        double dx = at.getX() - p.x(), dy = at.getY() - p.y(), dz = at.getZ() - p.z();
        return dx * dx + dy * dy + dz * dz <= blocks * blocks;
    }

    private boolean justPowered(Active a) {
        World world = Bukkit.getWorld(a.definition.place().world());
        SpawnDefinition.BlockAt at = a.definition.triggers().redstone();
        // Power comes from the blocks around it and the ones behind those, which may be in the next chunk.
        if (world == null || !probe.loaded(world, at.x() - 2, at.z() - 2) || !probe.loaded(world, at.x() + 2, at.z() - 2)
                || !probe.loaded(world, at.x() - 2, at.z() + 2) || !probe.loaded(world, at.x() + 2, at.z() + 2)) {
            return false;
        }
        boolean now = probe.powered(world, at.x(), at.y(), at.z());
        boolean rose = now && Boolean.FALSE.equals(a.powered);
        a.powered = now;
        return rose;
    }

    // ---- setting it off

    private Outcome fire(Active a, String by, boolean force) {
        SpawnDefinition d = a.definition;
        String refused = null;
        if (!force) {
            refused = enabled(d.id()) ? unmet(d) : "it is disabled";
        }
        int wanted = 0;
        if (refused == null) {
            int alive = alive(d.id()) + a.owed;
            List<Long> dead = force ? List.of() : respawning(d.id());
            wanted = Math.max(0, Math.min(d.count(), d.limit() - alive - dead.size()));
            if (wanted < d.count()) {
                refused = (d.count() - wanted) + " over its limit of " + d.limit() + ": " + alive + " alive or on their way"
                        + (dead.isEmpty() ? "" : ", " + dead.size() + " respawning, the next in " + dead.getFirst() + " s");
            }
        }
        if (wanted > 0) {
            a.owed += wanted;
            a.owedUntil = clock.getAsLong() + KEEP_TRYING;
            a.nextTry = 0;
        }
        a.last = by + ": " + (wanted > 0 ? wanted + " on their way" : "none") + (refused == null ? "" : ", " + refused);
        return new Outcome(wanted, refused);
    }

    /** The condition that doesn't hold now, or null. */
    private static String unmet(SpawnDefinition d) {
        World world = Bukkit.getWorld(d.place().world());
        if (world == null) {
            return "world " + d.place().world() + " isn't loaded";
        }
        SpawnDefinition.Conditions c = d.conditions();
        if (!c.timeFits(world.getTime())) {
            return "the time is " + world.getTime() + ", not " + c.fromTime() + " to " + c.toTime();
        }
        if (c.countsPlayers()) {
            long players = world.getPlayers().stream().filter(p -> plays(p) && near(d.place(), p.getLocation(), c.within())).count();
            if (players < c.minPlayers() || players > c.maxPlayers()) {
                return players + " players within " + c.within() + " blocks";
            }
        }
        return null;
    }

    /** One mob a tick over all spawns: spawning one with a model took 8 to 20 ms of a tick (2026-12-19). */
    private void bringIn(long now) {
        for (Active a : active.values()) {
            if (a.owed == 0 || now < a.nextTry) {
                continue;
            }
            String problem = bringOne(a.definition);
            if (problem == null) {
                a.owed--;
                a.owedUntil = now + KEEP_TRYING;
                return;
            }
            a.nextTry = now + TRY_EVERY;
            if (now >= a.owedUntil) {
                a.last = a.owed + " not spawned: " + problem;
                a.owed = 0;
            }
        }
    }

    /** Null if it worked, or what stopped it. */
    private String bringOne(SpawnDefinition d) {
        World world = Bukkit.getWorld(d.place().world());
        if (world == null) {
            return "world " + d.place().world() + " isn't loaded";
        }
        if (!probe.loaded(world, d.place().x(), d.place().z())) {
            return "its chunk isn't loaded";
        }
        MobDefinition mob = definitions.get(d.mob()).orElse(null);
        if (mob == null) {
            return "mob " + d.mob() + " isn't loaded";
        }
        Location at = spot(d, mob, world);
        if (at == null) {
            return "no room for " + d.mob();
        }
        try {
            MobInstance instance = mobs.spawn(mob, at, false, d.id());
            mobs.arena(instance, d.arena());
            return instance.entity().isValid() ? null : "the server or another plugin refused the spawn";
        } catch (IllegalStateException full) { // limits.mobs-per-world
            return full.getMessage();
        }
    }

    private Location spot(SpawnDefinition d, MobDefinition mob, World world) {
        SpawnDefinition.Place p = d.place();
        if (p.exact()) {
            return fits(d, mob, world, p.x(), p.y(), p.z()) ? new Location(world, p.x(), p.y(), p.z(), p.yaw(), 0) : null;
        }
        var random = ThreadLocalRandom.current();
        Ai.Move move = mob.ai().move();
        int looked = 0;
        for (int i = 0; i < DRAWS && looked < SPOTS; i++) {
            double x, z, top, depth;
            if (p.box() != null) {
                Box b = p.box();
                x = random.nextDouble(b.minX(), b.maxX());
                z = random.nextDouble(b.minZ(), b.maxZ());
                top = b.maxY();
                depth = b.maxY() - b.minY() + 0.1; // a floor level with the bottom counts
            } else {
                double angle = random.nextDouble(2 * Math.PI), r = p.radius() * Math.sqrt(random.nextDouble()); // even over the disc
                x = p.x() + Math.cos(angle) * r;
                z = p.z() + Math.sin(angle) * r;
                top = p.y() + UP;
                depth = UP + DOWN;
            }
            if (d.arena() != null && d.arena().excess(x, d.arena().minY(), z, mob.hitbox().width() / 2, 0) > 0) {
                continue;
            }
            looked++;
            Double floor = probe.loaded(world, x, z) ? probe.floor(world, x, top, z, depth) : null;
            if (floor == null) {
                continue;
            }
            double y = move.flies() ? floor + move.height() : floor;
            if (fits(d, mob, world, x, y, z)) {
                return new Location(world, x, y, z, random.nextFloat() * 360, 0);
            }
        }
        return null;
    }

    private boolean fits(SpawnDefinition d, MobDefinition mob, World world, double x, double y, double z) {
        double half = mob.hitbox().width() / 2, height = mob.hitbox().height();
        return (d.arena() == null || d.arena().excess(x, y, z, half, height) == 0)
                && probe.free(world, new BoundingBox(x - half, y + 0.01, z - half, x + half, y + height, z + half));
    }

    // ---- saving

    private void save() {
        dirty = false;
        long now = wallClock.getAsLong();
        Map<String, List<Long>> times = new LinkedHashMap<>();
        respawns.values().forEach(list -> list.removeIf(t -> t <= now));
        respawns.values().removeIf(List::isEmpty);
        respawns.forEach((id, list) -> times.put(id, List.copyOf(list)));
        SpawnStore.State snapshot = new SpawnStore.State(Set.copyOf(disabled), times);
        writer.execute(() -> {
            try {
                store.saveState(snapshot);
            } catch (Exception e) {
                log.log(Level.SEVERE, "Could not save spawn-state.yml", e);
            }
        });
    }

    /** Plugin disable: the spawned mobs go, since nothing would hold them any more, and pending writes finish. */
    public void shutdown() {
        for (MobInstance mob : List.copyOf(mobs.live())) {
            if (mob.spawn() != null) {
                mobs.remove(mob);
            }
        }
        if (dirty) {
            save();
        }
        writer.shutdown();
        try {
            if (!writer.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warning("spawn-state.yml was still being written at shutdown");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
