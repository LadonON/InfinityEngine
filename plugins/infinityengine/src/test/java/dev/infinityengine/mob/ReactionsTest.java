package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.SoundPlayer;
import dev.infinityengine.mob.MobInstance.State;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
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

/** Doc.md 8.4: hurt, poise and stagger, enrage and the hit tint. */
class ReactionsTest {

    private static final Map<String, Integer> ANIMATIONS = Map.of("idle", 80, "walk", 32, "bite", 60, "slam", 60,
            "flinch", 6, "reel", 20, "roar", 30, "rise", 40, "death", 30, "hum", 60);

    private static final String HOUND = """
            id: hound
            base: husk
            model: hound
            stats: { health: 100, armor: 0, knockback-resistance: 0 }
            hitbox: { width: 2.0, height: 2.0 }
            walk-speed: 1
            animations: { idle: loop, walk: loop, death: hold }
            effects:
              buzz: { model: hum, animation: hum, life: 2, anchor: world }
            sounds:
              walk:
                - { at: 0.4, sound: infinityengine:hound.step }
                - { at: 1.2, sound: infinityengine:hound.step }
            attacks:
              bite:
                animation: bite
                range: [0, 4]
                cooldown: 4
                timeline:
                  - { at: 0.5, effect: buzz }
                  - { at: [2.0, 2.2], damage: 5, shape: circle, radius: 3 }
              slam:
                animation: slam
                staggerable: false
                timeline:
                  - { at: [2.0, 2.2], damage: 9, shape: circle, radius: 3 }
            phases:
              - { at-health: 50, model: hound, animation: rise, swap-at: 1.0 }
            reactions:
              hurt: { animation: flinch, cooldown: 1 }
              poise: { damage: 40, window: 4, animation: reel, seconds: 1, cooldown: 10 }
              enrage: { below: 0.3, speed: 2, cooldowns: 0.5, animation: roar }
              tint: { color: "#ff0000", seconds: 0.25 }
            """;

