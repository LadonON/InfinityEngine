package dev.infinityengine.engine;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

class BonePathsTest {
    /** Two ticks at 2 samples a tick: the bell moves 1 block along x per sample, then rises. */
    private static final BonePaths PATHS = BonePaths.of("Vaelen_Phase1", """
            {"format":1,"samples-per-tick":2,"source":"x","animations":{"slam":{"bell":
              [0,0,0, 1,0,0, 2,0,0, 2,1,0, 2,2,0]}}}
            """);

    @Test
    void readsBetweenSamplesAndHoldsTheEnds() {
        assertArrayEquals(new double[] {1.5, 0, 0}, PATHS.offset("vaelen_phase1", "slam", "BELL", 0.75), 1e-6);
        assertArrayEquals(new double[] {2, 1, 0}, PATHS.offset("vaelen_phase1", "slam", "bell", 1.5), 1e-6);
        assertArrayEquals(new double[] {2, 2, 0}, PATHS.offset("vaelen_phase1", "slam", "bell", 40), 1e-6);
        assertArrayEquals(new double[] {0, 0, 0}, PATHS.offset("vaelen_phase1", "slam", "bell", -3), 1e-6);
    }

    @Test
    void nothingBakedIsNull() {
        assertNull(PATHS.offset("vaelen_phase1", "slam", "tail", 0));
        assertNull(PATHS.offset("vaelen_phase1", "idle", "bell", 0));
        assertNull(PATHS.offset("hound", "slam", "bell", 0));
        assertNull(BonePaths.NONE.offset("vaelen_phase1", "slam", "bell", 0));
    }

    /** The hound's right front paw at its step, model frame (-1.31, 0.25, -1.38), as measured in game. */
    @Test
    void turnsTheModelToTheMobsFacing() {
        double[] paw = {-1.31, 0.25, -1.38};
        assertPlaced(1.31, 1.38, BonePaths.place(new Location(null, 0, 0, 0, 0, 0), paw));    // yaw 0: +z
        assertPlaced(-1.38, 1.31, BonePaths.place(new Location(null, 0, 0, 0, 90, 0), paw));  // yaw 90: -x
        assertPlaced(-1.31, -1.38, BonePaths.place(new Location(null, 0, 0, 0, 180, 0), paw));
    }

    private static void assertPlaced(double x, double z, Location at) {
        assertEquals(x, at.getX(), 1e-9);
        assertEquals(0.25, at.getY(), 1e-9);
        assertEquals(z, at.getZ(), 1e-9);
    }
}
