package dev.infinityengine.timeline;

import org.bukkit.Particle;

/**
 * Particles at {@code tick}: at {@code bone} of the model, or at {@code offset} from the mob's feet.
 * With {@code trailTicks} above 0 they are a trail: emitted every tick for that long, filled in along the
 * bone's path between ticks so a fast swing draws an arc.
 *
 * @param data what the particle needs (dust colour, block, item), already checked against it; null if none
 * @param spread how far each particle may land from the point, in blocks, on every axis
 * @param speed the particle's own speed ("extra" in the API)
 */
public record ParticleCue(int tick, Particle particle, Object data, int count, double spread, double speed,
        String bone, Offset offset, int trailTicks) implements Cue {
}
