package dev.infinityengine.mob;

import dev.infinityengine.define.Phase;

/**
 * What a hit does to a mob with phases. A hit that would carry it past its next phase threshold stops
 * at the threshold and starts the phase change, so one huge hit can neither skip a phase nor start two.
 * Pure logic.
 */
public final class HealthRules {
    private HealthRules() {
    }

    public enum Kind {
        /** Let the hit through unchanged. */
        HURT,
        /** Health becomes {@link Outcome#health()} and the next phase starts. */
        PHASE,
        /** The hit is lethal: the mob plays its death instead of dying the vanilla way. */
        DIE
    }

    public record Outcome(Kind kind, double health) {
    }

    /**
     * @param next the phase change still waiting, or null
     */
    public static Outcome hit(double health, double damage, Phase next) {
        double after = health - damage;
        if (next != null && after <= next.atHealth()) {
            return new Outcome(Kind.PHASE, Math.min(health, next.atHealth()));
        }
        if (after <= 0) {
            return new Outcome(Kind.DIE, 0);
        }
        return new Outcome(Kind.HURT, after);
    }
}
