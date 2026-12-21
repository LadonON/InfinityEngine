package dev.infinityengine.define;

import java.util.ArrayList;
import java.util.List;

/**
 * One spawns/&lt;id&gt;.yml (Doc.md 8.8): which mob appears, where, what sets it off, and the arena it is kept in.
 *
 * @param count mobs each trigger asks for
 * @param limit how many of them may be alive at once
 * @param respawnSeconds how long a dead one's place stays empty
 * @param arena box its mobs can't leave, or null
 */
public record SpawnDefinition(String id, String mob, Place place, Triggers triggers, int count, int limit,
        int respawnSeconds, Conditions conditions, Box arena) {

    /** Where they appear: at the point, in {@code box}, or within {@code radius} of the point. */
    public record Place(String world, double x, double y, double z, float yaw, Box box, double radius) {
        public boolean exact() {
            return box == null && radius == 0;
        }
    }

    public record BlockAt(int x, int y, int z) {
    }

    /**
     * What sets it off, besides the command.
     *
     * @param enterRadius a player coming this close to the place; 0 if unused
     * @param enterBox a player coming into this box, or null
     * @param everyTicks 0 for no timer
     * @param redstone a block that gets powered, or null
     */
    public record Triggers(double enterRadius, Box enterBox, int everyTicks, BlockAt redstone) {
        public static final Triggers NONE = new Triggers(0, null, 0, null);

        public boolean entering() {
            return enterRadius > 0 || enterBox != null;
        }

        public List<String> names() {
            List<String> names = new ArrayList<>();
            if (entering()) {
                names.add("player-enters");
            }
            if (everyTicks > 0) {
                names.add("timer");
            }
            if (redstone != null) {
                names.add("redstone");
            }
            return names;
        }
    }

    /**
     * What must be true when it is set off.
     *
     * @param fromTime world time it may spawn from, up to {@code toTime}; may wrap past midnight. Equal means any time
     * @param minPlayers players within {@code within} blocks of the place, in survival or adventure
     */
    public record Conditions(int fromTime, int toTime, int minPlayers, int maxPlayers, double within) {
        public static final Conditions NONE = new Conditions(0, 0, 0, Integer.MAX_VALUE, 0);

        public boolean timeFits(long time) {
            if (fromTime <= toTime) {
                return fromTime == toTime || (time >= fromTime && time < toTime);
            }
            return time >= fromTime || time < toTime;
        }

        public boolean countsPlayers() {
            return minPlayers > 0 || maxPlayers < Integer.MAX_VALUE;
        }
    }
}
