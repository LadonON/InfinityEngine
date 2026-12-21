package dev.infinityengine.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.infinityengine.define.Phase;
import org.junit.jupiter.api.Test;

class HealthRulesTest {
    private static final Phase TWO = new Phase(300, "phase2", "phase_transition", 112, "transition", 40, true);

    @Test
    void aHitAboveTheThresholdIsAnOrdinaryHit() {
        var o = HealthRules.hit(600, 50, TWO);
        assertEquals(HealthRules.Kind.HURT, o.kind());
        assertEquals(550, o.health());
    }

    @Test
    void aHugeHitStopsAtTheThresholdInsteadOfSkippingThePhaseOrKilling() {
        var o = HealthRules.hit(400, 1000, TWO);
        assertEquals(HealthRules.Kind.PHASE, o.kind());
        assertEquals(300, o.health());
    }

    @Test
    void landingExactlyOnTheThresholdStartsThePhase() {
        assertEquals(HealthRules.Kind.PHASE, HealthRules.hit(310, 10, TWO).kind());
    }

    @Test
    void inTheLastPhaseALethalHitStartsTheDeath() {
        assertEquals(HealthRules.Kind.DIE, HealthRules.hit(12, 12, null).kind());
        assertEquals(HealthRules.Kind.HURT, HealthRules.hit(12, 11, null).kind());
    }
}
