package dev.infinityengine.timeline;

/** Start effect {@code effect} at {@code tick} of an animation, at {@code offset} from the mob. */
public record EffectCue(int tick, String effect, Offset offset) implements Cue {
}
