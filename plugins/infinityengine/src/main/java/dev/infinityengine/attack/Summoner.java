package dev.infinityengine.attack;

import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.timeline.SummonCue;
import java.util.function.Consumer;

/** Brings in the mobs other mobs summon, and keeps track of whose they are. Main thread only. */
public interface Summoner {
    /** Queues what {@code cue} asks for, as far as the limits allow. {@code skipped} hears about the rest. */
    void summon(MobInstance owner, SummonCue cue, Consumer<String> skipped);

    /** {@code owner} died: its summons die with it through {@code kill}, or are left on their own. */
    void ownerDied(MobInstance owner, Consumer<MobInstance> kill);

    void tick();

    /** For a runner with no summons. */
    Summoner NONE = new Summoner() {
        @Override
        public void summon(MobInstance owner, SummonCue cue, Consumer<String> skipped) {
            skipped.accept("summon " + cue.mob() + ": no summons here");
        }

        @Override
        public void ownerDied(MobInstance owner, Consumer<MobInstance> kill) {
        }

        @Override
        public void tick() {
        }
    };
}
