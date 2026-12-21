package dev.infinityengine.fx;

import dev.infinityengine.timeline.SoundCue;
import java.util.List;
import java.util.function.Consumer;
import org.bukkit.Location;
import org.bukkit.entity.Player;

/** Sends a sound to the players the server itself would pick: within 16 blocks, or 16 x volume above 1. */
public final class SoundSender implements SoundPlayer.Emitter {
    private static final double RANGE = 16;

    private final Consumer<Runnable> sends;
    private final Packets packets = Packets.find();

    /** @param sends takes the sending itself, to run off the main thread at the end of the tick */
    public SoundSender(Consumer<Runnable> sends) {
        this.sends = sends;
    }

    @Override
    public void emit(SoundCue cue, Location at) {
        if (packets == null) {
            SoundPlayer.BUKKIT.emit(cue, at);
            return;
        }
        List<Player> near = Packets.near(at, RANGE * Math.max(1, cue.volume()));
        if (!near.isEmpty()) {
            sends.accept(packets.sound(cue, at, near));
        }
    }
}
