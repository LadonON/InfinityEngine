package dev.infinityengine.timeline;

import java.util.List;

/**
 * A timeline entry that leaves the mob: a projectile, a ground wave, a strike at the target or a beam
 * (Doc.md 8.5). Projectiles and waves keep going if the attack is cut short; strikes still waiting and
 * beams end with it.
 */
public sealed interface RangedCue extends Cue {

    /** Where a projectile goes when it leaves. */
    enum Aim {
        /** At the target's body; the mob's facing if it has none. */
        TARGET,
        /** The way the mob faces, level. */
        FORWARD
    }

    /**
     * Fires {@code count} of {@code projectile} from {@code bone} (or {@code offset} from the feet), fanned
     * evenly across {@code spread} degrees.
     */
    record Projectile(int tick, String projectile, String bone, Offset offset, Aim aim, int count, double spread)
            implements RangedCue {
    }

    /**
     * A ring that grows from {@code offset} at {@code speed} blocks per tick until it is {@code reach} wide.
     * It hits a player standing in its {@code width} band below {@code height}, once; jumping it dodges.
     */
    record Wave(int tick, Offset offset, double speed, double reach, double width, double height, double damage,
            ParticleCue particle, List<HitEffect> onHit) implements RangedCue {
        public Wave {
            onHit = List.copyOf(onHit);
        }
    }

    /**
     * Marks the target's feet (or {@code offset} without a target) with a warning ring, then lands there
     * {@code delayTicks} later: damage within {@code radius} and {@code height}, and an optional effect.
     */
    record Strike(int tick, Offset offset, int delayTicks, double radius, double height, double damage,
            ParticleCue warn, String effect, List<HitEffect> onHit) implements RangedCue {
        public Strike {
            onHit = List.copyOf(onHit);
        }
    }

    /**
     * A line from {@code bone} (or {@code offset}) toward the target, stopped by the first block. It shows
     * {@code warn} for {@code warnTicks}, then deals {@code damage} every {@code everyTicks} for {@code ticks}.
     * With {@code track} it turns after the target at the mob's turn speed.
     */
    record Beam(int tick, String bone, Offset offset, double length, double width, int warnTicks, int ticks,
            double damage, int everyTicks, boolean track, ParticleCue particle, ParticleCue warn,
            List<HitEffect> onHit) implements RangedCue {
        public Beam {
            onHit = List.copyOf(onHit);
        }
    }
}
