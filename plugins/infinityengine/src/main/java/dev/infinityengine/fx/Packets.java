package dev.infinityengine.fx;

import dev.infinityengine.timeline.ParticleCue;
import dev.infinityengine.timeline.SoundCue;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;

/**
 * The server's own particle and sound packets, so another thread can send them (checked on Paper 26.3). The
 * Bukkit calls send to each player from the main thread, and every send there wakes a network thread.
 *
 * <p>{@link #particle} and {@link #sound} build the packet, on the main thread. What they return only sends it,
 * and may run on any thread.
 */
final class Packets {
    private static final Logger LOGGER = Logger.getLogger("infinityengine");

    private final MethodHandle particleOptions;
    private final MethodHandle particlePacket;
    private final MethodHandle soundName;
    private final MethodHandle soundPacket;
    private final Object hostile;
    private final MethodHandle connection;
    private final MethodHandle send;

    private Packets() throws Throwable {
        var lookup = MethodHandles.publicLookup();
        Class<?> options = Class.forName("net.minecraft.core.particles.ParticleOptions");
        particleOptions = lookup.findStatic(Class.forName("org.bukkit.craftbukkit.CraftParticle"),
                "createParticleParam", MethodType.methodType(options, Particle.class, Object.class));
        particlePacket = lookup.findConstructor(
                Class.forName("net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket"),
                MethodType.methodType(void.class, options, boolean.class, boolean.class,
                        double.class, double.class, double.class,
                        float.class, float.class, float.class, float.class, int.class));

        Class<?> id = Class.forName("net.minecraft.resources.Identifier");
        Class<?> event = Class.forName("net.minecraft.sounds.SoundEvent");
        Class<?> holder = Class.forName("net.minecraft.core.Holder");
        Class<?> source = Class.forName("net.minecraft.sounds.SoundSource");
        MethodHandle parse = lookup.findStatic(id, "parse", MethodType.methodType(id, String.class));
        MethodHandle named = lookup.findStatic(event, "createVariableRangeEvent", MethodType.methodType(event, id));
        MethodHandle direct = lookup.findStatic(holder, "direct", MethodType.methodType(holder, Object.class));
        soundName = MethodHandles.filterReturnValue(MethodHandles.filterReturnValue(parse, named),
                direct.asType(MethodType.methodType(holder, event)));
        soundPacket = lookup.findConstructor(
                Class.forName("net.minecraft.network.protocol.game.ClientboundSoundPacket"),
                MethodType.methodType(void.class, holder, source, double.class, double.class, double.class,
                        float.class, float.class, long.class));
        hostile = lookup.findStatic(source, "valueOf", MethodType.methodType(source, String.class))
                .invoke(SoundCategory.HOSTILE.name());

        Class<?> player = Class.forName("net.minecraft.server.level.ServerPlayer");
        Class<?> game = Class.forName("net.minecraft.server.network.ServerGamePacketListenerImpl");
        MethodHandle getHandle = lookup.findVirtual(Class.forName("org.bukkit.craftbukkit.entity.CraftPlayer"),
                "getHandle", MethodType.methodType(player));
        connection = MethodHandles.filterReturnValue(getHandle, lookup.findGetter(player, "connection", game));
        send = lookup.findVirtual(game, "send",
                MethodType.methodType(void.class, Class.forName("net.minecraft.network.protocol.Packet")));
    }

    /** @return null if this server's internals are different; callers then use the Bukkit calls */
    static Packets find() {
        try {
            return new Packets();
        } catch (Throwable e) {
            LOGGER.log(Level.WARNING, "Particles and sounds will be sent from the main thread: "
                    + "this server's packets are different", e);
            return null;
        }
    }

    /** The players within {@code range} blocks. A world has far fewer players than a chunk scan has entities. */
    static List<Player> near(Location at, double range) {
        List<Player> near = new ArrayList<>();
        for (Player player : at.getWorld().getPlayers()) {
            double dx = player.getX() - at.getX(), dy = player.getY() - at.getY(), dz = player.getZ() - at.getZ();
            if (dx * dx + dy * dy + dz * dz <= range * range) {
                near.add(player);
            }
        }
        return near;
    }

    Runnable particle(ParticleCue cue, Location at, List<Player> players) {
        try {
            float spread = (float) cue.spread();
            // true: shown beyond 32 blocks. false: the player's own "minimal particles" setting still counts.
            Object packet = particlePacket.invoke(particleOptions.invoke(cue.particle(), cue.data()), true, false,
                    at.getX(), at.getY(), at.getZ(), spread, spread, spread, (float) cue.speed(), cue.count());
            return to(players, packet);
        } catch (Throwable e) {
            throw new IllegalStateException("Could not build a " + cue.particle() + " particle", e);
        }
    }

    Runnable sound(SoundCue cue, Location at, List<Player> players) {
        try {
            Object packet = soundPacket.invoke(soundName.invoke(cue.sound()), hostile, at.getX(), at.getY(),
                    at.getZ(), cue.volume(), cue.pitch(), ThreadLocalRandom.current().nextLong());
            return to(players, packet);
        } catch (Throwable e) {
            throw new IllegalStateException("Could not build the sound " + cue.sound(), e);
        }
    }

    private Runnable to(List<Player> players, Object packet) throws Throwable {
        List<Object> connections = new ArrayList<>(players.size());
        for (Player player : players) {
            connections.add(connection.invoke(player));
        }
        return () -> connections.forEach(to -> deliver(to, packet));
    }

    private void deliver(Object to, Object packet) {
        try {
            send.invoke(to, packet);
        } catch (Throwable e) {
            throw new IllegalStateException("Could not send a packet", e);
        }
    }
}
