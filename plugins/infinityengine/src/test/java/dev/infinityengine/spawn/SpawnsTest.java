package dev.infinityengine.spawn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.destroystokyo.paper.entity.ai.MobGoals;
import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.attack.WorldProbe;
import dev.infinityengine.define.Box;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.SoundPlayer;
import dev.infinityengine.mob.Fakes;
import dev.infinityengine.mob.MobBrain;
import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.mob.MobManager;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** Doc.md 8.8. A flat floor with its top at y = 64. The pup is 1 x 2. */
class SpawnsTest {
    private static final Map<String, Integer> ANIMATIONS = Map.of("idle", 80, "death", 30);
    private static final String PUP = """
            id: pup
            base: husk
            model: any
            hitbox: { width: 1.0, height: 2.0 }
            walk-speed: 4
            stats: { health: 100, armor: 0, knockback-resistance: 0 }
            """;
    private static final String AT = "mob: pup\nwhere: { world: world, point: [0.5, 64, 0.5], yaw: 90 }\n";
    private static final String ROUND = "mob: pup\nwhere: { world: world, center: [0.5, 64, 0.5], radius: 10 }\n";

    @TempDir
    Path folder;
    private final AtomicLong now = new AtomicLong();
    private final AtomicLong millis = new AtomicLong(1_000_000);
    private boolean loaded = true;
    private boolean roomy = true;
    private boolean lever;
    private ServerMock server;
    private WorldMock world;
    private DefinitionRegistry definitions;
    private MobManager mobs;
    private MobBrain brain;
    private Spawns spawns;

    private final WorldProbe probe = new WorldProbe() {
        @Override
        public boolean loaded(World w, double x, double z) {
            return loaded;
        }

        @Override
        public BlockHit block(World w, Vector from, Vector to) {
            return null;
        }

        @Override
        public Double floor(World w, double x, double y, double z, double down) {
            return y >= 64 && y - down <= 64 ? 64.0 : null;
        }

        @Override
        public boolean free(World w, BoundingBox box) {
            return roomy;
        }

        @Override
        public boolean powered(World w, int x, int y, int z) {
            return lever && x == 3 && y == 64 && z == 3;
        }
    };

    @BeforeEach
    @SuppressWarnings("unchecked") // ServerMock.getBanList, seen again by subclassing it
    void setUp() {
        server = MockBukkit.mock(new ServerMock() {
            @Override
            public MobGoals getMobGoals() { // not implemented in MockBukkit
                return Fakes.inert(MobGoals.class, ANIMATIONS);
            }
        });
        world = new Fakes.LenientWorld();
        world.setName("world");
        server.addWorld(world);
        start();
    }

    @AfterEach
    void tearDown() {
        try {
            if (spawns != null) {
                spawns.shutdown();
            }
        } finally {
            MockBukkit.unmock();
        }
    }

    private void start() {
        ModelEngine engine = Fakes.inert(ModelEngine.class, ANIMATIONS);
        definitions = new DefinitionRegistry(Path.of("unused"), m -> Optional.of(ANIMATIONS));
        definitions.apply(Map.of("mobs/pup/mob.yml", PUP));
        assertTrue(definitions.errors().isEmpty(), definitions.errors().toString());
        mobs = new MobManager(MockBukkit.createMockPlugin(), engine, definitions, 20);
        EffectManager effects = new EffectManager(engine, 60, 0, new SoundPlayer(0));
        brain = new MobBrain(mobs, new AttackRunner(effects, now::get, probe, 0, 0), effects, engine, now::get);
        spawns = new Spawns(mobs, definitions, new SpawnStore(folder), probe, Logger.getLogger("test"), now::get, millis::get, 0);
        mobs.restoreLoaded();
    }

    private Spawns.Active load(String yaml) {
        apply(Map.of("den", yaml));
        assertEquals(Map.of(), spawns.errors());
        return spawns.get("den").orElseThrow();
    }

    private void apply(Map<String, String> texts) {
        try {
            spawns.apply(texts, new SpawnStore(folder).readState());
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            now.incrementAndGet();
            millis.addAndGet(50);
            brain.tick();
            spawns.tick(true);
        }
    }

