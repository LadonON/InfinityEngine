package dev.infinityengine.engine;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Runs changes to one model's animations on the thread that ticks the model, in the order they were made.
 *
 * <p>BetterModel 3.8.0's animate() and stopAnimation() also tick the model, on the calling thread and
 * without a lock. Called from the main thread while the model's own thread is ticking, they change the
 * packet list that is being sent, and the player it is sent to is kicked with a
 * ConcurrentModificationException.
 */
final class TrackerQueue {

    private static final Logger LOGGER = Logger.getLogger("infinityengine");

    private final Queue<Runnable> changes = new ConcurrentLinkedQueue<>();
    private final BooleanSupplier ticking;
    private final Consumer<Runnable> nextTick;

    /**
     * @param ticking whether the model's thread is running; it stops while nobody sees the model
     * @param nextTick runs a task on that thread at the model's next tick
     */
    TrackerQueue(BooleanSupplier ticking, Consumer<Runnable> nextTick) {
        this.ticking = ticking;
        this.nextTick = nextTick;
    }

    void run(Runnable change) {
        changes.add(change);
        if (ticking.getAsBoolean()) {
            nextTick.accept(this::runAll);
        } else {
            runAll();
        }
    }

    private synchronized void runAll() {
        Runnable change;
        while ((change = changes.poll()) != null) {
            try {
                change.run();
            } catch (RuntimeException e) {
                // Let through, this would end BetterModel's repeating task and freeze the model for good.
                LOGGER.log(Level.WARNING, "Could not change a model's animation", e);
            }
        }
    }
}
