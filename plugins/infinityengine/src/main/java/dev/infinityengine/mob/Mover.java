package dev.infinityengine.mob;

import dev.infinityengine.attack.WorldProbe;
import dev.infinityengine.define.Ai;
import dev.infinityengine.define.Box;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.util.Vector;

/**
 * Takes mobs where their behaviour wants them, walking, flying, hovering or swimming (Doc.md 8.6). Every
 * step goes through {@link Ground} or {@link Shift}, which keep it out of walls and inside its range.
 * Main thread only.
 */
final class Mover {
    /** Ticks between new paths on a detour; the pathfinder keeps following the old one in between. */
    private static final int REPATH = 10;
    /** Facing further than this from where it is going, the mob turns on the spot before it walks on. */
    private static final double WALK_CONE = 45;
    /** Ticks the mob follows Paper's pathfinder once its straight walk is blocked. */
    private static final int DETOUR = 40;
    /** Ticks a blocked flying mob climbs before it tries another way. */
    private static final int CLIMB = 40;
    /** Ticks between looks at the floor below a flying mob. */
    private static final int LOOK_DOWN = 5;
    /** How far below its height a flying mob looks for a floor; past that it keeps its height. */
    private static final double DEEPEST = 24;
    /** Ways to turn from a blocked direction, nearest first. */
    private static final float[] TURNS = {0, 40, -40, 80, -80, 120, -120};
    /** A mob out of its arena by less than this is moved straight back in. */
    private static final double NUDGE = 0.5;

    private final WorldProbe probe;
    private final BiConsumer<MobInstance, Long> walk;
    private final Consumer<MobInstance> stopWalking;

    /** @param walk plays the mob's moving animation, if it isn't already */
    Mover(WorldProbe probe, BiConsumer<MobInstance, Long> walk, Consumer<MobInstance> stopWalking) {
        this.probe = probe;
        this.walk = walk;
        this.stopWalking = stopWalking;
    }

    /**
     * Goes towards {@code goal}, facing where it goes. {@code follow} is who stands there, if anyone, for the
     * pathfinder. False if it is stuck: blocked, and not on its way round.
     */
    boolean toward(MobInstance mob, Location goal, LivingEntity follow, double pace, long now) {
        Location from = mob.entity().getLocation();
        float want = Facing.yaw(goal.getX() - from.getX(), goal.getZ() - from.getZ());
        mob.pace(pace);
        double step = stepLength(mob);
        return switch (mob.definition().ai().move().mode()) {
            case FLY, HOVER -> {
                if (mob.turn(want, turnStep(mob)) > WALK_CONE) {
                    hold(mob, follow, now);
                    yield true;
                }
                yield fly(mob, want, step, follow, now);
            }
            case SWIM -> wet(mob) ? swim(mob, want, step, goal.getY(), now) : onFoot(mob, goal, follow, want, step, now);
            case WALK -> onFoot(mob, goal, follow, want, step, now);
        };
    }

    private boolean onFoot(MobInstance mob, Location goal, LivingEntity follow, float want, double step, long now) {
        Mob entity = mob.entity();
        Moving m = mob.moving();
        mob.airborne(false, now);
        if (now < m.detourUntil) {
            Location at = entity.getLocation();
            if (mob.fromHome(at.getX(), at.getZ()) <= range(mob)) {
                if ((now - mob.stateSince()) % REPATH == 0 || !entity.getPathfinder().hasPath()) {
                    path(mob, goal, follow);
                }
                mob.followEntity(turnStep(mob));
                walk.accept(mob, now);
                return true;
            }
            m.detourUntil = 0; // the way round leads out of its range
            entity.getPathfinder().stopPathfinding();
            return false;
        }
        entity.getPathfinder().stopPathfinding();
        if (mob.turn(want, turnStep(mob)) > WALK_CONE) {
            stopWalking.accept(mob); // turning on the spot
            return true;
        }
        if (Ground.step(probe, mob, mob.yaw(), step) >= step / 2
                || hop(mob, mob.yaw(), mob.definition().ai().move().jump(), now)) {
            walk.accept(mob, now);
            return true;
        }
        Location at = entity.getLocation();
        if (now < m.detourAgainAt || mob.fromHome(at.getX(), at.getZ()) > range(mob) - 1) {
            stopWalking.accept(mob);
            return false; // at the edge of its range or arena, where the pathfinder would walk on
        }
        m.detourUntil = now + DETOUR;
        path(mob, goal, follow);
        walk.accept(mob, now);
        return true;
    }

