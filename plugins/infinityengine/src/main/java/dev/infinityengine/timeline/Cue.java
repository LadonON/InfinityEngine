package dev.infinityengine.timeline;

/** Something a timeline starts at {@code tick} of an animation: an effect, particles, a sound, a ranged attack, a blink or a summon. */
public sealed interface Cue permits EffectCue, ParticleCue, SoundCue, RangedCue, BlinkCue, SummonCue, LookCue {
    int tick();
}
