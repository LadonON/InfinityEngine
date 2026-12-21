package dev.infinityengine.timeline;

import java.util.List;

/**
 * From {@code startTick} to {@code endTick} of an animation, inclusive, {@code shape} deals {@code damage}.
 * With {@code oncePerTarget}, each target is hit at most once in the window. {@code onHit} happens to each
 * target once per window, the first time the damage lands.
 */
public record DamageWindow(int startTick, int endTick, double damage, HitShape shape, boolean oncePerTarget,
        List<HitEffect> onHit) {

    public DamageWindow {
        onHit = List.copyOf(onHit);
    }

    public DamageWindow(int startTick, int endTick, double damage, HitShape shape, boolean oncePerTarget) {
        this(startTick, endTick, damage, shape, oncePerTarget, List.of());
    }

    public boolean open(int tick) {
        return tick >= startTick && tick <= endTick;
    }
}
