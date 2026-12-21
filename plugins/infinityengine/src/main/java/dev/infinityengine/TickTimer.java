package dev.infinityengine;

import java.util.Arrays;

/** Time spent in Infinity Engine's tick task over the last 100 ticks, for /ie stats. */
public final class TickTimer {
    private final long[] samples = new long[100];
    private int next;
    private int filled;

    void record(long nanos) {
        samples[next] = nanos;
        next = (next + 1) % samples.length;
        filled = Math.min(filled + 1, samples.length);
    }

    public double averageMicros() {
        long sum = 0;
        for (int i = 0; i < filled; i++) {
            sum += samples[i];
        }
        return filled == 0 ? 0 : sum / 1000.0 / filled;
    }

    /**
     * The given percentile of the recorded ticks. A single GC pause that lands inside the task can add
     * 40 ms to one tick and 0.4 ms to the average, so budgets are read from these (milestone 6).
     */
    public double percentileMicros(int percent) {
        if (filled == 0) {
            return 0;
        }
        long[] sorted = Arrays.copyOf(samples, filled);
        Arrays.sort(sorted);
        return sorted[Math.min(filled - 1, filled * percent / 100)] / 1000.0;
    }

    public double maxMicros() {
        long max = 0;
        for (int i = 0; i < filled; i++) {
            max = Math.max(max, samples[i]);
        }
        return max / 1000.0;
    }
}
