package dev.infinityengine.mob;

import dev.infinityengine.define.Ai;
import dev.infinityengine.define.Box;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/** Who a mob goes after (Doc.md 8.6, {@code ai.targeting}). Main thread only. */
final class Targeting {
    /** Ticks a hit is remembered for {@code pick: last-attacker}. */
    private static final int GRUDGE = 200;

    /** How far out of an arena a target still counts as in it, so a jump at the edge doesn't drop it. */
    private static final double EDGE = 1;

    private Targeting() {
    }

    /**
     * The mob's target now. It keeps the one it has while that is fair game, and looks for another when its
     * stick time is up. A summoned mob takes its summoner's target first. In a duel it never changes by itself.
     */
    static LivingEntity choose(MobInstance mob, long now) {
        Ai ai = mob.definition().ai();
        Moving m = mob.moving();
        if (m.orders != null && fair(mob, m.orders, ai.leashRange())) {
            mob.target(m.orders);
            return m.orders;
        }
        LivingEntity current = mob.target();
        if (current != null && !fair(mob, current, ai.leashRange())) {
            current = null;
        }
        if (current != null && (ai.targeting() == null || now - m.pickedAt < ai.targeting().stickTicks())) {
            return current;
        }
        Player next = pick(mob, now);
        m.pickedAt = now;
        mob.target(next != null ? next : current);
        return mob.target();
    }

    private static Player pick(MobInstance mob, long now) {
        Ai ai = mob.definition().ai();
        Moving m = mob.moving();
        Location at = mob.entity().getLocation();
        Ai.Pick how = ai.targeting() == null ? Ai.Pick.NEAREST : ai.targeting().pick();
        if (how == Ai.Pick.LAST_ATTACKER && m.attacker != null && now - m.attackedAt <= GRUDGE) {
            Player attacker = Bukkit.getPlayer(m.attacker);
            if (attacker != null && fair(mob, attacker, ai.leashRange())) {
                return attacker; // even from outside aggro range
            }
        }
        List<Player> candidates = new ArrayList<>();
        for (Player player : at.getWorld().getNearbyPlayers(at, ai.aggroRange())) {
            if (fair(mob, player, ai.aggroRange())) {
                candidates.add(player);
            }
        }
        if (candidates.isEmpty()) {
            return null;
        }
        return switch (how) {
            case RANDOM -> candidates.get(ThreadLocalRandom.current().nextInt(candidates.size()));
            case LOWEST_HEALTH -> candidates.stream().min(Comparator.comparingDouble(Player::getHealth)).orElse(null);
            case NEAREST, LAST_ATTACKER -> candidates.stream()
                    .min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(at))).orElse(null);
        };
    }

    /** Alive, in survival or adventure, within {@code range} of the mob and inside the mob's own range of home. */
    static boolean fair(MobInstance mob, LivingEntity target, double range) {
        if (!target.isValid() || target.isDead() || !target.getWorld().equals(mob.entity().getWorld())) {
            return false;
        }
        if (target instanceof Player p && !(p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)) {
            return false;
        }
        return inReach(mob, target) && target.getLocation().distanceSquared(mob.entity().getLocation()) <= range * range;
    }

    /** False for a target further from the mob's home than the mob goes, or outside its arena. */
    static boolean inReach(MobInstance mob, LivingEntity target) {
        var tie = mob.definition().ai().returnHome();
        Box arena = mob.arena();
        if (tie == null && arena == null) {
            return true;
        }
        Location at = target.getLocation();
        return at.getWorld().equals(mob.entity().getWorld())
                && (tie == null || mob.fromHome(at.getX(), at.getZ()) <= tie.range())
                && (arena == null || arena.contains(at.getX(), at.getY(), at.getZ(), EDGE));
    }
}
