package dev.infinityengine.define;

import dev.infinityengine.timeline.HitEffect;
import dev.infinityengine.timeline.ParticleCue;
import java.util.ArrayList;
import java.util.List;

/**
 * A projectile from mob.yml's {@code projectiles:}. Infinity Engine moves it itself once per tick; it is no
 * vanilla entity (Doc.md 8.5, research/Projectile Collision on Paper 26.3.md).
 *
 * @param model effect model drawn at the projectile, or null for particles only
 * @param trail particles left behind every {@code trailEvery} ticks, or null for none
 * @param speed blocks per tick at launch
 * @param gravity blocks per tick taken off the climb each tick, for {@link Path#ARC}; 0.05 is an arrow
 * @param turn radians per tick a {@link Path#HOMING} projectile may turn
 * @param range blocks it may travel before it ends
 * @param burst what happens where a {@link OnBlock#BURST} projectile ends, or null for other kinds
 */
public record ProjectileDefinition(String id, String model, String animation, ParticleCue trail, int trailEvery,
        double speed, Path path, double gravity, double turn, double range, int lifeTicks, double radius,
        double damage, List<HitEffect> onHit, OnBlock onBlock, int bounces, Burst burst) {

    public enum Path {
        STRAIGHT, ARC, HOMING
    }

    /** What a projectile does when it reaches a block. */
    public enum OnBlock {
        STOP, BOUNCE, BURST
    }

    /** Damage to everyone within {@code radius}, an optional world-anchored effect, and its own on-hit list. */
    public record Burst(double radius, double damage, String effect, List<HitEffect> onHit) {
        public Burst {
            onHit = List.copyOf(onHit);
        }
    }

    /** Above this many blocks a tick a player sees a shot for a tick or two before it lands. */
    static final double FAST = 4;
    /** A homing shot circles anything closer than its turning circle's width; warn past this many blocks. */
    static final double WIDE_TURN = 6;

    public ProjectileDefinition {
        onHit = List.copyOf(onHit);
    }

    /** Settings that load but probably don't play as meant, as sentences naming this projectile. */
    public List<String> warnings() {
        List<String> out = new ArrayList<>();
        if (speed > FAST) {
            out.add("projectiles." + id + ": " + Math.round(speed * 20) + " blocks a second is faster than "
                    + Math.round(FAST * 20) + "; players will barely see it before it lands");
        }
        if (path == Path.HOMING && turn > 0 && 2 * speed / turn > WIDE_TURN) {
            out.add("projectiles." + id + ": it turns in a circle " + Math.round(2 * speed / turn * 10) / 10.0
                    + " blocks wide and may circle a nearby target until it expires. Raise turn or lower speed for tighter tracking");
        }
        return out;
    }
}
