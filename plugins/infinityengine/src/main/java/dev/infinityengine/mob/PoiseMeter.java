package dev.infinityengine.mob;

import java.util.ArrayDeque;

/** Damage a mob took within a sliding window of ticks: poise breaks when the sum reaches its threshold. */
final class PoiseMeter {
    private record Hit(long tick, double damage) {
    }

    private final ArrayDeque<Hit> hits = new ArrayDeque<>();
    private double total;

    /** Adds a hit at {@code now} and returns the damage taken in the last {@code window} ticks, this hit included. */
    double add(long now, double damage, int window) {
        hits.addLast(new Hit(now, damage));
        total += damage;
        while (!hits.isEmpty() && hits.peekFirst().tick() <= now - window) {
            total -= hits.removeFirst().damage();
        }
        return total;
    }

    void clear() {
        hits.clear();
        total = 0;
    }
}
