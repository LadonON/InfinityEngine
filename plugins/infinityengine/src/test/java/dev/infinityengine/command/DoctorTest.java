package dev.infinityengine.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import org.junit.jupiter.api.Test;

class DoctorTest {
    @Test
    void houndFitsButAnOutdatedPackAndBadSettingsAreReported() {
        var warnings = new ArrayList<String>();
        IeCommand.compareModel(warnings, 1.07, 3.1, 3.75, 25, "abcd", 1.06, 3.12, 4.34, 25, "ABCD");
        assertTrue(warnings.isEmpty());
        IeCommand.compareModel(warnings, 2, 1, 1, 26, "abcd", 1.06, 3.12, 4.34, 25, "1234");
        assertEquals(4, warnings.size());
    }
}
