package dev.infinityengine.timeline;

/**
 * The space a damage window covers, placed relative to the mob's feet and turned with its facing.
 * Pure geometry: targets are tested as axis-aligned boxes, so it needs no server.
 *
 * <ul>
 *   <li>{@code ARC}: a slice of a disc of {@code radius}, {@code angle} degrees wide, centred on the facing.</li>
 *   <li>{@code CIRCLE}: a whole disc of {@code radius}.</li>
 *   <li>{@code LINE}: a strip {@code length} long and {@code width} wide, straight ahead.</li>
 *   <li>{@code BODY}: the mob's own hitbox, grown by {@code radius}, wherever the mob is that tick.</li>
 * </ul>
 * All of them reach from {@code offset.up} above the feet to {@code height} above that.
 */
public record HitShape(Kind kind, double radius, double angle, double length, double width, double height, Offset offset) {

    public enum Kind {
        ARC, CIRCLE, LINE, BODY
    }

    /** A target's hitbox. */
    public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    }

    /**
     * Whether a target's box is inside this shape.
     *
     * @param x the mob's feet
     * @param yaw the mob's facing, Minecraft degrees
     * @param bodyHalfWidth half the mob's hitbox width, for {@link Kind#BODY}
     */
    public boolean hits(double x, double y, double z, float yaw, double bodyHalfWidth, Box box) {
        double[] d = offset.rotate(yaw);
        double ox = x + d[0];
        double oz = z + d[2];
        double bottom = y + d[1];
        if (box.maxY() < bottom || box.minY() > bottom + height) {
            return false;
        }
        // The point of the box nearest the shape's origin, flat on the ground.
        double nx = clamp(ox, box.minX(), box.maxX());
        double nz = clamp(oz, box.minZ(), box.maxZ());
        double r = Math.toRadians(yaw);
        double fx = -Math.sin(r);
        double fz = Math.cos(r);
        return switch (kind) {
            case CIRCLE -> square(nx - ox) + square(nz - oz) <= radius * radius;
            case ARC -> {
                if (square(nx - ox) + square(nz - oz) > radius * radius) {
                    yield false;
                }
                if (nx == ox && nz == oz) {
                    yield true; // the origin is inside the box
                }
                double cx = (box.minX() + box.maxX()) / 2 - ox;
                double cz = (box.minZ() + box.maxZ()) / 2 - oz;
                double halfWidth = (box.maxX() - box.minX()) / 2;
                double distance = Math.sqrt(cx * cx + cz * cz);
                // Allow for the box's own width, so a target on the edge of the arc still counts.
                double slack = distance > 0 ? Math.toDegrees(Math.atan(halfWidth / distance)) : 180;
                double off = Math.toDegrees(Math.acos(clamp((cx * fx + cz * fz) / distance, -1, 1)));
                yield off <= angle / 2 + slack;
            }
            case LINE -> {
                // Box corners in the strip's frame: forward along the facing, side across it.
                double minF = Double.MAX_VALUE, maxF = -Double.MAX_VALUE, minS = Double.MAX_VALUE, maxS = -Double.MAX_VALUE;
                for (double cx : new double[] {box.minX(), box.maxX()}) {
                    for (double cz : new double[] {box.minZ(), box.maxZ()}) {
                        double f = (cx - ox) * fx + (cz - oz) * fz;
                        double s = -(cx - ox) * fz + (cz - oz) * fx;
                        minF = Math.min(minF, f);
                        maxF = Math.max(maxF, f);
                        minS = Math.min(minS, s);
                        maxS = Math.max(maxS, s);
                    }
                }
                yield maxF >= 0 && minF <= length && maxS >= -width / 2 && minS <= width / 2;
            }
            case BODY -> {
                double reach = bodyHalfWidth + radius;
                yield box.maxX() >= ox - reach && box.minX() <= ox + reach
                        && box.maxZ() >= oz - reach && box.minZ() <= oz + reach;
            }
        };
    }

    /**
     * Degrees to add to the yaw that faces a target {@code distance} blocks away so the blow lands on it,
     * for a shape set off to one side (a spear thrust to the right of the body). Negative turns left.
     * A line is turned until it runs through the target; a circle until its centre is in line with it.
     * Arcs and the body reach straight ahead, so they need none.
     */
    public double aimCorrection(double distance) {
        double right = offset.right();
        if (Math.abs(right) < 1e-6) {
            return 0;
        }
        return switch (kind) {
            case LINE -> -Math.toDegrees(Math.asin(clamp(right / Math.max(distance, 1e-6), -1, 1)));
            case CIRCLE -> offset.forward() > 0 ? -Math.toDegrees(Math.atan2(right, offset.forward())) : 0;
            case ARC, BODY -> 0;
        };
    }

    /** Furthest any part of the shape gets from the feet, to pick candidates cheaply. */
    public double reach(double bodyHalfWidth) {
        double far = switch (kind) {
            case ARC, CIRCLE -> radius;
            case LINE -> Math.hypot(length, width / 2);
            case BODY -> (bodyHalfWidth + radius) * Math.sqrt(2);
        };
        return far + Math.hypot(offset.forward(), offset.right());
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    private static double square(double v) {
        return v * v;
    }
}
