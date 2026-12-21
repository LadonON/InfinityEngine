package dev.infinityengine.define;

import java.util.Map;

/**
 * The boss bar of a mob that has a {@code bar:} block in mob.yml: who sees it and its colour per phase.
 * {@code colours} maps a phase number (1 is the first) to an RGB value; phases not listed use the
 * default crimson for phase 1 and violet for later phases (layouts/boss_bar.layout.md).
 */
public record Bar(double range, boolean duelOnly, Map<Integer, Integer> colours) {

    public static final double DEFAULT_RANGE = 48;
    public static final int CRIMSON = 0xC0392B;
    public static final int VIOLET = 0x8E44AD;

    public Bar {
        colours = Map.copyOf(colours);
    }

    /** The RGB colour of the fill and gems while the mob is in {@code phase} (1 is the first). */
    public int colour(int phase) {
        Integer set = colours.get(phase);
        if (set != null) {
            return set;
        }
        return phase <= 1 ? CRIMSON : VIOLET;
    }
}
