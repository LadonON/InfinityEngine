package dev.infinityengine.engine;

import dev.infinityengine.define.LoopMode;
import dev.infinityengine.define.ModelCatalog;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.util.BoundingBox;

/**
 * Everything Infinity Engine asks of the model engine. Only {@link BetterModelEngine} implements it, and
 * nothing else imports BetterModel, so changing engine version is a one-class change (Doc.md 2.1).
 * Call every method on the main thread.
 */
public interface ModelEngine extends ModelCatalog {

    Set<String> models();

    /** Swaps in the bone paths read on the last refresh (see {@link Handle#bone}). */
    default void paths(BonePaths paths) {
    }

    /** How many bones (display entities) one copy of this model uses, or -1 if it isn't loaded. */
    int bones(String model);

    /**
     * Puts a model on an entity, or returns the one already there. The engine also restores models it
     * saved onto entities, so calling this for a restored entity must not add a second model.
     */
    Handle attach(Entity entity, String model, boolean sightTrace);

    /**
     * Puts a second model on an entity beside the one it has, hidden until {@link Handle#show}. A phase
     * change starts the next phase's model this way, playing the same animation, so it can take over
     * mid-animation without a jump.
     */
    Handle attachHidden(Entity entity, String model, boolean sightTrace);

    /** A model with no entity, for props and effects. It is not saved; the caller recreates it. */
    Handle place(Location location, String model, float scale);

    /**
     * As {@link #place} at full size, for a projectile: players get it, its moves and its end from
     * {@link #flush}, so it costs the main thread little however many players watch.
     */
    default Handle launch(Location location, String model) {
        return place(location, model, 1f);
    }

    /** Runs {@code send} with the next {@link #flush}, off the main thread, so it must not touch the Bukkit API. */
    default void send(Runnable send) {
        send.run();
    }

    /** Sends players the moves made since the last call. Call it at the end of every server tick. */
    default void flush() {
    }

    /** Sends what is left and stops. Call it last, after every model is closed. */
    default void shutdown() {
    }

    /** Called once per server tick: finishes poses that have reached their frame. */
    void tick();

    /**
     * Shows entity-free models to players in view range and takes them away from players who left.
     * BetterModel doesn't do this for models without an entity (proven in game 2026-12-15). New models
     * are shown at once by {@link #place}; this catches players who move.
     */
    void updateViewers();

    /** Removes every model the engine has on this entity, including any it restored on its own. */
    void detachAll(Entity entity);

    /** Asks {@code hits} about every hit on a hitbox bone, before the entity takes it. */
    default void onHit(PartHits hits) {
    }

    /** Decides what a hit on a hitbox bone does. Main thread. */
    @FunctionalInterface
    interface PartHits {
        /**
         * @param bone the bone's name without its tags, in lower case
         * @param attacker who caused it, or null
         * @return the damage the entity takes instead, or NaN to refuse the hit
         */
        double hit(Entity entity, String bone, Entity attacker, double damage);
    }

    /** Live model count and display count across the whole engine, not only ours. */
    Census census();

    record Census(int trackers, int displays) {
    }

    /** One live model. */
    interface Handle {
        String model();

        void play(String animation, LoopMode mode);

        /** As {@link #play(String, LoopMode)}, {@code speed} times as fast (1 is as authored). */
        default void play(String animation, LoopMode mode, double speed) {
            play(animation, mode);
        }

        /**
         * Plays {@code animation} once over whatever is playing: only the bones it has keyframes for move to
         * it, the rest carry on (modules/mobs/research/BetterModel 3.8.0 Animation Layering and Tints.md).
         */
        default void playOver(String animation) {
            play(animation, LoopMode.ONCE);
        }

        /** Multiplies the model's colours by {@code rgb}; 0xFFFFFF puts them back. */
        default void tint(int rgb) {
        }

        /** Stops one animation; others, such as idle, keep playing. */
        void stop(String animation);

        /** Stops every animation and freezes the model on {@code animation} at {@code tick}. */
        void pose(String animation, int tick);

        /**
         * Sets the text shown above the model on its nametag bone (a bone tagged {@code tag}, {@code mtag}
         * or {@code ptag}), always visible to the model's viewers. Returns false if the model has no such
         * bone. {@link Component#empty()} hides the text. Main thread.
         */
        default boolean nametag(Component text) {
            return false;
        }

        /** Hides these bones, with everything under them, and shows all the others. */
        default void hidden(Set<String> bones) {
        }

        /** Whether {@link #hidden} hides this bone, by its own name or one above it. */
        default boolean hides(String bone) {
            return false;
        }

        /** Draws the entity's equipment again on the bones that show it; call it after changing either hand. */
        default void refreshItems() {
        }

        /** Takes away the hitboxes of these bones and everything under them. */
        default void removeHitboxes(Set<String> bones) {
        }

        /** The hitboxes the model has in the world now, by bone. */
        default Map<String, BoundingBox> hitboxes() {
            return Map.of();
        }

        /** Undoes {@link #pose} and stops all animations. */
        void release();

        /** Shows a model started by {@link ModelEngine#attachHidden}. */
        void show();

        void moveTo(Location location);

        /**
         * Turns a model on an entity to {@code yaw} (Minecraft degrees) and keeps it there, whatever the
         * entity's own head and body do. Does nothing for a placed model, which faces its location.
         */
        void face(float yaw);

        void close();

        boolean closed();

        int displays();

        /**
         * Where bone {@code name} (without its tags, any case) is {@code tick} ticks into {@code animation}, with
         * the model standing at {@code base}; null if the model has no such bone. Read from the paths mobtool
         * baked ({@link BonePaths}); a bone without one falls back to BetterModel's own position, which is
         * fine for slow parts but meters off in a fast swing.
         */
        Location bone(String name, String animation, double tick, Location base);
    }
}
