package dev.infinityengine.define;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.bukkit.configuration.ConfigurationSection;

/** Turns spawns/&lt;id&gt;.yml into a {@link SpawnDefinition}, or a list of everything wrong with it. */
public final class SpawnParser {
    private static final double MAX_RADIUS = 64, MAX_NEAR = 128, MAX_SIDE = 256, FARTHEST = 3e7;
    private static final int MAX_COUNT = 12, MAX_LIMIT = 50, MAX_PLAYERS = 1000;
    private static final int DAY_SECONDS = 86_400, MONTH_SECONDS = 30 * DAY_SECONDS;
    /** World times. Morning and evening belong to the day, so day or night always holds. */
    private static final int DUSK = 13_000, DAWN = 23_000;

    public record Result(SpawnDefinition definition, List<String> errors) {
        public boolean ok() {
            return errors.isEmpty();
        }
    }

    private final Function<String, Optional<MobDefinition>> mobs;

    public SpawnParser(Function<String, Optional<MobDefinition>> mobs) {
        this.mobs = mobs;
    }

    public Result parse(ConfigurationSection yaml, String id, String file) {
        Reader reader = new Reader(yaml, file);
        SpawnDefinition definition = reader.read(id);
        return new Result(reader.errors.isEmpty() ? definition : null, List.copyOf(reader.errors));
    }

    private final class Reader {
        private final ConfigurationSection yaml;
        private final String file;
        private final List<String> errors = new ArrayList<>();

        Reader(ConfigurationSection yaml, String file) {
            this.yaml = yaml;
            this.file = file;
        }

        private void error(String key, String message) {
            errors.add(file + ": " + key + ": " + message);
        }

        SpawnDefinition read(String id) {
            if (!id.matches("[a-z0-9_]+")) {
                error("file name", "it is the spawn's id: lowercase letters, digits and _, got " + id);
            }
            onlyKeys(yaml, "", Set.of("mob", "where", "when", "count", "limit", "respawn", "conditions", "arena"));
            String name = yaml.getString("mob", "");
            MobDefinition mob = mobs.apply(name).orElse(null);
            if (mob == null) {
                error("mob", name.isEmpty() ? "missing: the id of the mob to spawn" : "no mob called " + name + " is loaded");
            }
            SpawnDefinition.Place place = place();
            Box arena = yaml.contains("arena") ? box("arena", yaml.get("arena")) : null;
            if (arena != null && mob != null && place != null) {
                fits(arena, mob, place);
            }
            int count = whole(yaml, "", "count", 1, 1, MAX_COUNT);
            if (count > 1 && place != null && place.exact()) {
                error("count", "more than one would stand inside each other at a point; use center and radius, or a box");
            }
            return new SpawnDefinition(id, name, place, triggers(arena), count, whole(yaml, "", "limit", count, 1, MAX_LIMIT),
                    whole(yaml, "", "respawn", 0, 0, MONTH_SECONDS), conditions(), arena);
        }

        private void fits(Box arena, MobDefinition mob, SpawnDefinition.Place place) {
            double width = mob.hitbox().width(), height = mob.hitbox().height();
            if (!arena.holds(width, height)) {
                error("arena", "too small for " + mob.id() + ", which is " + width + " wide and " + height + " high");
            } else if (place.exact() && arena.excess(place.x(), place.y(), place.z(), width / 2, height) > 0) {
                error("arena", mob.id() + " doesn't fit inside it at where.point");
            } else if (!place.exact() && !arena.contains(place.x(), place.y(), place.z(), 0)) {
                error("arena", "the middle of where is outside it");
            }
        }

        // ---- where

        private SpawnDefinition.Place place() {
            ConfigurationSection where = section(yaml, "", "where", "world, and one of point, box or center with radius");
            if (where == null) {
                if (!yaml.contains("where")) {
                    error("where", "missing: world, and one of point, box or center with radius");
                }
                return null;
            }
            onlyKeys(where, "where.", Set.of("world", "point", "yaw", "box", "center", "radius"));
            String world = where.getString("world", "");
            if (world.isEmpty()) {
                error("where.world", "missing: the world's name");
            }
            List<String> kinds = List.of("point", "box", "center").stream().filter(where::contains).toList();
            if (kinds.size() != 1) {
                error("where", "needs exactly one of point, box or center with radius");
                return null;
            }
            String kind = kinds.getFirst();
            if (kind.equals("center") != where.contains("radius")) {
                error("where.radius", "goes with center, and center needs it");
                return null;
            }
            if (!kind.equals("point") && where.contains("yaw")) {
                error("where.yaw", "only for a point; elsewhere each mob faces a random way");
            }
            if (kind.equals("box")) {
                Box b = box("where.box", where.get("box"));
                return b == null ? null : new SpawnDefinition.Place(world, b.centerX(), b.centerY(), b.centerZ(), 0, b, 0);
            }
            double[] at = corner("where." + kind, where.get(kind));
            double yaw = number("where.yaw", where.get("yaw", 0), -360, 360);
            double radius = kind.equals("center") ? number("where.radius", where.get("radius"), 1, MAX_RADIUS) : 0;
            return at == null ? null : new SpawnDefinition.Place(world, at[0], at[1], at[2], (float) yaw, null, radius);
        }

        // ---- when