    private int alive() {
        return spawns.alive("den");
    }

    private void killOne() {
        brain.die(mobs.live().stream().filter(MobInstance::alive).findFirst().orElseThrow());
    }

    private PlayerMock player(double x, double z) {
        PlayerMock p = server.addPlayer();
        p.setGameMode(GameMode.SURVIVAL);
        p.teleport(new Location(world, x, 64, z));
        return p;
    }

    // ---- where

    @Test
    void itAppearsAtThePointAndIsNeverSaved() {
        load(AT);
        assertEquals(new Spawns.Outcome(1, null), spawns.trigger(spawns.get("den").orElseThrow(), false));
        ticks(2);
        MobInstance mob = mobs.live().iterator().next();
        Location at = mob.entity().getLocation();
        assertEquals(new Vector(0.5, 64, 0.5), at.toVector());
        assertEquals(90, at.getYaw());
        assertEquals("den", mob.spawn());
        assertFalse(mob.entity().isPersistent());
    }

    @Test
    void aRadiusAndABoxScatterThemOneATick() {
        Spawns.Active den = load(ROUND + "count: 8\n");
        spawns.trigger(den, false);
        ticks(1);
        assertEquals(1, alive());
        ticks(10);
        assertEquals(8, alive());
        for (MobInstance mob : mobs.live()) {
            Location at = mob.entity().getLocation();
            assertTrue(Math.hypot(at.getX() - 0.5, at.getZ() - 0.5) <= 10.01);
            assertEquals(64, at.getY());
        }
        Spawns.Active other = boxed();
        spawns.trigger(other, false);
        ticks(10);
        assertEquals(4, spawns.alive("pen"));
        mobs.live().stream().filter(m -> "pen".equals(m.spawn())).map(m -> m.entity().getLocation())
                .forEach(at -> assertTrue(at.getX() >= 20 && at.getX() <= 25 && at.getZ() >= 0 && at.getZ() <= 5));
    }

    private Spawns.Active boxed() {
        apply(Map.of("pen", "mob: pup\nwhere: { world: world, box: [[20, 64, 0], [25, 68, 5]] }\ncount: 4\n"));
        return spawns.get("pen").orElseThrow();
    }

    @Test
    void theArenaHoldsThemWholeAndSurvivesARefresh() {
        String yaml = ROUND + "count: 6\narena: [[-3, 64, -3], [3, 70, 3]]\n";
        spawns.trigger(load(yaml), false);
        ticks(60);
        assertEquals(6, alive());
        Box arena = new Box(-3, 64, -3, 3, 70, 3);
        for (MobInstance mob : mobs.live()) {
            Location at = mob.entity().getLocation();
            assertEquals(0, arena.excess(at.getX(), at.getY(), at.getZ(), 0.5, 2), at.toVector().toString());
        }
        mobs.restoreLoaded();
        load(yaml.replace("[3, 70, 3]", "[5, 70, 5]"));
        assertEquals(6, alive(), "still this spawn's");
        mobs.live().forEach(m -> assertEquals(new Box(-3, 64, -3, 5, 70, 5), m.arena(), "an edited arena counts at once"));
    }

    @Test
    void withNoRoomOrChunkItTriesForAWhileThenSaysWhy() {
        Spawns.Active den = load(AT);
        loaded = false;
        spawns.trigger(den, false);
        ticks(50);
        assertEquals(0, alive());
        loaded = true;
        ticks(11);
        assertEquals(1, alive());

        mobs.removeAll();
        roomy = false;
        spawns.trigger(den, false);
        ticks(120);
        roomy = true;
        ticks(50);
        assertEquals(0, alive());
        assertEquals("1 not spawned: no room for pup", den.last());
    }

    // ---- when

