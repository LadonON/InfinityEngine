package dev.infinityengine.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class CoordinateTest {

    @Test
    void tildeIsRelativeToThePlayer() {
        assertEquals(120.0, IeCommand.coordinate("~", 120.0, "y"));
        assertEquals(122.5, IeCommand.coordinate("~2.5", 120.0, "y"));
        assertEquals(117.0, IeCommand.coordinate("~-3", 120.0, "y"));
        assertEquals(64.0, IeCommand.coordinate("64", 120.0, "y"));
    }

    @Test
    void tildeNeedsAPlayerAndNumbersMustParse() {
        assertThrows(RuntimeException.class, () -> IeCommand.coordinate("~", null, "x"));
        assertThrows(RuntimeException.class, () -> IeCommand.coordinate("~up", 1.0, "x"));
        assertEquals(5.0, IeCommand.coordinate("5", null, "x"));
    }
}
