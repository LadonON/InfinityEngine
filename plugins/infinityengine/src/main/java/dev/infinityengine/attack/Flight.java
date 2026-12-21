package dev.infinityengine.attack;

import dev.infinityengine.define.ProjectileDefinition.Path;
import org.bukkit.util.Vector;

/**
 * The maths of a projectile's flight, with no world in it: how its velocity changes, how it turns, where a
 * moving sphere first touches a box, and the pitch that drops an arc on a target. Velocities are in blocks
 * per tick (research/Projectile Collision on Paper 26.3.md).
 */
final class Flight {
    /** A vanilla arrow keeps this much of its speed each tick in air. */
    static final double DRAG = 0.99;
    private static final double LOWEST_PITCH = Math.toRadians(-45), HIGHEST_PITCH = Math.toRadians(45);

    private Flight() {
    }

    /**
     * After a tick's move: an arc slows by {@link #DRAG}, then falls by {@code gravity}, in an arrow's order.
     * Straight and homing projectiles keep their speed.
     */
    static void afterMove(Vector velocity, Path path, double gravity) {
        if (path == Path.ARC) {
            velocity.multiply(DRAG);
            velocity.setY(velocity.getY() - gravity);
        }
    }

    /** {@code velocity} turned toward {@code want} by at most {@code maxRadians}, at the same speed. */
    static Vector steer(Vector velocity, Vector want, double maxRadians) {
        double speed = velocity.length();
        if (speed < 1e-9 || want.lengthSquared() < 1e-12) {
            return velocity;
        }
        Vector from = velocity.clone().multiply(1 / speed);
        Vector to = want.clone().normalize();
        double angle = Math.acos(Math.max(-1, Math.min(1, from.dot(to))));
        if (angle <= maxRadians) {
            return to.multiply(speed);
        }
        Vector axis = from.getCrossProduct(to);
        if (axis.lengthSquared() < 1e-12) {
            // Straight away from the target: any axis across the flight will do; turn over the top.
            axis = from.getCrossProduct(new Vector(0, 1, 0));
            if (axis.lengthSquared() < 1e-12) {
                axis = new Vector(1, 0, 0);
            }
        }
        return from.rotateAroundAxis(axis, maxRadians).multiply(speed);
    }

    /**
     * How far along the segment {@code from} to {@code to}, from 0 to 1, a sphere of {@code radius} first
     * touches the box, or -1 if it never does. The box grows by the radius on every side, which errs a
     * little generous at its corners.
     */
    static double sweep(Vector from, Vector to, double radius, double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ) {
        double[] start = {from.getX(), from.getY(), from.getZ()};
        double[] delta = {to.getX() - start[0], to.getY() - start[1], to.getZ() - start[2]};
        double[] lo = {minX - radius, minY - radius, minZ - radius};
        double[] hi = {maxX + radius, maxY + radius, maxZ + radius};
        double enter = 0, leave = 1;
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(delta[axis]) < 1e-12) {
                if (start[axis] < lo[axis] || start[axis] > hi[axis]) {
                    return -1;
                }
                continue;
            }
            double a = (lo[axis] - start[axis]) / delta[axis];
            double b = (hi[axis] - start[axis]) / delta[axis];
            enter = Math.max(enter, Math.min(a, b));
            leave = Math.min(leave, Math.max(a, b));
            if (enter > leave) {
                return -1;
            }
        }
        return enter;
    }

    /** {@code velocity} bounced off a face with outward normal {@code normal}. */
    static Vector reflect(Vector velocity, Vector normal) {
        return velocity.clone().subtract(normal.clone().multiply(2 * velocity.dot(normal)));
    }

    /** A unit vector for Minecraft yaw (degrees; 0 faces +z) and pitch (radians, up is positive). */
    static Vector direction(double yawDegrees, double pitch) {
        double yaw = Math.toRadians(yawDegrees);
        return new Vector(-Math.sin(yaw) * Math.cos(pitch), Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
    }

    /**
     * The pitch (radians) that lands an arc on a point {@code across} blocks away level and {@code up}
     * blocks higher, flying at most {@code maxTicks}: the flat solution, found by halving. With drag there is
     * no closed form. Out of reach, it is the pitch that throws farthest.
     */
    static double launchPitch(double across, double up, double speed, double gravity, int maxTicks) {
        double lo = LOWEST_PITCH, hi = HIGHEST_PITCH;
        if (heightAt(hi, across, speed, gravity, maxTicks) < up) {
            return hi;
        }
        for (int i = 0; i < 30; i++) {
            double mid = (lo + hi) / 2;
            if (heightAt(mid, across, speed, gravity, maxTicks) < up) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return (lo + hi) / 2;
    }

    /** Height of an arc launched at {@code pitch} when it is {@code across} blocks out, or -infinity if it never gets there. */
    private static double heightAt(double pitch, double across, double speed, double gravity, int maxTicks) {
        double x = 0, y = 0, vx = Math.cos(pitch) * speed, vy = Math.sin(pitch) * speed;
        for (int t = 0; t < maxTicks; t++) {
            double nx = x + vx, ny = y + vy;
            if (nx >= across) {
                return y + (ny - y) * (across - x) / (nx - x);
            }
            x = nx;
            y = ny;
            vx *= DRAG;
            vy = vy * DRAG - gravity;
        }
        return Double.NEGATIVE_INFINITY;
    }
}
