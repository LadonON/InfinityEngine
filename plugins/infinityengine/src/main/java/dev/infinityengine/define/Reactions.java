package dev.infinityengine.define;

import java.util.Set;

/**
 * How a mob reacts to being hit (mob.yml {@code reactions:}, Doc.md 8.4). Each part is null when the
 * mob.yml leaves it out, except {@code tint}, which defaults to a short red flash; {@code tint: off}
 * makes it null.
 *
 * @param steadfast attacks with {@code staggerable: false}: poise doesn't break while one plays
 */
public record Reactions(Hurt hurt, Poise poise, Enrage enrage, Tint tint, Set<String> steadfast) {

    public static final Reactions DEFAULT = new Reactions(null, null, null, Tint.DEFAULT, Set.of());

    public Reactions {
        steadfast = Set.copyOf(steadfast);
    }

    /** A flinch on being hit, at most once per {@code cooldownTicks}; {@code animation} may be null. */
    public record Hurt(String animation, int cooldownTicks) {
    }

    /**
     * {@code damage} taken within {@code windowTicks} staggers the mob: its attack stops and it stands for
     * {@code staggerTicks}, playing {@code animation} if there is one, and can't be staggered again for
     * {@code cooldownTicks} after that starts.
     */
    public record Poise(double damage, int windowTicks, String animation, int staggerTicks, int cooldownTicks) {
    }

    /**
     * Below {@code below} of its maximum health the mob walks {@code speed} times as fast (its walk animation
     * too) and its cooldowns and recovery are multiplied by {@code cooldowns}, for the rest of its life.
     */
    public record Enrage(double below, double speed, double cooldowns, String animation, String effect) {
    }

    /** The model's colour is multiplied by {@code rgb} for {@code ticks} after each hit. */
    public record Tint(int rgb, int ticks) {
        /** BetterModel's own damage tint colour (modules/mobs/research/BetterModel 3.8.0 Animation Layering and Tints.md). */
        public static final Tint DEFAULT = new Tint(0xFF8080, 10);
    }
}