    private static void path(MobInstance mob, Location goal, LivingEntity follow) {
        if (follow != null) {
            mob.entity().getPathfinder().moveTo(follow, mob.speed());
        } else {
            mob.entity().getPathfinder().moveTo(goal, mob.speed());
        }
    }

    private static double range(MobInstance mob) {
        var tie = mob.definition().ai().returnHome();
        return tie == null ? Double.MAX_VALUE : tie.range();
    }

    /** Blocks it moves in one tick at its pace now. */
    private static double stepLength(MobInstance mob) {
        return mob.definition().walkSpeed() * mob.speed() / 20;
    }

    private static double turnStep(MobInstance mob) {
        return mob.definition().ai().turnSpeed() / 20;
    }

    // ---- its arena

    /**
     * Holds a mob in its arena against what the plugin doesn't move itself: knockback, falls and Paper's pathfinder.
     * The server moves it after this runs, so it is stopped a step before the edge, and put back if it got out anyway.
     */
    void contain(MobInstance mob, long now) {
        if (mob.arena() == null) {
            return;
        }
        Location at = mob.entity().getLocation();
        Moving m = mob.moving();
        Vector v = mob.entity().getVelocity();
        boolean walks = now < m.detourUntil;
        // A pathfinder's velocity is read after friction has halved it; the step to come is about twice as long.
        double ahead = walks ? 2.5 : 1;
        boolean inside = mob.outside(at.getX(), at.getY(), at.getZ()) == 0;
        if (inside && mob.outside(at.getX() + v.getX() * ahead, at.getY() + Math.max(0, v.getY()), at.getZ() + v.getZ() * ahead) == 0) {
            if ((m.stood == null || m.stood.distanceSquared(at) > 0.25) && stands(mob, at)) {
                m.stood = at;
            }
            return;
        }
        if (walks) {
            m.detourUntil = 0;
            m.detourAgainAt = now + DETOUR;
            mob.entity().getPathfinder().stopPathfinding();
        }
        if (inside) {
            mob.entity().setVelocity(new Vector(0, Math.min(0, v.getY()), 0));
            return;
        }
        Location to = wayBack(mob, at);
        to.setYaw(mob.yaw());
        to.setPitch(0);
        mob.entity().setVelocity(new Vector());
        mob.entity().teleport(to);
    }

    /** The nearest spot inside that it can stand on, where it last stood, or home: the first that will do. */
    private Location wayBack(MobInstance mob, Location at) {
        double[] p = mob.arena().nearest(at.getX(), at.getY(), at.getZ(), mob.definition().hitbox().width() / 2,
                mob.definition().hitbox().height());
        Location nearest = new Location(at.getWorld(), p[0], p[1], p[2]);
        // Paper walks it closer to a wall than its hitbox allows. A nudge along that wall is fine, room or not.
        if (mob.outside(at.getX(), at.getY(), at.getZ()) < NUDGE && grounded(mob, nearest)) {
            return nearest;
        }
        Location stood = mob.moving().stood;
        for (Location spot : new Location[] {nearest, stood, mob.home()}) {
            if (spot != null && mob.outside(spot.getX(), spot.getY(), spot.getZ()) == 0 && stands(mob, spot)) {
                return spot.clone();
            }
        }
        return nearest;
    }

    /** Whether it has room at {@code at} and, unless it flies, a floor below that is in its arena. */
    private boolean stands(MobInstance mob, Location at) {
        return grounded(mob, at) && probe.free(at.getWorld(), Shift.body(mob, at.getX(), at.getY(), at.getZ()));
    }

    private boolean grounded(MobInstance mob, Location at) {
        double top = at.getY() + Ground.STEP_UP;
        return probe.loaded(at.getWorld(), at.getX(), at.getZ()) && (mob.definition().ai().move().flies()
                || probe.floor(at.getWorld(), at.getX(), top, at.getZ(), top - mob.arena().minY() + 0.01) != null);
    }

    // ---- jumping

