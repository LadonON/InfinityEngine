package dev.infinityengine.fx;

import com.destroystokyo.paper.ParticleBuilder;
import dev.infinityengine.timeline.ParticleCue;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/**
 * Sends particles to the players within {@code animation-range}, the same players who see the model move.
 * The server on its own sends only within 32 blocks, so the spawn is forced and the players chosen here
 * (research/Particles on Paper 26.3.md). One packet per player, however many particles it carries.
 */
public final class ParticleSender implements ParticlePlayer.Emitter {
    private final double range;
    private final Consumer<Runnable> sends;
    private final Packets packets = Packets.find();

    /** @param sends takes the sending itself, to run off the main thread at the end of the tick */
    public ParticleSender(double range, Consumer<Runnable> sends) {
        this.range = range;
        this.sends = sends;
    }

    @Override
    @SuppressWarnings("removal") // Paper 26.3's extra(double) delegates to speed(double).
    public void emit(ParticleCue cue, Location at) {
        List<Player> near = Packets.near(at, range);
        if (near.isEmpty()) {
            return;
        }
        if (packets != null) {
            sends.accept(packets.particle(cue, at, near));
            return;
        }
        double spread = cue.spread();
        new ParticleBuilder(cue.particle())
                .location(at)
                .receivers(near)
                .count(cue.count())
                .offset(spread, spread, spread)
                .extra(cue.speed())
                .data(cue.data())
                .force(true)
                .spawn();
    }
}
