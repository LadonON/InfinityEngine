package dev.infinityengine.fx;

import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.timeline.SoundCue;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.SoundCategory;

/**
 * Plays timeline sounds for mobs and effects. Each play is one packet to every player within 16 blocks
 * (16 x volume above 1), so a cap per server tick bounds the cost (Doc.md 6). Main thread only.
 */
public final class SoundPlayer {

    /** Sends one sound to the players who should hear it. */
    @FunctionalInterface
    public interface Emitter {
        void emit(SoundCue cue, Location at);
    }

    static final Emitter BUKKIT = (cue, at) ->
            at.getWorld().playSound(at, cue.sound(), SoundCategory.HOSTILE, cue.volume(), cue.pitch());

    /**
     * One sound that played, for /ie sounds. {@code at} is the tick of its animation or effect, and
     * {@code dx, dy, dz} how far from the mob's feet (or the effect) it played, in blocks.
     */
    public record Played(long tick, String source, String sound, int at, String bone, boolean atBone, double dx,
            double dy, double dz) {
    }

    private static final int KEEP = 50;

    private final int perTick;
    private final Emitter emitter;
    private final Deque<Played> log = new ArrayDeque<>();
    private long tick = Long.MIN_VALUE;
    private int playedThisTick;
    private long played;
    private long capped;

    /** @param perTick sounds allowed in one server tick, or 0 for no cap */
    public SoundPlayer(int perTick, Emitter emitter) {
        this.perTick = perTick;
        this.emitter = emitter;
    }

    /** Plays through the Bukkit call, which sends from the main thread. */
    public SoundPlayer(int perTick) {
        this(perTick, BUKKIT);
    }

    /**
     * Plays {@code cue} at the bone it names, or at {@code at} when it names none or the model lacks it.
     *
     * @param model the model the bone belongs to, or null
     * @param animation what the model is playing, to find the bone in it
     * @param source who played it, for the log: a mob id and its animation, or an effect
     * @param animationTick ticks into the animation or effect, for the log
     * @return false if the cap for this tick had already been reached
     */
    public boolean play(SoundCue cue, Location at, ModelEngine.Handle model, String animation, long now, String source,
            int animationTick) {
        if (now != tick) {
            tick = now;
            playedThisTick = 0;
        }
        if (perTick > 0 && playedThisTick >= perTick) {
            capped++;
            return false;
        }
        Location bone = cue.bone() != null && model != null ? model.bone(cue.bone(), animation, animationTick, at) : null;
        boolean atBone = bone != null;
        Location where = atBone ? bone : at;
        emitter.emit(cue, where);
        playedThisTick++;
        played++;
        if (log.size() == KEEP) {
            log.removeFirst();
        }
        log.addLast(new Played(now, source, cue.sound(), animationTick, cue.bone(), atBone,
                where.getX() - at.getX(), where.getY() - at.getY(), where.getZ() - at.getZ()));
        return true;
    }

    /** Sounds played since the plugin started. */
    public long played() {
        return played;
    }

    /** Sounds skipped by the per-tick cap since the plugin started. */
    public long capped() {
        return capped;
    }

    public List<Played> log() {
        return List.copyOf(log);
    }

    public void clear() {
        log.clear();
    }
}
