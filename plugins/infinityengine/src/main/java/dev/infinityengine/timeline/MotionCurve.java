package dev.infinityengine.timeline;

import java.util.Arrays;

/**
 * Distance travelled along the mob's facing against time, from points written in mob.yml as
 * [seconds, blocks]. Straight lines between points; 0 before the first, the last distance after it.
 */
public final class MotionCurve {
    private final double[] seconds;
    private final double[] blocks;

    public MotionCurve(double[] seconds, double[] blocks) {
        if (seconds.length != blocks.length || seconds.length == 0) {
            throw new IllegalArgumentException("a motion curve needs at least one [seconds, blocks] point");
        }
        for (int i = 1; i < seconds.length; i++) {
            if (seconds[i] <= seconds[i - 1]) {
                throw new IllegalArgumentException("motion times must rise; " + seconds[i] + " follows " + seconds[i - 1]);
            }
        }
        this.seconds = seconds.clone();
        this.blocks = blocks.clone();
    }

    public double at(double time) {
        if (time < seconds[0]) {
            return 0;
        }
        int i = Arrays.binarySearch(seconds, time);
        if (i >= 0) {
            return blocks[i];
        }
        int after = -i - 1;
        if (after >= seconds.length) {
            return blocks[blocks.length - 1];
        }
        int before = after - 1;
        double f = (time - seconds[before]) / (seconds[after] - seconds[before]);
        return blocks[before] + f * (blocks[after] - blocks[before]);
    }

    /** Distance reached by the end of server tick {@code tick}. */
    public double atTick(int tick) {
        return at(tick / 20.0);
    }

    /** The tick its last point falls on. */
    int endTick() {
        return (int) Math.ceil(endSeconds() * 20 - 1e-9);
    }

    public double highest() {
        return Arrays.stream(blocks).max().getAsDouble();
    }

    /** Its lowest value, at most 0. */
    public double lowest() {
        return Math.min(0, Arrays.stream(blocks).min().getAsDouble());
    }

    public double endSeconds() {
        return seconds[seconds.length - 1];
    }
}
