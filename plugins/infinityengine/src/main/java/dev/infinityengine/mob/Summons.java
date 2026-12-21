package dev.infinityengine.mob;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import dev.infinityengine.attack.Summoner;
import dev.infinityengine.attack.WorldProbe;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.timeline.SummonCue;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.AbstractSkeleton;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Phantom;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * The mobs other mobs summoned (Doc.md 8.7), Infinity Engine's and vanilla ones. They are never saved, so an
 * unload or a restart clears them and no link to a summoner can outlive it. A summoner is known by its mob id,
 * because a refresh re-creates its instance.
 */
public final class Summons implements Listener, Summoner {
    /** Directions to try when a spot has no room, nearest first, and then how far out along them. */
    private static final int[] TURNS = {0, 20, -20, 40, -40};
    private static final double[] REACHES = {1, 0.66, 0.33};
    private static final double UP = 2.5, DOWN = 6;
    /** A flying or leaping summoner calls its mobs to the ground below it. */
    private static final double DOWN_FROM_AIR = 24;
    /** Ticks between passing on targets and looking for lost summoners. */
    private static final int CHECK_EVERY = 5;

    private record Size(double width, double height) {
    }

    /** One mob still to be brought in: {@code heading} is the way to look for its spot from {@code centre}. */
    private record Waiting(String owner, SummonCue cue, Location centre, float heading, Consumer<String> skipped) {
    }

    private static final class Summoned {
        private final Mob entity;
        private final SummonCue cue;
        /** Null once its summoner died and left it behind; it still counts toward the world's cap. */
        private String owner;

        private Summoned(Mob entity, SummonCue cue, String owner) {
            this.entity = entity;
            this.cue = cue;
            this.owner = owner;
        }
    }

    private final NamespacedKey summonedKey;
    private final MobManager mobs;
    private final DefinitionRegistry definitions;
    private final EffectManager effects;
    private final WorldProbe probe;
    private final LongSupplier clock;
    private final int perMob;
    private final int perWorld;
    private final Map<UUID, Summoned> summoned = new LinkedHashMap<>();
    private final Deque<Waiting> waiting = new ArrayDeque<>();
    private final Map<EntityType, Size> sizes = new EnumMap<>(EntityType.class);
    /** True while one is being spawned: the add event it fires comes before it is in {@link #summoned}. */
    private boolean spawning;
    private long capped;
    private long spawnedAt = -1;

    /** The last two cap the summons alive at once, per summoner and per world; 0 for no cap. */
    public Summons(Plugin plugin, MobManager mobs, DefinitionRegistry definitions, EffectManager effects, WorldProbe probe,
            LongSupplier clock, int perMob, int perWorld) {
        this.summonedKey = new NamespacedKey(plugin, MobManager.SUMMONED);
        this.mobs = mobs;
        this.definitions = definitions;
        this.effects = effects;
        this.probe = probe;
        this.clock = clock;
        this.perMob = perMob;
        this.perWorld = perWorld;
    }

    /** Summons alive now, those left behind by a dead summoner included. */
    public int count() {
        return (int) summoned.values().stream().filter(this::alive).count();
    }

    /** Summons refused so far because a cap in config.yml was reached. */
    public long capped() {
        return capped;
    }

    /** Whether it spawned a mob this tick, which is as many as one tick can take. */
    public boolean spawnedThisTick() {
        return spawnedAt == clock.getAsLong();
    }

    /** The id of the mob that summoned {@code entity}, or null. */
    public String owner(Entity entity) {
        Summoned s = summoned.get(entity.getUniqueId());
        return s == null ? null : s.owner;
    }

    private boolean alive(Summoned s) {
        return s.entity.isValid() && (s.cue.vanilla() || mobs.of(s.entity).map(MobInstance::alive).orElse(false));
    }

    // ---- bringing them in

    @Override
    public void summon(MobInstance owner, SummonCue cue, Consumer<String> skipped) {
        World world = owner.entity().getWorld();
        long kind = 0, own = 0, here = 0;
        for (Waiting w : waiting) {
            here += w.centre.getWorld().equals(world) ? 1 : 0;
            if (owner.id().equals(w.owner)) {
                own++;
                kind += w.cue.mob().equals(cue.mob()) ? 1 : 0;
            }
        }
        for (Summoned s : summoned.values()) {
            if (!alive(s)) {
                continue;
            }
            here += s.entity.getWorld().equals(world) ? 1 : 0;
            if (owner.id().equals(s.owner)) {
                own++;
                kind += s.cue.mob().equals(cue.mob()) ? 1 : 0;
            }
        }
        long wanted = Math.min(cue.count(), Math.max(0, cue.limit() - kind));
        if (wanted < cue.count()) {
            skipped.accept("summon " + cue.mob() + ": " + (cue.count() - wanted) + " over its limit of " + cue.limit());
        }
        long room = Math.min(perMob == 0 ? wanted : perMob - own, perWorld == 0 ? wanted : perWorld - here);
        long allowed = Math.min(wanted, Math.max(0, room));
        if (allowed < wanted) {
            capped += wanted - allowed;
            skipped.accept("summon " + cue.mob() + ": " + (wanted - allowed)
                    + " over limits.summons-per-mob or limits.summons-per-world");
        }
        double[] o = cue.offset().rotate(owner.yaw());
        Location centre = owner.entity().getLocation().add(o[0], o[1], o[2]);
        for (int i = 0; i < allowed; i++) {
            waiting.add(new Waiting(owner.id(), cue, centre, owner.yaw() + 360f * i / allowed, skipped));
        }
    }

