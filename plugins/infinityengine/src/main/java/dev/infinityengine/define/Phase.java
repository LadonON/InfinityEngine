package dev.infinityengine.define;

import dev.infinityengine.timeline.Timeline;

/**
 * A phase change: when health first falls to {@code atHealth}, the mob plays {@code animationTicks} of
 * {@code animation} in place, starts {@code effect} (may be null) and switches to {@code model} at
 * {@code swapTick}. With {@code invulnerable} it takes no damage until the animation ends.
 * {@code summons} are the {@link dev.infinityengine.timeline.SummonCue}s of that animation.
 * {@code displayName}, when set, replaces the mob's display name from this phase on.
 */
public record Phase(double atHealth, String model, String animation, int animationTicks, String effect,
        int swapTick, boolean invulnerable, Timeline summons, String displayName) {

    public Phase(double atHealth, String model, String animation, int animationTicks, String effect, int swapTick,
            boolean invulnerable) {
        this(atHealth, model, animation, animationTicks, effect, swapTick, invulnerable, Timeline.EMPTY, null);
    }

    public Phase(double atHealth, String model, String animation, int animationTicks, String effect, int swapTick,
            boolean invulnerable, Timeline summons) {
        this(atHealth, model, animation, animationTicks, effect, swapTick, invulnerable, summons, null);
    }
}