    /** Starts a jump onto a ledge right ahead, at most {@code highest} blocks up. False if there is none to land on. */
    private boolean hop(MobInstance mob, float heading, double highest, long now) {
        if (highest <= Ground.STEP_UP) {
            return false;
        }
        Location from = mob.entity().getLocation();
        World world = from.getWorld();
        double r = Math.toRadians(heading), dx = -Math.sin(r), dz = Math.cos(r);
        double furthest = mob.definition().hitbox().width() + 1;
        for (double d = 0.25; d <= furthest; d += 0.25) {
            double x = from.getX() + dx * d, z = from.getZ() + dz * d;
            if (!probe.loaded(world, x, z)) {
                return false;
            }
            // From a hair above the highest ledge: a hit at the very start means a wall taller than that.
            Double ledge = probe.floor(world, x, from.getY() + highest + 0.05, z, highest - Ground.STEP_UP);
            if (ledge != null && !mob.allows(from.getX(), from.getY(), from.getZ(), x, ledge, z)) {
                return false;
            }
            if (ledge == null || ledge > from.getY() + highest + 0.01 || !probe.free(world, Shift.body(mob, x, ledge, z))) {
                continue;
            }
            double rise = ledge - from.getY();
            int ticks = (int) Math.max(8, Math.ceil(4 + 4 * rise));
            mob.moving().hop = new Moving.Hop(from.getY(), d, rise, heading, now, ticks);
            mob.airborne(true, now);
            return true;
        }
        return false;
    }

    /** Carries on a jump. True while there is one, and nothing else should move the mob. */
    boolean hopping(MobInstance mob, long now) {
        Moving.Hop hop = mob.moving().hop;
        if (hop == null) {
            return false;
        }
        double p = Math.min(1, (now - hop.start) / (double) hop.ticks);
        Shift shift = new Shift(probe, mob);
        shift.up(hop.y + hop.height(p) - mob.entity().getLocation().getY());
        hop.travelled += shift.across(hop.heading, hop.forward(p) - hop.travelled);
        shift.commit();
        if (p >= 1) {
            mob.moving().hop = null;
            mob.airborne(false, now);
        }
        return true;
    }

    // ---- in the air

    private boolean fly(MobInstance mob, float heading, double step, LivingEntity target, long now) {
        Moving m = mob.moving();
        Shift shift = new Shift(probe, mob);
        boolean climbing = now < m.climbUntil;
        double rose = shift.up(climbing ? mob.definition().ai().move().climb() : climbTo(mob, target, now));
        boolean ok = shift.across(heading, step) >= step / 2;
        if (ok) {
            m.climbUntil = 0;
        } else if (m.climbUntil == 0) {
            m.climbUntil = now + CLIMB; // over it
            ok = true;
        } else if (climbing && rose > 0) {
            ok = true;
        } else {
            m.climbUntil = 0;
            float way = open(mob, heading); // under a roof, or too high: round it
            ok = !Float.isNaN(way) && shift.across(way, step) >= step / 2;
        }
        shift.commit();
        walk.accept(mob, now);
        return ok;
    }

    /** How far up or down to go this tick to keep its height above the floor, or above its target if that is higher. */
    private double climbTo(MobInstance mob, LivingEntity target, long now) {
        Moving m = mob.moving();
        Location at = mob.entity().getLocation();
        Ai.Move move = mob.definition().ai().move();
        if (Double.isNaN(m.altitude) || now % LOOK_DOWN == 0) {
            Double floor = probe.floor(at.getWorld(), at.getX(), at.getY() + 0.1, at.getZ(), move.height() + DEEPEST);
            double base = floor == null ? at.getY() - move.height() : floor;
            if (target != null) {
                base = Math.max(base, target.getLocation().getY());
            }
            m.altitude = base + move.height();
        }
        double off = m.altitude - at.getY();
        return Math.abs(off) < 0.05 ? 0 : Math.max(-move.climb(), Math.min(move.climb(), off));
    }

    /** Flies round {@code centre}, always forward, easing in or out to its circle. */
    void circle(MobInstance mob, Location centre, LivingEntity target, long now) {
        Moving m = mob.moving();
        mob.pace(1);
        double step = stepLength(mob);
        double radius = mob.definition().ai().move().circle();
        Location at = mob.entity().getLocation();
        double dx = at.getX() - centre.getX(), dz = at.getZ() - centre.getZ();
        double distance = Math.hypot(dx, dz);
        float outward = distance < 0.1 ? mob.yaw() : Facing.yaw(dx, dz);
        // 90 degrees from outward is along the circle; it leans in when outside it and out when inside.
        double lean = Math.max(-80, Math.min(80, (distance - radius) / radius * 90));
        mob.turn((float) (outward + m.side * (90 + lean)), turnStep(mob));
        if (!fly(mob, mob.yaw(), step, target, now)) {
            m.side = -m.side;
        }
    }

