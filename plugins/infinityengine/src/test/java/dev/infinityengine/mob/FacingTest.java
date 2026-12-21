package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class FacingTest {

    @Test
    void yawMatchesMinecraft() {
        assertEquals(0, Facing.yaw(0, 1), 1e-4);    // +z is south, yaw 0
        assertEquals(90, Facing.yaw(-1, 0), 1e-4);  // -x is west, yaw 90
        assertEquals(-90, Facing.yaw(1, 0), 1e-4);
        assertEquals(180, Math.abs(Facing.yaw(0, -1)), 1e-4);
    }

    @Test
    void turnsTheShortWayAndNoFurtherThanAllowed() {
        assertEquals(9, Facing.toward(0, 90, 9), 1e-4);
        assertEquals(-9, Facing.toward(0, -90, 9), 1e-4);
        assertEquals(-171, Facing.toward(170, -150, 19), 1e-4); // across +-180, not the long way
        assertEquals(30, Facing.toward(25, 30, 9), 1e-4);      // stops on the target, no overshoot
        assertEquals(20, Facing.difference(350, 10), 1e-4);
    }
}
