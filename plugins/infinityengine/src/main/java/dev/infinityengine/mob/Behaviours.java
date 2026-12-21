package dev.infinityengine.mob;

import dev.infinityengine.define.Ai;
import dev.infinityengine.mob.MobInstance.State;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;

/**
 * What a mob does besides attacking (Doc.md 8.6): keeping its distance, running when hurt, and wandering,
 * patrolling or going home when there is no one to fight. Each is a block under {@code ai} in mob.yml.
 * Main thread only.
 */
final class Behaviours {
    /** Closer than this a mob with no keep-distance stops walking and waits for an attack to come off cooldown. */
    private static final double STAND_OFF = 3.0;
    /** Near enough to a spot it was going to. */
    private static final double ARRIVED = 1.0;
    /** Ticks it tries to walk home before it gives up for a while. */
    private static final int WAY_HOME = 600;
    private static final int HOME_RETRY = 200;
    /** Ticks without a way out before a running mob turns to fight. */
    private static final int CORNERED = 10;

    private final Mover mover;

    Behaviours(Mover mover) {
        this.mover = mover;
    }

    // ---- with a target

    /** Between attacks: closes in, or keeps the distance mob.yml asks for. */
    void engage(MobInstance mob, LivingEntity target, double distance, long now) {
        Ai ai = mob.definition().ai();
        Location to = target.getLocation();
        if (ai.move().mode() == Ai.Mode.FLY) {
            mover.circle(mob, to, target, now);
            return;
        }
        Location from = mob.entity().getLocation();
        float face = Facing.yaw(to.getX() - from.getX(), to.getZ() - from.getZ());
        Ai.KeepDistance keep = ai.keepDistance();
        if (distance > (keep == null ? STAND_OFF : keep.max())) {
            mover.toward(mob, to, target, 1, now);
            return;
        }
        if (keep != null && distance < keep.min()) {
            float away = mover.escape(mob, face + 180, now);
            if (!Float.isNaN(away) && mover.slide(mob, away, face, 1, target, now)) {
                return;
            }
        } else if (keep != null && keep.strafe() > 0) {
            Moving m = mob.moving();
            if (now >= m.switchSideAt) {
                m.side = -m.side;
                m.switchSideAt = now + Math.round(keep.switchTicks() * (0.5 + ThreadLocalRandom.current().nextDouble()));
            }
            if (mover.slide(mob, face + 90 * m.side, face, keep.strafe(), target, now)) {
                return;
            }
            m.switchSideAt = now; // a wall: the other way next tick
        }
        mover.halt(mob, now);
        mob.turn(face, ai.turnSpeed() / 20);
        mover.hold(mob, target, now);
    }

    /** Starts running if it is hurt enough and hasn't just run. */
    boolean flee(MobInstance mob, long now) {
        Ai.Retreat retreat = mob.definition().ai().retreat();
        Moving m = mob.moving();
        if (retreat == null || now < m.retreatReadyAt
                || mob.entity().getHealth() >= retreat.below() * mob.definition().stats().health()) {
            return false;
        }
        mover.halt(mob, now);
        m.retreatUntil = now + retreat.ticks();
        m.retreatReadyAt = m.retreatUntil + retreat.cooldownTicks();
        m.cornered = 0;
        mob.state(State.RETREAT, now);
        return true;
    }

    /** Runs from {@code target}, facing where it goes, until its time is up or it has nowhere to go. */
    void retreat(MobInstance mob, LivingEntity target, long now) {
        Ai.Retreat retreat = mob.definition().ai().retreat();
        Moving m = mob.moving();
        if (target == null || now >= m.retreatUntil || m.cornered >= CORNERED) {
            mover.halt(mob, now);
            mob.state(State.CHASE, now);
            return;
        }
        Location from = mob.entity().getLocation();
        Location to = target.getLocation();
        float way = mover.escape(mob, Facing.yaw(from.getX() - to.getX(), from.getZ() - to.getZ()), now);
        boolean ran = !Float.isNaN(way) && mover.slide(mob, way, way, retreat.speed(), target, now);
        m.cornered = ran ? 0 : m.cornered + 1;
    }

    // ---- without one

    /** One tick with no one to fight. */
    void idle(MobInstance mob, long now) {
        Ai ai = mob.definition().ai();
        Moving m = mob.moving();
        heal(mob, now);
        if (ai.returnHome() != null && now >= m.returnReadyAt && strayed(mob)) {
            mover.halt(mob, now);
            m.leg = null;
            mob.state(State.RETURN, now);
            return;
        }
        if (mob.state() == State.CHASE || mob.state() == State.RETREAT) {
            mover.halt(mob, now);
            mob.state(State.IDLE, now);
        }
        if (ai.wander() != null) {
            roam(mob, State.WANDER, ai.wander().speed(), now);
        } else if (ai.patrol() != null) {
            roam(mob, State.PATROL, ai.patrol().speed(), now);
        } else if (ai.move().mode() == Ai.Mode.FLY) {
            mover.circle(mob, mob.home(), null, now);
        } else {
            mover.hold(mob, null, now);
        }
    }