    /** One a tick over the whole server: spawning a mob with a model took 8 to 20 ms of one tick (2026-12-19). */
    private void spawnNext() {
        Waiting next;
        while ((next = waiting.poll()) != null) {
            MobInstance owner = mobs.get(next.owner).filter(MobInstance::alive).orElse(null);
            if (owner != null && owner.entity().getWorld().equals(next.centre.getWorld())) {
                spawnedAt = clock.getAsLong();
                spawn(next, owner);
                return;
            }
        }
    }

    private void spawn(Waiting next, MobInstance owner) {
        SummonCue cue = next.cue;
        MobDefinition definition = cue.vanilla() ? null : definitions.get(cue.mob()).orElse(null);
        if (!cue.vanilla() && definition == null) {
            next.skipped.accept("summon " + cue.mob() + ": its mob.yml has errors");
            return;
        }
        Location at = spot(next, owner, definition);
        if (at == null) {
            next.skipped.accept("summon " + cue.mob() + ": no room");
            return;
        }
        Mob mob;
        spawning = true;
        try {
            mob = cue.vanilla() ? vanilla(cue, at) : mobs.spawn(definition, at, false).entity();
        } catch (IllegalStateException full) { // limits.mobs-per-world
            capped++;
            next.skipped.accept("summon " + cue.mob() + ": " + full.getMessage());
            return;
        } finally {
            spawning = false;
        }
        if (!mob.isValid()) {
            next.skipped.accept("summon " + cue.mob() + ": the server or another plugin refused the spawn");
            return;
        }
        mark(mob);
        mobs.of(mob).ifPresent(m -> mobs.arena(m, owner.arena()));
        Summoned s = new Summoned(mob, cue, owner.id());
        summoned.put(mob.getUniqueId(), s);
        lead(s, owner);
        if (cue.effect() != null) {
            try {
                effects.spawn(owner.definition().effects().get(cue.effect()), at, clock.getAsLong(), owner, null, -1, owner,
                        owner.model().displays());
            } catch (IllegalStateException full) {
                next.skipped.accept(cue.effect() + ": " + full.getMessage());
            }
        }
    }

    private void mark(Mob mob) {
        mob.getPersistentDataContainer().set(summonedKey, PersistentDataType.BOOLEAN, true);
        mob.setPersistent(false); // never saved
    }

    private Mob vanilla(SummonCue cue, Location at) {
        // true: vanilla's own start-up, which gives a skeleton its bow.
        return (Mob) at.getWorld().spawn(at, type(cue).getEntityClass(), true, entity -> {
            Mob mob = (Mob) entity;
            // That start-up may also make a chicken or spider jockey, whose second mob nobody would count.
            Entity mount = mob.getVehicle();
            if (mount != null) {
                mob.leaveVehicle();
                mount.remove();
            }
            mob.eject();
            mark(mob);
            mob.setPersistenceRequired(true); // or it vanishes with no player near
            mob.setCanPickupItems(false); // a player's dropped sword would vanish with it
            AttributeInstance reinforcements = mob.getAttribute(Attribute.SPAWN_REINFORCEMENTS);
            if (reinforcements != null) {
                reinforcements.setBaseValue(0); // more uncounted zombies
            }
            switch (mob) {
                case Zombie zombie -> zombie.setShouldBurnInDay(false);
                case AbstractSkeleton skeleton -> skeleton.setShouldBurnInDay(false);
                case Phantom phantom -> phantom.setShouldBurnInDay(false);
                default -> {
                }
            }
        });
    }

    private static EntityType type(SummonCue cue) {
        return Registry.ENTITY_TYPE.get(NamespacedKey.fromString(cue.mob()));
    }

