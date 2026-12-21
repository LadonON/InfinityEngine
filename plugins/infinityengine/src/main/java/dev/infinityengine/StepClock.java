package dev.infinityengine;

import java.util.function.LongSupplier;

/**
 * How many 50 ms steps the plugin should run on this server tick.
 *
 * <p>BetterModel plays animations on its own threads, a step every 50 ms of wall-clock time, whatever
 * the server's tick rate. Hit windows, effect cues and motion have to keep to the same clock, or at
 * 10 TPS a blow lands twice as late as the animation shows it (measured: a slam due at 2.68 s hit at
 * 5.29 s). So the plugin counts wall-clock steps and catches up the ones a slow tick missed.
 *
 * <p>At a healthy 20 TPS a server tick sometimes starts a little early or late. Running one step on
 * each of those ticks, and catching up only from two steps behind, keeps movement even instead of
 * alternating zero and two steps.
 */
final class StepClock {

    static final long STEP_NANOS = 50_000_000L;

    /** The most steps one server tick may run; after a longer stall the rest follow on later ticks. */
    static final int MAX_CATCH_UP = 100;

    private final LongSupplier nanos;
    private long origin = Long.MIN_VALUE;
    private long done;

    StepClock(LongSupplier nanos) {
        this.nanos = nanos;
    }

    /** Steps to run now; call once per server tick. */
    int steps() {
        long now = nanos.getAsLong();
        if (origin == Long.MIN_VALUE) {
            origin = now - STEP_NANOS;
        }
        long due = (now - origin) / STEP_NANOS;
        long behind = due - done;
        int steps;
        if (behind >= 2) {
            steps = (int) Math.min(behind, MAX_CATCH_UP);
        } else if (behind >= 0) {
            steps = 1;
        } else {
            steps = 0; // the server is running fast: wait for the animations
        }
        done += steps;
        return steps;
    }
}