        private SpawnDefinition.Triggers triggers(Box arena) {
            ConfigurationSection when = section(yaml, "", "when",
                    "player-enters, timer and redstone; leave it out for only /ie spawns trigger");
            if (when == null) {
                return SpawnDefinition.Triggers.NONE;
            }
            onlyKeys(when, "when.", Set.of("player-enters", "timer", "redstone"));
            double radius = 0;
            Box box = null;
            Object enters = when.get("player-enters");
            if ("arena".equals(enters)) {
                box = arena;
                if (!yaml.contains("arena")) {
                    error("when.player-enters", "there is no arena in this file");
                }
            } else if (enters instanceof List<?>) {
                box = box("when.player-enters", enters);
            } else if (enters != null) {
                radius = number("when.player-enters", enters, 1, MAX_NEAR);
            }
            int every = when.contains("timer") ? Ticks.of(number("when.timer", when.get("timer"), 1, DAY_SECONDS)) : 0;
            double[] block = when.contains("redstone") ? corner("when.redstone", when.get("redstone")) : null;
            return new SpawnDefinition.Triggers(radius, box, every, block == null ? null : new SpawnDefinition.BlockAt(
                    (int) Math.floor(block[0]), (int) Math.floor(block[1]), (int) Math.floor(block[2])));
        }

        // ---- conditions

        private SpawnDefinition.Conditions conditions() {
            ConfigurationSection c = section(yaml, "", "conditions", "time and players");
            if (c == null) {
                return SpawnDefinition.Conditions.NONE;
            }
            onlyKeys(c, "conditions.", Set.of("time", "players"));
            int from = 0, to = 0;
            Object time = c.get("time");
            if ("day".equals(time)) {
                from = DAWN;
                to = DUSK;
            } else if ("night".equals(time)) {
                from = DUSK;
                to = DAWN;
            } else if (time instanceof List<?> span && span.size() == 2) {
                from = (int) number("conditions.time[0]", span.get(0), 0, 23_999);
                to = (int) number("conditions.time[1]", span.get(1), 0, 23_999);
                if (from == to) {
                    error("conditions.time", "the two times are the same; leave it out for any time");
                }
            } else if (time != null) {
                error("conditions.time", "expected day, night or [from, to] in world ticks, got " + time);
            }
            ConfigurationSection players = section(c, "conditions.", "players", "min, max and within");
            if (players == null) {
                return new SpawnDefinition.Conditions(from, to, 0, Integer.MAX_VALUE, 0);
            }
            onlyKeys(players, "conditions.players.", Set.of("min", "max", "within"));
            int min = whole(players, "conditions.players.", "min", 0, 0, MAX_PLAYERS);
            int max = whole(players, "conditions.players.", "max", Integer.MAX_VALUE, 0, MAX_PLAYERS);
            if (max < min) {
                error("conditions.players", "max is below min");
            }
            return new SpawnDefinition.Conditions(from, to, min, max,
                    number("conditions.players.within", players.get("within", 32), 1, MAX_NEAR));
        }

        // ---- values

        /** The section at {@code key}; null if it is left out, or is something else (an error). */
        private ConfigurationSection section(ConfigurationSection parent, String prefix, String key, String holds) {
            ConfigurationSection section = parent.getConfigurationSection(key);
            if (section == null && parent.contains(key)) {
                error(prefix + key, "holds " + holds + "; got " + parent.get(key));
            }
            return section;
        }

        private void onlyKeys(ConfigurationSection section, String prefix, Set<String> allowed) {
            for (String key : section.getKeys(false)) {
                if (!allowed.contains(key)) {
                    error(prefix + key, "unknown; expected one of " + allowed.stream().sorted().toList());
                }
            }
        }

        private int whole(ConfigurationSection section, String prefix, String key, int fallback, int min, int max) {
            if (!section.contains(key)) {
                return fallback;
            }
            if (section.get(key) instanceof Integer n && n >= min && n <= max) {
                return n;
            }
            error(prefix + key, "expected a whole number from " + min + " to " + max + ", got " + section.get(key));
            return fallback;
        }

        private double number(String key, Object raw, double min, double max) {
            if (raw instanceof Number n && n.doubleValue() >= min && n.doubleValue() <= max) {
                return n.doubleValue();
            }
            error(key, "expected a number from " + min + " to " + max + ", got " + raw);
            return min;
        }

        private double[] corner(String key, Object raw) {
            if (raw instanceof List<?> l && l.size() == 3
                    && l.stream().allMatch(v -> v instanceof Number n && Math.abs(n.doubleValue()) < FARTHEST)) {
                return l.stream().mapToDouble(v -> ((Number) v).doubleValue()).toArray();
            }
            error(key, "expected [x, y, z], got " + raw);
            return null;
        }

        private Box box(String key, Object raw) {
            if (!(raw instanceof List<?> corners) || corners.size() != 2) {
                error(key, "expected two opposite corners, [[x, y, z], [x, y, z]], got " + raw);
                return null;
            }
            double[] a = corner(key + "[0]", corners.get(0)), b = corner(key + "[1]", corners.get(1));
            if (a == null || b == null) {
                return null;
            }
            for (int i = 0; i < 3; i++) {
                double side = Math.abs(a[i] - b[i]);
                if (side < 1 || side > MAX_SIDE) {
                    error(key, "each side must be 1 to " + (int) MAX_SIDE + " blocks; along " + "xyz".charAt(i) + " it is " + side);
                    return null;
                }
            }
            return Box.between(a, b);
        }
    }
}
