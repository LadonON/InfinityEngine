package dev.infinityengine.timeline;

import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;

/** The cues of one animation, sorted by tick. Immutable; a {@link Cursor} walks it. */
public record Timeline(List<Cue> cues) {
    public static final Timeline EMPTY = new Timeline(List.of());

    public Timeline {
        cues = cues.stream().sorted(Comparator.comparingInt(Cue::tick)).toList();
    }

    public Cursor cursor() {
        return new Cursor();
    }

    /** Fires each cue exactly once, on the first call whose tick has reached it. */
    public final class Cursor {
        private int next;

        public void advanceTo(int tick, Consumer<Cue> fire) {
            while (next < cues.size() && cues.get(next).tick() <= tick) {
                fire.accept(cues.get(next++));
            }
        }
    }
}
