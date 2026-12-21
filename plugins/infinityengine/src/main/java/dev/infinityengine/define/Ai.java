package dev.infinityengine.define;

import java.util.List;

/**
 * How a mob finds and follows players, and what it does otherwise (Doc.md 8.6). The behaviours from
 * {@code targeting} to {@code returnHome} are null when mob.yml leaves them out.
 *
 * @param aggroRange blocks within which it notices a player
 * @param leashRange blocks beyond which it gives up on its target
 * @param turnSpeed degrees per second it turns towards its target while winding up an attack
 * @param recoverTicks how long it stands after an attack before choosing again
 * @param deathAnimation played once, held on its last frame, when it dies
 * @param corpseTicks how long the held death pose stays before the mob is removed
 * @param duel fights one player at a time: keeps its target until that player is gone, hurts no one
 *        else, and takes no damage from anyone else
 */
public record Ai(double aggroRange, double leashRange, double turnSpeed, int recoverTicks, String deathAnimation,
        int corpseTicks, boolean duel, Targeting targeting, KeepDistance keepDistance, Retreat retreat, Wander wander,
        Patrol patrol, ReturnHome returnHome, Move move) {

    /** Who it goes after. It picks again every {@code stickTicks}; without this block it keeps its first target. */
    public record Targeting(Pick pick, int stickTicks) {
    }

    public enum Pick {
        NEAREST, LAST_ATTACKER, LOWEST_HEALTH, RANDOM
    }

    /**
     * Stays {@code min} to {@code max} blocks from its target: backs off when closer, comes closer when
     * further, and between the two circles at {@code strafe} times its walk speed (0 stands), changing
     * direction about every {@code switchTicks}.
     */
    public record KeepDistance(double min, double max, double strafe, int switchTicks) {
    }

    /** Below {@code below} of its health it runs from its target for {@code ticks}, then not again for {@code cooldownTicks}. */
    public record Retreat(double below, int ticks, int cooldownTicks, double speed) {
    }

    /** With no target, walks to random spots within {@code radius} of home, standing between them. */
    public record Wander(double radius, int minPauseTicks, int maxPauseTicks, double speed) {
    }

    /** With no target, walks {@code points}, which are offsets from home, in order: round and round, or there and back. */
    public record Patrol(List<Point> points, int pauseTicks, double speed, boolean back) {
        public Patrol {
            points = List.copyOf(points);
        }

        /** How far from home its furthest point is. */
        public double reach() {
            return points.stream().mapToDouble(p -> Math.hypot(p.x(), p.z())).max().orElse(0);
        }
    }

    public record Point(double x, double y, double z) {
    }

    /**
     * Ties the mob to where it was spawned. It never moves itself further than {@code range} from there and
     * gives up on a target that does; then it walks home, taking no damage, and heals {@code heal} of its
     * full health a second.
     */
    public record ReturnHome(double range, double heal, double speed) {
    }

    /**
     * @param jump the highest ledge a walking mob hops onto, in blocks; 0 for none
     * @param height how far above the floor or its target a flying or hovering mob stays
     * @param climb blocks per tick it goes up or down in the air or in water
     * @param circle radius a flying mob circles at
     * @param animation played while it moves
     */
    public record Move(Mode mode, double jump, double height, double climb, double circle, String animation) {
        public static final String WALK = "walk";
        public static final Move DEFAULT = new Move(Mode.WALK, 0, 0, 0.15, 6, WALK);

        /** Held up by the plugin all the time, so it has no gravity. */
        public boolean flies() {
            return mode == Mode.FLY || mode == Mode.HOVER;
        }
    }

    public enum Mode {
        WALK,
        /** Always moving forward, circling its target or its home. */
        FLY,
        /** Hangs in the air and moves any way it likes. */
        HOVER,
        /** Swims freely in water and walks on land. */
        SWIM
    }
}
