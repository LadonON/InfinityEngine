package dev.infinityengine.attack;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** The last hits mobs dealt, newest last, for /ie hits. Main thread only. */
public final class CombatLog {
    private static final int KEEP = 50;

    /**
     * One hit: {@code window} is the damage entry's index in the attack's damage list, {@code damage} the
     * amount in mob.yml, and the health either side what the target really lost after armour and difficulty.
     */
    public record Hit(long tick, String mob, String attack, int window, String target, double damage, double healthBefore,
            double healthAfter) {
    }

    private final Deque<Hit> hits = new ArrayDeque<>();

    void add(Hit hit) {
        if (hits.size() == KEEP) {
            hits.removeFirst();
        }
        hits.addLast(hit);
    }

    public List<Hit> all() {
        return List.copyOf(hits);
    }

    public void clear() {
        hits.clear();
    }
}
