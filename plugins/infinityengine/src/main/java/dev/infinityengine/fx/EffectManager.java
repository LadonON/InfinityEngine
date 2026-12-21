package dev.infinityengine.fx;

import dev.infinityengine.define.Anchor;
import dev.infinityengine.define.EffectDefinition;
import dev.infinityengine.define.LoopMode;
import dev.infinityengine.engine.ModelEngine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Short-lived effect models. Each one is removed on the server tick its life ends, never by a
 * BetterModel callback (Doc.md 2.3). A follow effect is moved to its anchor every tick.
 *
 * <p>Each mob has a live display cap (Doc.md 6): its own models plus its effects. An effect that would go
 * over it makes room by ending that mob's smaller effects; if only bigger ones are left, the new effect is
 * the one skipped. The mob's own models are never cut. Main thread only.
 */
public final class EffectManager {

    /** One effect on screen. {@code owner} is whatever started it, so it can be ended with its owner. */
    public static final class Live {
        private final EffectDefinition definition;
        private final World world;
        private final ModelEngine.Handle model;
        private final Object owner;
        /** The mob whose display cap this counts against, or null for one started by command. */
        private final Object mob;
        private final int displays;
        private final Supplier<Location> follow;
        private long endTick;
        private final long started;
        /** Where it is now: where it started, or where it last followed to. */
        private Location at;

        private Live(EffectDefinition definition, World world, ModelEngine.Handle model, Object owner, Object mob,
                int displays, Supplier<Location> follow, long endTick, long started, Location at) {
            this.definition = definition;
            this.world = world;
            this.model = model;
            this.owner = owner;
            this.mob = mob;
            this.displays = displays;
            this.follow = follow;
            this.endTick = endTick;
            this.started = started;
            this.at = at;
        }

        public EffectDefinition definition() {
            return definition;
        }

        public ModelEngine.Handle model() {
            return model;
        }

        /** Server tick it ends on; {@link Long#MAX_VALUE} while frozen for a pose. */
        public long endTick() {
            return endTick;
        }

        public boolean frozen() {
            return endTick == Long.MAX_VALUE;
        }
    }

    private final ModelEngine engine;
    private final int perWorldLimit;
    private final int displaysPerMob;
    private final SoundPlayer sounds;
    private final ParticlePlayer particles;
    private final List<Live> live = new ArrayList<>();
    private final Map<String, Integer> sizes = new HashMap<>();
    private long capped;

    /** @param displaysPerMob live display cap per mob, or 0 for none */
    public EffectManager(ModelEngine engine, int perWorldLimit, int displaysPerMob, SoundPlayer sounds,
            ParticlePlayer particles) {
        this.engine = engine;
        this.perWorldLimit = perWorldLimit;
        this.displaysPerMob = displaysPerMob;
        this.sounds = sounds;
        this.particles = particles;
    }

    /** With particles that go nowhere. */
    public EffectManager(ModelEngine engine, int perWorldLimit, int displaysPerMob, SoundPlayer sounds) {
        this(engine, perWorldLimit, displaysPerMob, sounds, new ParticlePlayer(0, (cue, at) -> { }));
    }

    /** With no cap on sounds, and particles that go nowhere. */
    public EffectManager(ModelEngine engine, int perWorldLimit, int displaysPerMob) {
        this(engine, perWorldLimit, displaysPerMob, new SoundPlayer(0));
    }

    /** The engine effects are drawn with; projectiles use it for their models. */
    public ModelEngine engine() {
        return engine;
    }

    /** Plays the sounds of mobs, their attacks and their effects. */
    public SoundPlayer sounds() {
        return sounds;
    }

    public ParticlePlayer particles() {
        return particles;
    }

