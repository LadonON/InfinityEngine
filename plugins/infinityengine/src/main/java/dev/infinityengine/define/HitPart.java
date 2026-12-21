package dev.infinityengine.define;

import java.util.Set;

/**
 * How one hitbox bone takes hits (mob.yml {@code hitbox.parts}).
 *
 * @param damage what a hit there is multiplied by; 0 makes it immune
 * @param breaks what breaks it, or null if it can't break
 */
public record HitPart(double damage, Break breaks) {

    /**
     * @param health damage it takes, after armor, before it breaks
     * @param hide bones hidden once it is broken, with everything under them
     * @param effect the effect played where it was, or null
     * @param damageAfter the multiplier once broken, if its own bone still shows
     */
    public record Break(double health, Set<String> hide, String effect, double damageAfter) {
        public Break {
            hide = Set.copyOf(hide);
        }
    }

    public double multiplier(boolean broken) {
        return broken && breaks != null ? breaks.damageAfter() : damage;
    }
}
