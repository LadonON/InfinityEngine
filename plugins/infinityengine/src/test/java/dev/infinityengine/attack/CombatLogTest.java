package dev.infinityengine.attack;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class CombatLogTest {

    @Test
    void keepsOnlyTheLastFiftyHits() {
        CombatLog log = new CombatLog();
        for (int i = 0; i < 500; i++) {
            log.add(new CombatLog.Hit(i, "m", "sweep", 0, "p" + i, 8, 20, 12));
        }
        assertEquals(50, log.all().size(), "the log is a ring, not a leak");
        assertEquals(450, log.all().get(0).tick(), "oldest kept");
        assertEquals(499, log.all().get(49).tick(), "newest last");
    }
}
