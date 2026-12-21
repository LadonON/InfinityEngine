package dev.infinityengine.timeline;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HitShapeTest {
    /** A player-sized box (0.6 x 1.8) standing with its feet at (x, 0, z). */
    private static HitShape.Box player(double x, double z) {
        return new HitShape.Box(x - 0.3, 0, z - 0.3, x + 0.3, 1.8, z + 0.3);
    }

    // The mob stands at the origin facing south (yaw 0, +z); its right hand is west (-x).
    private static boolean hits(HitShape shape, HitShape.Box box) {
        return shape.hits(0, 0, 0, 0f, 1.0, box);
    }

    @Test
    void anArcHitsInFrontAndMissesBehindAndBeyondItsRadius() {
        HitShape sweep = new HitShape(HitShape.Kind.ARC, 5, 180, 0, 0, 6, Offset.ZERO);
        assertTrue(hits(sweep, player(0, 3)), "straight ahead");
        assertTrue(hits(sweep, player(4, 0.5)), "out to the side, still in the front half");
        assertFalse(hits(sweep, player(0, -3)), "behind");
        assertFalse(hits(sweep, player(0, 5.5)), "nearest edge 5.2 blocks away");
        assertTrue(hits(sweep, player(0, 5.2)), "nearest edge 4.9 blocks away");
    }

    @Test
    void aNarrowArcAllowsForTheTargetsWidthAtItsEdge() {
        HitShape cone = new HitShape(HitShape.Kind.ARC, 5, 60, 0, 0, 6, Offset.ZERO);
        // 31 degrees off the facing at 4 blocks: the centre is outside, the near side of the box inside.
        double a = Math.toRadians(31);
        assertTrue(hits(cone, player(Math.sin(a) * 4, Math.cos(a) * 4)));
        assertFalse(hits(cone, player(3, 1)), "well outside the cone");
    }

    @Test
    void aCircleIsPlacedByItsOffsetAndTurnsWithTheMob() {
        HitShape slam = new HitShape(HitShape.Kind.CIRCLE, 2, 360, 0, 0, 3, new Offset(6.45, 0.94, 0));
        // Facing south, 6.45 ahead is z = 6.45, and 0.94 to the right is x = -0.94.
        assertTrue(hits(slam, player(-0.94, 6.45)));
        assertTrue(hits(slam, player(-0.94, 8.2)), "nearest edge 1.45 from the centre");
        assertFalse(hits(slam, player(-0.94, 3.0)), "between the mob and the slam");
        assertFalse(slam.hits(0, 0, 0, 180f, 1.0, player(-0.94, 6.45)), "facing north the slam lands behind the box");
    }

    @Test
    void aLineHitsAlongItsLengthAndWithinItsWidth() {
        HitShape thrust = new HitShape(HitShape.Kind.LINE, 0, 0, 7, 1.5, 6, Offset.ZERO);
        assertTrue(hits(thrust, player(0, 6.5)));
        assertTrue(hits(thrust, player(0.9, 3)), "box reaches 0.6 from the centre line; half width is 0.75");
        assertFalse(hits(thrust, player(1.2, 3)), "box starts 0.9 from the centre line");
        assertFalse(hits(thrust, player(0, 7.5)), "past the tip");
        assertFalse(hits(thrust, player(0, -1)), "behind");
    }

    @Test
    void heightLimitsEveryShape() {
        HitShape wave = new HitShape(HitShape.Kind.CIRCLE, 8, 360, 0, 0, 2, Offset.ZERO);
        HitShape.Box jumping = new HitShape.Box(2.7, 2.1, 2.7, 3.3, 3.9, 3.3);
        assertFalse(hits(wave, jumping), "a player who jumps the ground wave clears it");
        assertTrue(hits(wave, player(3, 3)));
    }

    @Test
    void theBodyShapeIsTheMobsHitboxGrown() {
        HitShape body = new HitShape(HitShape.Kind.BODY, 0.5, 0, 0, 0, 6, Offset.ZERO);
        assertTrue(hits(body, player(1.7, 0)), "box edge 1.4 from the centre; body reaches 1.5");
        assertFalse(hits(body, player(2.0, 0)), "box edge 1.7 from the centre");
    }

    @Test
    void aSpearOffToTheRightIsAimedSoItsLineCrossesTheTarget() {
        // A thrust 1.5 to the mob's right, 5.8 long; target 4 blocks straight ahead (south).
        HitShape thrust = new HitShape(HitShape.Kind.LINE, 0, 0, 5.8, 1.2, 6, new Offset(0, 1.5, 0));
        HitShape.Box target = player(0, 4);
        assertFalse(thrust.hits(0, 0, 0, 0f, 1.0, target), "facing the target, the spear passes beside it");
        float aimed = (float) thrust.aimCorrection(4);
        assertTrue(aimed < 0, "turns left, away from the spear side");
        assertTrue(thrust.hits(0, 0, 0, aimed, 1.0, target), "aimed, the spear runs through the target");
        assertFalse(thrust.hits(0, 0, 0, aimed, 1.0, player(3, 4)), "3 blocks to the side is a miss");
    }

    @Test
    void shapesStraightAheadNeedNoAim() {
        assertTrue(new HitShape(HitShape.Kind.ARC, 5, 180, 0, 0, 6, Offset.ZERO).aimCorrection(3) == 0);
        assertTrue(new HitShape(HitShape.Kind.LINE, 0, 0, 7, 1.5, 6, Offset.ZERO).aimCorrection(3) == 0);
    }
}
