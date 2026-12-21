package dev.infinityengine.define;

/** Files use seconds; everything at runtime counts server ticks (Doc.md 5.3: round(s x 20)). */
public final class Ticks {
    public static final int PER_SECOND = 20;

    private Ticks() {
    }

    public static int of(double seconds) {
        return (int) Math.round(seconds * PER_SECOND);
    }

    public static double seconds(int ticks) {
        return ticks / (double) PER_SECOND;
    }
}
