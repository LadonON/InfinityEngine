package dev.infinityengine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TickTimerTest {

    @Test
    void oneLongTickMovesTheAverageButNotTheMedian() {
        TickTimer timer = new TickTimer();
        for (int i = 0; i < 99; i++) {
            timer.record(100_000); // 100 us
        }
        timer.record(40_000_000); // a 40 ms GC pause inside the task

        assertEquals(100, timer.percentileMicros(50));
        assertEquals(100, timer.percentileMicros(95));
        assertEquals(40_000, timer.maxMicros());
        assertEquals(499, timer.averageMicros());
    }

    @Test
    void anEmptyTimerReadsZero() {
        assertEquals(0, new TickTimer().percentileMicros(50));
    }
}
