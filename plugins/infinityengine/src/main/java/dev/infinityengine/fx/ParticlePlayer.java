package dev.infinityengine.fx;

import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.timeline.ParticleCue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import org.bukkit.Location;

/**
 * Plays timeline particles: a burst on one tick, or a trail that follows a bone for a while. Each spawn is
 * one packet to every player in range, so each mob gets a budget of particles a second (Doc.md 6). Main
 * thread only.
 */
public final class ParticlePlayer {

    /** Sends one spawn to the players who should see it. */
    @FunctionalInterface
    public interface Emitter {
        void emit(ParticleCue cue, Location at);
    }

    /**
     * Where the particles go, asked again each tick: the mob's feet facing its way (null once it is gone),
     * its model, the animation and how far into it the model is.
     */
    public record Source(String mob, Supplier<Location> feet, ModelEngine.Handle model, String animation,
            IntSupplier animationTick) {
    }

    /** Trail points between two ticks; with the baked paths' 4 samples a tick it follows the swing's curve. */
    static final int POINTS_PER_TICK = 4;
    private static final int TICKS_PER_SECOND = 20;

    private final int perMobPerSecond;
    private final Emitter emitter;
    private final List<Trail> trails = new ArrayList<>();
    private final Map<String, long[]> budgets = new HashMap<>();
    private long spawned;
    private long capped;

    private static final class Trail {
        final ParticleCue cue;
        final Object owner;
        final Source source;
        final long ends;
        double lastTick;

        Trail(ParticleCue cue, Object owner, Source source, long ends, double lastTick) {
            this.cue = cue;
            this.owner = owner;
            this.source = source;
            this.ends = ends;
            this.lastTick = lastTick;
        }
    }

    /** @param perMobPerSecond particles one mob may spawn in a second (each spawn counts its count), or 0 for no cap */
    public ParticlePlayer(int perMobPerSecond, Emitter emitter) {
        this.perMobPerSecond = perMobPerSecond;
        this.emitter = emitter;
    }

    /** Starts {@code cue} now: a burst, or a trail that {@link #tick} carries on. {@code owner} is what {@link #stop} ends. */
    public void start(ParticleCue cue, Object owner, Source source, long now) {
        int tick = source.animationTick().getAsInt();
        emitAt(cue, source, tick, now);
        if (cue.trailTicks() > 0) {
            trails.add(new Trail(cue, owner, source, now + cue.trailTicks(), tick));
        }
    }

    /** Carries every trail on by one tick, filling in the bone's path since the last one. */
    public void tick(long now) {
        trails.removeIf(trail -> {
            if (now > trail.ends) {
                return true;
            }
            int tick = trail.source.animationTick().getAsInt();
            double from = trail.lastTick;
            if (tick <= from) {
                return false;
            }
            for (int i = 1; i <= POINTS_PER_TICK; i++) {
                if (!emitAt(trail.cue, trail.source, from + (tick - from) * i / POINTS_PER_TICK, now)) {
                    return true;
                }
            }
            trail.lastTick = tick;
            return false;
        });
        if (now % TICKS_PER_SECOND == 0) {
            budgets.clear();
        }
    }

    /** Ends the trails {@code owner} started. */
    public void stop(Object owner) {
        trails.removeIf(t -> t.owner == owner);
    }

    /** @return false once the mob is gone, so a trail ends with it */
    private boolean emitAt(ParticleCue cue, Source source, double animationTick, long now) {
        Location feet = source.feet().get();
        if (feet == null) {
            return false;
        }
        burst(cue, source.mob(), where(cue, source, feet, animationTick));
        return true;
    }

    /** One spawn of {@code cue} at {@code at}, counted against {@code mob}'s budget. */
    public void burst(ParticleCue cue, String mob, Location at) {
        long[] budget = budgets.computeIfAbsent(mob, m -> new long[1]);
        int count = cue.count();
        if (perMobPerSecond > 0 && budget[0] + count > perMobPerSecond) {
            capped += count;
            return;
        }
        emitter.emit(cue, at);
        budget[0] += count;
        spawned += count;
    }

    private static Location where(ParticleCue cue, Source source, Location feet, double animationTick) {
        if (cue.bone() != null && source.model() != null) {
            Location bone = source.model().bone(cue.bone(), source.animation(), animationTick, feet);
            if (bone != null) {
                return bone;
            }
        }
        double[] d = cue.offset().rotate(feet.getYaw());
        return new Location(feet.getWorld(), feet.getX() + d[0], feet.getY() + d[1], feet.getZ() + d[2]);
    }

    /** Particles spawned since the plugin started (each spawn counts its count). */
    public long spawned() {
        return spawned;
    }

    /** Particles the per-mob budget held back since the plugin started. */
    public long capped() {
        return capped;
    }

    /** Trails running now. */
    public int trails() {
        return trails.size();
    }
}
