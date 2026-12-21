package dev.infinityengine.define;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** What the model engine has loaded: each model's animations and their lengths in ticks, and its bones. */
public interface ModelCatalog {
    Optional<Map<String, Integer>> animations(String model);

    /** The model's bone names without their tags, or empty if the engine can't say; then bones go unchecked. */
    default Optional<Set<String>> boneNames(String model) {
        return Optional.empty();
    }

    /** The bones that get a hitbox of their own, named as in {@link #boneNames}, or empty if the engine can't say. */
    default Optional<Set<String>> hitboxBones(String model) {
        return Optional.empty();
    }
}
