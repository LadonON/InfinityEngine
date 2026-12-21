package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.attack.WorldProbe;
import dev.infinityengine.define.Box;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.SoundPlayer;
import dev.infinityengine.mob.MobInstance.State;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Husk;
import org.bukkit.util.BoundingBox;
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
 * Doc.md 8.6. The world is a fake: solid boxes in {@link #solid}, with a floor whose top is y = 64, and water
 * boxes in {@link #water}. The mob is 1 x 2, starts at (0.5, 64, 0.5) facing +z and walks 4 blocks a second.
 */
class BehavioursTest {
    private static final Map<String, Integer> ANIMATIONS = Map.of("idle", 80, "walk", 32, "death", 30, "leap", 60, "flap", 20);

    private static final String BASE = """
            id: beast
            base: husk
            model: beast
            stats: { health: 100, armor: 0, knockback-resistance: 0 }
            hitbox: { width: 1.0, height: 2.0 }
            walk-speed: 4
            animations: { idle: loop, walk: loop, flap: loop, death: hold }
            attacks:
              leap: { animation: leap, motion: [[0.5, 0], [1.5, 6]], rise: [[0.5, 0], [1.0, 3], [1.5, 0]] }
              behind: { animation: leap, timeline: [ { at: 0.05, blink: { to: behind, distance: 3 } } ] }
              away: { animation: leap, timeline: [ { at: 0.05, blink: { to: away, distance: 8 } } ] }
              home: { animation: leap, timeline: [ { at: 0.05, blink: { to: home } } ] }
            """;

    private final List<BoundingBox> solid = new ArrayList<>();
    private final List<BoundingBox> water = new ArrayList<>();
    private final AtomicLong now = new AtomicLong();
    private ServerMock server;
    private WorldMock world;
    private AttackRunner attacks;
    private MobBrain brain;
    private MobManager mobs;
    private MobInstance mob;
    private boolean gravity = true;

    private final WorldProbe probe = new WorldProbe() {
        @Override
        public boolean loaded(World w, double x, double z) {
            return Math.abs(x) < 200 && Math.abs(z) < 200;
        }

        @Override
        public BlockHit block(World w, Vector from, Vector to) {
            Vector step = to.clone().subtract(from);
            for (double f = 0; f <= 1; f += 0.01) {
                Vector at = from.clone().add(step.clone().multiply(f));
                if (solid.stream().anyMatch(b -> b.contains(at))) {
                    return new BlockHit(at, new Vector(0, 1, 0));
                }
            }
            return null;
        }

        @Override
        public Double floor(World w, double x, double y, double z, double down) {
            Double best = null;
            for (BoundingBox b : solid) {
                if (x >= b.getMinX() && x < b.getMaxX() && z >= b.getMinZ() && z < b.getMaxZ() && b.getMinY() < y) {
                    double top = Math.min(y, b.getMaxY()); // a ray that starts inside a block hits it there
                    if (top >= y - down && (best == null || top > best)) {
                        best = top;
                    }
                }
            }
            return best;
        }

        @Override
        public boolean free(World w, BoundingBox box) {
            return solid.stream().noneMatch(b -> b.overlaps(box));
        }

        @Override
        public boolean water(World w, double x, double y, double z) {
            return water.stream().anyMatch(b -> b.contains(x, y, z));
        }
    };

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        box(-200, 0, -200, 200, 64, 200);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private void box(double x1, double y1, double z1, double x2, double y2, double z2) {
        solid.add(new BoundingBox(x1, y1, z1, x2, y2, z2));
    }

    private void spawn(String ai) {
        ModelEngine engine = engine();
        DefinitionRegistry definitions = new DefinitionRegistry(Path.of("unused"), m -> Optional.of(ANIMATIONS));
        definitions.apply(Map.of("mobs/beast/mob.yml", BASE + "ai:\n" + ai.indent(2)));
        var definition = definitions.get("beast").orElseThrow(() -> new AssertionError(definitions.errors()));
        mobs = new MobManager(MockBukkit.createMockPlugin(), engine, definitions, 20);
        attacks = new AttackRunner(new EffectManager(engine, 60, 0, new SoundPlayer(0)), now::get, probe, 0, 0);
        brain = new MobBrain(mobs, attacks, new EffectManager(engine, 60, 0, new SoundPlayer(0)), engine, now::get);
        Husk entity = lenient(world.spawn(new Location(world, 0.5, 64, 0.5, 0, 0), Husk.class));
        mob = new MobInstance("beast-1", definition, entity, engine.attach(entity, "beast", false), 1, true);
        entity.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).setBaseValue(100);
        entity.setHealth(100);
        gravity = !definition.ai().move().flies(); // MobManager.prepare's job
    }

    private Husk lenient(Husk real) {
        var pathfinder = Proxy.newProxyInstance(Husk.class.getClassLoader(),
                new Class<?>[] {com.destroystokyo.paper.entity.Pathfinder.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? false : null);
        return (Husk) Proxy.newProxyInstance(Husk.class.getClassLoader(), new Class<?>[] {Husk.class}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getPathfinder":
                    return pathfinder;
                case "setGravity":
                    gravity = (Boolean) args[0];
                    return null;
                case "hasGravity":
                    return gravity;
                default:
            }
            try {
                return method.invoke(real, args);
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof UnimplementedOperationException) {
                    return method.getReturnType() == boolean.class ? false : method.getReturnType() == int.class ? 0 : null;
                }
                throw e.getCause();
            }
        });
    }

    private ModelEngine engine() {
        ModelEngine.Handle handle = (ModelEngine.Handle) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(),
                new Class<?>[] {ModelEngine.Handle.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "model" -> "beast";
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

    private PlayerMock player(double x, double y, double z) {
        PlayerMock p = server.addPlayer();
        p.teleport(new Location(world, x, y, z));
        return p;
    }

    /** One tick, with the two rules every behaviour must keep: out of walls, and inside its range. */
    private void tick() {
        now.incrementAndGet();
        brain.think(mob, now.get());
        attacks.tick();
        if (gravity && !mob.airborne()) { // vanilla's part: it falls to the floor
            Location at = at();
            Double floor = probe.floor(world, at.getX(), at.getY() + 0.01, at.getZ(), 64);
            if (floor != null && floor < at.getY() - 0.01) {
                at.setY(floor);
                if (probe.free(world, Shift.body(mob, at.getX(), floor, at.getZ()))) {
                    mob.entity().teleport(at);
                }
            }
        }
        Location at = at();
        assertTrue(probe.free(world, Shift.body(mob, at.getX(), at.getY(), at.getZ())), "in a wall at " + at.toVector());
        var tie = mob.definition().ai().returnHome();
        assertTrue(tie == null || mob.fromHome(at.getX(), at.getZ()) <= tie.range() + 1e-6, "out of its range at " + at.toVector());
        assertEquals(0, mob.outside(at.getX(), at.getY(), at.getZ()), "out of its arena at " + at.toVector());
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            tick();
        }
    }

    private Location at() {
        return mob.entity().getLocation();
    }

    private double gap(PlayerMock p) {
        return Math.hypot(p.getLocation().getX() - at().getX(), p.getLocation().getZ() - at().getZ());
    }

    // ---- targeting

    @Test
    void itGoesForTheWeakestAndSticksForItsTime() {
        spawn("targeting: { pick: lowest-health, stick: 2 }");
        PlayerMock strong = player(0.5, 64, 8), weak = player(8, 64, 0.5);
        weak.setHealth(5);
        tick();
        assertEquals(weak, mob.target());
        strong.setHealth(1);
        ticks(39);
        assertEquals(weak, mob.target(), "2 s of stick time");
        ticks(2);
        assertEquals(strong, mob.target());
    }

    @Test
    void itTurnsOnWhoeverHitItLast() {
        spawn("targeting: { pick: last-attacker, stick: 0 }");
        PlayerMock near = player(0.5, 64, 6), far = player(14, 64, 0.5);
        tick();
        assertEquals(near, mob.target(), "nobody hit it: the nearest");
        mob.moving().attacker = far.getUniqueId();
        mob.moving().attackedAt = now.get();
        tick();
        assertEquals(far, mob.target());
        far.disconnect();
        tick();
        assertEquals(near, mob.target(), "the attacker left");
    }

    @Test
    void withoutTargetingItKeepsItsFirstTarget() {
        spawn("turn-speed: 180");
        PlayerMock first = player(0.5, 64, 10);
        tick();
        player(0.5, 64, 4);
        ticks(40);
        assertEquals(first, mob.target());
    }

    // ---- distance and retreat

    @Test
    void itBacksOffAndClosesInToKeepItsDistance() {
        spawn("keep-distance: { range: [6, 9] }");
        PlayerMock p = player(0.5, 64, 3);
        ticks(60);
        assertTrue(gap(p) >= 6 && gap(p) <= 9.5, "backed off to " + gap(p));
        assertEquals(0, Facing.difference(mob.yaw(), 0), 1, "still facing the player");
        p.teleport(new Location(world, 0.5, 64, 16));
        ticks(100);
        assertTrue(gap(p) >= 6 && gap(p) <= 9.5, "came back to " + gap(p));
    }

    @Test
    void strafingCirclesWithoutLeavingTheBand() {
        spawn("keep-distance: { range: [4, 8], strafe: 0.5, switch: 2 }");
        PlayerMock p = player(0.5, 64, 6);
        double turned = 0;
        Location last = at();
        for (int i = 0; i < 300; i++) {
            tick();
            turned += at().distance(last);
            last = at();
            assertTrue(gap(p) > 3.8 && gap(p) < 8.6, "gap " + gap(p));
        }
        assertTrue(turned > 20, "walked " + turned);
    }

    @Test
    void backedIntoAWallItStaysOutOfTheWall() {
        spawn("keep-distance: { range: [8, 10], strafe: 1 }");
        box(-50, 64, -3, 50, 70, -2);
        player(0.5, 64, 3);
        ticks(200);
    }

    @Test
    void itRunsOnceWhenHurtThenFightsAgain() {
        spawn("retreat: { below: 0.5, seconds: 2, cooldown: 10, speed: 1.5 }");
        PlayerMock p = player(0.5, 64, 4);
        ticks(5);
        assertEquals(State.CHASE, mob.state());
        mob.entity().setHealth(40);
        double before = gap(p);
        tick();
        assertEquals(State.RETREAT, mob.state());
        ticks(39);
        assertEquals(before + 2 * 4 * 1.5, gap(p), 1.0, "2 s at 6 blocks a second");
        ticks(2);
        assertEquals(State.CHASE, mob.state());
        ticks(100);
        assertEquals(State.CHASE, mob.state(), "10 s before it runs again");
    }

    @Test
    void corneredItTurnsToFight() {
        spawn("retreat: { below: 0.5, seconds: 10 }");
        box(-2, 64, -2, -0.6, 70, 3);
        box(1.6, 64, -2, 3, 70, 3);
        box(-2, 64, -2, 3, 70, -0.6);
        player(0.5, 64, 4);
        mob.entity().setHealth(10);
        tick();
        tick();
        assertEquals(State.RETREAT, mob.state());
        ticks(30);
        assertEquals(State.CHASE, mob.state());
    }

    // ---- wander, patrol, home

    @Test
    void itWandersInItsRadiusAndStopsWhenAPlayerComes() {
        spawn("wander: { radius: 6, pause: [0, 1] }");
        Set<String> spots = new HashSet<>();
        for (int i = 0; i < 1200; i++) {
            tick();
            assertTrue(mob.fromHome(at().getX(), at().getZ()) <= 7, "wandered off");
            spots.add((int) at().getX() + "," + (int) at().getZ());
        }
        assertEquals(State.WANDER, mob.state());
        assertTrue(spots.size() > 10, "visited " + spots.size());
        player(0.5, 64, 12);
        tick();
        assertEquals(State.CHASE, mob.state());
    }

    @Test
    void itPatrolsThereAndBack() {
        spawn("patrol: { points: [[0, 0, 0], [6, 0, 0], [6, 0, 6]], pause: 0.5, order: back }");
        List<Integer> visited = new ArrayList<>();
        int last = -1;
        for (int i = 0; i < 1000 && visited.size() < 6; i++) {
            tick();
            if (mob.moving().point != last) {
                last = mob.moving().point;
                visited.add(last);
            }
        }
        assertEquals(List.of(0, 1, 2, 1, 0, 1), visited);
    }

    @Test
    void itGivesUpAtTheEdgeOfItsRangeThenWalksHomeAndHeals() {
        spawn("return-home: { range: 12, heal: 0.1 }\naggro-range: 40");
        PlayerMock p = player(0.5, 64, 11);
        ticks(60);
        assertEquals(p, mob.target());
        mob.entity().setHealth(50);
        p.teleport(new Location(world, 0.5, 64, 14));
        ticks(2);
        assertNull(mob.target());
        assertEquals(State.RETURN, mob.state());
        assertTrue(brain.invulnerable(mob), "nothing hurts it on the way");
        ticks(80);
        assertEquals(State.IDLE, mob.state());
        assertTrue(mob.fromHome(at().getX(), at().getZ()) <= 1.01);
        assertFalse(brain.invulnerable(mob));
        ticks(60);
        assertEquals(100, mob.entity().getHealth(), 1e-6);
    }

    @Test
    void anAttacksMotionStopsAtTheEdgeOfItsRange() {
        spawn("return-home: { range: 4 }");
        attacks.start(mob, mob.definition().attacks().get("leap"), null, -1);
        mob.state(State.ATTACK, now.get());
        ticks(40);
        assertEquals(4, mob.fromHome(at().getX(), at().getZ()), 0.3);
    }

    // ---- leaps, jumps

    @Test
    void aLeapFollowsItsCurveAndLandsOnTheFloor() {
        spawn("turn-speed: 180");
        attacks.start(mob, mob.definition().attacks().get("leap"), null, -1);
        mob.state(State.ATTACK, now.get());
        for (int t = 1; t <= 30; t++) {
            tick();
            double s = t / 20.0;
            double height = s <= 0.5 ? 0 : s <= 1 ? (s - 0.5) * 6 : (1.5 - s) * 6;
            assertEquals(64 + height, at().getY(), 0.1, "height at " + s);
            assertEquals(0.5 + Math.max(0, (s - 0.5) * 6), at().getZ(), 0.1, "distance at " + s);
            assertEquals(t < 11 || t == 30, gravity, "gravity at tick " + t);
        }
    }

    @Test
    void aLeapStopsAtAWallAndACeilingAndLandsOnALedge() {
        spawn("turn-speed: 180");
        box(-5, 64, 4, 5, 65, 12); // a ledge in its path
        box(-5, 68, -5, 5, 69, 12); // a roof two blocks above its head
        attacks.start(mob, mob.definition().attacks().get("leap"), null, -1);
        mob.state(State.ATTACK, now.get());
        double highest = 0;
        for (int i = 0; i < 30; i++) {
            tick();
            highest = Math.max(highest, at().getY());
        }
        assertEquals(66, highest, 0.26);
        assertEquals(65, at().getY(), 0.01);
    }

    @Test
    void aStaggeredLeapLetsItFall() {
        spawn("turn-speed: 180");
        attacks.start(mob, mob.definition().attacks().get("leap"), null, -1);
        mob.state(State.ATTACK, now.get());
        ticks(20);
        assertTrue(mob.airborne());
        assertFalse(gravity);
        attacks.cancel(mob, true);
        assertFalse(mob.airborne());
        assertTrue(gravity);
        assertTrue(mob.fallGuarded(now.get()), "its own leap doesn't hurt it");
    }

    @Test
    void itJumpsOntoALedgeItCanReachAndNoHigher() {
        spawn("move: { jump: 1 }");
        box(-20, 64, 3, 20, 65, 30);
        player(0.5, 65, 12);
        ticks(60);
        assertEquals(65, at().getY(), 0.01, "up on the ledge");
        assertTrue(at().getZ() > 3.5);

        spawn("move: { jump: 1 }");
        solid.removeLast();
        box(-20, 64, 3, 20, 66, 30);
        ticks(60);
        assertEquals(64, at().getY(), 0.01, "two blocks is too high");
    }

    // ---- flying, hovering, swimming

    @Test
    void aHoveringMobKeepsItsHeightAndClearsAWall() {
        spawn("move: { mode: hover, height: 3, climb: 6 }");
        box(-20, 64, 5, 20, 70, 6);
        PlayerMock p = player(0.5, 64, 16);
        ticks(20);
        assertEquals(67, at().getY(), 0.1);
        ticks(200);
        assertTrue(gap(p) <= 3.5, "over the wall, " + gap(p) + " from the player");
        assertEquals(67, at().getY(), 0.1);
    }

    @Test
    void aFlyingMobNeverStopsAndCirclesItsTarget() {
        spawn("move: { mode: fly, height: 5, circle: 6, animation: flap }\nturn-speed: 120");
        PlayerMock p = player(0.5, 64, 14);
        ticks(200);
        for (int i = 0; i < 200; i++) {
            Location last = at();
            tick();
            assertEquals(0.2, Math.hypot(at().getX() - last.getX(), at().getZ() - last.getZ()), 0.01);
            assertEquals(6, gap(p), 1.5);
        }
        assertEquals(69, at().getY(), 0.1);
    }

    @Test
    void aFlyingMobInAClosedRoomStaysInIt() {
        spawn("move: { mode: fly, height: 5, circle: 6 }");
        box(-6, 64, -6, -5, 80, 6);
        box(5, 64, -6, 6, 80, 6);
        box(-6, 64, -6, 6, 80, -5);
        box(-6, 64, 5, 6, 80, 6);
        box(-6, 68, -6, 6, 69, 6);
        ticks(600);
        assertTrue(Math.abs(at().getX()) < 5 && Math.abs(at().getZ()) < 5 && at().getY() < 66.1);
    }

    @Test
    void aFlyingMobIsTiedHomeToo() {
        spawn("move: { mode: fly, height: 5, circle: 4 }\nreturn-home: { range: 15 }\naggro-range: 40");
        PlayerMock p = player(0.5, 64, 14);
        ticks(150);
        p.teleport(new Location(world, 0.5, 64, 30));
        ticks(400);
        assertNull(mob.target());
        assertTrue(mob.fromHome(at().getX(), at().getZ()) < 10);
    }

    @Test
    void aSwimmerCrossesWaterAtItsTargetsDepthAndClimbsOut() {
        spawn("move: { mode: swim }");
        solid.clear();
        box(-200, 0, -200, 200, 64, 3);
        box(-200, 0, -200, 200, 58, 200); // the bed
        box(-200, 0, 20, 200, 64, 200);
        water.add(new BoundingBox(-200, 58, 3, 200, 63.9, 20));
        mob.entity().teleport(new Location(world, 0.5, 60, 5));
        PlayerMock p = player(0.5, 59, 16);
        ticks(30);
        assertFalse(gravity, "held up by the plugin in water");
        ticks(40);
        assertEquals(59, at().getY(), 0.2);
        assertTrue(gap(p) <= 3.5);
        p.teleport(new Location(world, 0.5, 64, 30));
        ticks(200);
        assertEquals(64, at().getY(), 0.01, "walking on the far bank");
        assertTrue(gravity);
        assertTrue(gap(p) <= 3.5);
    }

    // ---- blinks

    private void blink(String attack, PlayerMock target) {
        attacks.start(mob, mob.definition().attacks().get(attack), target, -1);
        mob.state(State.ATTACK, now.get());
        tick();
    }

    @Test
    void aBlinkLandsBehindTheTargetFacingIt() {
        spawn("turn-speed: 180");
        PlayerMock p = player(0.5, 64, 10);
        p.teleport(new Location(world, 0.5, 64, 10, 180, 0)); // looking back at the mob
        blink("behind", p);
        assertEquals(13, at().getZ(), 0.01);
        assertEquals(180, Math.abs(mob.yaw()), 0.5);
    }

    @Test
    void aBlinkNeverLandsInOrBehindAWall() {
        spawn("turn-speed: 180");
        PlayerMock p = player(0.5, 64, 10);
        p.teleport(new Location(world, 0.5, 64, 10, 180, 0));
        box(-20, 64, 11.5, 20, 70, 12);
        blink("behind", p);
        assertTrue(at().getZ() < 11.5, "on the player's side of the wall, at " + at().toVector());
        assertEquals(3, gap(p), 0.01);
    }

    @Test
    void aBlinkWithNowhereToLandStaysAndSaysSo() {
        spawn("return-home: { range: 2 }");
        PlayerMock p = player(0.5, 64, 10);
        blink("behind", p);
        assertEquals(0.5, at().getZ(), 0.01);
        assertNotNull(attacks.running(mob));
        assertEquals(1, attacks.running(mob).skipped().size());
    }

    @Test
    void itBlinksHome() {
        spawn("return-home: { range: 20 }");
        mob.entity().teleport(new Location(world, 10, 64, 10));
        blink("home", null);
        assertEquals(0.5, at().getX(), 0.01);
        assertEquals(0.5, at().getZ(), 0.01);
    }

    // ---- arenas

    private void arena(double x1, double y1, double z1, double x2, double y2, double z2) {
        mob.arena(new Box(x1, y1, z1, x2, y2, z2));
    }

    @Test
    void anAttacksMotionStopsAtTheArenasEdge() {
        spawn("turn-speed: 180");
        arena(-5, 64, -5, 5, 80, 4);
        attacks.start(mob, mob.definition().attacks().get("leap"), null, -1);
        mob.state(State.ATTACK, now.get());
        ticks(40);
        assertEquals(3.5, at().getZ(), 0.26, "its body ends at the edge");
        assertEquals(64, at().getY(), 0.01);
    }

    @Test
    void aLeapStopsUnderTheArenasTop() {
        spawn("turn-speed: 180");
        arena(-5, 64, -5, 5, 67, 20);
        attacks.start(mob, mob.definition().attacks().get("leap"), null, -1);
        mob.state(State.ATTACK, now.get());
        ticks(20);
        assertEquals(65, at().getY(), 0.26);
        ticks(10);
        assertEquals(64, at().getY(), 0.01);
    }

    @Test
    void itFightsOnlyWhoIsInItsArena() {
        spawn("aggro-range: 40");
        arena(-10, 64, -10, 10, 80, 10);
        PlayerMock out = player(0.5, 64, 12);
        ticks(20);
        assertNull(mob.target());
        assertFalse(Targeting.inReach(mob, out), "and their hits do nothing");
        out.teleport(new Location(world, 0.5, 64, 9));
        ticks(2);
        assertEquals(out, mob.target());
        out.teleport(new Location(world, 0.5, 64, 10.5));
        ticks(2);
        assertEquals(out, mob.target(), "a step over the line isn't leaving");
        out.teleport(new Location(world, 0.5, 64, 12));
        ticks(60);
        assertNull(mob.target());
    }

    @Test
    void everyBehaviourStaysInTheArena() {
        for (String ai : List.of("wander: { radius: 20, pause: [0, 0.2] }", "keep-distance: { range: [8, 10], strafe: 1 }",
                "patrol: { points: [[0, 0, 0], [30, 0, 0], [0, 0, 30]], pause: 0.2 }", "move: { mode: fly, height: 5, circle: 12 }",
                "move: { mode: hover, height: 3 }\nkeep-distance: { range: [8, 10], strafe: 1 }")) {
            spawn(ai);
            arena(-6, 64, -6, 6, 72, 6);
            PlayerMock p = ai.contains("keep") ? player(0.5, 64, 3) : null;
            ticks(400);
            if (p != null) {
                p.disconnect();
            }
        }
    }

    @Test
    void itNeverBlinksOutOfItsArena() {
        spawn("turn-speed: 180");
        PlayerMock p = player(0.5, 64, 5);
        arena(-10, 64, -10, 10, 80, 7);
        blink("behind", p);
        assertTrue(at().getZ() <= 6.5, "at " + at().toVector());
        for (int i = 0; i < 20; i++) {
            blink("away", p);
        }
    }

    @Test
    void whateverPushesItOutItIsPutBack() {
        spawn("turn-speed: 180");
        arena(-5, 64, -5, 5, 80, 5);
        Mover mover = new Mover(probe, (m, t) -> { }, m -> { });
        mob.entity().teleport(new Location(world, 8, 64, 1));
        mover.contain(mob, now.get());
        assertEquals(new Vector(4.5, 64, 1), at().toVector());

        box(3, 64, -5, 5, 70, 5); // now the nearest spot is in a wall
        mob.entity().teleport(new Location(world, 8, 64, 1));
        mover.contain(mob, now.get());
        assertEquals(new Vector(0.5, 64, 0.5), at().toVector(), "home");

        mob.entity().teleport(new Location(world, 1.5, 64, 3));
        mover.contain(mob, now.get());
        mob.entity().teleport(new Location(world, 8, 64, 1));
        mover.contain(mob, now.get());
        assertEquals(new Vector(1.5, 64, 3), at().toVector(), "or where it last stood");

        solid.clear(); // it fell through, with no floor in the arena
        mob.entity().teleport(new Location(world, 0.5, 50, 2));
        mover.contain(mob, now.get());
        assertEquals(new Vector(0.5, 64, 2), at().toVector(), "nowhere to stand");
    }

    @Test
    void aKnockOverTheEdgeIsStoppedBeforeIt() {
        spawn("turn-speed: 180");
        arena(-5, 64, -5, 5, 80, 5);
        Mover mover = new Mover(probe, (m, t) -> { }, m -> { });
        mob.entity().teleport(new Location(world, 4.3, 64, 0));
        mob.entity().setVelocity(new Vector(0.5, 0.3, 0));
        mover.contain(mob, now.get());
        assertEquals(new Vector(0, 0, 0), mob.entity().getVelocity());
        mob.entity().setVelocity(new Vector(-0.5, 0.3, 0));
        mover.contain(mob, now.get());
        assertEquals(new Vector(-0.5, 0.3, 0), mob.entity().getVelocity(), "inward is fine");
    }

    @Test
    void theWayRoundIsGivenUpWhereItLeavesTheArena() {
        spawn("turn-speed: 180");
        arena(-5, 64, -5, 5, 80, 20);
        Mover mover = new Mover(probe, (m, t) -> { }, m -> { });
        mob.moving().detourUntil = 1000;
        mob.entity().teleport(new Location(world, 8, 64, 1));
        mover.contain(mob, 1);
        assertEquals(0, mob.moving().detourUntil);
        assertTrue(mob.moving().detourAgainAt > 1, "or it would walk out and be put back for ever");
    }
}
