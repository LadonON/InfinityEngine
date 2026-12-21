package dev.infinityengine.mob;

import dev.infinityengine.timeline.HitShape;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

/** Outlines drawn with particles for /ie debug. Everyone nearby sees them. Main thread only. */
public final class DebugDraw {
    private static final Particle.DustOptions HITBOX = new Particle.DustOptions(Color.AQUA, 0.8f);
    private static final Particle.DustOptions DAMAGE = new Particle.DustOptions(Color.RED, 1.0f);
    /** Blocks between particles along an outline. */
    private static final double STEP = 0.35;

    private DebugDraw() {
    }

    /** The twelve edges of a box. */
    public static void box(World world, BoundingBox b) {
        double[] xs = {b.getMinX(), b.getMaxX()};
        double[] ys = {b.getMinY(), b.getMaxY()};
        double[] zs = {b.getMinZ(), b.getMaxZ()};
        for (double y : ys) {
            for (double z : zs) {
                line(world, b.getMinX(), y, z, b.getMaxX(), y, z, HITBOX);
            }
            for (double x : xs) {
                line(world, x, y, b.getMinZ(), x, y, b.getMaxZ(), HITBOX);
            }
        }
        for (double x : xs) {
            for (double z : zs) {
                line(world, x, b.getMinY(), z, x, b.getMaxY(), z, HITBOX);
            }
        }
    }

    /** A damage shape's outline at its bottom, for a mob at (x, y, z) facing {@code yaw}. */
    public static void shape(World world, HitShape shape, double x, double y, double z, float yaw, double bodyHalfWidth) {
        double[] d = shape.offset().rotate(yaw);
        double ox = x + d[0];
        double oy = y + d[1] + 0.1;
        double oz = z + d[2];
        double r = Math.toRadians(yaw);
        double fx = -Math.sin(r);
        double fz = Math.cos(r);
        switch (shape.kind()) {
            case CIRCLE -> arc(world, ox, oy, oz, shape.radius(), 0, 2 * Math.PI);
            case ARC -> {
                double centre = Math.atan2(fz, fx);
                double half = Math.toRadians(shape.angle()) / 2;
                arc(world, ox, oy, oz, shape.radius(), centre - half, centre + half);
                if (shape.angle() < 360) {
                    for (double a : new double[] {centre - half, centre + half}) {
                        line(world, ox, oy, oz, ox + Math.cos(a) * shape.radius(), oy, oz + Math.sin(a) * shape.radius(), DAMAGE);
                    }
                }
            }
            case LINE -> {
                double sx = -fz * shape.width() / 2;
                double sz = fx * shape.width() / 2;
                double ex = fx * shape.length();
                double ez = fz * shape.length();
                line(world, ox - sx, oy, oz - sz, ox + sx, oy, oz + sz, DAMAGE);
                line(world, ox - sx + ex, oy, oz - sz + ez, ox + sx + ex, oy, oz + sz + ez, DAMAGE);
                line(world, ox - sx, oy, oz - sz, ox - sx + ex, oy, oz - sz + ez, DAMAGE);
                line(world, ox + sx, oy, oz + sz, ox + sx + ex, oy, oz + sz + ez, DAMAGE);
            }
            case BODY -> {
                double reach = bodyHalfWidth + shape.radius();
                line(world, ox - reach, oy, oz - reach, ox + reach, oy, oz - reach, DAMAGE);
                line(world, ox - reach, oy, oz + reach, ox + reach, oy, oz + reach, DAMAGE);
                line(world, ox - reach, oy, oz - reach, ox - reach, oy, oz + reach, DAMAGE);
                line(world, ox + reach, oy, oz - reach, ox + reach, oy, oz + reach, DAMAGE);
            }
        }
    }

    private static void arc(World world, double x, double y, double z, double radius, double from, double to) {
        int points = Math.max(8, (int) Math.ceil(radius * (to - from) / STEP));
        for (int i = 0; i <= points; i++) {
            double a = from + (to - from) * i / points;
            world.spawnParticle(Particle.DUST, x + Math.cos(a) * radius, y, z + Math.sin(a) * radius, 1, 0, 0, 0, 0, DAMAGE);
        }
    }

    private static void line(World world, double x1, double y1, double z1, double x2, double y2, double z2,
            Particle.DustOptions colour) {
        double length = Math.sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1) + (z2 - z1) * (z2 - z1));
        int points = Math.max(1, (int) Math.ceil(length / STEP));
        for (int i = 0; i <= points; i++) {
            double f = (double) i / points;
            world.spawnParticle(Particle.DUST, x1 + (x2 - x1) * f, y1 + (y2 - y1) * f, z1 + (z2 - z1) * f, 1, 0, 0, 0, 0, colour);
        }
    }
}
