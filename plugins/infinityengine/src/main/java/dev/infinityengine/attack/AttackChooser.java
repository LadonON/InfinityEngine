package dev.infinityengine.attack;

import dev.infinityengine.define.AttackRules;
import java.util.Map;
import java.util.function.DoubleSupplier;

/** Picks the next attack from those that fit right now, weighted by their {@code weight}. Pure logic. */
public final class AttackChooser {
    private AttackChooser() {
    }

    /**
     * @param readyAt the tick each attack's cooldown ends; attacks missing from it are ready
     * @param random a number in [0, 1)
     * @return the attack's name, or null if none fits
     */
    public static String choose(Map<String, AttackRules> rules, double distance, int phase, long now,
            Map<String, Long> readyAt, DoubleSupplier random) {
        double total = 0;
        for (var e : rules.entrySet()) {
            if (fits(e.getKey(), e.getValue(), distance, phase, now, readyAt)) {
                total += e.getValue().weight();
            }
        }
        if (total <= 0) {
            return null;
        }
        double pick = random.getAsDouble() * total;
        String last = null;
        for (var e : rules.entrySet()) {
            if (fits(e.getKey(), e.getValue(), distance, phase, now, readyAt)) {
                last = e.getKey();
                pick -= e.getValue().weight();
                if (pick < 0) {
                    return last;
                }
            }
        }
        return last; // rounding
    }

    private static boolean fits(String name, AttackRules rule, double distance, int phase, long now, Map<String, Long> readyAt) {
        return rule.fits(distance, phase) && now >= readyAt.getOrDefault(name, Long.MIN_VALUE);
    }
}
