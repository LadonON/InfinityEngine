package dev.infinityengine.mob;

import dev.infinityengine.attack.WorldProbe;
import org.bukkit.Location;
import org.bukkit.World;

/**
 * Moves a mob along the ground by teleport, for walking and attack motion that must go exactly where
 * the plugin says. Main thread only.
 */
public final class Ground {
    /** Height the mob may step up onto while moving, like a vanilla mob. */
    static final double STEP_UP = 0.6;
    /** A drop deeper than this stops the move (Doc.md 5.3, "drops over a set height"). */
    private static final double MAX_DROP = 3.0;
    /** Moves are checked in pieces no longer than this, so a thin wall can't be stepped through. */
    private static final double PIECE = 0.25;

    private Ground() {
    }

    /**
     * Moves {@code mob} up to {@code blocks} along {@code heading}, following the floor, and stops early at
     * a wall, a drop, an unloaded chunk or the edge of its range or arena. It keeps facing the way it faces.
     *
     * @return how far it moved
     */
    public static double step(WorldProbe probe, MobInstance mob, float heading, double blocks) {
        return step(probe, mob, heading, blocks, true);
    }

    /** How far {@link #step} would get. */
    static double room(WorldProbe probe, MobInstance mob, float heading, double blocks) {
        return step(probe, mob, heading, blocks, false);
    }

    private static double step(WorldProbe probe, MobInstance mob, float heading, double blocks, boolean go) {
        Location from = mob.entity().getLocation();
        World world = from.getWorld();
        double r = Math.toRadians(heading);
        double dx = -Math.sin(r);
        double dz = Math.cos(r);
        double done = 0;
        double x = from.getX(), y = from.getY(), z = from.getZ();
        while (done < blocks - 1e-9) {
            double piece = Math.min(PIECE, blocks - done);
            double nx = from.getX() + dx * (done + piece);
            double nz = from.getZ() + dz * (done + piece);
            if (!probe.loaded(world, nx, nz)) {
                break;
            }
            Double ground = probe.floor(world, nx, y + STEP_UP, nz, STEP_UP + MAX_DROP);
            if (ground == null || !mob.allows(x, y, z, nx, ground, nz)
                    || !probe.free(world, Shift.body(mob, nx, ground, nz))) {
                break; // a drop, the edge of its range or arena, or a wall
            }
            x = nx;
            y = ground;
            z = nz;
            done += piece;
        }
        if (done > 0 && go) {
            mob.entity().teleport(new Location(world, x, y, z, mob.yaw(), 0));
        }
        return done;
    }
}
