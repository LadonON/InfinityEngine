package dev.infinityengine.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Sends a tick's model changes, particles and sounds from one background thread, in the order they were made.
 *
 * <p>BetterModel sends a moved model to its viewers one by one on the calling thread, and each send wakes a
 * network thread. With 25 players that was over half of what homing bolts cost the main thread. Particles
 * and sounds cost the same way. Only calls into BetterModel and packets already built belong here, never the
 * Bukkit API. Main thread, apart from the tasks themselves.
 */
final class SendQueue {

    private static final Logger LOGGER = Logger.getLogger("infinityengine");
    /** The thread looks for work this often. Waking it from the main thread took up to 0.4 ms a tick. */
    private static final int LOOK_EVERY_MS = 5;

    private final ScheduledExecutorService sender;
    private final Queue<List<Runnable>> due = new ConcurrentLinkedQueue<>();
    private List<Runnable> batch = new ArrayList<>();

    SendQueue() {
        this(Executors.newSingleThreadScheduledExecutor(
                Thread.ofPlatform().name("InfinityEngine sender").daemon().factory()));
    }

    SendQueue(ScheduledExecutorService sender) {
        this.sender = sender;
        sender.scheduleWithFixedDelay(this::sendDue, LOOK_EVERY_MS, LOOK_EVERY_MS, TimeUnit.MILLISECONDS);
    }

    void add(Runnable send) {
        batch.add(send);
    }

    /** Hands over everything added since the last call. */
    void flush() {
        if (!batch.isEmpty()) {
            due.add(batch);
            batch = new ArrayList<>();
        }
    }

    private void sendDue() {
        for (List<Runnable> sends = due.poll(); sends != null; sends = due.poll()) {
            sends.forEach(SendQueue::run);
        }
    }

    private static void run(Runnable send) {
        try {
            send.run();
        } catch (Throwable e) { // an Error too: one escaping would end the schedule for good
            LOGGER.log(Level.WARNING, "Could not send a model, particle or sound to its viewers", e);
        }
    }

    /** Sends what is left, so no model stays on a player's screen, and ends the thread. */
    void shutdown() {
        flush();
        sender.execute(this::sendDue);
        sender.shutdown();
        try {
            if (!sender.awaitTermination(2, TimeUnit.SECONDS)) {
                LOGGER.warning("Models were still being sent after 2 s; some may stay on screen until players rejoin");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
