package dev.infinityengine.define;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;

/**
 * The mob definitions that loaded, and the errors of those that didn't. A broken file disables only
 * its own mob. Reading files happens off the main thread ({@link #read}); parsing and swapping in the
 * result happens on it ({@link #apply}).
 */
public final class DefinitionRegistry {
    private final Path folder;
    private final ModelCatalog models;
    private final int hitboxLimit;
    private volatile Map<String, MobDefinition> definitions = Map.of();
    private volatile Map<String, List<String>> errors = Map.of();

    public DefinitionRegistry(Path folder, ModelCatalog models) {
        this(folder, models, 0);
    }

    /** @param hitboxLimit hitbox bones one model may have, or 0 for no limit */
    public DefinitionRegistry(Path folder, ModelCatalog models, int hitboxLimit) {
        this.folder = folder;
        this.models = models;
        this.hitboxLimit = hitboxLimit;
    }

    /** Reads every mobs/<id>/mob.yml. Disk work: call it off the main thread. */
    public Map<String, String> read() throws IOException {
        Map<String, String> texts = new TreeMap<>();
        if (!Files.isDirectory(folder)) {
            return texts;
        }
        try (Stream<Path> dirs = Files.list(folder)) {
            for (Path dir : dirs.sorted().toList()) {
                Path file = dir.resolve("mob.yml");
                if (Files.isRegularFile(file)) {
                    texts.put(folder.getParent().relativize(file).toString().replace('\\', '/'),
                            Files.readString(file, StandardCharsets.UTF_8));
                }
            }
        }
        return texts;
    }

    /** Parses what {@link #read} returned and replaces the current definitions. Main thread. */
    public void apply(Map<String, String> texts) {
        // Every id up front: a mob may summon one whose file comes later, or has errors of its own.
        Set<String> ids = new HashSet<>();
        DefinitionParser parser = new DefinitionParser(models, DefinitionRegistry::isLivingType, DefinitionRegistry::isVanillaSound,
                DefinitionRegistry::isPotionEffect, mob -> ids.contains(mob) || isVanillaMob(mob), hitboxLimit);
        Map<String, MobDefinition> loaded = new LinkedHashMap<>();
        Map<String, List<String>> failed = new LinkedHashMap<>();
        Map<String, YamlConfiguration> files = new LinkedHashMap<>();
        texts.forEach((file, text) -> {
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.loadFromString(text);
                files.put(file, yaml);
                ids.add(yaml.getString("id", ""));
            } catch (InvalidConfigurationException e) {
                failed.put(file, List.of(file + ": not valid YAML: " + e.getMessage().lines().findFirst().orElse("")));
            }
        });
        files.forEach((file, yaml) -> {
            DefinitionParser.Result result = parser.parse(yaml, file);
            if (!result.ok()) {
                failed.put(file, result.errors());
            } else if (loaded.containsKey(result.definition().id())) {
                failed.put(file, List.of(file + ": id: " + result.definition().id() + " is already used by "
                        + loaded.get(result.definition().id()).source()));
            } else {
                loaded.put(result.definition().id(), result.definition());
            }
        });
        definitions = Map.copyOf(loaded);
        errors = Map.copyOf(failed);
    }

    private static boolean isLivingType(String name) {
        EntityType type = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(name.toLowerCase(Locale.ROOT)));
        return type != null && type.isAlive() && type.isSpawnable() && type != EntityType.PLAYER;
    }

    /** {@code key} is a full key; validated by the parser, so fromString won't return null. */
    private static boolean isPotionEffect(String key) {
        NamespacedKey parsed = NamespacedKey.fromString(key);
        return parsed != null && Registry.MOB_EFFECT.get(parsed) != null;
    }

    /** A spawnable type with an AI, so not an armour stand. */
    private static boolean isVanillaMob(String key) {
        NamespacedKey parsed = key.indexOf(':') < 0 ? null : NamespacedKey.fromString(key);
        EntityType type = parsed == null ? null : Registry.ENTITY_TYPE.get(parsed);
        return type != null && type.isSpawnable() && type.getEntityClass() != null && Mob.class.isAssignableFrom(type.getEntityClass());
    }

    private static boolean isVanillaSound(String key) {
        NamespacedKey parsed = NamespacedKey.fromString(key);
        return parsed != null && Registry.SOUND_EVENT.get(parsed) != null;
    }

    public Optional<MobDefinition> get(String id) {
        return Optional.ofNullable(definitions.get(id));
    }

    public Collection<MobDefinition> all() {
        return definitions.values();
    }

    public Map<String, List<String>> errors() {
        return errors;
    }

    /** Errors for one mob id, found by folder name since a broken file may have no readable id. */
    public List<String> errors(String id) {
        List<String> out = new ArrayList<>();
        errors.forEach((file, list) -> {
            if (file.contains("/" + id + "/")) {
                out.addAll(list);
            }
        });
        return out;
    }
}