    @Test
    void aPlayerComingInSetsItOffOnce() {
        Spawns.Active den = load(AT + "limit: 3\nwhen: { player-enters: 8 }\n");
        PlayerMock p = player(20, 0);
        ticks(20);
        assertEquals(0, alive());
        p.teleport(new Location(world, 5, 64, 0));
        ticks(40);
        assertEquals(1, alive(), "staying in is not coming in");
        assertEquals("player-enters: 1 on their way", den.last());
        player(5, 5);
        ticks(10);
        assertEquals(2, alive(), "a second player is");
        p.teleport(new Location(world, 20, 64, 0));
        ticks(10);
        p.setGameMode(GameMode.CREATIVE);
        p.teleport(new Location(world, 5, 64, 0));
        ticks(10);
        assertEquals(2, alive(), "nobody in creative does");
    }

    @Test
    void theArenaCanBeTheArea() {
        load(AT + "arena: [[-6, 64, -6], [6, 70, 6]]\nwhen: { player-enters: arena }\n");
        PlayerMock p = player(7, 0);
        ticks(10);
        assertEquals(0, alive());
        p.teleport(new Location(world, 5.5, 64, 5.5));
        ticks(10);
        assertEquals(1, alive());
    }

    @Test
    void aTimerFiresUpToTheLimit() {
        load(ROUND + "limit: 3\nwhen: { timer: 2 }\n");
        ticks(39);
        assertEquals(0, alive());
        ticks(3);
        assertEquals(1, alive());
        ticks(200);
        assertEquals(3, alive());
    }

    @Test
    void aLeverSetsItOffEachTimeItIsSwitchedOn() {
        lever = true;
        load(ROUND + "limit: 5\nwhen: { redstone: [3, 64, 3] }\n");
        ticks(20);
        assertEquals(0, alive(), "it was on already");
        lever = false;
        ticks(2);
        lever = true;
        ticks(20);
        assertEquals(1, alive());
        lever = false;
        ticks(2);
        assertEquals(1, alive());
        lever = true;
        ticks(3);
        assertEquals(2, alive());
    }

    // ---- how many, and when not

    @Test
    void aDeadOnesPlaceStaysEmptyForTheRespawnDelay() {
        Spawns.Active den = load(AT + "respawn: 60\n");
        spawns.trigger(den, false);
        ticks(2);
        killOne();
        ticks(5);
        Spawns.Outcome refused = spawns.trigger(den, false);
        assertEquals(0, refused.queued());
        assertEquals("1 over its limit of 1: 0 alive or on their way, 1 respawning, the next in 60 s", refused.refused());
        millis.addAndGet(60_000);
        assertEquals(1, spawns.trigger(den, false).queued());
        ticks(2);
        assertEquals(1, alive());
        killOne();
        ticks(5);
        assertEquals(1, spawns.trigger(den, true).queued(), "--force doesn't wait");
        assertEquals(0, spawns.trigger(den, true).queued(), "but keeps to the limit");
    }

    @Test
    void aVanillaDeathCountsToo() {
        Spawns.Active den = load(AT + "respawn: 60\n");
        spawns.trigger(den, false);
        ticks(2);
        spawns.onDeath(new EntityDeathEvent(mobs.live().iterator().next().entity(),
                DamageSource.builder(DamageType.GENERIC).build(), new ArrayList<>()));
        assertEquals(List.of(60L), spawns.respawning("den"));
    }

    @Test
    void timeAndPlayersNearbyMustFit() {
        Spawns.Active den = load(AT + "conditions: { time: night, players: { min: 2, within: 10 } }\n");
        world.setTime(6000);
        assertEquals("the time is 6000, not 13000 to 23000", spawns.trigger(den, false).refused());
        world.setTime(18000);
        player(3, 3);
        player(30, 3);
        assertEquals("1 players within 10.0 blocks", spawns.trigger(den, false).refused());
        player(4, 4);
        assertNull(spawns.trigger(den, false).refused());
    }

    @Test
    void aFullWorldRefusesButLosesNothing() {
        Spawns.Active den = load(ROUND + "count: 12\nlimit: 50\n");
        spawns.trigger(den, false);
        spawns.trigger(den, false);
        ticks(300);
        assertEquals(20, alive());
        assertTrue(den.last().contains("limits.mobs-per-world"), den.last());
    }

    // ---- restarts

