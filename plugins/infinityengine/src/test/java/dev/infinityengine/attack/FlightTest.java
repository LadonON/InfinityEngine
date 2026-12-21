package dev.infinityengine.attack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.infinityengine.define.ProjectileDefinition.Path;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

/** Doc.md 8.5: the flight maths, against closed forms worked out separately. */
class FlightTest {

    @Test
    void anArcFollowsTheArrowCurveWithin0point1Blocks() {
        double speed = 1.2, gravity = 0.05, d = Flight.DRAG;
        Vector v = new Vector(speed, 0.3, 0);
        double v0x = v.getX(), v0y = v.getY();
        Vector p = new Vector();
        for (int n = 1; n <= 40; n++) {
            p.add(v);
            Flight.afterMove(v, Path.ARC, gravity);
            // Move, then drag, then gravity: v_k = d^k v0 - g (1 - d^k) / (1 - d), and p_n is their sum.
            double dn = Math.pow(d, n);
            double x = v0x * (1 - dn) / (1 - d);
            double y = v0y * (1 - dn) / (1 - d) - gravity / (1 - d) * (n - (1 - dn) / (1 - d));
            assertEquals(x, p.getX(), 0.1, "x after " + n);
            assertEquals(y, p.getY(), 0.1, "y after " + n);
        }
    }

    @Test
    void straightAndHomingKeepTheirSpeed() {
        Vector v = new Vector(0, 0, 0.8);
        Flight.afterMove(v, Path.STRAIGHT, 0.05);
        Flight.afterMove(v, Path.HOMING, 0.05);
        assertEquals(new Vector(0, 0, 0.8), v);
    }

    @Test
    void steeringTurnsAtMostItsRateAndKeepsSpeed() {
        Vector v = new Vector(0, 0, 2);
        double rate = Math.toRadians(10);
        Vector turned = Flight.steer(v, new Vector(1, 0, 0), rate);
        assertEquals(2, turned.length(), 1e-9);
        assertEquals(rate, turned.angle(v), 1e-6);
        // Close enough: it points straight at it.
        Vector last = Flight.steer(v, new Vector(0.01, 0, 1), rate);
        assertEquals(0, last.angle(new Vector(0.01, 0, 1)), 1e-9);
        // Straight away still turns, by its rate, instead of dividing by zero.
        Vector away = Flight.steer(v, new Vector(0, 0, -1), rate);
        assertEquals(rate, away.angle(v), 1e-6);
    }

    @Test
    void aFastShotCannotTunnelThroughAPlayer() {
        // 4 blocks in one tick, from in front of the player's box to behind it.
        double t = Flight.sweep(new Vector(0.3, 1, -2), new Vector(0.3, 1, 2), 0.3, 0, 0, -0.3, 0.6, 1.8, 0.3);
        assertEquals(0.35, t, 1e-9, "the grown box starts 1.4 blocks along the 4");
        assertEquals(-1, Flight.sweep(new Vector(2, 1, -2), new Vector(2, 1, 2), 0.3, 0, 0, -0.3, 0.6, 1.8, 0.3));
        // Starting inside counts at once.
        assertEquals(0, Flight.sweep(new Vector(0.3, 1, 0), new Vector(0.3, 1, 1), 0.3, 0, 0, -0.3, 0.6, 1.8, 0.3));
    }

    @Test
    void aBounceMirrorsAcrossTheFace() {
        assertEquals(new Vector(1, 2, -3), Flight.reflect(new Vector(1, 2, 3), new Vector(0, 0, -1)));
        assertEquals(new Vector(1, 0.5, 0), Flight.reflect(new Vector(1, -0.5, 0), new Vector(0, 1, 0)));
    }

    @Test
    void theLaunchPitchDropsAnArcOnItsTarget() {
        double speed = 0.9, gravity = 0.05;
        for (double[] target : new double[][] {{12, 0}, {13, -3}, {8, 4}}) {
            double pitch = Flight.launchPitch(target[0], target[1], speed, gravity, 200);
            Vector v = new Vector(Math.cos(pitch) * speed, Math.sin(pitch) * speed, 0);
            Vector p = new Vector();
            while (p.getX() + v.getX() < target[0]) {
                p.add(v);
                Flight.afterMove(v, Path.ARC, gravity);
            }
            double f = (target[0] - p.getX()) / v.getX();
            assertEquals(target[1], p.getY() + v.getY() * f, 0.1, "lands on " + target[0] + ", " + target[1]);
        }
        // Out of reach (at 18 blocks a second an arc carries about 14 level): the farthest throw it allows.
        assertEquals(Math.toRadians(45), Flight.launchPitch(500, 0, speed, gravity, 200), 1e-9);
    }

    @Test
    void directionMatchesMinecraftYaw() {
        Vector south = Flight.direction(0, 0);
        assertEquals(1, south.getZ(), 1e-9);
        Vector west = Flight.direction(90, 0);
        assertEquals(-1, west.getX(), 1e-9);
        assertEquals(1, Flight.direction(0, Math.PI / 2).getY(), 1e-9);
    }
}
