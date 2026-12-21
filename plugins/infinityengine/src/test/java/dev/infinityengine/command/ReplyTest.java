package dev.infinityengine.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ReplyTest {

    @Test
    void oneLineOfJsonStartingWithIe() {
        String line = Reply.ok().with("id", "8db45665").with("at", Map.of("x", 0.5)).line();
        assertEquals("IE {\"ok\":true,\"id\":\"8db45665\",\"at\":{\"x\":0.5}}", line);
        assertEquals("IE {\"ok\":false,\"error\":\"no mob called x\"}", Reply.error("no mob called x").line());
    }

    @Test
    void neverOverFourKilobytes() {
        String big = "é".repeat(3000);
        String line = Reply.ok().with("items", List.of(big)).line();
        assertTrue(line.getBytes(StandardCharsets.UTF_8).length <= Reply.MAX_BYTES, line.length() + " bytes");
        assertTrue(line.contains("use a page number"));
    }
}
