package dev.infinityengine.ui;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.Style;
import net.kyori.adventure.text.format.TextColor;

/**
 * The glyph string behind a boss bar (layouts/boss_bar.layout.md). The bar is one Adventure boss bar
 * whose name is a single line in the resource pack font {@code infinityengine:bossbar}. The frame,
 * gems, fills and letters are glyphs; negative space glyphs move the cursor back so later glyphs draw
 * over the frame. Every state ends at the same advance (183 units = 182 GUI pixels plus the bitmap
 * font's 1-unit gap), so the client always centres the bar on the same column.
 *
 * <p>The glyph table is written by {@code tools/bossbar_art.py pack}; this class and the pack must come
 * from the same run.
 */
public final class BossBarText {

    /** Width of the bar art in GUI pixels. */
    public static final int WIDTH = 182;
    /** Health slots in the bar. */
    public static final int SEGMENTS = 20;
    /** Longest name shown; longer names are cut. */
    public static final int MAX_NAME = 27;
    /** Advance of every glyph in the title line: 182 pixels of frame plus the bitmap gap. */
    public static final int TOTAL_ADVANCE = 183;
    /** Advance of one letter cell: 5 pixels of art plus the bitmap gap. */
    static final int LETTER_ADVANCE = 6;
    private static final int IVORY = 0xEFE2C4;
    private static final int WHITE = 0xFFFFFF;
    private static final Style STYLE = Style.style()
            .font(Key.key("infinityengine", "bossbar"))
            .shadowColor(ShadowColor.none())
            .build();

    private record Glyph(int codepoint, int advance) {
    }

    private static final int SPACE_MIN;
    private static final int SPACE_MAX;
    private static final int SPACE_BASE;
    private static final int FRAME;
    private static final int FILL;
    private static final int GEM;
    private static final Map<Character, Glyph> LETTERS = new HashMap<>();

