package dev.infinityengine.define;

import java.util.HashSet;
import java.util.Set;

/**
 * What a mob holds and which of its bones are hidden, named without their tags and in lower case.
 * A hidden bone hides everything under it.
 */
public record Look(HeldItem right, HeldItem left, Set<String> hidden) {

    public static final Look PLAIN = new Look(HeldItem.NONE, HeldItem.NONE, Set.of());

    public Look {
        hidden = Set.copyOf(hidden);
    }

    public Look holding(HeldItem.Hand hand, HeldItem item) {
        return hand == HeldItem.Hand.RIGHT ? new Look(item, left, hidden) : new Look(right, item, hidden);
    }

    public Look hiding(Set<String> bones) {
        Set<String> all = new HashSet<>(hidden);
        all.addAll(bones);
        return new Look(right, left, all);
    }

    public Look showing(Set<String> bones) {
        Set<String> rest = new HashSet<>(hidden);
        rest.removeAll(bones);
        return new Look(right, left, rest);
    }
}