    /** Further from home than anything it does without a target takes it. */
    private static boolean strayed(MobInstance mob) {
        Ai ai = mob.definition().ai();
        double roams = 0;
        if (ai.wander() != null) {
            roams = ai.wander().radius();
        } else if (ai.patrol() != null) {
            roams = ai.patrol().reach();
        } else if (ai.move().mode() == Ai.Mode.FLY) {
            roams = ai.move().circle() * 2;
        }
        Location at = mob.entity().getLocation();
        return mob.fromHome(at.getX(), at.getZ()) > roams + 2;
    }

    /** Walks one leg of a wander or patrol, or stands between two. */
    private void roam(MobInstance mob, State state, double speed, long now) {
        Moving m = mob.moving();
        if (mob.state() != state) {
            mob.state(state, now);
            m.leg = null;
            m.pauseUntil = now + pause(mob);
        }
        if (m.leg == null) {
            if (now < m.pauseUntil) {
                mover.hold(mob, null, now);
                return;
            }
            m.leg = state == State.WANDER ? spot(mob) : point(mob);
            double blocksPerTick = Math.max(0.01, mob.definition().walkSpeed() * speed / 20);
            m.legUntil = now + 60 + Math.round(2 * flat(mob.entity().getLocation(), m.leg) / blocksPerTick);
        }
        boolean there = flat(mob.entity().getLocation(), m.leg) <= ARRIVED;
        if (!there && now < m.legUntil && mover.toward(mob, m.leg, null, speed, now)) {
            return;
        }
        mover.halt(mob, now);
        m.leg = null;
        m.pauseUntil = now + pause(mob);
        if (state == State.PATROL) {
            nextPoint(mob.definition().ai().patrol(), m); // reached or not: a blocked point is skipped
        }
    }

    private static int pause(MobInstance mob) {
        Ai ai = mob.definition().ai();
        return ai.wander() == null ? ai.patrol().pauseTicks()
                : ThreadLocalRandom.current().nextInt(ai.wander().minPauseTicks(), ai.wander().maxPauseTicks() + 1);
    }

    private static Location spot(MobInstance mob) {
        var random = ThreadLocalRandom.current();
        double angle = random.nextDouble(2 * Math.PI);
        double r = mob.definition().ai().wander().radius() * Math.sqrt(random.nextDouble()); // even over the disc
        Location to = mob.home().add(Math.cos(angle) * r, 0, Math.sin(angle) * r);
        if (mob.arena() != null) {
            double[] in = mob.arena().nearest(to.getX(), to.getY(), to.getZ(), mob.definition().hitbox().width() / 2,
                    mob.definition().hitbox().height());
            to.set(in[0], in[1], in[2]);
        }
        return to;
    }

    private static Location point(MobInstance mob) {
        Ai.Point p = mob.definition().ai().patrol().points().get(mob.moving().point);
        return mob.home().add(p.x(), p.y(), p.z());
    }

    static void nextPoint(Ai.Patrol patrol, Moving m) {
        int count = patrol.points().size();
        if (count == 1) {
            return;
        }
        if (patrol.back() && (m.point + m.pointStep >= count || m.point + m.pointStep < 0)) {
            m.pointStep = -m.pointStep;
        }
        m.point = Math.floorMod(m.point + m.pointStep, count);
    }

    /** Walks home, ignoring everyone. */
    void goHome(MobInstance mob, long now) {
        Ai.ReturnHome tie = mob.definition().ai().returnHome();
        heal(mob, now);
        mob.target(null);
        Location at = mob.entity().getLocation();
        boolean there = mob.fromHome(at.getX(), at.getZ()) <= ARRIVED;
        if (!there && now - mob.stateSince() < WAY_HOME) {
            mover.toward(mob, mob.home(), null, tie.speed(), now);
            return;
        }
        mover.halt(mob, now);
        if (there) {
            mob.face(mob.home().getYaw());
        } else {
            mob.moving().returnReadyAt = now + HOME_RETRY;
        }
        mob.state(State.IDLE, now);
    }

    /** Once a second, so a healing boss sends one health update a second and not twenty. */
    private static void heal(MobInstance mob, long now) {
        Ai.ReturnHome tie = mob.definition().ai().returnHome();
        Moving m = mob.moving();
        double full = mob.definition().stats().health();
        if (tie == null || tie.heal() <= 0 || now < m.healAt || mob.entity().getHealth() >= full) {
            return;
        }
        m.healAt = now + 20;
        mob.entity().setHealth(Math.min(full, mob.entity().getHealth() + tie.heal() * full));
    }

    private static double flat(Location a, Location b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }
}
