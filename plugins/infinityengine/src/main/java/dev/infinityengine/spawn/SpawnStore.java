package dev.infinityengine.spawn;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/**
 * The disk side of spawns: the definitions in spawns/*.yml, and spawn-state.yml, which is what a restart must not
 * forget. Callers do the file work off the main thread.
 */
public final class SpawnStore {
    private static final String SUFFIX = ".yml";

    private final Path folder;
    private final Path stateFile;

    /**
     * @param disabled spawns turned off by command
     * @param respawns by spawn, the times (epoch milliseconds) its dead mobs' places open again
     */
    public record State(Set<String> disabled, Map<String, List<Long>> respawns) {
        public static final State EMPTY = new State(Set.of(), Map.of());
    }

    public SpawnStore(Path dataFolder) {
        this.folder = dataFolder.resolve("spawns");
        this.stateFile = dataFolder.resolve("spawn-state.yml");
    }

    /** The text of every spawns/&lt;id&gt;.yml, by id. */
    public Map<String, String> read() throws IOException {
        Map<String, String> texts = new TreeMap<>();
        if (!Files.isDirectory(folder)) {
            return texts;
        }
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.filter(f -> f.toString().endsWith(SUFFIX)).toList()) {
                String name = file.getFileName().toString();
                // Not Files.readString: it throws on a file that isn't UTF-8, and one bad file must not stop the rest.
                texts.put(name.substring(0, name.length() - SUFFIX.length()),
                        new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            }
        }
        return texts;
    }

    public State readState() throws IOException, InvalidConfigurationException {
        return Files.exists(stateFile) ? fromYaml(Files.readString(stateFile, StandardCharsets.UTF_8)) : State.EMPTY;
    }

    /** Writes to a temporary file first, so a crash mid-write never leaves a half file. */
    public void saveState(State state) throws IOException {
        Path tmp = stateFile.resolveSibling(stateFile.getFileName() + ".tmp");
        Files.writeString(tmp, toYaml(state), StandardCharsets.UTF_8);
        Files.move(tmp, stateFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }

    static String toYaml(State state) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.options().setHeader(List.of("Written by Infinity Engine. Use /ie spawns enable and disable instead of editing it."));
        yaml.set("disabled", List.copyOf(new TreeSet<>(state.disabled())));
        state.respawns().forEach((id, times) -> yaml.set("respawns." + id, times));
        return yaml.saveToString();
    }

    static State fromYaml(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        Map<String, List<Long>> respawns = new LinkedHashMap<>();
        ConfigurationSection section = yaml.getConfigurationSection("respawns");
        if (section != null) {
            section.getKeys(false).forEach(id -> respawns.put(id, section.getLongList(id)));
        }
        return new State(Set.copyOf(yaml.getStringList("disabled")), respawns);
    }
}
