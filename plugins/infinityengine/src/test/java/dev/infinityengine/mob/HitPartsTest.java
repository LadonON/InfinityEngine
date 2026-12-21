package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.define.ModelCatalog;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.SoundPlayer;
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
import org.bukkit.Material;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.util.BoundingBox;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;

/** Doc.md 8.10 and 8.11: hits on hitbox bones, parts that break, and a look that changes during an attack. */
class HitPartsTest {
    private static final Map<String, Integer> ANIMATIONS = Map.of("idle", 80, "slash", 40, "death", 20, "pop", 20, "rise", 40);

    private static final ModelCatalog MODELS = new ModelCatalog() {
        @Override
        public Optional<Map<String, Integer>> animations(String model) {
            return Optional.of(ANIMATIONS);
        }

        @Override
        public Optional<Set<String>> boneNames(String model) {
            return Optional.of(Set.of("body", "head", "horn", "shell", "flame", "hand"));
        }

        @Override
        public Optional<Set<String>> hitboxBones(String model) {
            return Optional.of(Set.of("body", "head", "horn", "shell"));
        }
    };

    private static final String WORM = """
            id: worm
            base: husk
            model: worm
            stats: { health: 100, armor: 0, knockback-resistance: 0 }
            hitbox:
              mode: bones
              width: 2
              height: 2
              parts:
                head: { damage: 2 }
                shell: { damage: 0 }
                horn: { break: { health: 10, hide: [Horn], effect: burst } }
            held: { right: iron_sword }
            hidden: flame
            walk-speed: 1
            effects:
              burst: { model: fx, animation: pop, life: 1, anchor: world }
            attacks:
              slash:
                animation: slash
                timeline:
                  - { at: 0.5, show: flame }
                  - { at: 0.5, hold: blaze_rod }
                  - { at: 1.0, hold: torch, hand: left, keep: true }
            phases:
              - { at-health: 20, model: worm, animation: rise, swap-at: 1.0 }
            """;

    private final AtomicLong now = new AtomicLong();
    private ServerMock server;
    private DefinitionRegistry definitions;
    private MobManager mobs;
    private AttackRunner attacks;
    private MobBrain brain;
    private MobInstance worm;
    private Player player;
    /** What the models on it hide, and what was asked of them. */
    private Set<String> hidden = Set.of();
    private final List<String> calls = new ArrayList<>();

