package dev.infinityengine.timeline;

/**
 * The mob vanishes and appears somewhere else (Doc.md 8.6).
 *
 * @param distance blocks from the target, or from where it stood for {@link To#AWAY}; unused for {@link To#HOME}
 * @param fromEffect effect left where it vanished, or null
 * @param toEffect effect where it appears, or null
 */
public record BlinkCue(int tick, To to, double distance, String fromEffect, String toEffect) implements Cue {

    public enum To {
        BEHIND, FRONT, RANDOM, AWAY, HOME
    }
}