    static {
        try (InputStream in = BossBarText.class.getResourceAsStream("/bossbar-glyphs.txt")) {
            if (in == null) {
                throw new IllegalStateException("bossbar-glyphs.txt is missing from the plugin jar");
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            int spaceMin = 0;
            int spaceMax = 0;
            int base = 0;
            int frame = -1;
            int fill = -1;
            int gem = -1;
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] parts = line.trim().split("\\s+");
                switch (parts[0]) {
                    case "SPACE" -> {
                        spaceMin = Integer.parseInt(parts[1]);
                        spaceMax = Integer.parseInt(parts[2]);
                        base = Integer.parseInt(parts[3]);
                    }
                    case "FRAME" -> frame = Integer.parseInt(parts[1]);
                    case "FILL" -> fill = Integer.parseInt(parts[1]);
                    case "GEM" -> gem = Integer.parseInt(parts[1]);
                    case "GLYPH" -> LETTERS.put((char) Integer.parseInt(parts[1], 16),
                            new Glyph(Integer.parseInt(parts[2]), Integer.parseInt(parts[3])));
                    default -> throw new IllegalStateException("unknown line in bossbar-glyphs.txt: " + line);
                }
            }
            if (frame < 0 || fill < 0 || gem < 0) {
                throw new IllegalStateException("bossbar-glyphs.txt has no FRAME, FILL or GEM line");
            }
            if (base == 0 || spaceMin >= spaceMax) {
                throw new IllegalStateException("bossbar-glyphs.txt has no SPACE line");
            }
            // Keep the range so a cursor delta can be checked before it becomes a glyph.
            SPACE_MIN = spaceMin;
            SPACE_MAX = spaceMax;
            SPACE_BASE = base;
            FRAME = frame;
            FILL = fill;
            GEM = gem;
        } catch (IOException e) {
            throw new IllegalStateException("could not read bossbar-glyphs.txt", e);
        }
    }

    private BossBarText() {
    }

    /** Uppercases {@code raw}, drops characters the pixel font lacks and cuts the name to 27. Never empty. */
    public static String cleanName(String raw) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length() && out.length() < MAX_NAME; i++) {
            char c = Character.toUpperCase(raw.charAt(i));
            if (LETTERS.containsKey(c)) {
                out.append(c);
            }
        }
        String name = out.toString().strip();
        return name.isEmpty() ? "MOB" : name;
    }

    /**
     * Lit health slots: slot i is lit while {@code health / max > i / 20}. Full health lights all 20,
     * 65 % lights 13, 28 % lights 6, zero lights none.
     */
    public static int litSegments(double health, double max) {
        if (!(max > 0) || !(health > 0)) {
            return 0;
        }
        double progress = Math.min(1.0, health / max);
        int lit = 0;
        for (int i = 0; i < SEGMENTS; i++) {
            if (progress > (double) i / SEGMENTS) {
                lit++;
            }
        }
        return lit;
    }

    /** The glyph string for a bar: frame, gems, lit fill slots and the name, all in one line. */
    static String glyphs(String displayName, double health, double max) {
        String name = cleanName(displayName);
        int lit = litSegments(health, max);
        StringBuilder out = new StringBuilder();
        int cursor = 0;

        out.append((char) FRAME);
        cursor += TOTAL_ADVANCE;

        cursor = moveTo(out, cursor, 6);
        out.append((char) GEM);
        cursor += advanceOf(GEM);

        cursor = moveTo(out, cursor, WIDTH - 11);
        out.append((char) GEM);
        cursor += advanceOf(GEM);

        if (lit > 0) {
            cursor = moveTo(out, cursor, 2);
            for (int i = 0; i < lit; i++) {
                out.append((char) FILL);
                cursor += advanceOf(FILL);
            }
        }

        int nameLeft = (WIDTH - (LETTER_ADVANCE * name.length() - 1)) / 2;
        cursor = moveTo(out, cursor, nameLeft);
        for (int i = 0; i < name.length(); i++) {
            Glyph glyph = LETTERS.get(name.charAt(i));
            out.append((char) glyph.codepoint());
            cursor += glyph.advance();
            cursor = moveTo(out, cursor, cursor + (LETTER_ADVANCE - glyph.advance()));
        }

        moveTo(out, cursor, TOTAL_ADVANCE);
        return out.toString();
    }

    /** Returns the cursor moved to {@code target}, adding one space glyph for the whole distance. */
    private static int moveTo(StringBuilder out, int cursor, int target) {
        int delta = target - cursor;
        if (delta == 0) {
            return cursor;
        }
        if (delta < SPACE_MIN || delta > SPACE_MAX) {
            throw new IllegalStateException("boss bar needs a space of " + delta + " units; the font covers "
                    + SPACE_MIN + ".." + SPACE_MAX);
        }
        out.append((char) (SPACE_BASE + (delta - SPACE_MIN)));
        return target;
    }

    /** The cursor advance of one glyph, in font units. */
    static int advanceOf(int codepoint) {
        if (codepoint == FRAME) {
            return TOTAL_ADVANCE;
        }
        if (codepoint == FILL) {
            return 9;
        }
        if (codepoint == GEM) {
            return 6;
        }
        if (codepoint >= SPACE_BASE && codepoint <= SPACE_BASE + (SPACE_MAX - SPACE_MIN)) {
            return SPACE_MIN + (codepoint - SPACE_BASE);
        }
        for (Glyph glyph : LETTERS.values()) {
            if (glyph.codepoint() == codepoint) {
                return glyph.advance();
            }
        }
        throw new IllegalStateException("unknown glyph " + codepoint);
    }

    /** The Adventure name for a boss bar: every glyph coloured for its part, no shadow. */
    public static Component render(String displayName, double health, double max, int rgb) {
        String string = glyphs(displayName, health, max);
        List<Component> parts = new ArrayList<>();
        StringBuilder run = new StringBuilder();
        int runColour = -1;
        for (int i = 0; i < string.length(); i++) {
            char glyph = string.charAt(i);
            int colour = colourOf(glyph, rgb);
            if (runColour != -1 && colour != runColour) {
                parts.add(Component.text(run.toString()).color(TextColor.color(runColour)));
                run.setLength(0);
            }
            runColour = colour;
            run.append(glyph);
        }
        if (!run.isEmpty()) {
            parts.add(Component.text(run.toString()).color(TextColor.color(runColour)));
        }
        return Component.empty().style(STYLE).children(parts);
    }

    /** White for the frame, the phase colour for gems and fills, ivory for letters; spaces take no colour. */
    private static int colourOf(char glyph, int rgb) {
        int cp = glyph;
        if (cp == FRAME) {
            return WHITE;
        }
        if (cp == GEM || cp == FILL) {
            return rgb;
        }
        if (cp >= SPACE_BASE && cp <= SPACE_BASE + (SPACE_MAX - SPACE_MIN)) {
            return rgb; // a space never draws pixels, so any colour does
        }
        return IVORY;
    }
}
