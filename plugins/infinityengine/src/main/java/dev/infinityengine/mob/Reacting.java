package dev.infinityengine.mob;

/** One mob's reactions in progress (mob.yml {@code reactions:}). Main thread only. */
public final class Reacting {
    final PoiseMeter poise = new PoiseMeter();
    long hurtReadyAt;
    long poiseReadyAt;
    /** The tick a stagger or the enrage animation ends; the mob stands until then. */
    long until = -1;
    /** The tick the hit tint goes back to white, or -1 if the model isn't tinted. */
    long tintUntil = -1;
    boolean enraged;
    /** Why the mob is in REACT: "stagger" or "enrage". */
    String reason;

    public boolean enraged() {
        return enraged;
    }

    public String reason() {
        return reason;
    }
}
