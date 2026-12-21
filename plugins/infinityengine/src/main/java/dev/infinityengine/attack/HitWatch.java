package dev.infinityengine.attack;

import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;

/**
 * Tells whether a hit landed: not cancelled, and not taken whole by a shield. Damage that armour or
 * resistance soaks up still lands, as vanilla's own knockback does (seen in game with Resistance V,
 * 2026-12-18). {@code damage()} returns nothing, but Paper fires the damage event inside it, so a MONITOR
 * listener can tell (research/Hit Effects on Paper 26.3.md). Main thread only.
 */
public final class HitWatch implements Listener {
    private Entity watching;
    private boolean landed;

    /** Runs {@code hit}, which damages {@code target}, and returns whether the damage got through. */
    public boolean landed(Entity target, Runnable hit) {
        watching = target;
        landed = false;
        try {
            hit.run();
        } finally {
            watching = null;
        }
        return landed;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() == watching && !blocked(event)) {
            landed = true;
        }
    }

    // DamageModifier is deprecated with no replacement in 26.3; it is still how a shield block shows.
    @SuppressWarnings("deprecation")
    private static boolean blocked(EntityDamageEvent event) {
        var shield = EntityDamageEvent.DamageModifier.BLOCKING;
        return event.isApplicable(shield) && event.getDamage(shield) != 0 && event.getFinalDamage() <= 0;
    }
}
