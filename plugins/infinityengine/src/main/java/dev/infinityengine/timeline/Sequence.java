package dev.infinityengine.timeline;

import java.util.Comparator;
import java.util.List;

/**
 * Everything that happens while one animation plays: its effect cues, its damage windows, the distance
 * the mob travels and when it stops turning. Attacks are sequences.
 *
 * @param rise height above where it took off against time, for leaps and dives; null if it stays down
 */
public record Sequence(String name, String animation, int lengthTicks, Timeline timeline, List<DamageWindow> damage,
        MotionCurve motion, int lockFacingTick, OnBlocked onBlocked, MotionCurve rise) {

    public Sequence {
        damage = List.copyOf(damage);
    }

    /** One that stays on the ground. */
    public Sequence(String name, String animation, int lengthTicks, Timeline timeline, List<DamageWindow> damage,
            MotionCurve motion, int lockFacingTick, OnBlocked onBlocked) {
        this(name, animation, lengthTicks, timeline, damage, motion, lockFacingTick, onBlocked, null);
    }

    /**
     * The tick the mob stops turning towards its target: {@code lock-facing-at} if set, otherwise a little
     * before the first blow lands, so a player who moves at the last moment can still dodge.
     */
    public int aimUntilTick(int windUp) {
        if (lockFacingTick != NEVER) {
            return lockFacingTick;
        }
        return damage.stream().mapToInt(DamageWindow::startTick).min().stream()
                .map(start -> Math.max(0, start - windUp)).findFirst().orElse(NEVER);
    }

    /** The shape of the first blow, which the mob aims with; null if the sequence deals no damage. */
    public HitShape firstBlow() {
        return damage.stream().min(Comparator.comparingInt(DamageWindow::startTick))
                .map(DamageWindow::shape).orElse(null);
    }

    public enum OnBlocked {
        /** Stop moving for the rest of the sequence and end its follow effects. */
        STOP,
        /** Keep going along the wall where the mover allows it. */
        SLIDE
    }

    public static final int NEVER = Integer.MAX_VALUE;
}
