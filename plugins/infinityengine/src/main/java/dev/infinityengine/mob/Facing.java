package dev.infinityengine.mob;

/** Yaw arithmetic in Minecraft degrees (0 faces +z, 90 faces -x). Pure, so it needs no server. */
public final class Facing {
    private Facing() {
    }

    /** The yaw that faces along (dx, dz). */
    public static float yaw(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    /** {@code want - from} the shortest way round, from -180 to 180. */
    public static double difference(float from, float want) {
        return ((want - from) % 360 + 540) % 360 - 180;
    }

    /** {@code from} turned towards {@code want} by at most {@code maxDegrees}, kept within -180 to 180. */
    public static float toward(float from, float want, double maxDegrees) {
        double turn = difference(from, want);
        double turned = from + Math.max(-maxDegrees, Math.min(maxDegrees, turn));
        return (float) (((turned % 360) + 540) % 360 - 180);
    }
}