    // ---- in water

    private boolean wet(MobInstance mob) {
        Location at = mob.entity().getLocation();
        return probe.water(at.getWorld(), at.getX(), at.getY() + mob.waterline(), at.getZ());
    }

    private boolean swims(MobInstance mob) {
        return mob.definition().ai().move().mode() == Ai.Mode.SWIM && wet(mob);
    }

    private boolean swim(MobInstance mob, float want, double step, double goalY, long now) {
        mob.moving().detourUntil = 0;
        mob.entity().getPathfinder().stopPathfinding();
        mob.airborne(true, now);
        mob.entity().setRemainingAir(mob.entity().getMaximumAir());
        boolean facing = mob.turn(want, turnStep(mob)) <= WALK_CONE;
        double climb = mob.definition().ai().move().climb();
        Shift shift = new Shift(probe, mob);
        shift.up(Math.max(-climb, Math.min(climb, goalY - mob.entity().getLocation().getY())), true);
        double moved = facing ? shift.across(mob.yaw(), step, true) : step;
        shift.commit();
        walk.accept(mob, now);
        // The shore: its feet hang below the surface, so the bank is a ledge.
        return moved >= step / 2
                || hop(mob, mob.yaw(), Math.max(mob.definition().ai().move().jump(), mob.waterline() + 1.1), now)
                || Ground.step(probe, mob, mob.yaw(), step) > 0;
    }

    // ---- moving one way and facing another

    /** Moves along {@code heading} while turning to face {@code face}. False if something is in the way. */
    boolean slide(MobInstance mob, float heading, float face, double pace, LivingEntity target, long now) {
        mob.moving().detourUntil = 0;
        mob.entity().getPathfinder().stopPathfinding();
        mob.pace(pace);
        double step = stepLength(mob);
        mob.turn(face, turnStep(mob));
        boolean wet = swims(mob);
        double moved;
        if (wet || mob.definition().ai().move().flies()) {
            mob.airborne(true, now);
            Shift shift = new Shift(probe, mob);
            if (!wet) {
                shift.up(climbTo(mob, target, now));
            }
            moved = shift.across(heading, step, wet);
            shift.commit();
        } else {
            mob.airborne(false, now);
            moved = Ground.step(probe, mob, heading, step);
        }
        if (moved < step / 2) {
            return false;
        }
        walk.accept(mob, now);
        return true;
    }

    /** The direction nearest {@code want} with a block of room, or NaN if it is cornered. Looked for every few ticks. */
    float escape(MobInstance mob, float want, long now) {
        Moving m = mob.moving();
        if (now >= m.escapeUntil || Float.isNaN(m.escape)) {
            m.escape = open(mob, want);
            m.escapeUntil = now + 5;
        }
        return m.escape;
    }

    private float open(MobInstance mob, float want) {
        boolean wet = swims(mob);
        for (float turn : TURNS) {
            double room = wet || mob.definition().ai().move().flies()
                    ? new Shift(probe, mob).across(want + turn, 1, wet) : Ground.room(probe, mob, want + turn, 1);
            if (room >= 0.99) {
                return want + turn;
            }
        }
        return Float.NaN;
    }

    // ---- standing

    /** Stays where it is. In the air it keeps its height, and in water it floats. */
    void hold(MobInstance mob, LivingEntity target, long now) {
        switch (mob.definition().ai().move().mode()) {
            case FLY, HOVER -> {
                Shift shift = new Shift(probe, mob);
                shift.up(climbTo(mob, target, now));
                shift.commit();
            }
            case SWIM -> mob.airborne(wet(mob), now);
            case WALK -> {
            }
        }
    }

    /** Ends whatever way it was moving: the pathfinder, a jump, the walk. */
    void halt(MobInstance mob, long now) {
        Moving m = mob.moving();
        m.detourUntil = 0;
        m.climbUntil = 0;
        if (m.hop != null) {
            m.hop = null;
            mob.airborne(false, now);
        }
        mob.entity().getPathfinder().stopPathfinding();
        stopWalking.accept(mob);
    }
}
