package dev.infinityengine.timeline;

import dev.infinityengine.define.HeldItem;
import dev.infinityengine.define.Look;
import java.util.Set;

/** A change to what the mob holds or shows. Undone when the attack ends, unless {@link #keep}. */
public sealed interface LookCue extends Cue {
    boolean keep();

    Look apply(Look look);

    record Hold(int tick, HeldItem.Hand hand, HeldItem item, boolean keep) implements LookCue {
        @Override
        public Look apply(Look look) {
            return look.holding(hand, item);
        }
    }

    record Show(int tick, Set<String> bones, boolean keep) implements LookCue {
        public Show {
            bones = Set.copyOf(bones);
        }

        @Override
        public Look apply(Look look) {
            return look.showing(bones);
        }
    }

    record Hide(int tick, Set<String> bones, boolean keep) implements LookCue {
        public Hide {
            bones = Set.copyOf(bones);
        }

        @Override
        public Look apply(Look look) {
            return look.hiding(bones);
        }
    }
}
