package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.attack.Ranged;
import dev.infinityengine.attack.WorldProbe;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.SoundPlayer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Husk;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;
import org.mockbukkit.mockbukkit.world.WorldMock;

/**
 * Doc.md 8.5: projectiles, waves, strikes and beams. The world is a fake: chunks load up to {@link #edge}
 * on z, and there may be a wall facing the mob at {@link #wall}. The mob stands at (0.5, 64, 0.5) facing +z.
 */
class RangedTest {

    private static final Map<String, Integer> ANIMATIONS = Map.of("idle", 80, "walk", 32, "death", 30, "shoot", 200);

    private static final String TURRET = """
            id: turret
            base: husk
            model: turret
            stats: { health: 100, armor: 0, knockback-resistance: 0 }
            hitbox: { width: 1.0, height: 2.0 }
            walk-speed: 1
            animations: { idle: loop, walk: loop, death: hold }
            projectiles:
              dart: { particles: end_rod, speed: 20, range: 40, damage: 4 }
              lob: { particles: end_rod, speed: 18, path: arc, gravity: 0.05, life: 5, damage: 4 }
              seeker: { particles: end_rod, speed: 10, path: homing, turn: 90, life: 6, damage: 4 }
              bullet: { particles: end_rod, speed: 80, range: 40, radius: 0.2, damage: 6 }
              ball: { particles: end_rod, speed: 20, range: 40, damage: 4, on-block: bounce, bounces: 1 }
              bomb:
                particles: end_rod
                speed: 20
                range: 40
                damage: 4
                on-block: burst
                burst: { radius: 3, damage: 7 }
            attacks:
              dart: { animation: shoot, timeline: [ { at: 0.05, projectile: dart, offset: [0, 0, 1.5], aim: forward } ] }
              lob: { animation: shoot, timeline: [ { at: 0.05, projectile: lob, offset: [0, 0, 1.5], aim: forward } ] }
              aimed_lob: { animation: shoot, timeline: [ { at: 0.05, projectile: lob, offset: [0, 0, 1.5] } ] }
              seeker: { animation: shoot, timeline: [ { at: 0.05, projectile: seeker, offset: [0, 0, 1.5], aim: forward } ] }
              bullet: { animation: shoot, timeline: [ { at: 0.05, projectile: bullet, offset: [0, 0, 1.5], aim: forward } ] }
              ball: { animation: shoot, timeline: [ { at: 0.05, projectile: ball, offset: [0, 0, 1.5], aim: forward } ] }
              bomb: { animation: shoot, timeline: [ { at: 0.05, projectile: bomb, offset: [0, 0, 1.5], aim: forward } ] }
              fan: { animation: shoot, timeline: [ { at: 0.05, projectile: dart, offset: [0, 0, 1.5], aim: forward, count: 3, spread: 40 } ] }
              wave:
                animation: shoot
                timeline:
                  - { at: 0.05, wave: { speed: 20, reach: 10, width: 1, height: 1, damage: 5 } }
              strike:
                animation: shoot
                timeline:
                  - { at: 0.05, strike: { delay: 1, radius: 2, damage: 9 } }
              beam:
                animation: shoot
                timeline:
                  - { at: 0.05, beam: { offset: [0, 0, 1.5], length: 20, warn: 0.5, seconds: 1.5, damage: 2, every: 0.5 } }
              slap: { animation: shoot, timeline: [ { at: 0.05, damage: 3, shape: circle, radius: 4 } ] }
              volley:
                animation: shoot
                timeline:
                  - { at: 0.05, projectile: dart, offset: [0, 0, 1.5], aim: forward }
                  - { at: 0.05, strike: { delay: 1, radius: 2, damage: 9 } }
                  - { at: 0.05, beam: { offset: [0, 0, 1.5], length: 20, warn: 0.5, seconds: 1, damage: 2 } }
            """;

    private ServerMock server;
    private WorldMock world;
    private final AtomicLong now = new AtomicLong();
    private AttackRunner attacks;
    private MobInstance turret;
    private Husk entity;
    private double edge = 1000;
    private double wall = Double.NaN;

