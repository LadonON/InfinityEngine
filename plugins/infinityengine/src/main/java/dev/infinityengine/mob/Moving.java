package dev.infinityengine.mob;

import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

/** What one mob's movement and behaviours remember between ticks. Main thread only; a restart forgets it. */
final class Moving {
    /** Follows Paper's pathfinder round something in the way until this tick. */
    long detourUntil;
    /** The last way round led out of its arena: none is tried again before this tick. */
    long detourAgainAt;
    /** Where it last stood in its arena. */
    Location stood;
    Hop hop;
    /** The height a flying mob is making for, worked out every few ticks; NaN before the first time. */
    double altitude = Double.NaN;
    /** A flying mob blocked by a wall climbs until this tick to get over it. */
    long climbUntil;
    /** 1 or -1: which way it circles. */
    int side = 1;
    long switchSideAt;
    /** The way it backs off or runs, kept a few ticks because finding an open one costs block checks. */
    float escape = Float.NaN;
    long escapeUntil;
    int cornered;

    /** Who its summoner is fighting, if it was summoned to share the target; null otherwise. */
    LivingEntity orders;
    long pickedAt = Long.MIN_VALUE / 2;
    UUID attacker;
    long attackedAt = Long.MIN_VALUE / 2;

    long retreatUntil;
    long retreatReadyAt;
    long returnReadyAt;
    long healAt;

    /** Where it is wandering or patrolling to; null while it stands. */
    Location leg;
    long legUntil;
    long pauseUntil;
    int point;
    int pointStep = 1;

    /** A jump in progress, {@code distance} blocks along {@code heading} and up {@code rise}. */
    static final class Hop {
        final double y;
        final double distance;
        final double rise;
        final float heading;
        final long start;
        final int ticks;
        double travelled;

        Hop(double y, double distance, double rise, float heading, long start, int ticks) {
            this.y = y;
            this.distance = distance;
            this.rise = rise;
            this.heading = heading;
            this.start = start;
            this.ticks = ticks;
        }

        /** Height above take-off at {@code p} of the way: over the ledge by a quarter block at the middle. */
        double height(double p) {
            return rise * p + 4 * (rise / 2 + 0.25) * p * (1 - p);
        }

        /** Blocks forward at {@code p} of the way: it goes up before it goes in, so it doesn't cut the corner. */
        double forward(double p) {
            return distance * Math.max(0, Math.min(1, (p - 0.3) / 0.6));
        }
    }
}