    /** On a floor near the asked-for spot, in the summoner's arena, with room for the body and no wall between; null if nowhere is. */
    private Location spot(Waiting next, MobInstance owner, MobDefinition definition) {
        Location centre = next.centre;
        World world = centre.getWorld();
        Size size = definition != null ? new Size(definition.hitbox().width(), definition.hitbox().height())
                : sizes.computeIfAbsent(type(next.cue), type -> {
                    Entity sample = world.createEntity(centre, type.getEntityClass());
                    return new Size(sample.getWidth(), sample.getHeight());
                });
        double lift = definition != null && definition.ai().move().flies() ? definition.ai().move().height() : 0;
        double down = owner.airborne() || owner.definition().ai().move().flies() ? DOWN_FROM_AIR : DOWN;
        double half = size.width / 2;
        Vector from = owner.entity().getLocation().toVector().add(new Vector(0, 1, 0));
        for (double reach : REACHES) {
            for (int turn : TURNS) {
                double r = Math.toRadians(next.heading + turn);
                double x = centre.getX() - Math.sin(r) * next.cue.ring() * reach;
                double z = centre.getZ() + Math.cos(r) * next.cue.ring() * reach;
                if (!probe.loaded(world, x, z)) {
                    continue;
                }
                Double floor = probe.floor(world, x, centre.getY() + UP, z, UP + down);
                if (floor == null) {
                    continue;
                }
                double y = floor + lift;
                if (owner.arena() != null && owner.arena().excess(x, y, z, half, size.height) > 0) {
                    continue;
                }
                if (probe.free(world, new BoundingBox(x - half, y + 0.01, z - half, x + half, y + size.height, z + half))
                        && probe.block(world, from, new Vector(x, y + 1, z)) == null) {
                    LivingEntity target = owner.target();
                    float yaw = target == null ? owner.yaw()
                            : Facing.yaw(target.getLocation().getX() - x, target.getLocation().getZ() - z);
                    return new Location(world, x, y, z, yaw, 0);
                }
            }
            if (next.cue.ring() == 0) {
                return null; // every other try is the same spot
            }
        }
        return null;
    }

    // ---- while they live

    @Override
    public void tick() {
        spawnNext();
        if (clock.getAsLong() % CHECK_EVERY != 0) {
            return;
        }
        for (Summoned s : List.copyOf(summoned.values())) {
            if (!s.entity.isValid()) {
                summoned.remove(s.entity.getUniqueId()); // died, or unloaded and gone
                continue;
            }
            if (s.owner == null) {
                continue;
            }
            MobInstance owner = mobs.get(s.owner).orElse(null);
            if (owner == null || !owner.entity().getWorld().equals(s.entity.getWorld())) {
                dismiss(s); // its summoner was removed or unloaded, or one of them went through a portal
            } else {
                lead(s, owner);
            }
        }
    }

    /** Points a summon at whoever its summoner is fighting. */
    private void lead(Summoned s, MobInstance owner) {
        if (!s.cue.shareTarget()) {
            return;
        }
        LivingEntity target = owner.target();
        if (target != null && !Targeting.fair(owner, target, owner.definition().ai().leashRange())) {
            target = null;
        }
        if (!s.cue.vanilla()) {
            LivingEntity orders = target;
            mobs.of(s.entity).ifPresent(mob -> mob.moving().orders = orders);
        } else if (target != null && s.entity.getTarget() != target) {
            s.entity.setTarget(target);
        }
    }

    private void dismiss(Summoned s) {
        summoned.remove(s.entity.getUniqueId());
        mobs.of(s.entity).ifPresentOrElse(mobs::remove, s.entity::remove);
    }

    // ---- when they, or their summoner, go

    @Override
    public void ownerDied(MobInstance owner, Consumer<MobInstance> kill) {
        waiting.removeIf(w -> w.owner.equals(owner.id()));
        for (Summoned s : List.copyOf(summoned.values())) {
            if (!owner.id().equals(s.owner)) {
                continue;
            }
            s.owner = null;
            MobInstance mob = mobs.of(s.entity).orElse(null);
            if (mob != null) {
                mob.moving().orders = null;
            }
            if (!s.cue.diesWithOwner() || !s.entity.isValid()) {
                continue;
            }
            if (mob != null) {
                kill.accept(mob);
            } else {
                Location middle = s.entity.getLocation().add(0, s.entity.getHeight() / 2, 0);
                middle.getWorld().spawnParticle(Particle.POOF, middle, 12, 0.3, 0.4, 0.3, 0.02);
                dismiss(s);
            }
        }
    }

    /** On plugin disable: with nobody left to lead or count them, they go. */
    public void removeAll() {
        waiting.clear();
        List.copyOf(summoned.values()).forEach(this::dismiss);
    }

    /** LOWEST: before {@link MobManager#onDeath} forgets the summoner. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDeath(EntityDeathEvent event) {
        mobs.of(event.getEntity()).ifPresent(owner -> ownerDied(owner, mobs::remove));
        if (isSummoned(event.getEntity())) { // or a boss that keeps summoning is an endless loot farm
            event.getDrops().clear();
            event.setDroppedExp(0);
        }
    }

    /** A summon that was saved after all, because another plugin made it persistent again: nobody leads it now. */
    @EventHandler
    public void onAdd(EntityAddToWorldEvent event) {
        Entity entity = event.getEntity();
        if (!spawning && isSummoned(entity) && !summoned.containsKey(entity.getUniqueId())) {
            mobs.removeSoon(entity);
        }
    }

    /** A slime's halves or a drowned zombie would be new mobs that nobody counts. */
    @EventHandler
    public void onTransform(EntityTransformEvent event) {
        if (isSummoned(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    /** Summons don't turn on each other, as a zombie does on the skeleton that shot it. */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (event.getTarget() != null && isSummoned(event.getTarget()) && isSummoned(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        Entity cause = event.getDamageSource().getCausingEntity();
        if (cause != null && cause != event.getEntity() && isSummoned(cause) && isSummoned(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    private boolean isSummoned(Entity entity) {
        return entity.getPersistentDataContainer().has(summonedKey);
    }
}
