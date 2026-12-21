package dev.infinityengine.define;

import dev.infinityengine.timeline.SoundCue;
import java.util.List;

/**
 * One effect a mob can spawn: a model, the animation it plays, how long it lives, and the sounds it makes
 * while it lives (timed from its start).
 */
public record EffectDefinition(String id, String model, String animation, int lifeTicks, Anchor anchor,
        List<SoundCue> sounds) {

    public EffectDefinition {
        sounds = List.copyOf(sounds);
    }

    public EffectDefinition(String id, String model, String animation, int lifeTicks, Anchor anchor) {
        this(id, model, animation, lifeTicks, anchor, List.of());
    }
}
