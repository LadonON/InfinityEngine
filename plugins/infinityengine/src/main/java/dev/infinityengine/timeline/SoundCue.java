package dev.infinityengine.timeline;

/**
 * Play {@code sound} at {@code tick}: at the mob's feet, or at {@code bone} of its model when that is set.
 * {@code everyTicks} repeats it while an effect lives (0 plays it once).
 *
 * @param sound a full key, such as {@code minecraft:entity.ravager.step} or {@code infinityengine:vaelen.toll}
 */
public record SoundCue(int tick, String sound, float volume, float pitch, String bone, int everyTicks) implements Cue {

    /** Whether this cue sounds {@code elapsed} ticks after its animation or effect started. */
    public boolean due(int elapsed) {
        if (elapsed == tick) {
            return true;
        }
        return everyTicks > 0 && elapsed > tick && (elapsed - tick) % everyTicks == 0;
    }
}
