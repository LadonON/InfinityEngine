package dev.infinityengine.mob;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.destroystokyo.paper.event.entity.EntityRemoveFromWorldEvent;
import dev.infinityengine.define.Box;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.engine.ModelEngine;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Logger;
import net.kyori.adventure.util.TriState;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/**
 * Live mobs. Each base entity carries its mob id and instance id in its PersistentDataContainer, so after
 * a restart or a chunk load it gets its model back exactly once, or is removed if its mob no longer
 * exists. Main thread only.
 */
public final class MobManager implements Listener {
    /** The scale attribute's minimum: the base entity's size when the model's bones take the hits. */
    private static final double MIN_SCALE = 0.0625;
    private static final Method PEACEFUL_DESPAWN = peacefulDespawnMethod();

    private final ModelEngine engine;
    private final DefinitionRegistry definitions;
    private final Logger log;
    private final NamespacedKey mobKey;
    private final NamespacedKey instanceKey;
    private final NamespacedKey noAiKey;
    private final NamespacedKey phaseKey;
    private final NamespacedKey deadKey;
    private final NamespacedKey heightKey;
    private final NamespacedKey homeKey;
    /** Set by {@link Summons} on every mob it brings in. */
    static final String SUMMONED = "summoned";
    private final NamespacedKey summonedKey;
    private final NamespacedKey spawnKey;
    private final NamespacedKey arenaKey;
    private final NamespacedKey brokenKey;
    private final int perWorldLimit;
    private final Map<String, MobInstance> live = new LinkedHashMap<>();
    private boolean ready;
    /** Entities to remove next tick: Paper refuses to inside the add event of a chunk that is loading. */
    private final List<Entity> doomed = new ArrayList<>();
    /** True inside world.spawn: the add event it fires must not track the mob a second time. */
    private boolean spawning;

    public MobManager(Plugin plugin, ModelEngine engine, DefinitionRegistry definitions, int perWorldLimit) {
        this.engine = engine;
        this.definitions = definitions;
        this.log = plugin.getLogger();
        this.mobKey = new NamespacedKey(plugin, "mob");
        this.instanceKey = new NamespacedKey(plugin, "instance");
        this.noAiKey = new NamespacedKey(plugin, "no_ai");
        this.phaseKey = new NamespacedKey(plugin, "phase");
        this.deadKey = new NamespacedKey(plugin, "dead");
        this.heightKey = new NamespacedKey(plugin, "unscaled_height");
        this.homeKey = new NamespacedKey(plugin, "home");
        this.summonedKey = new NamespacedKey(plugin, SUMMONED);
        this.spawnKey = new NamespacedKey(plugin, "spawn");
        this.arenaKey = new NamespacedKey(plugin, "arena");
        this.brokenKey = new NamespacedKey(plugin, "broken");
        this.perWorldLimit = perWorldLimit;
    }

    public Collection<MobInstance> live() {
        return live.values();
    }

    public Optional<MobInstance> get(String id) {
        MobInstance instance = live.get(id);
        return instance != null && instance.entity().isValid() ? Optional.of(instance) : Optional.empty();
    }

    public long count(World world) {
        return live.values().stream().filter(m -> m.entity().getWorld().equals(world)).count();
    }

    /** Spawns a mob, or explains why not. */
    public MobInstance spawn(MobDefinition definition, Location location, boolean noAi) {
        return spawn(definition, location, noAi, null);
    }

    /** As above, for the spawns/*.yml called {@code spawn}: the mob is never saved with its chunk. */
    public MobInstance spawn(MobDefinition definition, Location location, boolean noAi, String spawn) {
        if (count(location.getWorld()) >= perWorldLimit) {
            throw new IllegalStateException("world " + location.getWorld().getName() + " already has "
                    + perWorldLimit + " mobs (limits.mobs-per-world)");
        }
        EntityType type = EntityType.valueOf(definition.base());
        if (type.getEntityClass() == null || !Mob.class.isAssignableFrom(type.getEntityClass())) {
            throw new IllegalStateException(definition.base() + " can't be a mob base: it has no AI body");
        }
        String id = newId();
        Mob mob;
        spawning = true;
        try {
            mob = (Mob) location.getWorld().spawn(location, type.getEntityClass(), entity -> {
                PersistentDataContainer data = entity.getPersistentDataContainer();
                data.set(mobKey, PersistentDataType.STRING, definition.id());
                data.set(instanceKey, PersistentDataType.STRING, id);
                if (noAi) {
                    data.set(noAiKey, PersistentDataType.BOOLEAN, true);
                }
                if (spawn != null) {
                    data.set(spawnKey, PersistentDataType.STRING, spawn);
                }
                prepare((Mob) entity, definition, noAi);
            });
        } finally {
            spawning = false;
        }
        return track(id, definition, mob, 1, !noAi);
    }

