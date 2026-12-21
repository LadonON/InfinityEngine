package dev.infinityengine.attack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.infinityengine.define.AttackRules;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AttackChooserTest {
    private static final Map<String, AttackRules> RULES = new LinkedHashMap<>();

    static {
        RULES.put("sweep", new AttackRules(0, 5, 80, Set.of(1, 2), 1));
        RULES.put("lunge", new AttackRules(2, 7, 100, Set.of(1, 2), 1));
        RULES.put("dash", new AttackRules(6, 18, 200, Set.of(2), 1));
    }

    @Test
    void onlyAttacksInRangeAndPhaseAreChosen() {
        assertEquals("sweep", AttackChooser.choose(RULES, 1, 1, 0, Map.of(), () -> 0.99));
        assertEquals("lunge", AttackChooser.choose(RULES, 6.5, 1, 0, Map.of(), () -> 0.99));
        assertNull(AttackChooser.choose(RULES, 10, 1, 0, Map.of(), () -> 0.5), "the dash is phase 2 only");
        assertEquals("dash", AttackChooser.choose(RULES, 10, 2, 0, Map.of(), () -> 0.5));
    }

    @Test
    void attacksOnCooldownWait() {
        Map<String, Long> ready = Map.of("sweep", 200L);
        assertEquals("lunge", AttackChooser.choose(RULES, 3, 1, 199, ready, () -> 0.0));
        assertNull(AttackChooser.choose(RULES, 1, 1, 199, ready, () -> 0.0), "only the sweep reaches, and it waits");
        assertEquals("sweep", AttackChooser.choose(RULES, 1, 1, 200, ready, () -> 0.0));
    }

    @Test
    void weightsSplitTheChoice() {
        Map<String, AttackRules> rules = new LinkedHashMap<>();
        rules.put("light", new AttackRules(0, 5, 0, Set.of(1), 1));
        rules.put("heavy", new AttackRules(0, 5, 0, Set.of(1), 3));
        assertEquals("light", AttackChooser.choose(rules, 1, 1, 0, Map.of(), () -> 0.24));
        assertEquals("heavy", AttackChooser.choose(rules, 1, 1, 0, Map.of(), () -> 0.26));
    }
}
