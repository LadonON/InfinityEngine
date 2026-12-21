package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Husk;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Snowball;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityTargetEvent.TargetReason;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.exception.UnimplementedOperationException;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** Vanilla mobs leave a boss alone: they can't target its hidden base entity, and their hits on it don't land. */
class VanillaMobsTest {

    private static final String BOSS = """
            id: boss
            base: husk
            model: boss
            stats: { health: 400, armor: 10, knockback-resistance: 1.0 }
            hitbox: { width: 2.0, height: 6.0 }
            walk-speed: 1.375
            animations: { idle: loop }
            """;

    private ServerMock server;
    private WorldMock world;
    private MobBrain brain;
    private Husk boss;
    private IronGolem golem;

    @BeforeEach
    @SuppressWarnings("unchecked") // ServerMock.getBanList, seen again by subclassing it
    void setUp() {
        server = MockBukkit.mock(new ServerMock() {
            @Override
            public MobGoals getMobGoals() { // not implemented in MockBukkit
                return inert(MobGoals.class);
            }
        });
        world = server.addSimpleWorld("world");
        Plugin plugin = MockBukkit.createMockPlugin();
        ModelEngine engine = inert(ModelEngine.class);
        DefinitionRegistry definitions = new DefinitionRegistry(Path.of("unused"), m -> Optional.of(Map.of("idle", 96)));
        definitions.apply(Map.of("mobs/boss/mob.yml", BOSS));
        MobManager mobs = new MobManager(plugin, engine, definitions, 20);
        EffectManager effects = new EffectManager(engine, 60, 360);
        brain = new MobBrain(mobs, new AttackRunner(effects, () -> 0), effects, engine, () -> 0);

        // Taken in as a boss saved in a chunk: spawning one needs husk calls MockBukkit doesn't have.
        mobs.restoreLoaded();
        Husk saved = world.spawn(new Location(world, 0, 64, 0), Husk.class);
        saved.getPersistentDataContainer().set(new NamespacedKey(plugin, "mob"), PersistentDataType.STRING, "boss");
        saved.getPersistentDataContainer().set(new NamespacedKey(plugin, "instance"), PersistentDataType.STRING, "1");
        boss = lenient(saved);
        mobs.onAdd(new EntityAddToWorldEvent(boss, world));
        assertEquals(1, mobs.live().size());

        golem = world.spawn(new Location(world, 3, 64, 0), IronGolem.class);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** Does nothing and returns nothing, 0 or false; its model handles do the same. */
    private static <T> T inert(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            Class<?> r = method.getReturnType();
            return r == ModelEngine.Handle.class ? inert(ModelEngine.Handle.class)
                    : r == boolean.class ? (Object) false : r == int.class ? (Object) 0 : null;
        }));
    }

    /** MockBukkit's unimplemented husk calls made no-ops, as in MobSoundsTest. */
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

    private boolean targetingStopped(LivingEntity target) {
        var event = new EntityTargetLivingEntityEvent(golem, target, TargetReason.CLOSEST_ENTITY);
        brain.onTarget(event);
        return event.isCancelled();
    }

    @Test
    void onlyABossCantBeTargeted() {
        assertTrue(targetingStopped(boss));
        assertFalse(targetingStopped(world.spawn(new Location(world, 6, 64, 0), Husk.class)), "a plain husk");
        assertFalse(targetingStopped(server.addPlayer()));
        assertFalse(targetingStopped(null), "forgetting a target");
    }

    @SuppressWarnings("removal") // every public constructor of the damage events is marked for removal
    private boolean hitStopped(LivingEntity victim, Entity direct, Entity causing) {
        var source = DamageSource.builder(DamageType.MOB_ATTACK).withDirectEntity(direct).withCausingEntity(causing).build();
        var event = new EntityDamageByEntityEvent(direct, victim, DamageCause.ENTITY_ATTACK, source, 4);
        brain.onDamage(event);
        return event.isCancelled();
    }

    @Test
    void onlyHitsWithAMobBehindThemAreStopped() {
        Skeleton skeleton = world.spawn(new Location(world, 9, 64, 0), Skeleton.class);
        Snowball shot = world.spawn(new Location(world, 1, 64, 0), Snowball.class);

        assertTrue(hitStopped(boss, golem, golem), "melee");
        assertTrue(hitStopped(boss, shot, skeleton), "a mob's projectile");
        assertFalse(hitStopped(boss, shot, server.addPlayer()), "a player's projectile");
        assertFalse(hitStopped(golem, skeleton, skeleton), "not our mob");
    }

    @Test
    @SuppressWarnings("removal")
    void damageWithNoMobBehindItStillLands() {
        var lava = new EntityDamageEvent(boss, DamageCause.LAVA, DamageSource.builder(DamageType.LAVA).build(), 4);
        brain.onDamage(lava);
        assertFalse(lava.isCancelled());
    }
}