    @BeforeEach
    void setUp() {
        server = Fakes.server();
        var world = new Fakes.LenientWorld();
        server.addWorld(world);
        definitions = new DefinitionRegistry(Path.of("unused"), MODELS);
        definitions.apply(Map.of("mobs/worm/mob.yml", WORM));
        assertTrue(definitions.errors().isEmpty(), definitions.errors().toString());
        ModelEngine engine = engine();
        mobs = new MobManager(MockBukkit.createMockPlugin(), engine, definitions, 20);
        var effects = new EffectManager(engine, 60, 0, new SoundPlayer(0));
        attacks = new AttackRunner(effects, now::get);
        brain = new MobBrain(mobs, attacks, effects, engine, now::get);
        worm = mobs.spawn(definitions.get("worm").orElseThrow(), new Location(world, 0, 64, 0), true);
        player = server.addPlayer();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private ModelEngine engine() {
        ModelEngine.Handle handle = (ModelEngine.Handle) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(),
                new Class<?>[] {ModelEngine.Handle.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "model" -> "worm";
                    case "displays" -> 0;
                    case "closed" -> false;
                    case "hidden" -> {
                        hidden = new HashSet<>();
                        ((Set<?>) args[0]).forEach(bone -> hidden.add((String) bone));
                        yield null;
                    }
                    case "hides" -> hidden.contains(args[0]);
                    case "refreshItems", "removeHitboxes" -> {
                        calls.add(method.getName() + (args == null ? "" : " " + args[0]));
                        yield null;
                    }
                    case "hitboxes" -> Map.of("body", new BoundingBox());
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

    /** A hit as BetterModel delivers it: first the part, then the base entity's own damage event. Returns the event, or null. */
    private EntityDamageByEntityEvent hit(String bone, double damage, DamageCause cause) {
        double taken = brain.partHit(worm.entity(), bone, player, damage);
        return Double.isNaN(taken) ? null : land(taken, cause);
    }

    private EntityDamageByEntityEvent land(double damage, DamageCause cause) {
        var source = DamageSource.builder(DamageType.PLAYER_ATTACK).withCausingEntity(player).withDirectEntity(player).build();
        var event = new EntityDamageByEntityEvent(player, worm.entity(), cause, source, damage);
        brain.onDamage(event);
        if (!event.isCancelled()) {
            brain.onHurt(event);
        }
        return event;
    }

    private void runTo(long tick) {
        while (now.get() < tick) {
            now.incrementAndGet();
            attacks.tick();
        }
    }

    @Test
    void aPartMultipliesTheDamageAndAnImmunePartRefusesIt() {
        assertEquals(10, hit("head", 5, DamageCause.ENTITY_ATTACK).getDamage());
        assertEquals(5, hit("body", 5, DamageCause.ENTITY_ATTACK).getDamage(), "a part mob.yml doesn't list takes it as it is");
        assertEquals(null, hit("shell", 5, DamageCause.ENTITY_ATTACK));
    }

    @Test
    void aPartBreaksOnceEnoughDamageLandsOnIt() {
        hit("horn", 6, DamageCause.ENTITY_ATTACK);
        now.incrementAndGet();
        hit("body", 50, DamageCause.ENTITY_ATTACK);
        assertTrue(worm.appearance().broken().isEmpty(), "hits elsewhere don't count");
        now.incrementAndGet();
        hit("horn", 4, DamageCause.ENTITY_ATTACK);
        assertEquals(Set.of("horn"), worm.appearance().broken());
        assertEquals(Set.of("flame", "horn"), hidden);
        assertTrue(calls.contains("removeHitboxes [horn]"), calls.toString());
        assertEquals(null, hit("horn", 4, DamageCause.ENTITY_ATTACK), "what is gone can't be hit");
    }

    @Test
    void aRefusedHitDoesNotCountTowardBreaking() {
        assertFalse(Double.isNaN(brain.partHit(worm.entity(), "horn", player, 50)));
        now.incrementAndGet(); // the hit never became damage: the mob was still immune
        land(50, DamageCause.ENTITY_ATTACK);
        assertTrue(worm.appearance().broken().isEmpty());
    }

    @Test
    void aSweepAroundTheStruckPartIsIgnored() {
        hit("body", 5, DamageCause.ENTITY_ATTACK);
        assertTrue(hit("head", 2, DamageCause.ENTITY_SWEEP_ATTACK).isCancelled());
        now.incrementAndGet();
        assertFalse(hit("head", 2, DamageCause.ENTITY_SWEEP_ATTACK).isCancelled(), "a sweep from hitting something else lands");
    }

    @Test
    void phaseChangesStillStopAHit() {
        worm.entity().setHealth(30);
        assertTrue(hit("head", 10, DamageCause.ENTITY_ATTACK).isCancelled());
        assertEquals(20, worm.entity().getHealth());
        assertEquals(MobInstance.State.TRANSITION, worm.state());
        assertTrue(hit("head", 10, DamageCause.ENTITY_ATTACK).isCancelled(), "invulnerable while it changes");
    }

    @Test
    void aBrokenPartStaysBrokenAfterARefresh() {
        brain.breakPart(worm, "horn");
        hidden = Set.of();
        mobs.restoreLoaded();
        MobInstance again = mobs.get(worm.id()).orElseThrow();
        assertTrue(again != worm);
        assertEquals(Set.of("horn"), again.appearance().broken());
        assertEquals(Set.of("flame", "horn"), hidden);
    }

    @Test
    void entityModeLeavesOnlyTheBaseToHit() {
        now.set(20);
        brain.tick();
        assertFalse(calls.contains("removeHitboxes [body]"), "bones mode keeps its hitboxes");
        String parts = WORM.substring(WORM.indexOf("  parts:"), WORM.indexOf("held:"));
        definitions.apply(Map.of("mobs/worm/mob.yml", WORM.replace(parts, "").replace("mode: bones", "mode: entity")));
        assertTrue(definitions.errors().isEmpty(), definitions.errors().toString());
        mobs.restoreLoaded();
        brain.tick();
        assertTrue(calls.contains("removeHitboxes [body]"), calls.toString());
    }

    private Material held(boolean right) {
        var equipment = worm.entity().getEquipment();
        return (right ? equipment.getItemInMainHand() : equipment.getItemInOffHand()).getType();
    }

    @Test
    void anAttackChangesTheLookAndPutsItBack() {
        assertEquals(Material.IRON_SWORD, held(true));
        assertEquals(Set.of("flame"), hidden);
        attacks.start(worm, worm.definition().attacks().get("slash"), null, -1);
        runTo(9);
        assertEquals(Material.IRON_SWORD, held(true));
        runTo(10);
        assertEquals(Material.BLAZE_ROD, held(true));
        assertEquals(Set.of(), hidden);
        runTo(20);
        assertEquals(Material.TORCH, held(false));
        runTo(40);
        assertEquals(Material.IRON_SWORD, held(true), "put back when the attack ends");
        assertEquals(Set.of("flame"), hidden);
        assertEquals(Material.TORCH, held(false), "keep: true stays");
    }

    @Test
    void aCancelledAttackPutsTheLookBack() {
        attacks.start(worm, worm.definition().attacks().get("slash"), null, -1);
        runTo(15);
        attacks.cancel(worm, true);
        assertEquals(Material.IRON_SWORD, held(true));
        assertEquals(Set.of("flame"), hidden);
    }

    @Test
    void mistakesAreReported() {
        definitions.apply(Map.of("mobs/worm/mob.yml", WORM
                .replace("shell: { damage: 0 }", "flame: { damage: 1 }")
                .replace("hide: [Horn]", "hide: [tail], armour: 3")
                .replace("hold: blaze_rod", "hold: excalibur")
                .replace("show: flame", "show: flame, hand: left")
                .replace("held: { right", "held: { tail: stick, right")));
        String errors = definitions.errors().toString();
        for (String expected : List.of("no hitbox bone called flame", "no bone called tail", "horn.break.armour",
                "no block or item called excalibur", "timeline[0].hand", "held.tail")) {
            assertTrue(errors.contains(expected), expected + " in " + errors);
        }
    }

    @Test
    void partsNeedBonesModeAndTheModelNeedsHitboxes() {
        definitions.apply(Map.of("mobs/worm/mob.yml", WORM.replace("mode: bones", "mode: entity")));
        assertTrue(definitions.errors().toString().contains("hitbox.parts: needs mode: bones"), definitions.errors().toString());
        var small = new DefinitionRegistry(Path.of("unused"), MODELS, 3);
        small.apply(Map.of("mobs/worm/mob.yml", WORM));
        assertTrue(small.errors().toString().contains("4 hitbox bones, over the limit of 3"), small.errors().toString());
        var none = new DefinitionRegistry(Path.of("unused"), new ModelCatalog() {
            @Override
            public Optional<Map<String, Integer>> animations(String model) {
                return Optional.of(ANIMATIONS);
            }

            @Override
            public Optional<Set<String>> hitboxBones(String model) {
                return Optional.of(Set.of());
            }
        });
        none.apply(Map.of("mobs/worm/mob.yml", WORM));
        assertTrue(none.errors().toString().contains("bones needs hitbox bones"), none.errors().toString());
    }
}
