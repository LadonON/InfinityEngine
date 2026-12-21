package dev.infinityengine.timeline;

import java.util.List;

/**
 * Runs a {@link Sequence} one server tick at a time. It knows nothing of Bukkit: the world reaches it
 * through {@link Actions}, which makes the timing testable without a server (Doc.md 5.1).
 */
public final class Playback {

    /** What a playback asks of the world. Called on the main thread only. */
    public interface Actions {
        void cue(Cue cue);

        /** Moves the mob {@code blocks} along its facing; returns how far it actually got. */
        double move(double blocks);

        /** Takes the mob to {@code height} above where it took off; {@code last} when the leap is over. */
        default void lift(double height, boolean last) {
        }

        /** From now on the mob keeps its current facing. */
        void lockFacing();

        /** The mob was stopped: end the effects that ride with it (VFX_CUES.md, dash). */
        void endFollowEffects();

        /** Damage window {@code index} of the sequence is open this tick. */
        void strike(int index, DamageWindow window);
    }

    /** Below this a shortfall is rounding, not a wall. */
    private static final double BLOCKED = 1.0e-3;

    private final Sequence sequence;
    private final Timeline.Cursor cursor;
    private int tick;
    private boolean stopped;

    public Playback(Sequence sequence) {
        this.sequence = sequence;
        this.cursor = sequence.timeline().cursor();
    }

    public Sequence sequence() {
        return sequence;
    }

    /** Ticks played so far. */
    public int tick() {
        return tick;
    }

    public boolean done() {
        return tick >= sequence.lengthTicks();
    }

    /** True once motion has been stopped by something in the way. */
    public boolean blocked() {
        return stopped;
    }

    /** Plays tick 0 of the sequence: cues at 0 s fire as the animation starts. */
    public void start(Actions actions) {
        step(actions);
    }

    /** Advances one server tick. */
    public void tick(Actions actions) {
        if (done()) {
            return;
        }
        tick++;
        step(actions);
    }

    /** Whether the mob is off the ground at some point of this tick. */
    public boolean rising() {
        MotionCurve rise = sequence.rise();
        return rise != null && tick > 0 && tick <= rise.endTick() && (rise.atTick(tick) != 0 || rise.atTick(tick - 1) != 0);
    }

    private void step(Actions actions) {
        if (tick == sequence.lockFacingTick()) {
            actions.lockFacing();
        }
        MotionCurve motion = sequence.motion();
        if (motion != null && !stopped && tick > 0) {
            double want = motion.atTick(tick) - motion.atTick(tick - 1);
            if (want > 0) {
                double got = actions.move(want);
                if (got < want - BLOCKED && sequence.onBlocked() == Sequence.OnBlocked.STOP) {
                    stopped = true;
                    actions.endFollowEffects();
                }
            }
        }
        if (rising()) {
            actions.lift(sequence.rise().atTick(tick), tick >= sequence.rise().endTick());
        }
        cursor.advanceTo(tick, actions::cue);
        List<DamageWindow> damage = sequence.damage();
        for (int i = 0; i < damage.size(); i++) {
            if (damage.get(i).open(tick)) {
                actions.strike(i, damage.get(i));
            }
        }
    }
}
