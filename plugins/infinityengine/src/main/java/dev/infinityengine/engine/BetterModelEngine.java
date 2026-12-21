package dev.infinityengine.engine;

import dev.infinityengine.define.LoopMode;
import dev.infinityengine.define.Ticks;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import kr.toxicity.model.api.bone.BoneMovement;
import kr.toxicity.model.api.bone.BonePosition;
import kr.toxicity.model.api.bone.BoneTags;
import kr.toxicity.model.api.bone.RenderedBone;
import kr.toxicity.model.api.BetterModel;
import kr.toxicity.model.api.animation.AnimationIterator;
import kr.toxicity.model.api.animation.AnimationModifier;
import kr.toxicity.model.api.bukkit.BetterModelBukkit;
import kr.toxicity.model.api.bukkit.platform.BukkitAdapter;
import kr.toxicity.model.api.bukkit.platform.BukkitEntity;
import kr.toxicity.model.api.data.renderer.ModelRenderer;
import kr.toxicity.model.api.event.ModelSpawnAtPlayerEvent;
import kr.toxicity.model.api.event.hitbox.HitBoxDamagedEvent;
import kr.toxicity.model.api.nms.HitBox;
import kr.toxicity.model.api.nms.ModelNametag;
import kr.toxicity.model.api.platform.PlatformPlayer;
import kr.toxicity.model.api.tracker.DummyTracker;
import kr.toxicity.model.api.tracker.EntityTracker;
import kr.toxicity.model.api.tracker.EntityTrackerRegistry;
import kr.toxicity.model.api.tracker.ModelRotation;
import kr.toxicity.model.api.tracker.ModelScaler;
import kr.toxicity.model.api.tracker.Tracker;
import kr.toxicity.model.api.tracker.TrackerModifier;
import kr.toxicity.model.api.tracker.TrackerUpdateAction;
import kr.toxicity.model.api.util.MathUtil;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * {@link ModelEngine} on BetterModel 3.8.0. Facts this relies on are in
 * modules/mobs/research/BetterModel 3.8.0 Plugin API.md: getOrCreate returns the tracker BetterModel restored from the
 * entity's data, registry.close() removes that data, and trackers tick on BetterModel's own threads.
 */
public final class BetterModelEngine implements ModelEngine {

    /**
     * Draws nothing, but isn't equal to Component.empty(): BetterModel sends viewers nothing at all while a
     * nametag's text is that, so whoever already saw the nametag kept its last text (proven in game).
     */
    private static final Component NO_TEXT = Component.text("", NamedTextColor.WHITE);

    private static final Logger LOGGER = Logger.getLogger("infinityengine");
    private static final BonePosition PIVOT = new BonePosition(new Vector3f(), new Vector3f(), null);