    private ServerMock server;
    private final AtomicLong now = new AtomicLong();
    private final List<String> calls = new ArrayList<>();
    private SoundPlayer sounds;
    private EffectManager effects;
    private AttackRunner attacks;
    private MobBrain brain;
    private MobInstance hound;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        WorldMock world = server.addSimpleWorld("world");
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
        entity.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).setBaseValue(100); // MobManager.spawn's job
        entity.setHealth(100);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** MockBukkit's unimplemented husk calls made no-ops, as in MobSoundsTest. */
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

    /** Records what the model is asked to play and tint: "play bite", "over flinch", "stop bite", "tint ff0000". */
    private ModelEngine engine() {
        ModelEngine.Handle handle = (ModelEngine.Handle) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(),
                new Class<?>[] {ModelEngine.Handle.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "model" -> "hound";
                    case "displays" -> 0;
                    case "hitboxes" -> Map.of();
                    case "closed" -> false;
                    case "play" -> {
                        calls.add("play " + args[0] + (args.length > 2 ? " x" + args[2] : ""));
                        yield null;
                    }
                    case "playOver" -> {
                        calls.add("over " + args[0]);
                        yield null;
                    }
                    case "stop" -> {
                        calls.add("stop " + args[0]);
                        yield null;
                    }
                    case "tint" -> {
                        calls.add(String.format("tint %06x", (Integer) args[0]));
                        yield null;
                    }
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
            brain.sound(hound, now.get());
            MobBrain.untint(hound, now.get());
            if (hound.state() == State.REACT) {
                brain.reacting(hound, now.get());
            }
        }
    }

    private void bite() {
        brain.attack(hound, "bite", null, now.get());
    }

    @Test
    void poiseBreaksOnlyWhenEnoughDamageLandsWithinItsWindow() {
        brain.hurt(hound, 30, now.get());
        runTo(100); // 5 s: the first 30 has left the 4 s window
        brain.hurt(hound, 30, now.get());
        assertEquals(State.IDLE, hound.state(), "30 in the window is under the 40 poise");
        runTo(110);
        brain.hurt(hound, 15, now.get());
        assertEquals(State.REACT, hound.state(), "45 in the window staggers");
        assertEquals("stagger", hound.reacting().reason());
        assertTrue(calls.contains("play reel"));
        runTo(130);
        assertEquals(State.IDLE, hound.state(), "the 1 s stagger is over");
        brain.hurt(hound, 100, now.get());
        assertEquals(State.IDLE, hound.state(), "10 s poise cooldown: no second stagger yet");
    }

    @Test
    void aStaggerEndsTheAttackItsDamageWindowsAndItsEffectsAtOnce() {
        bite();
        runTo(15); // past the effect at 0.5 s, before the damage at 2.0 s
        assertEquals(1, effects.count());
        assertNotNull(attacks.running(hound));
        brain.hurt(hound, 50, now.get());
        assertNull(attacks.running(hound), "the run, which holds the damage windows, is gone the same tick");
        assertEquals(0, effects.count(), "its effects ended with it");
        assertTrue(calls.contains("stop bite"));
        assertEquals(State.REACT, hound.state());
    }

    @Test
    void aStaggerableFalseAttackAndAPhaseChangeCantBeStaggered() {
        brain.attack(hound, "slam", null, now.get());
        runTo(10);
        brain.hurt(hound, 100, now.get());
        assertNotNull(attacks.running(hound), "slam has staggerable: false");
        attacks.cancel(hound, true);

        brain.transition(hound, 2);
        assertEquals(State.TRANSITION, hound.state());
        assertFalse(brain.stagger(hound, now.get()));
        assertEquals(State.TRANSITION, hound.state());
    }

    @Test
    void hurtFlinchesOverTheAttackAtMostOncePerCooldown() {
        bite();
        runTo(5);
        brain.hurt(hound, 5, now.get());
        brain.hurt(hound, 5, now.get());
        runTo(30);
        brain.hurt(hound, 5, now.get());
        assertEquals(List.of("over flinch", "over flinch"), calls.stream().filter(c -> c.startsWith("over")).toList(),
                "once at tick 5, again after the 1 s cooldown");
        assertNotNull(attacks.running(hound), "a flinch plays over the attack; it doesn't stop it");
    }

    @Test
    void theTintLastsItsTimeAfterTheLastHit() {
        brain.hurt(hound, 1, now.get());
        assertTrue(calls.contains("tint ff0000"));
        runTo(3);
        brain.hurt(hound, 1, now.get()); // a hit mid-flash starts its time again
        runTo(7);
        assertFalse(calls.contains("tint ffffff"), "0.25 s is 5 ticks from the second hit");
        runTo(8);
        assertEquals("tint ffffff", calls.getLast());
    }

    @Test
    void enrageSpeedsTheWalkAndItsFootstepsAndShortensCooldowns() {
        assertFalse(brain.enrage(hound, now.get()), "full health");
        hound.entity().setHealth(29);
        assertTrue(brain.enrage(hound, now.get()), "below 30%: plays its roar");
        assertTrue(hound.reacting().enraged());
        assertTrue(calls.contains("play roar"));
        assertFalse(brain.enrage(hound, now.get()), "only once");
        runTo(30);
        assertEquals(State.IDLE, hound.state(), "the 1.5 s roar is over");

        assertEquals(2, hound.speed());
        bite();
        assertEquals(now.get() + 60 + 40, hound.readyAt().get("bite"), "4 s cooldown halved to 2 s");
        attacks.cancel(hound, true);
        hound.state(State.IDLE, now.get());

        long start = now.get();
        brain.played(hound, "walk"); // steps at 8 and 24 animation ticks: at speed 2, 4 and 12 server ticks in
        runTo(start + 20);
        List<Long> steps = sounds.log().stream().filter(p -> p.sound().equals("infinityengine:hound.step"))
                .map(p -> p.tick() - start).toList();
        assertEquals(List.of(4L, 12L, 20L), steps, "the next cycle starts at 16; its first step is at 20");
    }

    @Test
    void hitsDuringAPhaseChangeOrAfterDeathDontStagger() {
        brain.transition(hound, 2);
        brain.hurt(hound, 100, now.get());
        assertEquals(State.TRANSITION, hound.state(), "a hit that reaches hurt() mid-change still can't stagger");

        hound.state(State.DEAD, now.get());
        assertFalse(brain.stagger(hound, now.get()));
        assertEquals(State.DEAD, hound.state(), "the death pose can't be staggered");
    }

    @Test
    void enrageWaitsForTheAttackToEnd() {
        bite();
        hound.entity().setHealth(29);
        assertFalse(brain.enrage(hound, now.get()), "mid-attack: the roar would cut the swing short");
        assertFalse(hound.reacting().enraged());
        attacks.cancel(hound, true);
        hound.state(State.RECOVER, now.get());
        assertTrue(brain.enrage(hound, now.get()));
    }

    @Test
    void enrageShortensRecovery() {
        assertEquals(16, MobBrain.recoverTicks(hound), 1e-9, "ai.recover default 0.8 s");
        hound.entity().setHealth(29);
        brain.enrage(hound, now.get());
        assertEquals(8, MobBrain.recoverTicks(hound), 1e-9, "cooldowns: 0.5");
    }

    @Test
    void animationTicksRoundDown() {
        assertEquals(0, MobBrain.animationTick(0, 0.3));
        assertEquals(3, MobBrain.animationTick(10, 0.3));
        assertEquals(12, MobBrain.animationTick(6, 2));
    }
}