    private String newId() {
        String id;
        do {
            id = HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextInt());
        } while (live.containsKey(id));
        return id;
    }

    /**
     * Blocks per second a ground mob walks at per point of movement speed squared. Vanilla applies the
     * attribute twice (as the move input and as the speed), so walking speed grows with its square.
     * Worked out from LivingEntity's ground friction (0.6 x 0.91) and checked in game, see
     * modules/mobs/knowledge/infinityengine-combat-26-3.md.
     */
    private static final double WALK_PER_SPEED_SQUARED = 31.92;

    private static Method peacefulDespawnMethod() {
        try {
            return Mob.class.getMethod("setDespawnInPeacefulOverride", TriState.class);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    @SuppressWarnings("deprecation") // On Paper 26.3 this delegates to setPersistenceRequired.
    static void preventDistanceDespawn(Mob mob) {
        mob.setRemoveWhenFarAway(false);
    }

    private static void preventPeacefulDespawn(Mob mob) {
        if (PEACEFUL_DESPAWN == null) {
            return;
        }
        try {
            PEACEFUL_DESPAWN.invoke(mob, TriState.FALSE);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not set the mob's Peaceful despawn override", error);
        }
    }

    /** Settings that don't survive a restart on their own, so they are applied on every load too. */
    private void prepare(Mob mob, MobDefinition definition, boolean noAi) {
        PersistentDataContainer data = mob.getPersistentDataContainer();
        mob.setPersistent(!data.has(summonedKey) && !data.has(spawnKey)); // saved with its chunk, unless something brings it back
        // Never despawned: without this a hostile mob with no player within 128 blocks is deleted at once,
        // so a boss vanished when its player teleported away or logged out (milestone 6 load test).
        preventDistanceDespawn(mob);
        preventPeacefulDespawn(mob);
        mob.setSilent(true);
        mob.setCanPickupItems(false);
        mob.setAI(!noAi);
        mob.setGravity(!definition.ai().move().flies()); // saved with the entity: a restart mid-leap would leave it floating
        Bukkit.getMobGoals().removeAllGoals(mob);
        mob.getEquipment().clear();
        set(mob, Attribute.MAX_HEALTH, definition.stats().health());
        set(mob, Attribute.ARMOR, definition.stats().armor());
        set(mob, Attribute.KNOCKBACK_RESISTANCE, definition.stats().knockbackResistance());
        set(mob, Attribute.MOVEMENT_SPEED, Math.sqrt(definition.walkSpeed() / WALK_PER_SPEED_SQUARED));
        // Grow the base entity so players can hit the whole model, not a husk-sized box at its feet, or shrink
        // it out of the way when the model's bones take the hits. The model keeps scale 1 (BetterModelEngine).
        AttributeInstance scale = mob.getAttribute(Attribute.SCALE);
        if (scale != null) {
            // Measured once, before any scaling, and saved: getHeight() lags a scale change by a tick,
            // so measuring again later would square the scale (proven in game, 2026-12-16).
            Double unscaled = data.get(heightKey, PersistentDataType.DOUBLE);
            if (unscaled == null) {
                unscaled = mob.getHeight() / scale.getValue();
                data.set(heightKey, PersistentDataType.DOUBLE, unscaled);
            }
            scale.setBaseValue(definition.hitbox().bones() ? MIN_SCALE : Math.min(16, definition.hitbox().height() / unscaled));
        }
        if (mob.getHealth() > definition.stats().health() || mob.getTicksLived() == 0) {
            mob.setHealth(definition.stats().health());
        }
    }

    private static void set(Mob mob, Attribute attribute, double value) {
        AttributeInstance instance = mob.getAttribute(attribute);
        if (instance != null) {
            instance.setBaseValue(value);
        }
    }

    private MobInstance track(String id, MobDefinition definition, Mob mob, int phase, boolean ai) {
        ModelEngine.Handle model = engine.attach(mob, definition.model(phase), definition.sightTrace());
        MobInstance instance = new MobInstance(id, definition, mob, model, phase, ai);
        live.put(id, instance);
        PersistentDataContainer data = mob.getPersistentDataContainer();
        instance.spawn(data.get(spawnKey, PersistentDataType.STRING));
        String box = data.get(arenaKey, PersistentDataType.STRING);
        instance.arena(box == null ? null : Box.parse(box));
        String saved = data.get(homeKey, PersistentDataType.STRING);
        home(instance, saved == null ? mob.getLocation() : parseHome(mob.getWorld(), saved));
        String broken = data.get(brokenKey, PersistentDataType.STRING);
        if (broken != null) {
            instance.appearance().broken(Set.of(broken.split(",")));
        }
        instance.appearance().dress(model);
        return instance;
    }

    /** Where {@code instance} belongs from now on; saved, so a restart mid-chase doesn't move its home. */
    public void home(MobInstance instance, Location home) {
        instance.home(home);
        instance.entity().getPersistentDataContainer().set(homeKey, PersistentDataType.STRING, String.format(Locale.ROOT,
                "%.3f,%.3f,%.3f,%.1f", home.getX(), home.getY(), home.getZ(), home.getYaw()));
    }

    /** The box {@code instance} can't leave, or null; kept on the entity, because a refresh re-creates the instance. */
    public void arena(MobInstance instance, Box arena) {
        instance.arena(arena);
        PersistentDataContainer data = instance.entity().getPersistentDataContainer();
        if (arena == null) {
            data.remove(arenaKey);
        } else {
            data.set(arenaKey, PersistentDataType.STRING, arena.text());
        }
    }

    /** {@code part} is broken, for the rest of the mob's life. */
    void broken(MobInstance instance, String part) {
        instance.appearance().broken(Set.of(part));
        instance.entity().getPersistentDataContainer().set(brokenKey, PersistentDataType.STRING,
                String.join(",", instance.appearance().broken()));
        instance.appearance().dress(instance.model());
    }

    private static Location parseHome(World world, String saved) {
        double[] n = Arrays.stream(saved.split(",")).mapToDouble(Double::parseDouble).toArray();
        return new Location(world, n[0], n[1], n[2], (float) n[3], 0);
    }

    /** The mob is now in {@code phase}, wearing {@code model}; saved so a restart restores the same. */
    public void phase(MobInstance instance, int phase, ModelEngine.Handle model) {
        instance.phase(phase);
        instance.model(model);
        instance.entity().getPersistentDataContainer().set(phaseKey, PersistentDataType.INTEGER, phase);
    }

    /** Marks a mob as dying, so a restart during its death pose removes it instead of reviving it. */
    public void dying(MobInstance instance) {
        instance.entity().getPersistentDataContainer().set(deadKey, PersistentDataType.BOOLEAN, true);
    }

    /**
     * Drops mobs whose entity left the world without an {@link EntityRemoveFromWorldEvent}, as an unload
     * would. A mob spawned with no player near can unload that way (milestone 6). Kept, it could be killed
     * here while its saved copy stayed alive, and that copy came back when its chunk loaded (found in the
     * milestone 7 reuse test). Its model is closed as on plugin disable: BetterModel never hears of the
     * unload either, so it would keep the tracker forever. The copy that loads back gets a new one.
     * Called at the start of every tick.
     */
    public void forgetUnloaded() {
        for (Entity entity : doomed) {
            engine.detachAll(entity);
            entity.remove();
        }
        doomed.clear();
        live.values().removeIf(instance -> {
            if (instance.entity().isValid()) {
                return false;
            }
            instance.model().close();
            engine.detachAll(instance.entity());
            return true;
        });
    }

    /** Removes an entity that is just being added to its world, once that is done. */
    void removeSoon(Entity entity) {
        doomed.add(entity);
    }

    /** Removes a mob, its model and the saved copy of the model, for good. */
    public void remove(MobInstance instance) {
        live.remove(instance.id());
        instance.model().close();
        engine.detachAll(instance.entity());
        instance.entity().remove();
    }

    public int removeAll() {
        int n = live.size();
        for (MobInstance instance : live.values().toArray(MobInstance[]::new)) {
            remove(instance);
        }
        return n;
    }

    /**
     * Called once definitions are loaded, and again after /ie refresh: picks up every loaded entity
     * that belongs to Infinity Engine.
     */
    public void restoreLoaded() {
        ready = true;
        for (MobInstance instance : live.values().toArray(MobInstance[]::new)) {
            live.remove(instance.id());
            restore(instance.entity());
        }
        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                restore(entity);
            }
        }
    }

    private void restore(Entity entity) {
        PersistentDataContainer data = entity.getPersistentDataContainer();
        String mobId = data.get(mobKey, PersistentDataType.STRING);
        String id = data.get(instanceKey, PersistentDataType.STRING);
        if (mobId == null || id == null || !entity.isValid()) {
            return;
        }
        MobInstance known = live.get(id);
        if (known != null && known.entity() == entity) {
            return;
        }
        Optional<MobDefinition> definition = definitions.get(mobId);
        String removal = whyRemove(entity, id, definition);
        if (removal != null) {
            // Doc.md 5.1: restored or removed, never left as a bare entity.
            log.warning("Removing " + mobId + " " + id + " at " + describe(entity.getLocation()) + ": " + removal);
            removeSoon(entity);
            return;
        }
        Mob mob = (Mob) entity;
        int phase = Math.max(1, Math.min(data.getOrDefault(phaseKey, PersistentDataType.INTEGER, 1),
                definition.get().phases().size() + 1));
        prepare(mob, definition.get(), data.has(noAiKey));
        track(id, definition.get(), mob, phase, !data.has(noAiKey));
    }

    /** Why a loading entity must go instead of being restored, or null if it can be restored. */
    private String whyRemove(Entity entity, String id, Optional<MobDefinition> definition) {
        MobInstance known = live.get(id);
        if (known != null) { // never this entity: restore returns first
            if (known.entity().isValid()) {
                // Two entities with one id. BetterModel would put its saved model on this one too, and it
                // would roam as a bare husk wearing it.
                return "a copy of it is already live";
            }
            // Its unload was never reported (milestone 6). Left in place, the copy that loads back would
            // keep vanilla husk AI and never be tracked.
            live.remove(id);
            if (known.state() == MobInstance.State.DEAD) {
                return "it died as it unloaded";
            }
        }
        if (entity.getPersistentDataContainer().has(deadKey)) {
            return "it was dying";
        }
        if (definition.isEmpty() || !(entity instanceof Mob)) {
            return "mob " + entity.getPersistentDataContainer().get(mobKey, PersistentDataType.STRING) + " isn't loaded";
        }
        return null;
    }

    private static String describe(Location l) {
        return String.format(Locale.ROOT, "%s %.1f %.1f %.1f", l.getWorld().getName(), l.getX(), l.getY(), l.getZ());
    }

    @EventHandler
    public void onAdd(EntityAddToWorldEvent event) {
        if (ready && !spawning) {
            restore(event.getEntity());
        }
    }

    /** Chunk unload or removal: BetterModel hides the model itself and keeps it for when it comes back. */
    @EventHandler
    public void onRemove(EntityRemoveFromWorldEvent event) {
        String id = event.getEntity().getPersistentDataContainer().get(instanceKey, PersistentDataType.STRING);
        if (id != null) {
            MobInstance instance = live.get(id);
            if (instance != null && instance.entity() == event.getEntity()) {
                live.remove(id);
            }
        }
    }

    /** The instance a base entity belongs to, if it is one of ours and live. */
    public Optional<MobInstance> of(Entity entity) {
        String id = entity.getPersistentDataContainer().get(instanceKey, PersistentDataType.STRING);
        MobInstance instance = id == null ? null : live.get(id);
        return instance != null && instance.entity() == entity ? Optional.of(instance) : Optional.empty();
    }

    /** A husk in water turns into a zombie, a new entity without our data. Ours stay what they are. */
    @EventHandler
    public void onTransform(EntityTransformEvent event) {
        if (event.getEntity().getPersistentDataContainer().has(instanceKey)) {
            event.setCancelled(true);
        }
    }

    /** Vanilla death (/kill, the void): no death pose, just clean up. Damage deaths go through MobBrain. */
    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        String id = event.getEntity().getPersistentDataContainer().get(instanceKey, PersistentDataType.STRING);
        MobInstance instance = id == null ? null : live.remove(id);
        if (instance != null) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            instance.model().close();
            engine.detachAll(instance.entity());
        }
    }

    /**
     * Plugin disable: drop the models but keep the entities and their ids, so the next start restores
     * them. Closing here also clears BetterModel's own saved copy, which keeps us the only owner.
     */
    public void closeAll() {
        for (MobInstance instance : live.values()) {
            instance.model().close();
            engine.detachAll(instance.entity());
        }
        live.clear();
        ready = false;
    }
}
