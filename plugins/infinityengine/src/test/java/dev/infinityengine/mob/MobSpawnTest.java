package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import net.kyori.adventure.util.TriState;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Mob;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.HuskMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

class MobSpawnTest {

    private ServerMock server;

    @BeforeEach
    @SuppressWarnings("unchecked") // ServerMock inherits a raw getBanList implementation.
    void setUp() {
        server = MockBukkit.mock(new ServerMock() {
            @Override
            public MobGoals getMobGoals() {
                return inert(MobGoals.class);
            }
        });
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private static <T> T inert(Class<T> type) {
        return Fakes.inert(type, Map.of("idle", 96));
    }

    private static final String BOSS = """
            id: boss
            base: husk
            model: boss
            stats: { health: 400, armor: 10, knockback-resistance: 1.0 }
            hitbox: { width: 2.0, height: 6.0 }
            walk-speed: 1.375
            animations: { idle: loop }
            """;

    private MobManager mobs;
    private MobDefinition boss;
    private WorldMock world;

    private void start() {
        DefinitionRegistry definitions = new DefinitionRegistry(Path.of("unused"), m -> Optional.of(Map.of("idle", 96)));
        definitions.apply(Map.of("mobs/boss/mob.yml", BOSS));
        boss = definitions.get("boss").orElseThrow();
        mobs = new MobManager(MockBukkit.createMockPlugin(), inert(ModelEngine.class), definitions, 20);
        world = new WorldMock() {
            @Override
            public <T extends Entity> T spawn(Location location, Class<T> type, Consumer<? super T> configure,
                                              SpawnReason reason, boolean randomize, boolean fireEvent) {
                if (type != Husk.class) {
                    return super.spawn(location, type, configure, reason, randomize, fireEvent);
                }
                var husk = new PersistentHusk();
                husk.setLocation(location);
                husk.setSpawnReason(reason);
                if (configure != null) {
                    configure.accept(type.cast(husk));
                }
                server.registerEntity(husk);
                return type.cast(husk);
            }
        };
        server.addWorld(world);
    }

    // MockBukkit 4.134.1 aborts on peaceful despawn, item pickup and body yaw.
    private final class PersistentHusk extends HuskMock {
        private TriState peaceful = TriState.NOT_SET;
        private boolean pickup = true;
        private float bodyYaw;

        @Override
        public void setBodyYaw(float yaw) {
            bodyYaw = yaw;
        }

        @Override
        public float getBodyYaw() {
            return bodyYaw;
        }

        @Override
        public void setCanPickupItems(boolean value) {
            pickup = value;
        }

        @Override
        public boolean getCanPickupItems() {
            return pickup;
        }

        PersistentHusk() {
            super(MobSpawnTest.this.server, UUID.randomUUID());
        }

        @Override
        public void setDespawnInPeacefulOverride(TriState value) {
            peaceful = value;
        }

        @Override
        public TriState getDespawnInPeacefulOverride() {
            return peaceful;
        }
    }

    @Test
    void aBossIsNeverDespawnedForBeingFarFromPlayers() {
        start();
        Mob mob = mobs.spawn(boss, new Location(world, 0, 64, 0), false).entity();

        assertTrue(mob.isPersistenceRequired(), "vanilla deletes a far-away hostile mob unless this is on");
        assertEquals(TriState.FALSE, mob.getDespawnInPeacefulOverride());
        assertFalse(mob.getCanPickupItems());
        assertTrue(mob.isPersistent(), "saved with its chunk");
    }

    /** Spawned with no player near, the chunk can unload before Paper ever reports the entity removed. */
    @Test
    void aBossWhoseUnloadWentUnreportedIsTakenBackWhenItLoads() {
        start();
        mobs.restoreLoaded();
        MobInstance first = mobs.spawn(boss, new Location(world, 0, 64, 0), false);
        first.entity().remove(); // gone from the world, but no EntityRemoveFromWorldEvent reached us

        Husk reloaded = world.spawn(new Location(world, 0, 64, 0), Husk.class, h ->
                first.entity().getPersistentDataContainer().copyTo(h.getPersistentDataContainer(), true));
        mobs.onAdd(new EntityAddToWorldEvent(reloaded, world));

        assertSame(reloaded, mobs.get(first.id()).map(MobInstance::entity).orElse(null));
        assertTrue(reloaded.isPersistenceRequired(), "set up again like any restored boss");
    }

    /** Left in the live list, it could be killed there, and the kill would never reach the saved copy. */
    @Test
    void aMobWhoseUnloadWentUnreportedIsForgottenOnTheNextTick() {
        start();
        mobs.restoreLoaded();
        MobInstance first = mobs.spawn(boss, new Location(world, 0, 64, 0), false);
        first.entity().remove(); // no EntityRemoveFromWorldEvent

        mobs.forgetUnloaded();

        assertTrue(mobs.get(first.id()).isEmpty());
    }

    /** Found by the milestone 7 reuse test: the dying mark went onto the stale copy and was never saved. */
    @Test
    void aMobKilledAsItsUnloadWentUnreportedStaysDead() {
        start();
        mobs.restoreLoaded();
        MobInstance first = mobs.spawn(boss, new Location(world, 0, 64, 0), false);
        first.entity().remove();
        first.state(MobInstance.State.DEAD, 0); // killed, but its dying mark never reached the saved copy

        Husk reloaded = world.spawn(new Location(world, 0, 64, 0), Husk.class, h ->
                first.entity().getPersistentDataContainer().copyTo(h.getPersistentDataContainer(), true));
        mobs.onAdd(new EntityAddToWorldEvent(reloaded, world));

        assertTrue(mobs.get(first.id()).isEmpty(), "not taken back alive");
        assertTrue(reloaded.isValid(), "removal waits until after the chunk add event");
        mobs.forgetUnloaded();
        assertFalse(reloaded.isValid(), "removed");
    }

    /** BetterModel would put its saved model back on a second copy, and it would roam as a bare husk. */
    @Test
    void aSecondCopyOfALiveMobIsRemoved() {
        start();
        mobs.restoreLoaded();
        MobInstance first = mobs.spawn(boss, new Location(world, 0, 64, 0), false);

        Husk copy = world.spawn(new Location(world, 5, 64, 0), Husk.class, h ->
                first.entity().getPersistentDataContainer().copyTo(h.getPersistentDataContainer(), true));
        mobs.onAdd(new EntityAddToWorldEvent(copy, world));

        assertTrue(copy.isValid(), "removal waits until after the chunk add event");
        mobs.forgetUnloaded();
        assertFalse(copy.isValid(), "the copy is removed");
        assertSame(first.entity(), mobs.get(first.id()).map(MobInstance::entity).orElse(null), "the first stays");
    }

    /** Removals cost main-thread time per viewer (MobBrain.REMOVALS_PER_TICK), so a crowd's deaths are spread out. */
    @Test
    void mobsThatDieTogetherAreRemovedAFewPerTick() {
        start();
        mobs.restoreLoaded();
        AtomicLong now = new AtomicLong();
        ModelEngine engine = inert(ModelEngine.class);
        EffectManager effects = new EffectManager(engine, 60, 360);
        MobBrain brain = new MobBrain(mobs, new AttackRunner(effects, now::get), effects, engine, now::get);
        for (int i = 0; i < 5; i++) {
            brain.die(mobs.spawn(boss, new Location(world, i * 4, 64, 0), true));
        }

        now.set(boss.ai().corpseTicks());
        brain.tick();
        assertEquals(5 - MobBrain.REMOVALS_PER_TICK, mobs.live().size());
        now.incrementAndGet();
        brain.tick();
        now.incrementAndGet();
        brain.tick();
        assertEquals(0, mobs.live().size(), "the rest go on the following ticks");
    }
}