    private final WorldProbe probe = new WorldProbe() {
        @Override
        public boolean loaded(World w, double x, double z) {
            return z < edge;
        }

        @Override
        public BlockHit block(World w, Vector from, Vector to) {
            if (Double.isNaN(wall) || from.getZ() > wall || to.getZ() < wall) {
                return null;
            }
            double f = (wall - from.getZ()) / (to.getZ() - from.getZ());
            return new BlockHit(from.clone().add(to.clone().subtract(from).multiply(f)), new Vector(0, 0, -1));
        }
    };

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        setUpWith(12);
    }

    private void setUpWith(int perMob) {
        ModelEngine engine = engine();
        DefinitionRegistry definitions = new DefinitionRegistry(Path.of("unused"), m -> Optional.of(ANIMATIONS));
        definitions.apply(Map.of("mobs/turret/mob.yml", TURRET));
        MobDefinition definition = definitions.get("turret").orElseThrow(() -> new AssertionError(definitions.errors()));
        EffectManager effects = new EffectManager(engine, 60, 0, new SoundPlayer(0));
        attacks = new AttackRunner(effects, now::get, probe, perMob, 60);
        entity = lenient(world.spawn(new Location(world, 0.5, 64, 0.5, 0, 0), Husk.class));
        turret = new MobInstance("turret-1", definition, entity, engine.attach(entity, "turret", false), 1, false);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private static Husk lenient(Husk real) {
        return (Husk) Proxy.newProxyInstance(Husk.class.getClassLoader(), new Class<?>[] {Husk.class}, (proxy, method, args) -> {
            try {
                return method.invoke(real, args);
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof UnimplementedOperationException) {
                    return method.getReturnType() == boolean.class ? false : null;
                }
                throw e.getCause();
            }
        });
    }

    private ModelEngine engine() {
        ModelEngine.Handle handle = (ModelEngine.Handle) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(),
                new Class<?>[] {ModelEngine.Handle.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "model" -> "turret";
                    case "displays" -> 0;
                    case "hitboxes" -> Map.of();
                    case "closed" -> false;
                    default -> null;
                });
        return (ModelEngine) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(), new Class<?>[] {ModelEngine.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "animations" -> Optional.of(ANIMATIONS);
                    case "attach", "attachHidden", "place" -> handle;
                    case "bones" -> 0;
                    default -> null;
                });
    }

    private void fire(String attack, PlayerMock target) {
        attacks.start(turret, turret.definition().attacks().get(attack), target, -1);
    }

    private void tick() {
        now.incrementAndGet();
        attacks.tick();
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            tick();
        }
    }

    private List<Ranged.Shot> shots() {
        return attacks.ranged().live();
    }

    private Ranged.Bolt bolt() {
        return (Ranged.Bolt) shots().stream().filter(Ranged.Bolt.class::isInstance).findFirst().orElseThrow();
    }

    private PlayerMock player(double x, double y, double z) {
        PlayerMock p = server.addPlayer();
        p.teleport(new Location(world, x, y, z));
        return p;
    }

    @Test
    void aStraightShotFollowsItsLineWithin0point1Blocks() {
        fire("dart", null);
        for (int n = 1; n <= 30; n++) {
            tick();
            Vector at = bolt().position();
            assertEquals(0.5, at.getX(), 0.1);
            assertEquals(65.5, at.getY(), 0.1);
            assertEquals(0.5 + n, at.getZ(), 0.1, "after " + n + " ticks");
        }
    }

    @Test
    void anArcFallsLikeAnArrow() {
        fire("lob", null);
        double d = 0.99, g = 0.05, v0 = 0.9;
        for (int n = 1; n <= 30; n++) {
            tick();
            double dn = Math.pow(d, n);
            Vector at = bolt().position();
            assertEquals(0.5 + v0 * (1 - dn) / (1 - d), at.getZ(), 0.1, "z after " + n);
            assertEquals(65.5 - g / (1 - d) * (n - (1 - dn) / (1 - d)), at.getY(), 0.1, "y after " + n);
        }
    }

    @Test
    void anAimedArcLandsOnItsTarget() {
        PlayerMock target = player(0.5, 64, 12.5);
        double before = target.getHealth();
        fire("aimed_lob", target);
        ticks(60);
        assertEquals(before - 4, target.getHealth(), 1e-9, "the lob came down on the player 12 blocks away");
        assertTrue(shots().isEmpty());
    }

    @Test
    void aHomingShotTurnsAtItsRateTowardItsTarget() {
        // Off to the side, and outside its 6.4-block turning circle: closer, and it would circle the player for ever.
        PlayerMock target = player(20.5, 64, 0.5);
        fire("seeker", target);
        tick();
        Vector first = bolt().velocity();
        tick();
        double turned = Math.toDegrees(bolt().velocity().angle(first));
        assertEquals(4.5, turned, 0.01, "90 degrees a second is 4.5 a tick");
        double before = target.getHealth();
        ticks(100);
        assertEquals(before - 4, target.getHealth(), 1e-9, "it came round and hit");
    }

    @Test
    void aShotFourBlocksATickStillHitsThePlayerInItsWay() {
        PlayerMock target = player(0.5, 64, 9.7);
        double before = target.getHealth();
        fire("bullet", null);
        ticks(5);
        assertEquals(before - 6, target.getHealth(), 1e-9);
        assertTrue(shots().isEmpty(), "it stopped in the player");
    }

    @Test
    void aWallStopsBouncesOrBurstsIt() {
        wall = 6;
        fire("dart", null);
        ticks(8);
        assertTrue(shots().isEmpty(), "stopped at the wall");

        fire("ball", null);
        ticks(6);
        assertTrue(bolt().velocity().getZ() < 0, "bounced back");
        assertTrue(bolt().position().getZ() < 6);
        ticks(40);
        assertTrue(shots().isEmpty(), "one bounce, then it runs out of range");

        PlayerMock near = player(2.0, 64, 5.0); // beside its path, not in it
        PlayerMock far = player(8.5, 64, 4.5);
        double health = near.getHealth();
        fire("bomb", null);
        ticks(8);
        assertTrue(shots().isEmpty());
        assertEquals(health - 7, near.getHealth(), 1e-9, "1.4 blocks from the blast");
        assertEquals(health, far.getHealth(), 1e-9, "8 blocks off");
    }

    @Test
    void aShotEndsWhenItsOwnerDiesOrAtAnUnloadedChunk() {
        edge = 10;
        fire("dart", null);
        ticks(8);
        assertEquals(1, shots().size());
        ticks(2);
        assertTrue(shots().isEmpty(), "dropped before it entered the unloaded chunk at z 10");
        assertTrue(noShotPast(10));

        edge = 1000;
        fire("dart", null);
        ticks(3);
        assertEquals(1, shots().size());
        entity.remove();
        tick();
        assertTrue(shots().isEmpty(), "gone with its mob");
    }

    private boolean noShotPast(double z) {
        return shots().stream().noneMatch(s -> s.position().getZ() >= z);
    }

    @Test
    void aFanSpreadsEvenlyAndTheCapsHold() {
        fire("fan", null);
        tick();
        List<Double> yaws = shots().stream().map(s -> {
            Vector v = ((Ranged.Bolt) s).velocity();
            return Math.toDegrees(Math.atan2(-v.getX(), v.getZ()));
        }).sorted().toList();
        assertEquals(List.of(-20.0, 0.0, 20.0), yaws.stream().map(y -> (double) Math.round(y)).toList());

        attacks.ranged().removeAll();
        setUpWith(2);
        fire("fan", null);
        tick();
        assertEquals(2, shots().size());
        assertEquals(1, attacks.ranged().capped());
    }

    @Test
    void aStaggerEndsWaitingStrikesAndBeamsButNotShotsInFlight() {
        fire("volley", null);
        tick();
        assertEquals(3, shots().size());
        attacks.cancel(turret, true);
        assertEquals(1, shots().size());
        assertTrue(shots().get(0) instanceof Ranged.Bolt);
    }

    /** A plugin that hits the mob back from a damage listener can stagger it or change its phase mid-tick. */
    private void cancelWhenAPlayerIsHurt(MobInstance... mobs) {
        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void onDamage(EntityDamageEvent event) {
                for (MobInstance mob : mobs) {
                    attacks.cancel(mob, true);
                }
            }
        }, MockBukkit.createMockPlugin());
    }

    @Test
    void aShotThatGetsItsOwnAttackCancelledEndsCleanly() {
        PlayerMock target = player(0.5, 64, 10.5);
        double health = target.getHealth();
        cancelWhenAPlayerIsHurt(turret);
        fire("volley", target);
        ticks(12);
        assertEquals(health - 4, target.getHealth(), 1e-9, "the dart landed; the strike and beam ended with the attack");
        assertTrue(shots().isEmpty());
    }

    @Test
    void aBlowThatGetsAttacksCancelledEndsCleanly() {
        Husk other = lenient(world.spawn(new Location(world, 1.5, 64, 0.5, 0, 0), Husk.class));
        MobInstance second = new MobInstance("turret-2", turret.definition(), other,
                engine().attach(other, "turret", false), 1, false);
        player(0.5, 64, 2.5);
        cancelWhenAPlayerIsHurt(turret, second);
        fire("slap", null);
        attacks.start(second, second.definition().attacks().get("slap"), null, -1);
        ticks(3);
        assertEquals(0, attacks.count());
    }

    @Test
    void aWaveHitsEachPlayerOnceAndJumpingClearsIt() {
        PlayerMock grounded = player(5.5, 64, 0.5);
        PlayerMock jumping = player(0.5, 65.2, 5.5);
        double health = grounded.getHealth();
        fire("wave", null);
        ticks(12);
        assertTrue(shots().isEmpty(), "10 blocks at a block a tick");
        assertEquals(health - 5, grounded.getHealth(), 1e-9, "hit once");
        assertEquals(health, jumping.getHealth(), 1e-9, "its feet were over the 1-block wave");
    }

    @Test
    void aStrikeLandsWhereTheTargetWas() {
        PlayerMock target = player(6.5, 64, 6.5);
        double health = target.getHealth();
        fire("strike", target);
        ticks(5);
        target.teleport(new Location(world, 12.5, 64, 6.5)); // walked out of the ring
        PlayerMock late = player(6.5, 64, 7.5);
        ticks(20);
        assertEquals(health, target.getHealth(), 1e-9);
        assertEquals(health - 9, late.getHealth(), 1e-9);
        assertTrue(shots().isEmpty());
    }

    @Test
    void aBeamWarnsThenHurtsEveryInterval() {
        PlayerMock target = player(0.5, 64, 10.5);
        double health = target.getHealth();
        fire("beam", target);
        ticks(10);
        assertEquals(health, target.getHealth(), 1e-9, "0.5 s of warning");
        ticks(30);
        assertEquals(health - 3 * 2, target.getHealth(), 1e-9, "2 every 0.5 s for 1.5 s");
        assertTrue(shots().isEmpty());
    }
}
