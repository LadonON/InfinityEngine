package dev.infinityengine.attack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Which targets each damage window's on-hit effects have reached: each gets them once per window. */
final class OnHitLedger {
    private final Map<Integer, Set<UUID>> reached = new HashMap<>();

    /**
     * Whether window {@code index}'s on-hit effects are due on {@code target} now, and if so marks them
     * given. Not if the damage didn't land or the mob died from the exchange.
     */
    boolean due(int index, UUID target, boolean landed, boolean mobAlive) {
        return landed && mobAlive && reached.computeIfAbsent(index, i -> new HashSet<>()).add(target);
    }
}
