package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.SoundPlayer;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Location;
import org.bukkit.entity.Husk;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** Sounds land on their server tick: loops each time round, attacks from their start, effects while they live. */
class MobSoundsTest {

    private static final Map<String, Integer> ANIMATIONS = Map.of("idle", 80, "walk", 32, "bite", 40, "death", 30, "hum", 60);

    private static final String HOUND = """
            id: hound
            base: husk
            model: hound
            stats: { health: 100, armor: 0, knockback-resistance: 0 }
            hitbox: { width: 2.0, height: 2.0 }
            walk-speed: 1
            animations: { idle: loop, walk: loop, death: hold }
            effects:
              buzz: { model: hum, animation: hum, life: 2, anchor: world, sounds: [{ at: 0, sound: infinityengine:hound.hum, every: 0.5 }] }
            sounds:
              walk:
                - { at: 0.4, sound: infinityengine:hound.step }
                - { at: 1.2, sound: infinityengine:hound.step }
              idle:
                - { at: 1, sound: infinityengine:hound.breath }
              death:
                - { at: 0, sound: infinityengine:hound.howl }
            attacks:
              bite:
                animation: bite
                timeline:
                  - { at: 0.9, sound: infinityengine:hound.snap }
                  - { at: 1.0, effect: buzz }
            """;

    private ServerMock server;
    private WorldMock world;
    private final AtomicLong now = new AtomicLong();
    private SoundPlayer sounds;
    private EffectManager effects;
    private AttackRunner attacks;
    private MobBrain brain;
    private MobInstance hound;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        ModelEngine engine = engine();
        DefinitionRegistry definitions = new DefinitionRegistry(Path.of("unused"), m -> Optional.of(ANIMATIONS));
        definitions.apply(Map.of("mobs/hound/mob.yml", HOUND));
        MobDefinition definition = definitions.get("hound").orElseThrow(() -> new AssertionError(definitions.errors()));
        MobManager mobs = new MobManager(MockBukkit.createMockPlugin(), engine, definitions, 20);
        sounds = new SoundPlayer(0);
        effects = new EffectManager(engine, 60, 0, sounds);
        attacks = new AttackRunner(effects, now::get);
        brain = new MobBrain(mobs, attacks, effects, engine, now::get);
        Husk entity = lenient(world.spawn(new Location(world, 0, 64, 0), Husk.class));
        hound = new MobInstance("hound-1", definition, entity, engine.attach(entity, "hound", false), 1, false);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /**
     * The husk with MockBukkit's unimplemented calls (setBodyYaw, the pathfinder's, setDespawnInPeacefulOverride)
     * made no-ops, so the mob can be built by hand: MobManager.spawn can't run on MockBukkit.
     */
    private static Husk lenient(Husk real) {
        return (Husk) Proxy.newProxyInstance(Husk.class.getClassLoader(), new Class<?>[] {Husk.class}, (proxy, method, args) -> {
            try {
                return method.invoke(real, args);
            } catch (java.lang.reflect.InvocationTargetException e) {
                if (e.getCause() instanceof org.mockbukkit.mockbukkit.exception.UnimplementedOperationException) {
                    return method.getReturnType() == boolean.class ? false : null;
                }
                throw e.getCause();
            }
        });
    }

    /** Knows the animation lengths above; every model is "hound" and has no bones. */
    private static ModelEngine engine() {
        ModelEngine.Handle handle = (ModelEngine.Handle) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(),
                new Class<?>[] {ModelEngine.Handle.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "model" -> "hound";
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

    private void runTo(long tick) {
        while (now.get() < tick) {
            now.incrementAndGet();
            attacks.tick();
            effects.tick(now.get());
            brain.sound(hound, now.get()); // the sound step of brain.tick()
        }
    }

    private List<Long> ticksOf(String sound) {
        return sounds.log().stream().filter(p -> p.sound().equals(sound)).map(SoundPlayer.Played::tick).toList();
    }

    @Test
    void footstepsRepeatEveryWalkCycleFromWhenTheWalkStarted() {
        runTo(5);
        brain.played(hound, "walk"); // walk starts at tick 5; it is 32 ticks long, steps at 8 and 24
        runTo(80);
        assertEquals(List.of(13L, 29L, 45L, 61L, 77L), ticksOf("infinityengine:hound.step"));
        assertTrue(ticksOf("infinityengine:hound.breath").isEmpty(), "idle is silent while walking");
    }

    @Test
    void idleBreathingFollowsTheModelsIdleLoop() {
        runTo(200);
        assertEquals(List.of(21L, 101L, 181L), ticksOf("infinityengine:hound.breath"),
                "the idle started on the brain's first tick, 1; breath 20 ticks in, every 80");
    }

    @Test
    void anAttacksSoundsLandOnTheirTickAndIdleWaits() {
        runTo(10);
        brain.attack(hound, "bite", null, now.get()); // bite starts at tick 10: snap at 18, buzz at 20
        runTo(29);
        assertEquals(List.of(28L), ticksOf("infinityengine:hound.snap"));
        assertTrue(sounds.log().stream().allMatch(p -> p.sound().equals("infinityengine:hound.snap")),
                "no idle sounds while attacking: " + sounds.log());

        runTo(80);
        assertEquals(List.of(30L, 40L, 50L, 60L), ticksOf("infinityengine:hound.hum"),
                "the effect hums from its start every 10 ticks, and stops when its 40-tick life ends");
    }

    @Test
    void aPoseIsSilentAndDeathPlaysOnce() {
        brain.posed(hound);
        runTo(100);
        assertTrue(sounds.log().isEmpty(), sounds.log().toString());

        brain.released(hound);
        brain.die(hound); // at tick 100
        runTo(200);
        assertEquals(List.of(100L), ticksOf("infinityengine:hound.howl"));
    }
}
