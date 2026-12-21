package dev.infinityengine.mob;

import dev.infinityengine.attack.WorldProbe;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;

/**
 * One tick of movement through the air or water, worked out first and applied with one teleport. Every
 * piece is checked, so the mob's body never enters a block, an unloaded chunk or ground outside its range or arena.
 */
public final class Shift {
    private static final double PIECE = 0.25;

    private final WorldProbe probe;
    private final MobInstance mob;
    private final World world;
    private final double startX, startY, startZ;
    private double x, y, z;

    public Shift(WorldProbe probe, MobInstance mob) {
        this.probe = probe;
        this.mob = mob;
        Location at = mob.entity().getLocation();
        this.world = at.getWorld();
        this.x = startX = at.getX();
        this.y = startY = at.getY();
        this.z = startZ = at.getZ();
    }

    /** Goes up by {@code blocks}, or down if negative; returns how far it got, signed. */
    public double up(double blocks) {
        return up(blocks, false);
    }

    /** As {@link #up(double)}; with {@code wet} it stays in water. */
    double up(double blocks, boolean wet) {
        double sign = Math.signum(blocks), left = Math.abs(blocks), done = 0;
        while (left > 1e-9) {
            double piece = Math.min(PIECE, left);
            if (!rises(y + sign * piece) || !fits(x, y + sign * piece, z, wet)) {
                // Settle on the floor instead of stopping short of it.
                Double floor = sign < 0 && !wet ? probe.floor(world, x, y, z, piece) : null;
                if (floor != null && floor < y && rises(floor) && fits(x, floor, z, false)) {
                    done += y - floor;
                    y = floor;
                }
                break;
            }
            y += sign * piece;
            done += piece;
            left -= piece;
        }
        return sign * done;
    }

    /** Goes {@code blocks} along {@code heading} at this height; returns how far it got. */
    public double across(float heading, double blocks) {
        return across(heading, blocks, false);
    }

    double across(float heading, double blocks, boolean wet) {
        double r = Math.toRadians(heading), dx = -Math.sin(r), dz = Math.cos(r), done = 0;
        while (done < blocks - 1e-9) {
            double piece = Math.min(PIECE, blocks - done);
            double nx = x + dx * piece, nz = z + dz * piece;
            if (!mob.allows(x, y, z, nx, y, nz) || !fits(nx, y, nz, wet)) {
                break;
            }
            x = nx;
            z = nz;
            done += piece;
        }
        return done;
    }

    private boolean rises(double to) {
        return mob.arenaAllows(x, y, z, x, to, z);
    }

    private boolean fits(double px, double py, double pz, boolean wet) {
        return probe.loaded(world, px, pz) && probe.free(world, body(mob, px, py, pz))
                && (!wet || probe.water(world, px, py + mob.waterline(), pz));
    }

    /** The space {@code mob} fills standing at (x, y, z), a hair above its floor. */
    public static BoundingBox body(MobInstance mob, double x, double y, double z) {
        double half = mob.definition().hitbox().width() / 2;
        return new BoundingBox(x - half, y + 0.01, z - half, x + half, y + mob.definition().hitbox().height(), z + half);
    }

    /** Moves the mob there, facing the way it faces now. */
    public void commit() {
        if (x != startX || y != startY || z != startZ) {
            mob.entity().teleport(new Location(world, x, y, z, mob.yaw(), 0));
        }
    }
}
