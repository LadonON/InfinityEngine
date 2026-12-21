package dev.infinityengine.timeline;

/** A place relative to a mob's feet, in blocks, turned with the mob: forward is the way it faces. */
public record Offset(double forward, double right, double up) {
    public static final Offset ZERO = new Offset(0, 0, 0);

    /** World x/z of this offset for a mob facing {@code yaw} (Minecraft degrees: 0 faces +z, 90 faces -x). */
    public double[] rotate(float yaw) {
        double r = Math.toRadians(yaw);
        double fx = -Math.sin(r);
        double fz = Math.cos(r);
        // Right is facing turned 90 degrees clockwise seen from above: (-fz, fx).
        return new double[] {fx * forward - fz * right, up, fz * forward + fx * right};
    }
}
