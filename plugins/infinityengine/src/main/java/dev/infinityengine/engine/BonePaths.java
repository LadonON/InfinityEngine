package dev.infinityengine.engine;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.bukkit.Location;

/**
 * Where the bones that mob.yml names are, through each animation, as {@code mobtool sync} baked them into
 * mobs/&lt;id&gt;/paths/&lt;model&gt;.json (modules/mobs/tools/mobtool/mobtool/paths_cmd.py).
 *
 * <p>Infinity Engine reads bone positions from here, not from BetterModel: through a fast swing
 * BetterModel's {@code worldPosition()} put Vaelen's bell 8 blocks under the floor while the client drew it
 * on the floor (logged frame by frame, 2026-12-18), and the keyframe maths matched the client.
 * Immutable, so it can be built off the main thread and swapped in.
 */
public final class BonePaths {
    public static final BonePaths NONE = new BonePaths(Map.of());

    /** One model's paths: model-frame positions in blocks, x y z for each sample. */
    private record Track(int samplesPerTick, Map<String, Map<String, float[]>> animations) {
    }

    private final Map<String, Track> models;

    private BonePaths(Map<String, Track> models) {
        this.models = models;
    }

    /**
     * Reads every mobs/&lt;id&gt;/paths/*.json under {@code mobsFolder}. Disk work: off the main thread.
     * A file that can't be read is left out and described in {@code problems}.
     */
    public static BonePaths read(Path mobsFolder, List<String> problems) throws IOException {
        Map<String, Track> models = new HashMap<>();
        if (!Files.isDirectory(mobsFolder)) {
            return NONE;
        }
        try (Stream<Path> files = Files.find(mobsFolder, 3, (p, a) -> a.isRegularFile()
                && p.getParent().getFileName().toString().equals("paths") && p.toString().endsWith(".json"))) {
            for (Path file : files.sorted().toList()) {
                String model = file.getFileName().toString().replaceFirst("\\.json$", "").toLowerCase(Locale.ROOT);
                try {
                    models.put(model, parse(Files.readString(file, StandardCharsets.UTF_8)));
                } catch (RuntimeException e) {
                    problems.add(mobsFolder.relativize(file) + ": not a bone-path file (" + e.getMessage()
                            + "); run mobtool sync again");
                }
            }
        }
        return new BonePaths(Map.copyOf(models));
    }

    static BonePaths of(String model, String text) {
        return new BonePaths(Map.of(model.toLowerCase(Locale.ROOT), parse(text)));
    }

    private static Track parse(String text) {
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        int samplesPerTick = root.get("samples-per-tick").getAsInt();
        Map<String, Map<String, float[]>> animations = new HashMap<>();
        for (var animation : root.getAsJsonObject("animations").entrySet()) {
            Map<String, float[]> bones = new HashMap<>();
            for (var bone : animation.getValue().getAsJsonObject().entrySet()) {
                var numbers = bone.getValue().getAsJsonArray();
                float[] path = new float[numbers.size()];
                int i = 0;
                for (JsonElement n : numbers) {
                    path[i++] = n.getAsFloat();
                }
                bones.put(bone.getKey().toLowerCase(Locale.ROOT), path);
            }
            animations.put(animation.getKey(), Map.copyOf(bones));
        }
        return new Track(samplesPerTick, Map.copyOf(animations));
    }

    /** Models with paths, for /ie validate. */
    public int size() {
        return models.size();
    }

    /**
     * Where {@code bone} is {@code tick} ticks into {@code animation} of {@code model}, in blocks from the
     * model's origin in the model's own frame, or null if no path was baked for it. Between samples it
     * moves in a straight line; past the end it stays at the last one.
     */
    public double[] offset(String model, String animation, String bone, double tick) {
        Track track = models.get(model.toLowerCase(Locale.ROOT));
        Map<String, float[]> bones = track == null ? null : track.animations().get(animation);
        float[] path = bones == null ? null : bones.get(bone.toLowerCase(Locale.ROOT));
        if (path == null) {
            return null;
        }
        int last = path.length / 3 - 1;
        double at = Math.clamp(tick * track.samplesPerTick(), 0, last);
        int i = (int) Math.floor(at);
        int j = Math.min(i + 1, last);
        double f = at - i;
        double[] p = new double[3];
        for (int a = 0; a < 3; a++) {
            p[a] = path[i * 3 + a] + (path[j * 3 + a] - path[i * 3 + a]) * f;
        }
        return p;
    }

    /**
     * {@code base} plus a model-frame {@code offset}, turned to {@code base}'s yaw. Blockbench models face
     * -z, so at yaw 0 (facing +z) the model is turned half round (checked against the hound's paws at
     * yaw 0 and 90, and Vaelen's feet at yaw 0, 2026-12-18).
     */
    public static Location place(Location base, double[] offset) {
        double yaw = Math.toRadians(base.getYaw());
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        double x = -offset[0] * cos + offset[2] * sin;
        double z = -offset[2] * cos - offset[0] * sin;
        return new Location(base.getWorld(), base.getX() + x, base.getY() + offset[1], base.getZ() + z);
    }
}
