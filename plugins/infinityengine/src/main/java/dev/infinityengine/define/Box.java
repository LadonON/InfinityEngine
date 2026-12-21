package dev.infinityengine.define;

/** A box in a world, such as an arena. Bukkit's BoundingBox can be changed, and this is shared between mobs. */
public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    private static final double EPSILON = 1e-6;

    /** The box between two opposite corners, in any order. */
    public static Box between(double[] a, double[] b) {
        return new Box(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]),
                Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]));
    }

    /** Whether the point is inside, or at most {@code margin} blocks out. */
    public boolean contains(double x, double y, double z, double margin) {
        return x >= minX - margin && x <= maxX + margin && y >= minY - margin && y <= maxY + margin
                && z >= minZ - margin && z <= maxZ + margin;
    }

    /** How far a body standing at (x, y, z) sticks out, summed over the sides; 0 when all of it is inside. */
    public double excess(double x, double y, double z, double halfWidth, double height) {
        double out = over(minX, x - halfWidth, x + halfWidth, maxX) + over(minY, y, y + height, maxY)
                + over(minZ, z - halfWidth, z + halfWidth, maxZ);
        return out < EPSILON ? 0 : out;
    }

    private static double over(double min, double low, double high, double max) {
        return Math.max(0, min - low) + Math.max(0, high - max);
    }

    /** Whether a body of this size fits in at all. */
    public boolean holds(double width, double height) {
        return maxX - minX >= width && maxZ - minZ >= width && maxY - minY >= height;
    }

    /** The spot nearest to (x, y, z) where all of a body is inside. The box must {@link #holds hold} it. */
    public double[] nearest(double x, double y, double z, double halfWidth, double height) {
        return new double[] {nearest(x, minX + halfWidth, maxX - halfWidth), nearest(y, minY, maxY - height),
                nearest(z, minZ + halfWidth, maxZ - halfWidth)};
    }

    private static double nearest(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    public double centerX() {
        return (minX + maxX) / 2;
    }

    public double centerY() {
        return (minY + maxY) / 2;
    }

    public double centerZ() {
        return (minZ + maxZ) / 2;
    }

    /** As saved on a mob; {@link #parse} reads it back. */
    public String text() {
        return minX + "," + minY + "," + minZ + "," + maxX + "," + maxY + "," + maxZ;
    }

    public static Box parse(String text) {
        String[] n = text.split(",");
        return new Box(Double.parseDouble(n[0]), Double.parseDouble(n[1]), Double.parseDouble(n[2]),
                Double.parseDouble(n[3]), Double.parseDouble(n[4]), Double.parseDouble(n[5]));
    }
}
