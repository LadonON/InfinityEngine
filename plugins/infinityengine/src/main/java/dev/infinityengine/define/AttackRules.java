package dev.infinityengine.define;

import java.util.Set;

/**
 * When the AI may choose an attack: the target is between {@code minRange} and {@code maxRange} blocks
 * away, the attack's own cooldown is over, and the mob is in one of {@code phases} (1 is the first).
 */
public record AttackRules(double minRange, double maxRange, int cooldownTicks, Set<Integer> phases, double weight) {

    public AttackRules {
        phases = Set.copyOf(phases);
    }

    public boolean fits(double distance, int phase) {
        return distance >= minRange && distance <= maxRange && phases.contains(phase);
    }
}
