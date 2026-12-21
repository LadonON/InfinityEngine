package dev.infinityengine.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class TrackerQueueTest {

    private boolean ticking;
    private final List<Runnable> nextTick = new ArrayList<>();
    private final List<String> done = new ArrayList<>();
    private final TrackerQueue queue = new TrackerQueue(() -> ticking, nextTick::add);

    private void tick() {
        List<Runnable> due = List.copyOf(nextTick);
        nextTick.clear();
        due.forEach(Runnable::run);
    }

    @Test
    void changesWaitForTheModelsOwnThread() {
        ticking = true;
        queue.run(() -> done.add("stop"));
        queue.run(() -> done.add("play"));
        assertEquals(List.of(), done);
        tick();
        assertEquals(List.of("stop", "play"), done);
    }

    @Test
    void changesApplyAtOnceWhileNobodySeesTheModel() {
        queue.run(() -> done.add("play"));
        assertEquals(List.of("play"), done);
    }

    @Test
    void aChangeLeftWaitingStillRunsBeforeLaterOnes() {
        ticking = true;
        queue.run(() -> done.add("first"));
        ticking = false; // the last viewer left before the next tick
        queue.run(() -> done.add("second"));
        tick();
        assertEquals(List.of("first", "second"), done);
    }

    @Test
    void aFailedChangeDoesNotStopTheRest() {
        ticking = true;
        queue.run(() -> {
            throw new NullPointerException("expected by this test");
        });
        queue.run(() -> done.add("play"));
        tick();
        assertEquals(List.of("play"), done);
    }
}
