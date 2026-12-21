package dev.infinityengine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class StepClockTest {

    private long now;
    private final StepClock clock = new StepClock(() -> now);

    private int tickAfter(double millis) {
        now += (long) (millis * 1_000_000);
        return clock.steps();
    }

    @Test
    void oneStepPerTickAtTwentyTps() {
        assertEquals(1, clock.steps());
        int total = 0;
        for (int i = 0; i < 100; i++) {
            total += tickAfter(50);
        }
        assertEquals(100, total);
    }

    @Test
    void jitterDoesNotAlternateZeroAndTwo() {
        clock.steps();
        for (int i = 0; i < 50; i++) {
            assertEquals(1, tickAfter(i % 2 == 0 ? 45 : 55), "tick " + i);
        }
    }

    @Test
    void tenTpsRunsTwoStepsPerTick() {
        clock.steps();
        int total = 0;
        for (int i = 0; i < 20; i++) {
            total += tickAfter(100);
        }
        assertEquals(40, total, "2 s of wall clock is 40 animation steps");
    }

    @Test
    void aLongStallCatchesUpOverSeveralTicks() {
        clock.steps();
        assertEquals(StepClock.MAX_CATCH_UP, tickAfter(7_000));
        assertEquals(140 - StepClock.MAX_CATCH_UP + 1, tickAfter(50));
        assertEquals(1, tickAfter(50));
    }

    @Test
    void aFastServerWaitsForTheAnimations() {
        clock.steps();
        int total = 0;
        for (int i = 0; i < 40; i++) {
            total += tickAfter(25); // 40 TPS for 1 s
        }
        assertEquals(21, total, "1 s is 20 steps; at most one step ahead");
    }
}
