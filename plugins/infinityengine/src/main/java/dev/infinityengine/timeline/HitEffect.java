package dev.infinityengine.timeline;

/**
 * What a damage window does to each target it hits, besides the damage: once per target per window, and
 * only if the damage landed (research/Hit Effects on Paper 26.3.md).
 */
public sealed interface HitEffect {

    enum Direction {
        /** Away from the mob. */
        AWAY,
        /** Along the mob's facing, whichever side of it the target is on. */
        FACING,
        /** Straight up. */
        UP,
        /** Toward the mob: a pull. */
        TOWARD
    }

    /** Knockback or pull. Strength is Paper's knockback strength (vanilla melee is 0.4); for UP, blocks per tick. */
    record Push(double strength, Direction direction) implements HitEffect {
    }

    /** A potion effect: {@code key} such as minecraft:slowness, {@code amplifier} 0 for level 1. */
    record Potion(String key, int ticks, int amplifier) implements HitEffect {
    }

    /** Sets the target burning for at least {@code ticks}. */
    record Fire(int ticks) implements HitEffect {
    }

    /** A sound at the target. */
    record Sound(SoundCue cue) implements HitEffect {
    }

    /** Particles at the target's body. */
    record Particles(ParticleCue cue) implements HitEffect {
    }

    /** An effect model (anchor: target) at the target. */
    record Model(String effect) implements HitEffect {
    }
}
