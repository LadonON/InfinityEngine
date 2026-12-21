package dev.infinityengine.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class SendQueueTest {

    private final List<String> sent = Collections.synchronizedList(new ArrayList<>());

    @Test
    void sendsInOrderOnItsOwnThread() {
        SendQueue queue = new SendQueue();
        List<Thread> threads = Collections.synchronizedList(new ArrayList<>());
        for (String what : List.of("show", "move", "close")) {
            queue.add(() -> {
                sent.add(what);
                threads.add(Thread.currentThread());
            });
        }
        assertEquals(List.of(), sent, "nothing goes out before the tick ends");
        queue.shutdown();
        assertEquals(List.of("show", "move", "close"), sent);
        assertEquals(1, threads.stream().distinct().count());
        assertNotEquals(Thread.currentThread(), threads.getFirst());
    }

    @Test
    void oneFailureDoesNotStopTheRest() {
        SendQueue queue = new SendQueue();
        queue.add(() -> {
            throw new IllegalStateException("the player left");
        });
        queue.add(() -> sent.add("next"));
        queue.flush();
        queue.add(() -> sent.add("next tick"));
        queue.shutdown();
        assertEquals(List.of("next", "next tick"), sent);
    }

    @Test
    void anErrorDoesNotStopLaterTicks() throws InterruptedException {
        SendQueue queue = new SendQueue();
        CountDownLatch later = new CountDownLatch(1);
        queue.add(() -> {
            throw new NoSuchMethodError("another BetterModel version");
        });
        queue.flush();
        Thread.sleep(50);
        queue.add(later::countDown);
        queue.flush();
        assertTrue(later.await(2, TimeUnit.SECONDS), "sent without a shutdown to push it out");
        queue.shutdown();
    }

    @Test
    void shutdownEndsTheThread() {
        var sender = Executors.newSingleThreadScheduledExecutor();
        new SendQueue(sender).shutdown();
        assertTrue(sender.isTerminated());
    }
}
