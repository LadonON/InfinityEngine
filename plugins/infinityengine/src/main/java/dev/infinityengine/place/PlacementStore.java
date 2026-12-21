package dev.infinityengine.place;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * Reads and writes placements.yml. Callers do the file work off the main thread; this class only
 * converts and touches the disk, so it can be tested on its own.
 */
public final class PlacementStore {
    private final Path file;

    public PlacementStore(Path file) {
        this.file = file;
    }

    public static String toYaml(List<Prop> props) {
        YamlConfiguration yaml = new YamlConfiguration();
        for (Prop p : props) {
            ConfigurationSection s = yaml.createSection("props." + p.id());
            s.set("model", p.model());
            s.set("world", p.world());
            s.set("x", p.x());
            s.set("y", p.y());
            s.set("z", p.z());
            s.set("yaw", (double) p.yaw());
            s.set("scale", (double) p.scale());
            if (p.animation() != null) {
                s.set("animation", p.animation());
            }
        }
        return yaml.saveToString();
    }

    public static List<Prop> fromYaml(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        ConfigurationSection props = yaml.getConfigurationSection("props");
        List<Prop> out = new ArrayList<>();
        if (props == null) {
            return out;
        }
        for (String id : props.getKeys(false)) {
            ConfigurationSection s = props.getConfigurationSection(id);
            if (s == null) {
                continue;
            }
            out.add(new Prop(id, s.getString("model"), s.getString("world"), s.getDouble("x"), s.getDouble("y"),
                    s.getDouble("z"), (float) s.getDouble("yaw"), (float) s.getDouble("scale", 1.0),
                    s.getString("animation")));
        }
        return out;
    }

    public List<Prop> load() throws IOException, InvalidConfigurationException {
        if (!Files.exists(file)) {
            return List.of();
        }
        return fromYaml(Files.readString(file, StandardCharsets.UTF_8));
    }

    /** Writes to a temporary file first, so a crash mid-write never leaves a half file. */
    public void save(List<Prop> props) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, toYaml(props), StandardCharsets.UTF_8);
        Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