    @Test
    void beingOffAndRespawnDelaysSurviveARestart() throws Exception {
        Spawns.Active den = load(AT + "respawn: 600\nwhen: { timer: 1 }\n");
        ticks(25);
        killOne();
        ticks(2);
        spawns.enable(den, false);
        spawns.shutdown();
        assertTrue(Files.readString(folder.resolve("spawn-state.yml")).contains("den"));

        mobs.removeAll();
        millis.addAndGet(100_000);
        start();
        den = load(AT + "respawn: 600\nwhen: { timer: 1 }\n");
        assertFalse(spawns.enabled("den"));
        assertEquals(1, spawns.respawning("den").size());
        assertEquals(500, spawns.respawning("den").getFirst(), 1);
        ticks(100);
        assertEquals(0, alive());
        assertEquals("it is disabled", spawns.trigger(den, false).refused());
        spawns.enable(den, true);
        millis.addAndGet(600_000);
        ticks(25);
        assertEquals(1, alive());
    }

    @Test
    void shuttingDownTakesItsMobsAndNoOthers() {
        spawns.trigger(load(AT), false);
        ticks(2);
        MobInstance mine = mobs.spawn(definitions.get("pup").orElseThrow(), new Location(world, 30, 64, 30), true);
        spawns.shutdown();
        assertEquals(List.of(mine), List.copyOf(mobs.live()));
        assertTrue(mine.entity().isPersistent());
    }

    // ---- files

    @Test
    void aBadFileDisablesOnlyItself() {
        Map<String, String> texts = new HashMap<>();
        texts.put("good", AT);
        texts.put("torn", "mob: [");
        texts.put("bad", """
                mob: dragon
                where: { world: world, point: [0, 64], box: [[0, 0, 0], [5, 5, 5]] }
                when: { timer: 0, weather: rain }
                count: 99
                conditions: { time: noon }
                """);
        apply(texts);
        assertEquals(Set.of("torn", "bad"), spawns.errors().keySet());
        assertEquals(1, spawns.all().size());
        assertEquals(List.of(
                "spawns/bad.yml: mob: no mob called dragon is loaded",
                "spawns/bad.yml: where: needs exactly one of point, box or center with radius",
                "spawns/bad.yml: count: expected a whole number from 1 to 12, got 99",
                "spawns/bad.yml: when.weather: unknown; expected one of [player-enters, redstone, timer]",
                "spawns/bad.yml: when.timer: expected a number from 1.0 to 86400.0, got 0",
                "spawns/bad.yml: conditions.time: expected day, night or [from, to] in world ticks, got noon"), spawns.errors().get("bad"));
    }

    @Test
    void arenasThatCantWorkAreErrors() {
        error("arena: [[0, 64, 0], [5, 65, 5]]", "too small for pup");
        error("arena: [[0.2, 64, 0], [5, 70, 5]]", "pup doesn't fit inside it at where.point");
        error("arena: [[0, 64, 0], [500, 70, 5]]", "each side must be 1 to 256 blocks; along x it is 500.0");
        error("when: { player-enters: arena }", "there is no arena in this file");
        error("count: 2", "more than one would stand inside each other at a point");
        error("conditions: { players: { min: 3, max: 2 } }", "max is below min");
    }

    private void error(String extra, String message) {
        apply(Map.of("den", AT + extra + "\n"));
        List<String> errors = spawns.errors().getOrDefault("den", List.of());
        assertTrue(errors.size() == 1 && errors.getFirst().contains(message), extra + " gave " + errors);
    }

    @Test
    void theStoreReadsEveryFileAndItsOwnState() throws Exception {
        SpawnStore store = new SpawnStore(folder);
        assertEquals(Map.of(), store.read());
        assertEquals(SpawnStore.State.EMPTY, store.readState());
        Files.createDirectories(folder.resolve("spawns"));
        Files.writeString(folder.resolve("spawns/den.yml"), AT);
        Files.write(folder.resolve("spawns/odd.yml"), new byte[] {(byte) 0xff, (byte) 0xfe, 0x41});
        assertEquals(Set.of("den", "odd"), store.read().keySet());
        var state = new SpawnStore.State(Set.of("den"), Map.of("den", List.of(1_800_000_000_000L, 5L)));
        store.saveState(state);
        assertEquals(state, store.readState());
    }
}
