package dev.infinityengine.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.timeline.Offset;
import dev.infinityengine.timeline.ParticleCue;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ParticlePlayerTest {
    private final List<Location> sent = new ArrayList<>();
    private final AtomicInteger animationTick = new AtomicInteger(10);
    private final AtomicReference<Location> feet = new AtomicReference<>(new Location(null, 0, 64, 0, 0, 0));
    private ParticlePlayer particles;

    /** A model whose {@code tip} bone is at x = the animation tick it is asked about, 2 blocks up. */
    private static final ModelEngine.Handle MODEL = (ModelEngine.Handle) Proxy.newProxyInstance(
            ModelEngine.class.getClassLoader(), new Class<?>[] {ModelEngine.Handle.class},
            (proxy, method, args) -> method.getName().equals("bone") && "tip".equals(args[0])
                    ? new Location(null, (double) args[2], 66, 0) : null);

    private ParticlePlayer.Source source() {
        return new ParticlePlayer.Source("vaelen", feet::get, MODEL, "slam", animationTick::get);
    }

    private static ParticleCue cue(String bone, int count, int trailTicks) {
        return new ParticleCue(10, Particle.END_ROD, null, count, 0, 0, bone, new Offset(2, 0, 1), trailTicks);
    }

    @BeforeEach
    void setUp() {
        particles = new ParticlePlayer(0, (cue, at) -> sent.add(at));
    }

    @Test
    void aBurstAtTheBoneOrBesideTheMob() {
        particles.start(cue("tip", 1, 0), this, source(), 100);
        particles.start(cue(null, 1, 0), this, source(), 100);
        assertEquals(10, sent.get(0).getX(), 1e-9);
        assertEquals(66, sent.get(0).getY(), 1e-9);
        // Offset [2 forward, 0 right, 1 up] for a mob facing +z (yaw 0).
        assertEquals(0, sent.get(1).getX(), 1e-9);
        assertEquals(65, sent.get(1).getY(), 1e-9);
        assertEquals(2, sent.get(1).getZ(), 1e-9);
        particles.tick(101);
        assertEquals(2, sent.size(), "a burst doesn't repeat");
    }

    @Test
    void aTrailFillsInTheBonesPathBetweenTicksAndEnds() {
        particles.start(cue("tip", 1, 2), this, source(), 100);
        animationTick.set(11);
        particles.tick(101);
        animationTick.set(12);
        particles.tick(102);
        animationTick.set(13);
        particles.tick(103);

        List<Double> xs = sent.stream().map(Location::getX).toList();
        assertEquals(List.of(10.0, 10.25, 10.5, 10.75, 11.0, 11.25, 11.5, 11.75, 12.0), xs);
        assertEquals(0, particles.trails());
    }

    @Test
    void aTrailEndsWithItsMobOrItsAttack() {
        particles.start(cue("tip", 1, 20), this, source(), 100);
        Object other = new Object();
        particles.start(cue("tip", 1, 20), other, source(), 100);
        particles.stop(other);
        assertEquals(1, particles.trails());

        feet.set(null);
        animationTick.set(11);
        particles.tick(101);
        assertEquals(0, particles.trails(), "the mob is gone");
    }

    @Test
    void eachMobHasABudgetASecond() {
        particles = new ParticlePlayer(10, (cue, at) -> sent.add(at));
        for (int i = 0; i < 4; i++) {
            particles.start(cue("tip", 3, 0), this, source(), 100);
        }
        assertEquals(3, sent.size(), "3 + 3 + 3 fit in 10; a fourth would make 12");
        assertEquals(9, particles.spawned());
        assertEquals(3, particles.capped());

        particles.tick(120); // a new second
        particles.start(cue("tip", 3, 0), this, source(), 121);
        assertEquals(4, sent.size());
    }
}
