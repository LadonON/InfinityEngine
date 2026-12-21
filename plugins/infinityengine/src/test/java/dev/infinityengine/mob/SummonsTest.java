package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.destroystokyo.paper.entity.ai.MobGoals;
import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.attack.WorldProbe;
import dev.infinityengine.define.Box;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.SoundPlayer;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Mob;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent.TargetReason;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** Doc.md 8.7. A flat floor with its top at y = 64, and solid boxes in {@link #walls}. The caller faces +z. */
class SummonsTest {
    private static final Map<String, Integer> ANIMATIONS = Map.of("idle", 80, "death", 30, "call", 40, "change", 40);

    private static final String MOB = """
            base: husk
            model: any
            hitbox: { width: 1.0, height: 2.0 }
            walk-speed: 4
            stats: { health: 100, armor: 0, knockback-resistance: 0 }
            """;
    private static final String CALLER = "id: caller\n" + MOB + """
            attacks:
              pups: { animation: call, timeline: [ { at: 0.05, summon: pup, count: 3, ring: 4, limit: 4 } ] }
              zombies: { animation: call, timeline: [ { at: 0.05, summon: "minecraft:zombie", count: 2, offset: [5, 0, 0] } ] }
              stayers: { animation: call, timeline: [ { at: 0.05, summon: pup, count: 2, limit: 9, dies-with-owner: false } ] }
              loners: { animation: call, timeline: [ { at: 0.05, summon: pup, count: 1, share-target: false } ] }
              many: { animation: call, timeline: [ { at: 0.05, summon: pup, count: 12, limit: 50 } ] }
            phases:
              - { at-health: 50, model: any, animation: change, swap-at: 0.5, summons: [ { summon: pup, count: 2, limit: 2 } ] }
            """;

    private final List<BoundingBox> walls = new ArrayList<>();
    private final AtomicLong now = new AtomicLong();
    private final Map<String, String> texts = new HashMap<>(Map.of("mobs/caller/mob.yml", CALLER, "mobs/pup/mob.yml", "id: pup\n" + MOB));
    private ServerMock server;
    private WorldMock world;
    private Plugin plugin;
    private DefinitionRegistry definitions;
    private MobManager mobs;
    private Summons summons;
    private AttackRunner attacks;
    private MobBrain brain;
    private MobInstance caller;

    private final WorldProbe probe = new WorldProbe() {
        @Override
        public boolean loaded(World w, double x, double z) {
            return true;
        }

        @Override
        public BlockHit block(World w, Vector from, Vector to) {
            Vector step = to.clone().subtract(from);
            for (double f = 0; f <= 1; f += 0.01) {
                Vector at = from.clone().add(step.clone().multiply(f));
                if (walls.stream().anyMatch(b -> b.contains(at))) {
                    return new BlockHit(at, new Vector(0, 1, 0));
                }
            }
            return null;
        }

        @Override
        public Double floor(World w, double x, double y, double z, double down) {
            return y >= 64 && y - down <= 64 ? 64.0 : null;
        }

        @Override
        public boolean free(World w, BoundingBox box) {
            return walls.stream().noneMatch(b -> b.overlaps(box));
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
        server.addWorld(world);
        plugin = MockBukkit.createMockPlugin();
        start(8, 20, 20);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private void start(int perMob, int perWorld, int mobsPerWorld) {
        ModelEngine engine = Fakes.inert(ModelEngine.class, ANIMATIONS);
        definitions = new DefinitionRegistry(Path.of("unused"), m -> Optional.of(ANIMATIONS));
        definitions.apply(texts);
        assertTrue(definitions.errors().isEmpty(), definitions.errors().toString());
        mobs = new MobManager(plugin, engine, definitions, mobsPerWorld);
        EffectManager effects = new EffectManager(engine, 60, 0, new SoundPlayer(0));
        summons = new Summons(plugin, mobs, definitions, effects, probe, now::get, perMob, perWorld);
        attacks = new AttackRunner(effects, now::get, probe, 0, 0, summons);
        brain = new MobBrain(mobs, attacks, effects, engine, now::get);
        mobs.restoreLoaded();
        caller = mobs.spawn(definitions.get("caller").orElseThrow(), new Location(world, 0.5, 64, 0.5, 0, 0), true);
    }

    private void ticks(int n) {
        for (int i = 0; i < n; i++) {
            now.incrementAndGet();
            brain.tick();
            attacks.tick();
        }
    }

    private AttackRunner.Run play(String attack, int ticks) {
        AttackRunner.Run run = attacks.start(caller, caller.definition().attacks().get(attack), null, -1);
        ticks(ticks);
        return run;
    }

    private List<MobInstance> pups() {
        return mobs.live().stream().filter(m -> m.definition().id().equals("pup")).toList();
    }

    private List<Mob> zombies() {
        return world.getEntities().stream().filter(e -> e.getType() == EntityType.ZOMBIE)
                .map(e -> (Mob) e).toList();
    }

    // ---- bringing them in

    @Test
    void theyComeOneATickAndStandOnTheRing() {
        play("pups", 2);
        assertEquals(1, pups().size(), "one a tick");
        ticks(5);
        assertEquals(3, pups().size());
        for (MobInstance pup : pups()) {
            Location at = pup.entity().getLocation();
            assertEquals(4, Math.hypot(at.getX() - 0.5, at.getZ() - 0.5), 0.01);
            assertEquals(caller.id(), summons.owner(pup.entity()));
            assertFalse(pup.entity().isPersistent(), "never saved");
        }
        assertEquals(3, pups().stream().map(p -> p.entity().getLocation().toVector()).distinct().count());
    }

    @Test
    void theLimitHoldsHoweverOftenItCalls() {
        play("pups", 10);
        AttackRunner.Run second = play("pups", 10);
        assertEquals(4, pups().size());
        assertEquals(List.of("summon pup: 2 over its limit of 4"), second.skipped());
        play("pups", 10);
        assertEquals(4, pups().size());
        brain.die(pups().getFirst());
        play("pups", 10);
        assertEquals(4, pups().stream().filter(MobInstance::alive).count(), "a dead one makes room");
    }

    @Test
    void theLimitCountsThoseStillToCome() {
        play("pups", 1);
        play("pups", 1);
        ticks(20);
        assertEquals(4, pups().size());
    }

    @Test
    void theServersCapsHoldToo() {
        play("many", 30);
        assertEquals(8, summons.count(), "limits.summons-per-mob");
        assertEquals(4, summons.capped());
    }

    @Test
    void theWorldCapCountsEverySummoner() {
        start(0, 5, 20);
        play("pups", 10);
        caller = mobs.spawn(caller.definition(), new Location(world, 30, 64, 30), true);
        play("pups", 10);
        assertEquals(5, summons.count());
        assertEquals(1, summons.capped());
    }

    @Test
    void aFullWorldRefusesInfinityEngineMobs() {
        start(0, 0, 3);
        AttackRunner.Run run = play("pups", 10);
        assertTrue(pups().size() <= 2, "limits.mobs-per-world");
        assertTrue(run.skipped().getLast().contains("limits.mobs-per-world"), run.skipped().toString());
    }

    @Test
    void theyKeepOutOfWallsAndNeverAppearBehindOne() {
        walls.add(new BoundingBox(-20, 64, 2.5, 20, 70, 3)); // across its front; the ring reaches past it
        play("pups", 10);
        assertEquals(3, pups().size());
        for (MobInstance pup : pups()) {
            assertTrue(pup.entity().getLocation().getZ() < 2, "at " + pup.entity().getLocation().toVector());
        }
    }

    @Test
    void withNoRoomTheyDontCome() {
        walls.add(new BoundingBox(-20, 65.5, -20, 20, 70, 20)); // a ceiling too low to stand under
        AttackRunner.Run run = play("pups", 10);
        assertEquals(0, pups().size());
        assertEquals("summon pup: no room", run.skipped().getFirst());
    }

    @Test
    void aPhaseCanSummon() {
        brain.transition(caller, 2);
        ticks(6);
        assertEquals(2, pups().size());
        ticks(60);
        assertEquals(2, pups().size(), "once");
    }

    // ---- targets

    @Test
    void theyShareTheSummonersTarget() {
        PlayerMock near = server.addPlayer(), far = server.addPlayer();
        near.teleport(new Location(world, 3, 64, 3));
        far.teleport(new Location(world, 12, 64, 0));
        caller.target(far);
        play("pups", 10);
        assertEquals(far, Targeting.choose(pups().getFirst(), now.get()), "though another player is nearer");
        play("zombies", 10);
        assertEquals(far, zombies().getFirst().getTarget());
        caller.target(near);
        ticks(5);
        assertEquals(near, zombies().getFirst().getTarget());
        assertEquals(near, Targeting.choose(pups().getFirst(), now.get()));
    }

    @Test
    void orFindTheirOwn() {
        PlayerMock near = server.addPlayer(), far = server.addPlayer();
        near.teleport(new Location(world, 3, 64, 3));
        far.teleport(new Location(world, 12, 64, 0));
        caller.target(far);
        play("loners", 10);
        assertEquals(near, Targeting.choose(pups().getFirst(), now.get()));
    }

    @Test
    @SuppressWarnings("removal") // the only constructor that takes a damage source
    void theyDontFightEachOther() {
        play("zombies", 10);
        Mob one = zombies().get(0), two = zombies().get(1);
        var target = new EntityTargetLivingEntityEvent(one, two, TargetReason.TARGET_ATTACKED_ENTITY);
        summons.onTarget(target);
        assertTrue(target.isCancelled());
        var hit = new EntityDamageEvent(one, EntityDamageEvent.DamageCause.ENTITY_ATTACK,
                DamageSource.builder(DamageType.MOB_ATTACK).withCausingEntity(two).withDirectEntity(two).build(), 3);
        summons.onDamage(hit);
        assertTrue(hit.isCancelled());
        var atPlayer = new EntityTargetLivingEntityEvent(one, server.addPlayer(), TargetReason.CLOSEST_PLAYER);
        summons.onTarget(atPlayer);
        assertFalse(atPlayer.isCancelled());
    }

    // ---- when they go

    @Test
    void theyDieWithTheirSummoner() {
        play("pups", 10);
        play("zombies", 10);
        brain.die(caller);
        assertTrue(pups().stream().allMatch(p -> p.state() == MobInstance.State.DEAD), "with their death animation");
        assertTrue(zombies().isEmpty());
        assertEquals(0, summons.count());
    }

    @Test
    void orAreLeftBehindButStillCount() {
        play("stayers", 10);
        brain.die(caller);
        ticks(60);
        assertEquals(2, pups().stream().filter(MobInstance::alive).count());
        assertEquals(2, summons.count());
        assertNull(summons.owner(pups().getFirst().entity()), "no link to the dead summoner");
    }

    @Test
    void thoseStillToComeDontOutliveTheirSummoner() {
        play("pups", 2);
        brain.die(caller);
        ticks(10);
        assertEquals(0, summons.count());
    }

    @Test
    void theyGoWhenTheirSummonerUnloads() {
        play("stayers", 10);
        mobs.onRemove(new EntityRemoveFromWorldEvent(caller.entity(), world));
        ticks(5);
        assertEquals(0, summons.count());
        assertTrue(pups().isEmpty());
    }

    @Test
    void aRefreshKeepsThemWithTheirSummoner() {
        play("pups", 10);
        mobs.restoreLoaded();
        MobInstance again = mobs.get(caller.id()).orElseThrow();
        assertNotEquals(caller, again);
        ticks(10);
        assertEquals(3, summons.count());
        assertFalse(pups().getFirst().entity().isPersistent(), "still never saved");
        brain.die(again);
        assertEquals(0, summons.count());
    }

    @Test
    void oneNobodyIsTrackingIsRemoved() {
        Husk stray = world.spawn(new Location(world, 9, 64, 9), Husk.class, h -> h.getPersistentDataContainer()
                .set(new NamespacedKey(plugin, "summoned"), PersistentDataType.BOOLEAN, true));
        summons.onAdd(new EntityAddToWorldEvent(stray, world));
        assertTrue(stray.isValid(), "Paper refuses a removal inside this event while a chunk loads");
        ticks(1);
        assertFalse(stray.isValid());
    }

    @Test
    void theyDropNothing() {
        play("zombies", 10);
        var event = new EntityDeathEvent(zombies().getFirst(), DamageSource.builder(DamageType.GENERIC).build(),
                new ArrayList<>(List.of(new ItemStack(Material.ROTTEN_FLESH))), 5);
        summons.onDeath(event);
        assertTrue(event.getDrops().isEmpty());
        assertEquals(0, event.getDroppedExp());
    }

    @Test
    void disablingThePluginClearsThem() {
        play("pups", 10);
        play("zombies", 3);
        summons.removeAll();
        ticks(10);
        assertEquals(0, summons.count());
        assertTrue(pups().isEmpty());
        assertTrue(zombies().isEmpty());
    }

    // ---- arenas

    @Test
    void theyComeIntoTheirSummonersArenaAndStayInIt() {
        Box arena = new Box(-10, 64, -2, 10, 70, 10);
        mobs.arena(caller, arena);
        play("pups", 10);
        assertEquals(3, pups().size());
        for (MobInstance pup : pups()) {
            Location at = pup.entity().getLocation();
            assertEquals(0, arena.excess(at.getX(), at.getY(), at.getZ(), 0.5, 2), "at " + at.toVector());
            assertEquals(arena, pup.arena());
        }
        mobs.restoreLoaded(); // what /ie refresh does
        assertEquals(arena, pups().getFirst().arena());
    }
}