    /**
     * Starts an effect at {@code at}, facing {@code at}'s yaw.
     *
     * @param follow where the effect should be each tick, or null to leave it where it started
     * @param freezeAfter ticks after which the effect freezes and stays until its owner ends it, or -1 to
     *        play out normally
     * @param mob the mob it belongs to, for the display cap, or null for none
     * @param mobDisplays displays the mob's own models show now
     * @throws IllegalStateException if a cap leaves no room for it; nothing is started then
     */
    public Live spawn(EffectDefinition effect, Location at, long now, Object owner, Supplier<Location> follow,
            int freezeAfter, Object mob, int mobDisplays) {
        long inWorld = live.stream().filter(l -> l.world.equals(at.getWorld())).count();
        if (inWorld >= perWorldLimit) {
            throw new IllegalStateException("world " + at.getWorld().getName() + " already has " + perWorldLimit
                    + " effects (limits.effects-per-world)");
        }
        int size = sizes.computeIfAbsent(effect.model(), m -> Math.max(0, engine.bones(m)));
        if (mob != null && displaysPerMob > 0) {
            makeRoom(mob, mobDisplays, size);
        }
        ModelEngine.Handle model = engine.place(at, effect.model(), 1f);
        long end;
        if (freezeAfter >= 0) {
            model.pose(effect.animation(), freezeAfter);
            end = Long.MAX_VALUE;
        } else {
            model.play(effect.animation(), LoopMode.ONCE);
            end = now + effect.lifeTicks();
        }
        Live l = new Live(effect, at.getWorld(), model, owner, mob, size,
                effect.anchor() == Anchor.FOLLOW ? follow : null, end, now, at.clone());
        live.add(l);
        sound(l, now); // sounds at 0 s start with it
        return l;
    }

    /** Ends the mob's smallest effects until {@code size} more fits, or throws if that would take a bigger one. */
    private void makeRoom(Object mob, int mobDisplays, int size) {
        List<Live> mine = live.stream().filter(l -> l.mob == mob).sorted(Comparator.comparingInt(l -> l.displays)).toList();
        int total = mobDisplays + size + mine.stream().mapToInt(l -> l.displays).sum();
        List<Live> drop = new ArrayList<>();
        for (Live l : mine) {
            if (total <= displaysPerMob || l.displays >= size) {
                break;
            }
            drop.add(l);
            total -= l.displays;
        }
        if (total > displaysPerMob) {
            capped++;
            throw new IllegalStateException("no room for its " + size + " displays: the mob would show " + total
                    + " even without its smaller effects, over " + displaysPerMob + " (limits.displays-per-mob)");
        }
        capped += drop.size();
        for (Live l : drop) {
            l.model.close();
            live.remove(l);
        }
    }

    /** Effects skipped or cut short by the display cap since the plugin started. */
    public long capped() {
        return capped;
    }

    public void tick(long now) {
        live.removeIf(l -> {
            if (now >= l.endTick) {
                l.model.close();
                return true;
            }
            if (l.follow != null) { // a frozen effect still follows: its mob may not have reached the frame yet
                Location to = l.follow.get();
                if (to != null) {
                    l.model.moveTo(to);
                    l.at = to;
                }
            }
            if (now > l.started) {
                sound(l, now);
            }
            return false;
        });
        particles.tick(now);
    }

    /** The effect's sounds due this tick. A frozen effect (a pose) is silent. */
    private void sound(Live l, long now) {
        if (l.definition.sounds().isEmpty() || l.frozen()) {
            return;
        }
        int elapsed = (int) (now - l.started);
        for (var cue : l.definition.sounds()) {
            if (cue.due(elapsed)) {
                sounds.play(cue, l.at, l.model, l.definition.animation(), now, l.definition.id(), elapsed);
            }
        }
    }

    /** Ends the effects {@code owner} started: only those that follow it, or all of them. */
    public int end(Object owner, boolean followOnly) {
        particles.stop(owner); // trails follow their mob, so they end with its follow effects
        int ended = 0;
        for (Iterator<Live> it = live.iterator(); it.hasNext(); ) {
            Live l = it.next();
            if (l.owner == owner && (!followOnly || l.definition.anchor() == Anchor.FOLLOW)) {
                l.model.close();
                it.remove();
                ended++;
            }
        }
        return ended;
    }

    public int count() {
        return live.size();
    }

    public List<Live> live() {
        return List.copyOf(live);
    }

    public int removeAll() {
        int n = live.size();
        live.forEach(l -> l.model.close());
        live.clear();
        return n;
    }
}
