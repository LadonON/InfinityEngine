package dev.infinityengine.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class BossBarTextTest {

    private static int advance(String glyphs) {
        int total = 0;
        for (int i = 0; i < glyphs.length(); i++) {
            total += BossBarText.advanceOf(glyphs.charAt(i));
        }
        return total;
    }

    @Test
    void everyStateEndsAtTheSameAdvanceSoTheBarNeverShifts() {
        String[] names = {"Vaelen, the Tide", "Vaelen, the Drowned", "AB", "A VERY LONG BOSS NAME THAT IS CUT"};
        double[][] states = {{1, 1}, {0.65, 1}, {0.28, 1}, {0, 1}, {5, 1}, {1, 400}};
        for (String name : names) {
            for (double[] state : states) {
                assertEquals(BossBarText.TOTAL_ADVANCE, advance(BossBarText.glyphs(name, state[0], state[1])),
                        name + " at " + state[0]);
            }
        }
    }

    @Test
    void litSlotsFollowTheApprovedMockup() {
        assertEquals(20, BossBarText.litSegments(600, 600));
        assertEquals(13, BossBarText.litSegments(390, 600), "65 %");
        assertEquals(6, BossBarText.litSegments(168, 600), "28 %");
        assertEquals(0, BossBarText.litSegments(0, 600));
        assertEquals(0, BossBarText.litSegments(-5, 600));
        assertEquals(20, BossBarText.litSegments(900, 600), "clamped to full");
        assertEquals(0, BossBarText.litSegments(10, 0), "no max health");
    }

    @Test
    void glyphsHoldOneFrameTwoGemsAndTheLitFills() {
        String glyphs = BossBarText.glyphs("Vaelen, the Tide", 390, 600);
        assertEquals(1, count(glyphs, 0xF000), "frame");
        assertEquals(2, count(glyphs, 0xF002), "gems");
        assertEquals(13, count(glyphs, 0xF001), "fills");
        assertEquals(glyphs, plain(BossBarText.render("Vaelen, the Tide", 390, 600, 0xC0392B)),
                "render draws the same glyphs");
    }

    @Test
    void namesAreUppercasedFilteredAndCutAt27() {
        assertEquals("VAELEN, THE TIDE", BossBarText.cleanName("Vaelen, the Tide"));
        assertEquals("BOSS 12", BossBarText.cleanName("Boss★ {12}"));
        assertEquals("MOB", BossBarText.cleanName("@@@"));
        String cut = BossBarText.cleanName("abcdefghijklmnopqrstuvwxyz0123456789");
        assertEquals(27, cut.length());
        assertEquals("ABCDEFGHIJKLMNOPQRSTUVWXYZ0", cut);
    }

    @Test
    void renderIsOneComponentWithOpaqueGlyphs() {
        Component bar = BossBarText.render("Vaelen, the Tide", 600, 600, 0x8E44AD);
        assertFalse(bar.children().isEmpty());
        assertEquals(net.kyori.adventure.key.Key.key("infinityengine", "bossbar"), bar.style().font());
        assertTrue(bar.children().stream().allMatch(c -> c.color() != null), "every glyph part has its colour");
    }

    private static int count(String text, int codepoint) {
        int n = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == codepoint) {
                n++;
            }
        }
        return n;
    }

    private static String plain(Component component) {
        return PlainTextComponentSerializer.plainText().serialize(component);
    }

}