    private final SendQueue sends = new SendQueue();
    /** Moves an entity as BetterModel's own hitbox tick does; null if this server has no such method. */
    private final MethodHandle setPosition = setPosition();
    /** Models whose hitboxes {@link #placeBox} corrects, by identity as in {@link #nametags}. */
    private final Set<Tracker> boxed = Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));
    private boolean boxProblemLogged;
    private final double viewRangeSquared;
    private final double animationRangeSquared;
    private volatile BonePaths paths = BonePaths.NONE;
    private PartHits partHits;

    /**
     * @param viewRange blocks within which players see models that have no entity
     * @param animationRange blocks within which players get a model's animation, or 0 for everyone who
     *        sees it; farther players see it hold its last pose
     */
    public BetterModelEngine(Plugin plugin, double viewRange, double animationRange) {
        this.viewRangeSquared = viewRange * viewRange;
        this.animationRangeSquared = animationRange * animationRange;
        BetterModelBukkit.platform().eventBus().subscribe(plugin, ModelSpawnAtPlayerEvent.class,
                event -> resendNametag(event.getTracker(), event.getPlayer()));
        BetterModelBukkit.platform().eventBus().subscribe(plugin, HitBoxDamagedEvent.class, this::onHitBox);
    }

    @Override
    public void onHit(PartHits hits) {
        this.partHits = hits;
    }

    /**
     * BetterModel passes a hit on a hitbox to the base entity's own damage code, with the damage this event
     * leaves, so the entity's EntityDamageEvent still follows (modules/mobs/research/BetterModel 3.8.0 Hitboxes.md).
     */
    private void onHitBox(HitBoxDamagedEvent event) {
        if (partHits == null || !(event.getHitBox().source() instanceof BukkitEntity base)) {
            return;
        }
        Entity attacker = event.getSource().getCausingEntity() instanceof BukkitEntity by ? by.source() : null;
        double damage = partHits.hit(base.source(), boneName(event.getHitBox().positionSource()), attacker, event.getDamage());
        if (Double.isNaN(damage)) {
            event.setCancelled(true);
        } else {
            event.setDamage((float) damage);
        }
    }

    /**
     * The server's own Entity.setPos, taking a Bukkit entity (checked on Paper 26.3). Bukkit's teleport would fire an
     * event and send every viewer a full position for each box, each tick.
     */
    private static MethodHandle setPosition() {
        try {
            Class<?> entity = Class.forName("net.minecraft.world.entity.Entity");
            Class<?> craftEntity = Class.forName("org.bukkit.craftbukkit.entity.CraftEntity");
            var lookup = MethodHandles.publicLookup();
            MethodHandle move = lookup.findVirtual(entity, "setPos",
                    MethodType.methodType(void.class, double.class, double.class, double.class));
            MethodHandle handle = lookup.findVirtual(craftEntity, "getHandle", MethodType.methodType(entity));
            return MethodHandles.filterArguments(move, 0, handle)
                    .asType(MethodType.methodType(void.class, Entity.class, double.class, double.class, double.class));
        } catch (ReflectiveOperationException e) {
            LOGGER.log(Level.WARNING, "Hitboxes on bones that turn will be out of place: this server has no Entity.setPos", e);
            return null;
        }
    }

    /** Corrects this model's hitboxes after each of their ticks, the ones it has now and any made later. */
    private void correctBoxes(EntityTracker tracker) {
        if (setPosition == null || !boxed.add(tracker)) {
            return;
        }
        tracker.handleCloseEvent((closed, reason) -> boxed.remove(closed));
        tracker.getPipeline().eventDispatcher().handleCreateHitBox((bone, listener) -> listener.sync(this::placeBox));
        for (RenderedBone bone : tracker.bones()) {
            if (bone.getHitBox() != null) {
                bone.getHitBox().listener(listener -> listener.sync(this::placeBox));
            }
        }
    }

    /** Puts a hitbox where the client draws its bone ({@link BoxPlace}). Main thread, at the end of the box's tick. */
    private void placeBox(HitBox box) {
        if (!(box.source() instanceof BukkitEntity base) || !(Bukkit.getEntity(box.uuid()) instanceof Entity entity)) {
            return;
        }
        Vector3f middle = boxMiddle(box.positionSource());
        if (middle == null) {
            return;
        }
        Location feet = base.source().getLocation();
        double height = entity.getBoundingBox().getHeight(); // getHeight() is the armor stand's own
        try {
            setPosition.invokeExact(entity, feet.getX() + middle.x, feet.getY() + middle.y - height / 2,
                    feet.getZ() + middle.z);
        } catch (Throwable e) {
            if (!boxProblemLogged) {
                boxProblemLogged = true;
                LOGGER.log(Level.WARNING, "Could not move a hitbox to its bone; it stays where BetterModel put it", e);
            }
        }
    }

    /** The middle of a bone's hitbox from the model's origin, or null while the bone is scaled to nothing. */
    private static Vector3f boxMiddle(RenderedBone bone) {
        LinkedList<Quaternionf> turns = new LinkedList<>();
        for (RenderedBone above = bone.getParent(); above != null; above = above.getParent()) {
            turns.addFirst(ownTurn(above));
        }
        var facing = bone.rotation();
        BoneMovement movement = new BoneMovement();
        Vector3f position = new Vector3f(bone.worldPosition(PIVOT, movement));
        turns.addLast(MathUtil.toQuaternion(movement.rawRotation()));
        var reading = new BoxPlace.Reading(position, movement.rotation(), movement.scale(),
                bone.getRoot().getGroup().getPosition(), bone.hitBoxScale(), facing.radianX(), facing.radianY());
        return BoxPlace.middle(reading, turns, bone.getGroup().getHitboxPosition().localOffset());
    }

    /** A bone's own rotation, without the bones above it. */
    private static Quaternionf ownTurn(RenderedBone bone) {
        BoneMovement movement = new BoneMovement();
        bone.worldPosition(PIVOT, movement);
        return MathUtil.toQuaternion(movement.rawRotation());
    }

    private static String boneName(RenderedBone bone) {
        return bone.name().name().toLowerCase(Locale.ROOT);
    }

    /** Whether {@code names} has this bone or one above it. */
    private static boolean under(RenderedBone bone, Set<String> names) {
        for (RenderedBone at = bone; at != null; at = at.getParent()) {
            if (names.contains(boneName(at))) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void paths(BonePaths paths) {
        this.paths = paths;
    }

    /**
     * Makes the nametag appear again for a player who starts seeing the model again. BetterModel removes a
     * nametag with its model but still counts the player as having it, so whoever walked away and came back
     * never got it again (proven in game). It forgets a player only when it sends them a nametag that isn't
     * always visible and is over 5 blocks away, so do that once; the model's next tick sends it afresh.
     */
    private void resendNametag(Tracker tracker, PlatformPlayer player) {
        ModelNametag tag = nametags.get(tracker);
        if (tag != null) {
            tracker.task(() -> {
                tag.alwaysVisible(false);
                tag.teleport(tracker.location().add(0, 1000, 0));
                tag.send(player);
                tag.alwaysVisible(true);
            });
        }
    }

    /**
     * Stops animation packets to players beyond the animation range. BetterModel's own max-sight can't be
     * used for this: it sits in the same check as sight-trace, which also drops the model for players
     * whose view cone misses its origin, so a large model vanished (Doc.md 3). This
     * filter is the distance part alone. It runs on BetterModel's threads, as BetterModel's own does.
     */
    private void limitAnimationRange(Tracker tracker) {
        if (animationRangeSquared > 0) {
            tracker.getPipeline().viewFilter(player -> {
                var eye = player.eyeLocation();
                var at = tracker.location();
                return eye.world().equals(at.world()) && eye.distanceSquared(at) <= animationRangeSquared;
            });
        }
    }

    /** Models without an entity that we created. BetterModel keeps no list of them. */
    private final Set<BetterModelHandle> dummies = ConcurrentHashMap.newKeySet();
    /**
     * The nametags in use, by model. Compared by identity: trackers are equal when their model's name is.
     * Written on the main thread, read wherever BetterModel shows a model to a player.
     */
    private final Map<Tracker, ModelNametag> nametags = Collections.synchronizedMap(new IdentityHashMap<>());
    /** Poses still playing towards their frame: server ticks left before the pause. Main thread. */
    private final Map<BetterModelHandle, Integer> posing = new HashMap<>();

    @Override
    public Set<String> models() {
        return BetterModel.modelKeys();
    }

    @Override
    public int bones(String model) {
        return BetterModel.model(model).map(renderer -> (int) renderer.flatten().count()).orElse(-1);
    }

    @Override
    public Optional<Set<String>> boneNames(String model) {
        return BetterModel.model(model).map(renderer -> renderer.flatten()
                .map(group -> group.name().name().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet()));
    }

    @Override
    public Optional<Set<String>> hitboxBones(String model) {
        return BetterModel.model(model).map(renderer -> renderer.flatten()
                .filter(group -> group.name().tagged(BoneTags.HITBOX) || group.name().name().equals("hitbox"))
                .map(group -> group.name().name().toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet()));
    }

    @Override
    public Optional<Map<String, Integer>> animations(String model) {
        return BetterModel.model(model).map(renderer -> {
            Map<String, Integer> lengths = new LinkedHashMap<>();
            renderer.animations().forEach((name, animation) -> lengths.put(name, Ticks.of(animation.length())));
            return lengths;
        });
    }

    private static ModelRenderer renderer(String model) {
        return BetterModel.model(model).orElseThrow(() -> new IllegalArgumentException("no model called " + model));
    }

    @Override
    public Handle attach(Entity entity, String model, boolean sightTrace) {
        var platform = BukkitAdapter.adapt(entity);
        EntityTrackerRegistry registry = BetterModel.registryOrNull(platform);
        if (registry != null) {
            // A model left over from an older definition, or an older phase, would show on top of this one.
            for (EntityTracker other : registry.trackers().toArray(EntityTracker[]::new)) {
                if (!other.name().equals(model)) {
                    registry.remove(other.name());
                }
            }
        }
        return new BetterModelHandle(model, entityTracker(entity, model, sightTrace), null, false);
    }

    @Override
    public Handle attachHidden(Entity entity, String model, boolean sightTrace) {
        EntityTracker tracker = entityTracker(entity, model, sightTrace);
        BetterModelHandle handle = new BetterModelHandle(model, tracker, null, false);
        handle.conceal();
        return handle;
    }

    private EntityTracker entityTracker(Entity entity, String model, boolean sightTrace) {
        // Our own tint replaces BetterModel's fixed 0.5 s flash, which ignores repeat hits (mob.yml reactions.tint).
        TrackerModifier modifier = TrackerModifier.builder().sightTrace(sightTrace).damageTint(false).build();
        EntityTracker tracker = renderer(model).getOrCreate(BukkitAdapter.adapt(entity), modifier, BetterModelEngine::setUp);
        setUp(tracker); // a tracker BetterModel restored from an older save
        limitAnimationRange(tracker);
        correctBoxes(tracker);
        return tracker;
    }

    /** Set inside getOrCreate, so BetterModel saves it with the tracker. */
    private static void setUp(EntityTracker tracker) {
        // A tracker saved before reactions existed keeps BetterModel's damage tint; white makes it invisible.
        tracker.damageTintValue(0xFFFFFF);
        // The base entity is scaled up to give the mob its hitbox. The model is already its full size, so
        // it must not follow the entity's scale attribute, which is BetterModel's default.
        tracker.scaler(ModelScaler.defaultScaler());
        // By default the body follows the entity's head yaw after 10 ticks and turns over 10 more, so a
        // scripted turn shows up a second late. Our mobs are turned only by the plugin: follow at once.
        // (modules/mobs/research/Scripted Mob Movement with BetterModel.md.)
        tracker.bodyRotator().setValue(data -> {
            data.setRotationDelay(0);
            data.setRotationDuration(2);
        });
    }

    @Override
    public Handle place(Location location, String model, float scale) {
        TrackerModifier modifier = TrackerModifier.builder().sightTrace(false).build();
        DummyTracker tracker = renderer(model).create(BukkitAdapter.adapt(location), modifier,
                dummy -> dummy.scaler(ModelScaler.value(scale)));
        BetterModelHandle handle = new BetterModelHandle(model, tracker, location.clone(), false);
        dummies.add(handle);
        // Show it now, not at the next sweep: a 0.5 s effect would be half over, and a model that is
        // already paused when a player first sees it shows that player its rest pose (proven in game).
        showToNearby(handle, Bukkit.getOnlinePlayers());
        return handle;
    }

    @Override
    public Handle launch(Location location, String model) {
        TrackerModifier modifier = TrackerModifier.builder().sightTrace(false).build();
        DummyTracker tracker = renderer(model).create(BukkitAdapter.adapt(location), modifier);
        BetterModelHandle handle = new BetterModelHandle(model, tracker, location.clone(), true);
        dummies.add(handle);
        List<PlatformPlayer> near = new ArrayList<>();
        for (Player player : location.getWorld().getPlayers()) {
            if (player.getLocation().distanceSquared(location) <= viewRangeSquared) {
                near.add(BukkitAdapter.adapt(player));
            }
        }
        sends.add(() -> {
            near.forEach(tracker::spawn);
            handle.shown = true;
        });
        return handle;
    }

    @Override
    public void detachAll(Entity entity) {
        EntityTrackerRegistry registry = BetterModel.registryOrNull(BukkitAdapter.adapt(entity));
        if (registry != null) {
            registry.close();
        }
    }

    @Override
    public Census census() {
        dummies.removeIf(BetterModelHandle::closed);
        int trackers = dummies.size();
        int displays = dummies.stream().mapToInt(BetterModelHandle::displays).sum();
        for (EntityTrackerRegistry registry : EntityTrackerRegistry.registries()) {
            for (EntityTracker tracker : registry.trackers()) {
                trackers++;
                displays += tracker.bones().size();
            }
        }
        return new Census(trackers, displays);
    }

    @Override
    public void tick() {
        posing.entrySet().removeIf(entry -> {
            if (entry.getKey().closed()) {
                return true;
            }
            int left = entry.getValue() - 1;
            if (left <= 0) {
                entry.getKey().pause();
                return true;
            }
            entry.setValue(left);
            return false;
        });
    }

    @Override
    public void updateViewers() {
        var players = Bukkit.getOnlinePlayers();
        for (BetterModelHandle handle : dummies) {
            if (!handle.closed() && handle.shown) {
                showToNearby(handle, players);
            }
        }
    }

    private void showToNearby(BetterModelHandle handle, Collection<? extends Player> players) {
        DummyTracker tracker = (DummyTracker) handle.tracker;
        Location at = handle.location;
        for (Player player : players) {
            Location eye = player.getLocation();
            boolean near = eye.getWorld().equals(at.getWorld()) && eye.distanceSquared(at) <= viewRangeSquared;
            boolean shown = tracker.isSpawned(player.getUniqueId());
            PlatformPlayer viewer = BukkitAdapter.adapt(player);
            if (near && !shown) {
                handle.send(() -> tracker.spawn(viewer));
            } else if (!near && shown) {
                handle.send(() -> tracker.remove(viewer));
            }
        }
    }

    @Override
    public void send(Runnable send) {
        sends.add(send);
    }

    @Override
    public void flush() {
        sends.flush();
    }

    @Override
    public void shutdown() {
        sends.shutdown();
    }

    private static AnimationIterator.Type type(LoopMode mode) {
        return switch (mode) {
            case ONCE -> AnimationIterator.Type.PLAY_ONCE;
            case LOOP -> AnimationIterator.Type.LOOP;
            case HOLD -> AnimationIterator.Type.HOLD_ON_LAST;
        };
    }

    private final class BetterModelHandle implements Handle {
        private final String model;
        private final Tracker tracker;
        private final TrackerQueue changes;
        /** Where a model without an entity stands; null for models on an entity. */
        private volatile Location location;
        /** Set on the main thread, read by BetterModel's tracker thread. NaN until {@link #face} is first called. */
        private volatile float yaw = Float.NaN;
        /** Bones looked up by name; tracker.bone() scans every bone. Main thread. */
        private final Map<String, Optional<RenderedBone>> bones = new HashMap<>();
        /** The first nametag bone of the model, looked up once; null if it has none. Main thread. */
        private ModelNametag nametag;
        private boolean nametagChecked;
        /** Started by {@link #attachHidden} and not shown yet. Main thread. */
        private boolean concealed;
        /** Main thread. */
        private Set<String> hidden = Set.of();

        /**
         * Whether its viewers are told everything by {@link #sends}: showing, moving and closing must then all go
         * that way, or a model could be shown after it was closed.
         */
        private final boolean queued;
        /** Whether its first viewers have it. Until then {@link #updateViewers} would show it to them twice. */
        private volatile boolean shown;
        /** Closed, though a queued handle's viewers may not have been told yet. */
        private boolean closing;

        BetterModelHandle(String model, Tracker tracker, Location location, boolean queued) {
            this.queued = queued;
            this.shown = !queued;
            this.model = model;
            this.tracker = tracker;
            this.changes = new TrackerQueue(tracker::isScheduled, tracker::task);
            this.location = location;
        }

        @Override
        public String model() {
            return model;
        }

        @Override
        public void play(String animation, LoopMode mode) {
            play(animation, mode, 1);
        }

        @Override
        public void play(String animation, LoopMode mode, double speed) {
            AnimationModifier modifier = AnimationModifier.builder().type(type(mode)).speed((float) speed).build();
            changes.run(() -> {
                tracker.pause(false);
                tracker.animate(animation, modifier);
            });
        }

        @Override
        public void playOver(String animation) {
            AnimationModifier modifier =
                    AnimationModifier.builder().type(AnimationIterator.Type.PLAY_ONCE).override(true).build();
            changes.run(() -> {
                tracker.pause(false);
                tracker.animate(animation, modifier);
            });
        }

        @Override
        public void tint(int rgb) {
            tracker.update(TrackerUpdateAction.tint(rgb));
        }

        private void pause() {
            changes.run(() -> tracker.pause(true));
        }

        @Override
        public void face(float yaw) {
            if (location != null) {
                return;
            }
            boolean first = Float.isNaN(this.yaw);
            this.yaw = yaw;
            if (first) {
                // By default the model follows the base entity's body and head, which vanilla AI turns on its
                // own and a teleport turns only partly, so the model drifted away from where the plugin aims
                // its attacks. One yaw now drives the model, the hit shapes and the effects.
                tracker.rotation(() -> new ModelRotation(0, this.yaw));
            }
        }

        @Override
        public void stop(String animation) {
            changes.run(() -> tracker.stopAnimation(animation));
        }

        private void stopAll() {
            for (String name : tracker.renderer().animations().keySet()) {
                tracker.stopAnimation(name);
            }
        }

        @Override
        public void pose(String animation, int tick) {
            AnimationModifier modifier = AnimationModifier.builder().type(AnimationIterator.Type.HOLD_ON_LAST).build();
            changes.run(() -> {
                tracker.pause(false);
                stopAll();
                tracker.animate(animation, modifier);
            });
            // BetterModel has no seek (research, section 7), so let it play and pause after `tick` server
            // ticks. Its own 50 ms clock isn't the server's, so the frame can be one tick off. Counting on
            // its thread with task() doesn't work: queued tasks all run in the same tick (proven in game).
            if (tick == 0) {
                pause();
            } else {
                posing.put(this, tick);
            }
        }

        @Override
        public void release() {
            posing.remove(this);
            changes.run(() -> {
                tracker.pause(false);
                stopAll();
            });
        }

        @Override
        public boolean nametag(Component text) {
            if (!nametagChecked) {
                nametagChecked = true;
                for (RenderedBone bone : tracker.bones()) {
                    ModelNametag tag = bone.getNametag();
                    if (tag != null) {
                        // Every viewer of the model sees it, not only players 5 blocks away looking at it.
                        tag.alwaysVisible(true);
                        nametag = tag;
                        if (nametags.put(tracker, tag) == null) {
                            tracker.handleCloseEvent((closed, reason) -> nametags.remove(closed));
                        }
                        break;
                    }
                }
            }
            if (nametag == null) {
                return false;
            }
            nametag.component(text.equals(Component.empty()) ? NO_TEXT : text);
            return true;
        }

        @Override
        public void show() {
            concealed = false;
            toggleBones();
        }

        private void conceal() {
            concealed = true;
            toggleBones();
        }

        private void toggleBones() {
            Predicate<RenderedBone> off = bone -> concealed || under(bone, hidden);
            tracker.update(TrackerUpdateAction.togglePart(true), off.negate());
            tracker.update(TrackerUpdateAction.togglePart(false), off);
        }

        @Override
        public void hidden(Set<String> bones) {
            hidden = Set.copyOf(bones);
            toggleBones();
        }

        @Override
        public boolean hides(String bone) {
            return !hidden.isEmpty() && rendered(bone).map(found -> under(found, hidden)).orElse(false);
        }

        @Override
        public void refreshItems() {
            tracker.update(TrackerUpdateAction.itemMapping());
            toggleBones(); // a bone given a new item shows itself again
        }

        @Override
        public void removeHitboxes(Set<String> gone) {
            for (RenderedBone bone : tracker.bones()) {
                HitBox box = bone.getHitBox();
                if (box != null && under(bone, gone) && Bukkit.getEntity(box.uuid()) != null) {
                    box.removeHitBox();
                }
            }
        }

        @Override
        public Map<String, BoundingBox> hitboxes() {
            Map<String, BoundingBox> boxes = new LinkedHashMap<>();
            for (RenderedBone bone : tracker.bones()) {
                HitBox box = bone.getHitBox();
                Entity entity = box == null ? null : Bukkit.getEntity(box.uuid());
                if (entity != null) {
                    boxes.put(boneName(bone), entity.getBoundingBox());
                }
            }
            return boxes;
        }

        private Optional<RenderedBone> rendered(String name) {
            return bones.computeIfAbsent(name.toLowerCase(Locale.ROOT), n -> Optional.ofNullable(tracker.bone(n)));
        }

        private void send(Runnable change) {
            if (queued) {
                sends.add(change);
            } else {
                change.run();
            }
        }

        @Override
        public void moveTo(Location location) {
            if (tracker instanceof DummyTracker dummy) {
                this.location = location.clone();
                var to = BukkitAdapter.adapt(this.location);
                sends.add(() -> {
                    if (!dummy.isClosed()) {
                        dummy.location(to);
                    }
                });
            }
        }

        @Override
        public void close() {
            if (tracker instanceof EntityTracker entityTracker) {
                // remove() also clears the saved copy on the entity, so a restart can't bring it back.
                EntityTrackerRegistry registry = entityTracker.registry();
                if (registry != null) {
                    registry.remove(model);
                    return;
                }
            }
            closing = true;
            dummies.remove(this);
            send(tracker::close);
        }

        @Override
        public boolean closed() {
            return closing || tracker.isClosed();
        }

        @Override
        public int displays() {
            return tracker.bones().size();
        }

        @Override
        public Location bone(String name, String animation, double tick, Location base) {
            double[] baked = animation == null ? null : paths.offset(model, animation, name, tick);
            if (baked != null) {
                return BonePaths.place(base, baked);
            }
            // No baked path: tracker.location() plus worldPosition(), which is relative to it and already
            // turned and scaled.
            RenderedBone bone = rendered(name).orElse(null);
            if (bone == null) {
                return null;
            }
            var offset = bone.worldPosition();
            var origin = tracker.location();
            return new Location(base.getWorld(), origin.x() + offset.x(), origin.y() + offset.y(), origin.z() + offset.z());
        }
    }
}
