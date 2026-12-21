package dev.infinityengine.attack;

import dev.infinityengine.define.Ai;
import dev.infinityengine.mob.Facing;
import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.mob.Shift;
import dev.infinityengine.timeline.BlinkCue;
import java.util.function.DoubleSupplier;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.util.Vector;

/** Finds where a blink lands: on a floor, with room for the body, in its range, and never behind a wall. */
final class Blink {
    /** Directions to try when the one asked for has no room, nearest first. */
    private static final int[] TURNS = {0, 30, -30, 60, -60, 90, -90, 120, -120, 150, -150, 180};
    private static final double UP = 2.5, DOWN = 6;

    private Blink() {
    }

    /** Where {@code mob} appears, facing {@code target} if there is one; null if nowhere fits. */
    static Location find(WorldProbe probe, MobInstance mob, LivingEntity target, BlinkCue cue, DoubleSupplier random) {
        Location stands = mob.entity().getLocation();
        Location anchor;
        float heading;
        switch (cue.to()) {
            case HOME -> {
                Location home = mob.home();
                return landing(probe, mob, home.getX(), home.getY(), home.getZ(), target, stands);
            }
            case AWAY -> {
                anchor = stands;
                heading = target == null ? mob.yaw() + 180
                        : Facing.yaw(stands.getX() - target.getLocation().getX(), stands.getZ() - target.getLocation().getZ());
            }
            default -> {
                if (target == null) {
                    return null;
                }
                anchor = target.getLocation();
                heading = switch (cue.to()) {
                    case BEHIND -> anchor.getYaw() + 180;
                    case FRONT -> anchor.getYaw();
                    default -> (float) (random.getAsDouble() * 360);
                };
            }
        }
        for (int turn : TURNS) {
            double r = Math.toRadians(heading + turn);
            double x = anchor.getX() - Math.sin(r) * cue.distance(), z = anchor.getZ() + Math.cos(r) * cue.distance();
            Location at = landing(probe, mob, x, anchor.getY(), z, target, stands);
            if (at != null && probe.block(anchor.getWorld(), chest(anchor), chest(at)) == null) {
                return at;
            }
        }
        return null;
    }

    private static Vector chest(Location feet) {
        return feet.toVector().add(new Vector(0, 1, 0));
    }

    private static Location landing(WorldProbe probe, MobInstance mob, double x, double y, double z, LivingEntity target,
            Location from) {
        World world = from.getWorld();
        if (!probe.loaded(world, x, z)) {
            return null;
        }
        Double floor = probe.floor(world, x, y + UP, z, UP + DOWN);
        if (floor == null) {
            return null;
        }
        Ai.Move move = mob.definition().ai().move();
        double feet = move.flies() ? floor + move.height() : floor;
        if (!mob.allows(from.getX(), from.getY(), from.getZ(), x, feet, z)
                || !probe.free(world, Shift.body(mob, x, feet, z))) {
            return null;
        }
        float yaw = target == null ? mob.yaw() : Facing.yaw(target.getLocation().getX() - x, target.getLocation().getZ() - z);
        return new Location(world, x, feet, z, yaw, 0);
    }
}
