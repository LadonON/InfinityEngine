package dev.infinityengine.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.timeline.SoundCue;
import java.lang.reflect.Proxy;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

class SoundPlayerTest {

    private ServerMock server;
    private WorldMock world;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        player = server.addPlayer();
        player.teleport(new Location(world, 0, 64, 0));
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** A model whose only bone, {@code paw}, stands at {@code paw}. */
    private static ModelEngine.Handle model(Location paw) {
        return (ModelEngine.Handle) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(),
                new Class<?>[] {ModelEngine.Handle.class},
                (proxy, method, args) -> method.getName().equals("bone") && "paw".equals(args[0]) ? paw.clone() : null);
    }

    private static SoundCue cue(String bone) {
        return new SoundCue(0, "minecraft:entity.ravager.step", 0.8f, 1.2f, bone, 0);
    }

    @Test
    void aSoundPlaysAtTheBoneAsAHostileSound() {
        SoundPlayer sounds = new SoundPlayer(0);
        Location feet = new Location(world, 0, 64, 0);
        Location paw = new Location(world, 1.5, 64.2, -2);

        assertTrue(sounds.play(cue("paw"), feet, model(paw), "walk", 7, "hound walk", 8));

        var heard = player.getHeardSounds();
        assertEquals(1, heard.size());
        assertEquals("minecraft:entity.ravager.step", heard.get(0).getSound());
        assertEquals(SoundCategory.HOSTILE, heard.get(0).getCategory());
        assertEquals(paw, heard.get(0).getLocation());
        assertEquals(0.8f, heard.get(0).getVolume());
        assertEquals(1.2f, heard.get(0).getPitch());
        var logged = sounds.log().get(0);
        assertEquals(7, logged.tick());
        assertEquals("hound walk", logged.source());
        assertEquals(8, logged.at(), "the tick of its animation");
        assertTrue(logged.atBone());
        assertEquals(1.5, logged.dx(), 1e-9);
        assertEquals(0.2, logged.dy(), 1e-9);
        assertEquals(-2, logged.dz(), 1e-9);
    }

    @Test
    void aMissingBoneFallsBackToTheFeet() {
        SoundPlayer sounds = new SoundPlayer(0);
        Location feet = new Location(world, 0, 64, 0);

        sounds.play(cue("tail"), feet, model(feet), "walk", 0, "hound walk", 0);
        sounds.play(cue("paw"), feet, null, "walk", 0, "hound walk", 0);

        assertEquals(feet, player.getHeardSounds().get(0).getLocation());
        assertEquals(feet, player.getHeardSounds().get(1).getLocation());
        assertFalse(sounds.log().get(0).atBone());
    }

    @Test
    void theCapCountsPerServerTick() {
        SoundPlayer sounds = new SoundPlayer(2);
        Location feet = new Location(world, 0, 64, 0);

        assertTrue(sounds.play(cue(null), feet, null, "walk", 5, "a", 0));
        assertTrue(sounds.play(cue(null), feet, null, "walk", 5, "b", 0));
        assertFalse(sounds.play(cue(null), feet, null, "walk", 5, "c", 0), "third in one tick");
        assertTrue(sounds.play(cue(null), feet, null, "walk", 6, "d", 0), "the next tick starts again");

        assertEquals(3, sounds.played());
        assertEquals(1, sounds.capped());
        assertEquals(3, player.getHeardSounds().size());
    }

    @Test
    void aRepeatingCueIsDueOnItsTickAndEveryPeriodAfter() {
        SoundCue hum = new SoundCue(10, "infinityengine:boss.hum", 1, 1, null, 5);
        assertFalse(hum.due(5));
        assertTrue(hum.due(10));
        assertFalse(hum.due(12));
        assertTrue(hum.due(15));
        assertTrue(hum.due(40));
        SoundCue once = new SoundCue(10, "infinityengine:boss.hum", 1, 1, null, 0);
        assertFalse(once.due(20));
    }
}
