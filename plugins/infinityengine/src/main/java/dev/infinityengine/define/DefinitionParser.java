package dev.infinityengine.define;

import dev.infinityengine.timeline.BlinkCue;
import dev.infinityengine.timeline.Cue;
import dev.infinityengine.timeline.DamageWindow;
import dev.infinityengine.timeline.EffectCue;
import dev.infinityengine.timeline.HitEffect;
import dev.infinityengine.timeline.HitShape;
import dev.infinityengine.timeline.LookCue;
import dev.infinityengine.timeline.MotionCurve;
import dev.infinityengine.timeline.Offset;
import dev.infinityengine.timeline.ParticleCue;
import dev.infinityengine.timeline.RangedCue;
import dev.infinityengine.timeline.Sequence;
import dev.infinityengine.timeline.SoundCue;
import dev.infinityengine.timeline.SummonCue;
import dev.infinityengine.timeline.Timeline;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.inventory.ItemStack;

/**
 * Turns one mob.yml into a {@link MobDefinition}, or into errors that each name the file and the key.
 * Checks against the loaded models happen here too, so a mob that would fail at spawn time is
 * disabled at load time instead.
 */
public final class DefinitionParser {

    /** Either a definition or the reasons there isn't one. */
    public record Result(MobDefinition definition, List<String> errors) {
        public boolean ok() {
            return definition != null;
        }
    }

    /** Faster than this and an enraged walk skates whatever the animation does. */
    static final double MAX_ENRAGE_SPEED = 3;
    /** Keys a sound entry may have. */
    private static final Set<String> SOUND_KEYS = Set.of("at", "sound", "volume", "pitch", "bone", "every");
    /** A resource location: an optional namespace, then a path. Paper throws on anything else. */
    private static final Pattern SOUND_KEY = Pattern.compile("([a-z0-9_.-]+:)?[a-z0-9_./-]+");
    /** 16 blocks per unit of volume above 1, so 8 is heard 128 blocks away; louder is a mistake. */
    static final double MAX_VOLUME = 8;
    /** The client clamps pitch to this range (research/Sounds on Paper 26.3.md). */
    static final double MIN_PITCH = 0.5, MAX_PITCH = 2.0;
    /** Keys a damage entry may have. */
    private static final Set<String> DAMAGE_KEYS = Set.of("at", "damage", "shape", "radius", "angle", "length",
            "width", "height", "offset", "once-per-target", "on-hit");
    /** Strongest push an on-hit may give: Paper's knockback strength, or blocks per tick up. */
    static final double MAX_PUSH = 3;
    static final int MAX_POTION_LEVEL = 10;
    static final double MAX_POTION_SECONDS = 600, MAX_FIRE_SECONDS = 60;
    /** What a timeline entry can be: exactly one of these keys. */
    private static final Set<String> TIMELINE_KINDS = Set.of("effect", "damage", "sound", "particle", "projectile",
            "wave", "strike", "beam", "blink", "summon", "hold", "show", "hide");
    static final double MAX_PART_DAMAGE = 10;
    private static final Set<String> SUMMON_KEYS = Set.of("at", "summon", "count", "offset", "ring", "limit",
            "share-target", "dies-with-owner", "effect");
    static final int MAX_SUMMON_COUNT = 12, MAX_SUMMON_LIMIT = 50;
    static final double MAX_SUMMON_REACH = 16;
    private static final Set<String> PROJECTILE_KEYS = Set.of("model", "animation", "particles", "speed", "path",
            "gravity", "turn", "range", "life", "radius", "damage", "on-hit", "on-block", "bounces", "burst");
    /** 10 blocks a tick: faster and a player can't see it coming, and lint warns above 4. */
    static final double MAX_PROJECTILE_SPEED = 200;
    static final double MAX_PROJECTILE_LIFE = 30, MAX_RANGED_REACH = 64;
    static final int MAX_PROJECTILE_COUNT = 12, MAX_BOUNCES = 10;
    /** Vanilla's 10-tick damage immunity: a beam hitting faster than this lands only every other hit (seen in game). */
    static final double MIN_BEAM_EVERY = 0.5;
    /** A warning in red dust, for strikes and beams that give none. Size 1 was too faint to read from 10 blocks. */
    static final ParticleCue WARNING = new ParticleCue(0, Particle.DUST,
            new Particle.DustOptions(org.bukkit.Color.fromRGB(0xFF3030), 2.0f), 1, 0, 0, null, Offset.ZERO, 0);
    private static final Set<String> AI_KEYS = Set.of("aggro-range", "leash-range", "turn-speed", "recover",
            "death-animation", "corpse", "duel", "targeting", "keep-distance", "retreat", "wander", "patrol",
            "return-home", "move");
    /** The fastest a behaviour may move a mob, as a multiple of its walk speed. */
    static final double MAX_PACE = 3;
    static final double MAX_JUMP = 4, MAX_FLY_HEIGHT = 32, MAX_CLIMB = 20, MAX_CIRCLE = 48, MAX_BLINK = 32, MAX_RISE = 32;
    /** Keys a particle entry may have. */
    private static final Set<String> PARTICLE_KEYS = Set.of("at", "particle", "count", "spread", "speed", "bone",
            "offset", "trail", "color", "to-color", "size", "block", "item");
    /** The keys that give a particle its data. */
    private static final Set<String> PARTICLE_DATA_KEYS = Set.of("color", "to-color", "size", "block", "item");
    /** Per spawn: one packet carries them all, but the client draws each one. */
    static final int MAX_PARTICLE_COUNT = 100;
    static final double MAX_SPREAD = 8, MAX_PARTICLE_SPEED = 10, MIN_DUST_SIZE = 0.01, MAX_DUST_SIZE = 4;
    private static final Map<String, Particle> PARTICLES = particles();
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");

    private static Map<String, Particle> particles() {
        Map<String, Particle> byKey = new HashMap<>();
        for (Particle particle : Particle.values()) {
            byKey.put(particle.getKey().toString(), particle);
        }
        return Map.copyOf(byKey);
    }

    private final ModelCatalog models;
    private final Predicate<String> livingEntityType;
    private final Predicate<String> vanillaSound;
    private final Predicate<String> potionEffect;
    private final Predicate<String> summonable;
    private final int hitboxLimit;

    /** @param vanillaSound whether a {@code minecraft:} sound key exists on this server */
    public DefinitionParser(ModelCatalog models, Predicate<String> livingEntityType, Predicate<String> vanillaSound) {
        this(models, livingEntityType, vanillaSound, key -> true);
    }

    /** @param potionEffect whether a potion effect key, such as minecraft:slowness, exists on this server */
    public DefinitionParser(ModelCatalog models, Predicate<String> livingEntityType, Predicate<String> vanillaSound,
            Predicate<String> potionEffect) {
        this(models, livingEntityType, vanillaSound, potionEffect, mob -> true);
    }

    /** @param summonable whether a mob can summon this: a mob id, or a vanilla key such as minecraft:zombie */
    public DefinitionParser(ModelCatalog models, Predicate<String> livingEntityType, Predicate<String> vanillaSound,
            Predicate<String> potionEffect, Predicate<String> summonable) {
        this(models, livingEntityType, vanillaSound, potionEffect, summonable, 0);
    }

    /** @param hitboxLimit hitbox bones one model may have, or 0 for no limit */
    public DefinitionParser(ModelCatalog models, Predicate<String> livingEntityType, Predicate<String> vanillaSound,
            Predicate<String> potionEffect, Predicate<String> summonable, int hitboxLimit) {
        this.hitboxLimit = hitboxLimit;
        this.models = models;
        this.livingEntityType = livingEntityType;
        this.vanillaSound = vanillaSound;
        this.potionEffect = potionEffect;
        this.summonable = summonable;
    }

    public Result parse(ConfigurationSection yaml, String file) {
        Reader in = new Reader(yaml, file);

        // Files written before schema versions were introduced use version 1.
        Object schema = yaml.get("schema-version");
        if (schema != null && (!(schema instanceof Integer version) || version != 1)) {
            in.error("schema-version", "expected 1, found " + schema + "; update this file or use a matching engine version");
            return new Result(null, List.copyOf(in.errors));
        }

        String id = in.string("id");
        if (id != null && !id.matches("[a-z0-9_]+")) {
            in.error("id", "use lowercase letters, digits and _ only");
        }
        String base = in.string("base");
        if (base != null) {
            base = base.toUpperCase(Locale.ROOT);
        }
        if (base != null && !livingEntityType.test(base)) {
            in.error("base", "'" + base.toLowerCase(Locale.ROOT) + "' is not a living entity type");
        }
        String model = in.string("model");
        Map<String, Integer> modelAnimations = model == null ? null : in.model("model", model);
        boolean sightTrace = yaml.getBoolean("sight-trace", false);
        String displayName = id;
        if (yaml.contains("display-name")) {
            String typed = in.string("display-name");
            if (typed != null) {
                displayName = typed;
            }
        }
        Bar bar = in.bar();

        var stats = new MobDefinition.Stats(
                in.positive("stats.health"),
                in.atLeastZero("stats.armor"),
                in.fraction("stats.knockback-resistance"));
        double walkSpeed = in.atLeastZero("walk-speed");

        Map<String, LoopMode> animations = new LinkedHashMap<>();
        ConfigurationSection animSection = yaml.getConfigurationSection("animations");
        if (animSection != null) {
            for (String name : animSection.getKeys(false)) {
                String key = "animations." + name;
                LoopMode mode = in.loopMode(key);
                if (mode == null) {
                    continue;
                }
                if (modelAnimations != null && !modelAnimations.containsKey(name)) {
                    in.error(key, "model " + model + " has no animation called " + name);
                }
                animations.put(name, mode);
            }
        }

        Set<String> bones = new HashSet<>();
        if (model != null) {
            models.boneNames(model).ifPresent(bones::addAll);
        }
        for (Map<?, ?> phase : yaml.getMapList("phases")) {
            if (phase.get("model") instanceof String other) {
                models.boneNames(other).ifPresent(bones::addAll);
            }
        }

        Map<String, EffectDefinition> effects = new LinkedHashMap<>();
        ConfigurationSection fxSection = yaml.getConfigurationSection("effects");
        if (fxSection != null) {
            for (String name : fxSection.getKeys(false)) {
                EffectDefinition effect = in.effect("effects." + name, name);
                if (effect != null) {
                    effects.put(name, effect);
                }
            }
        }

        MobDefinition.Hitbox hitbox = in.hitbox(model, bones, effects);
        Look look = in.look(bones);

        Map<String, ProjectileDefinition> projectiles = new LinkedHashMap<>();
        ConfigurationSection projectileSection = yaml.getConfigurationSection("projectiles");
        if (projectileSection != null) {
            for (String name : projectileSection.getKeys(false)) {
                ProjectileDefinition projectile = in.projectile("projectiles." + name, name, effects);
                if (projectile != null) {
                    projectiles.put(name, projectile);
                }
            }
        }

        List<Phase> phases = in.phases(stats.health(), modelAnimations, effects);
        int phaseCount = yaml.getMapList("phases").size() + 1; // as written: a broken phase has its own error

        Map<String, Sequence> attacks = new LinkedHashMap<>();
        Map<String, AttackRules> rules = new LinkedHashMap<>();
        ConfigurationSection attackSection = yaml.getConfigurationSection("attacks");
        if (attackSection != null) {
            for (String name : attackSection.getKeys(false)) {
                Sequence attack = in.attack("attacks." + name, name, modelAnimations, effects, projectiles, bones);
                if (attack != null) {
                    attacks.put(name, attack);
                }
                AttackRules rule = in.rules("attacks." + name, phaseCount);
                if (rule != null) {
                    rules.put(name, rule);
                }
            }
        }
        Ai ai = in.ai(modelAnimations);
        Reactions reactions = in.reactions(modelAnimations, effects, attacks.keySet());
        Map<String, List<SoundCue>> sounds = in.animationSounds(modelAnimations, bones);

        if (!in.errors.isEmpty()) {
            return new Result(null, List.copyOf(in.errors));
        }
        return new Result(new MobDefinition(id, file, base, model, sightTrace, displayName, bar,
                stats, hitbox, walkSpeed, animations, sounds, effects, attacks, rules, phases, ai, reactions, projectiles, look), List.of());
    }

    /** Reads typed values and collects one error per bad key. */
    private final class Reader {
        private final ConfigurationSection yaml;
        private final String file;
        private final List<String> errors = new ArrayList<>();

        Reader(ConfigurationSection yaml, String file) {
            this.yaml = yaml;
            this.file = file;
        }

        void error(String key, String message) {
            errors.add(file + ": " + key + ": " + message);
        }

        /** The raw value, or null after recording an error if it is missing or still a TODO. */
        private Object present(String key) {
            Object value = yaml.get(key);
            if (value == null) {
                error(key, "missing");
                return null;
            }
            if (value instanceof String s && s.strip().equalsIgnoreCase("TODO")) {
                error(key, "still TODO");
                return null;
            }
            return value;
        }

        String string(String key) {
            Object value = present(key);
            if (value == null) {
                return null;
            }
            if (!(value instanceof String s) || s.isBlank()) {
                error(key, "expected text, got " + value);
                return null;
            }
            return s;
        }

        private double number(String key, double min, boolean minAllowed, double max, String range) {
            Object value = present(key);
            if (value == null) {
                return Double.NaN;
            }
            if (!(value instanceof Number n)) {
                error(key, "expected a number, got " + value);
                return Double.NaN;
            }
            double d = n.doubleValue();
            if (Double.isNaN(d) || d < min || d > max || (!minAllowed && d == min)) {
                error(key, "must be " + range + ", got " + d);
            }
            return d;
        }

        double positive(String key) {
            return number(key, 0, false, Double.MAX_VALUE, "> 0");
        }

        double atLeastZero(String key) {
            return number(key, 0, true, Double.MAX_VALUE, ">= 0");
        }

        double fraction(String key) {
            return number(key, 0, true, 1, "between 0 and 1");
        }

        LoopMode loopMode(String key) {
            String value = string(key);
            if (value == null) {
                return null;
            }
            try {
                return LoopMode.valueOf(value.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                error(key, "must be once, loop or hold, got " + value);
                return null;
            }
        }

        /** A number >= 0 that may be left out; {@code fallback} then. */
        private double optionalNumber(String key, double fallback) {
            return yaml.contains(key) ? atLeastZero(key) : fallback;
        }

        /** One attack's animation, effect cues, damage windows and motion. */
        Sequence attack(String key, String name, Map<String, Integer> modelAnimations, Map<String, EffectDefinition> effects,
                Map<String, ProjectileDefinition> projectiles, Set<String> bones) {
            int before = errors.size();
            String animation = string(key + ".animation");
            Integer length = null;
            if (animation != null && modelAnimations != null) {
                length = modelAnimations.get(animation);
                if (length == null) {
                    error(key + ".animation", "the model has no animation called " + animation);
                }
            }
            double lockAt = optionalNumber(key + ".lock-facing-at", -1);
            MotionCurve motion = yaml.contains(key + ".motion") ? motion(key + ".motion") : null;
            MotionCurve rise = yaml.contains(key + ".rise") ? rise(key + ".rise", length) : null;

            Sequence.OnBlocked onBlocked = Sequence.OnBlocked.STOP;
            if (yaml.contains(key + ".on-blocked")) {
                String text = string(key + ".on-blocked");
                if (text != null) {
                    try {
                        onBlocked = Sequence.OnBlocked.valueOf(text.toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException e) {
                        error(key + ".on-blocked", "must be stop or slide, got " + text);
                    }
                }
            }

            List<Cue> cues = new ArrayList<>();
            List<DamageWindow> damage = new ArrayList<>();
            List<Map<?, ?>> entries = yaml.getMapList(key + ".timeline");
            for (int i = 0; i < entries.size(); i++) {
                Map<?, ?> entry = entries.get(i);
                String at = key + ".timeline[" + i + "]";
                if (entry.containsKey("summon")) { // its effect is where each one appears, not an entry of its own
                    SummonCue cue = summon(at, entry, length, effects);
                    if (cue != null) {
                        cues.add(cue);
                    }
                    continue;
                }
                long kinds = TIMELINE_KINDS.stream().filter(entry::containsKey).count();
                if (kinds != 1) {
                    error(at, "each entry is an effect, damage, a sound, a particle, a projectile, a wave, a strike, a beam, a blink, a summon, hold, show or hide");
                } else if (entry.containsKey("projectile") || entry.containsKey("wave") || entry.containsKey("strike")
                        || entry.containsKey("beam")) {
                    RangedCue cue = ranged(at, entry, length, effects, projectiles, bones);
                    if (cue != null) {
                        cues.add(cue);
                    }
                } else if (entry.containsKey("hold") || entry.containsKey("show") || entry.containsKey("hide")) {
                    LookCue cue = look(at, entry, length, bones);
                    if (cue != null) {
                        cues.add(cue);
                    }
                } else if (entry.containsKey("blink")) {
                    BlinkCue cue = blink(at, entry, length, effects);
                    if (cue != null) {
                        cues.add(cue);
                    }
                } else if (entry.containsKey("effect")) {
                    Cue cue = cue(at, entry, effects, length);
                    if (cue != null) {
                        cues.add(cue);
                    }
                } else if (entry.containsKey("sound")) {
                    SoundCue cue = sound(at, entry, length, bones, false);
                    if (cue != null) {
                        cues.add(cue);
                    }
                } else if (entry.containsKey("particle")) {
                    ParticleCue cue = particle(at, entry, length, bones);
                    if (cue != null) {
                        cues.add(cue);
                    }
                } else {
                    DamageWindow window = damage(at, entry, length, effects);
                    if (window != null) {
                        damage.add(window);
                    }
                }
            }
            if (errors.size() > before || length == null) {
                return null;
            }
            int lockTick = lockAt < 0 ? Sequence.NEVER : Ticks.of(lockAt);
            if (motion != null && Ticks.of(motion.endSeconds()) > length) {
                error(key + ".motion", "ends at " + motion.endSeconds() + " s, after the " + Ticks.seconds(length) + " s animation");
                return null;
            }
            return new Sequence(name, animation, length, new Timeline(cues), damage, motion, lockTick, onBlocked, rise);
        }

        /**
         * {@code { at: [from, to], damage: 8, shape: arc, radius: 5, angle: 180 }}. {@code at} may be one
         * time for a single tick. See {@link HitShape} for each shape's sizes.
         */
        private DamageWindow damage(String key, Map<?, ?> entry, Integer length, Map<String, EffectDefinition> effects) {
            int before = errors.size();
            for (Object name : entry.keySet()) {
                if (!DAMAGE_KEYS.contains(String.valueOf(name))) {
                    error(key + "." + name, "a damage entry has at, damage, shape and its sizes, height, offset,"
                            + " once-per-target and on-hit");
                }
            }
            int[] window = window(key + ".at", entry.get("at"));
            double amount = entryNumber(key + ".damage", entry.get("damage"), 0, false);
            Object shapeText = entry.get("shape");
            HitShape.Kind kind = null;
            if (!(shapeText instanceof String text)) {
                error(key + ".shape", shapeText == null ? "missing; use arc, circle, line or body" : "expected arc, circle, line or body, got " + shapeText);
            } else {
                try {
                    kind = HitShape.Kind.valueOf(text.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    error(key + ".shape", "expected arc, circle, line or body, got " + text);
                }
            }
            double radius = 0, angle = 360, lengthBlocks = 0, width = 0;
            if (kind != null) {
                switch (kind) {
                    case ARC -> {
                        radius = entryNumber(key + ".radius", entry.get("radius"), 0, false);
                        angle = entryNumber(key + ".angle", entry.get("angle"), 0, false);
                        if (angle > 360) {
                            error(key + ".angle", "must be at most 360, got " + angle);
                        }
                    }
                    case CIRCLE -> radius = entryNumber(key + ".radius", entry.get("radius"), 0, false);
                    case LINE -> {
                        lengthBlocks = entryNumber(key + ".length", entry.get("length"), 0, false);
                        width = entryNumber(key + ".width", entry.get("width"), 0, false);
                    }
                    case BODY -> radius = entry.containsKey("radius") ? entryNumber(key + ".radius", entry.get("radius"), 0, true) : 0;
                }
            }
            double height = entry.containsKey("height") ? entryNumber(key + ".height", entry.get("height"), 0, false)
                    : yaml.getDouble("hitbox.height", 2);
            Offset offset = entry.containsKey("offset") ? offset(key + ".offset", entry.get("offset")) : Offset.ZERO;
            Object once = entry.containsKey("once-per-target") ? entry.get("once-per-target") : Boolean.TRUE;
            if (!(once instanceof Boolean)) {
                error(key + ".once-per-target", "expected true or false, got " + once);
            }
            List<HitEffect> onHit = entry.containsKey("on-hit") ? onHit(key + ".on-hit", entry.get("on-hit"), effects) : List.of();
            if (errors.size() > before || window == null || offset == null) {
                return null;
            }
            if (length != null && window[1] > length) {
                error(key + ".at", "ends after the animation (" + Ticks.seconds(length) + " s)");
                return null;
            }
            return new DamageWindow(window[0], window[1], amount,
                    new HitShape(kind, radius, angle, lengthBlocks, width, height, offset), (Boolean) once, onHit);
        }

        /**
         * {@code on-hit:} a list, each item one of {@code { knockback: 0.8, direction: away }} (or facing, up),
         * {@code { pull: 0.6 }}, {@code { potion: slowness, seconds: 3, level: 2 }}, {@code { fire: 4 }}, a
         * sound or particle entry without at or bone, or {@code { effect: name }} for an effect anchored to
         * the target.
         */
        private List<HitEffect> onHit(String key, Object raw, Map<String, EffectDefinition> effects) {
            if (!(raw instanceof List<?> items)) {
                error(key, "expected a list, got " + raw);
                return List.of();
            }
            List<HitEffect> out = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                String at = key + "[" + i + "]";
                if (!(items.get(i) instanceof Map<?, ?> item)) {
                    error(at, "expected an entry such as { knockback: 0.8 }, got " + items.get(i));
                    continue;
                }
                List<String> kinds = item.keySet().stream().map(String::valueOf)
                        .filter(Set.of("knockback", "pull", "potion", "fire", "sound", "particle", "effect")::contains)
                        .toList();
                if (kinds.size() != 1) {
                    error(at, "each on-hit entry is one of knockback, pull, potion, fire, sound, particle or effect");
                    continue;
                }
                HitEffect effect = switch (kinds.get(0)) {
                    case "knockback", "pull" -> push(at, item);
                    case "potion" -> potion(at, item);
                    case "fire" -> fire(at, item);
                    case "sound" -> hitSound(at, item);
                    case "particle" -> hitParticles(at, item);
                    default -> hitModel(at, item, effects);
                };
                if (effect != null) {
                    out.add(effect);
                }
            }
            return out;
        }

        private void onlyKeys(String key, Map<?, ?> item, Set<String> allowed, String what) {
            for (Object name : item.keySet()) {
                if (!allowed.contains(String.valueOf(name))) {
                    error(key + "." + name, what);
                }
            }
        }

        private HitEffect push(String key, Map<?, ?> item) {
            boolean pull = item.containsKey("pull");
            onlyKeys(key, item, pull ? Set.of("pull") : Set.of("knockback", "direction"),
                    pull ? "a pull has only its strength" : "a knockback has its strength and direction");
            String name = pull ? "pull" : "knockback";
            double strength = entryNumber(key + "." + name, item.get(name), 0, false);
            if (strength > MAX_PUSH) {
                error(key + "." + name, "must be at most " + MAX_PUSH + ", got " + strength);
            }
            HitEffect.Direction direction = pull ? HitEffect.Direction.TOWARD : HitEffect.Direction.AWAY;
            if (!pull && item.containsKey("direction")) {
                Object text = item.get("direction");
                direction = switch (String.valueOf(text).toLowerCase(Locale.ROOT)) {
                    case "away" -> HitEffect.Direction.AWAY;
                    case "facing" -> HitEffect.Direction.FACING;
                    case "up" -> HitEffect.Direction.UP;
                    default -> {
                        error(key + ".direction", "expected away, facing or up (pull: for toward the mob), got " + text);
                        yield null;
                    }
                };
            }
            if (direction == null || strength <= 0 || strength > MAX_PUSH) {
                return null;
            }
            return new HitEffect.Push(strength, direction);
        }

        private HitEffect potion(String key, Map<?, ?> item) {
            int before = errors.size();
            onlyKeys(key, item, Set.of("potion", "seconds", "level"), "a potion has potion, seconds and level");
            String effectKey = null;
            if (!(item.get("potion") instanceof String text) || text.isBlank()) {
                error(key + ".potion", "expected a potion effect such as slowness, got " + item.get("potion"));
            } else {
                effectKey = text.contains(":") ? text.toLowerCase(Locale.ROOT) : "minecraft:" + text.toLowerCase(Locale.ROOT);
                if (!SOUND_KEY.matcher(effectKey).matches() || !potionEffect.test(effectKey)) {
                    error(key + ".potion", "no potion effect called " + effectKey);
                }
            }
            double seconds = entryNumber(key + ".seconds", item.get("seconds"), 0, false);
            if (seconds > MAX_POTION_SECONDS) {
                error(key + ".seconds", "must be at most " + MAX_POTION_SECONDS + ", got " + seconds);
            }
            int level = 1;
            if (item.containsKey("level")) {
                double n = entryNumber(key + ".level", item.get("level"), 1, true);
                if (n != Math.rint(n) || n > MAX_POTION_LEVEL) {
                    error(key + ".level", "must be a whole number from 1 to " + MAX_POTION_LEVEL + ", got " + item.get("level"));
                }
                level = (int) n;
            }
            return errors.size() > before ? null : new HitEffect.Potion(effectKey, Ticks.of(seconds), level - 1);
        }

        private HitEffect fire(String key, Map<?, ?> item) {
            onlyKeys(key, item, Set.of("fire"), "fire has only its seconds");
            double seconds = entryNumber(key + ".fire", item.get("fire"), 0, false);
            if (seconds > MAX_FIRE_SECONDS) {
                error(key + ".fire", "must be at most " + MAX_FIRE_SECONDS + " seconds, got " + seconds);
                return null;
            }
            return seconds > 0 ? new HitEffect.Fire(Ticks.of(seconds)) : null;
        }

        private HitEffect hitSound(String key, Map<?, ?> item) {
            if (item.containsKey("at") || item.containsKey("bone") || item.containsKey("every")) {
                error(key, "an on-hit sound plays at the target when it is hit: no at, bone or every");
                return null;
            }
            Map<Object, Object> timed = new LinkedHashMap<>(item);
            timed.put("at", 0);
            SoundCue cue = sound(key, timed, null, Set.of(), false);
            return cue == null ? null : new HitEffect.Sound(cue);
        }

        private HitEffect hitParticles(String key, Map<?, ?> item) {
            if (item.containsKey("at") || item.containsKey("bone") || item.containsKey("offset") || item.containsKey("trail")) {
                error(key, "on-hit particles appear on the target when it is hit: no at, bone, offset or trail");
                return null;
            }
            Map<Object, Object> timed = new LinkedHashMap<>(item);
            timed.put("at", 0);
            ParticleCue cue = particle(key, timed, null, Set.of());
            return cue == null ? null : new HitEffect.Particles(cue);
        }

        private HitEffect hitModel(String key, Map<?, ?> item, Map<String, EffectDefinition> effects) {
            onlyKeys(key, item, Set.of("effect"), "an on-hit effect has only its name");
            Object name = item.get("effect");
            EffectDefinition effect = name instanceof String text ? effects.get(text) : null;
            if (effect == null) {
                if (!yaml.contains("effects." + name)) {
                    error(key + ".effect", "no effect called " + name + " under effects");
                }
                return null;
            }
            if (effect.anchor() != Anchor.TARGET) {
                error(key + ".effect", name + " has anchor " + effect.anchor().name().toLowerCase(Locale.ROOT)
                        + "; an on-hit effect needs anchor: target");
                return null;
            }
            return new HitEffect.Model(effect.id());
        }

        /** {@code at}: seconds, or [from, to] seconds; as ticks. */
        private int[] window(String key, Object at) {
            if (at instanceof Number n && n.doubleValue() >= 0) {
                int tick = Ticks.of(n.doubleValue());
                return new int[] {tick, tick};
            }
            if (at instanceof List<?> pair && pair.size() == 2 && pair.get(0) instanceof Number a && pair.get(1) instanceof Number b
                    && a.doubleValue() >= 0 && b.doubleValue() >= a.doubleValue()) {
                return new int[] {Ticks.of(a.doubleValue()), Ticks.of(b.doubleValue())};
            }
            error(key, at instanceof String s && s.strip().equalsIgnoreCase("TODO") ? "still TODO"
                    : "expected seconds or [from, to] seconds, got " + at);
            return null;
        }

        private double entryNumber(String key, Object value, double min, boolean minAllowed) {
            if (value instanceof String s && s.strip().equalsIgnoreCase("TODO")) {
                error(key, "still TODO");
                return Double.NaN;
            }
            if (!(value instanceof Number n)) {
                error(key, value == null ? "missing" : "expected a number, got " + value);
                return Double.NaN;
            }
            double d = n.doubleValue();
            if (!Double.isFinite(d) || d < min || (!minAllowed && d == min)) {
                error(key, "must be " + (minAllowed ? ">= " : "> ") + min + ", got " + d);
            }
            return d;
        }

        private Offset offset(String key, Object raw) {
            if (!(raw instanceof List<?> xyz) || xyz.size() != 3 || !xyz.stream().allMatch(Number.class::isInstance)) {
                error(key, "expected [forward, right, up] in blocks, got " + raw);
                return null;
            }
            return new Offset(((Number) xyz.get(0)).doubleValue(), ((Number) xyz.get(1)).doubleValue(),
                    ((Number) xyz.get(2)).doubleValue());
        }

        /**
         * When the AI may pick an attack. An attack without {@code range} is never picked on its own;
         * only {@code /ie attack} plays it.
         */
        AttackRules rules(String key, int phaseCount) {
            if (!yaml.contains(key + ".range")) {
                return null;
            }
            int before = errors.size();
            List<?> range = yaml.getList(key + ".range");
            double min = 0, max = 0;
            if (range == null || range.size() != 2 || !(range.get(0) instanceof Number a) || !(range.get(1) instanceof Number b)
                    || a.doubleValue() < 0 || b.doubleValue() < a.doubleValue()) {
                error(key + ".range", "expected [min, max] blocks to the target, got " + yaml.get(key + ".range"));
            } else {
                min = a.doubleValue();
                max = b.doubleValue();
            }
            double cooldown = atLeastZero(key + ".cooldown");
            Set<Integer> phases = new HashSet<>();
            if (yaml.contains(key + ".phases")) {
                List<?> list = yaml.getList(key + ".phases");
                if (list == null || list.isEmpty()) {
                    error(key + ".phases", "expected a list of phase numbers, got " + yaml.get(key + ".phases"));
                } else {
                    for (Object p : list) {
                        if (p instanceof Integer n && n >= 1 && n <= phaseCount) {
                            phases.add(n);
                        } else {
                            error(key + ".phases", "phases are 1 to " + phaseCount + ", got " + p);
                        }
                    }
                }
            } else {
                for (int p = 1; p <= phaseCount; p++) {
                    phases.add(p);
                }
            }
            double weight = yaml.contains(key + ".weight") ? positive(key + ".weight") : 1;
            if (errors.size() > before) {
                return null;
            }
            return new AttackRules(min, max, Ticks.of(cooldown), phases, weight);
        }

        /** {@code phases:} in mob.yml, sorted from the highest health down. */
        List<Phase> phases(double health, Map<String, Integer> modelAnimations, Map<String, EffectDefinition> effects) {
            List<Phase> phases = new ArrayList<>();
            List<Map<?, ?>> entries = yaml.getMapList("phases");
            for (int i = 0; i < entries.size(); i++) {
                Map<?, ?> entry = entries.get(i);
                String key = "phases[" + i + "]";
                int before = errors.size();
                double at = entryNumber(key + ".at-health", entry.get("at-health"), 0, false);
                if (at >= health) {
                    error(key + ".at-health", "must be below stats.health (" + health + "), got " + at);
                }
                Object model = entry.get("model");
                Map<String, Integer> animations = null;
                if (!(model instanceof String name) || name.equalsIgnoreCase("TODO")) {
                    error(key + ".model", model == null ? "missing" : "still TODO");
                } else {
                    animations = model(key + ".model", name);
                }
                Object animation = entry.get("animation");
                Integer length = null;
                if (!(animation instanceof String name) || name.equalsIgnoreCase("TODO")) {
                    error(key + ".animation", animation == null ? "missing" : "still TODO");
                } else {
                    length = modelAnimations == null ? null : modelAnimations.get(name);
                    if (modelAnimations != null && length == null) {
                        error(key + ".animation", "the mob's model has no animation called " + name);
                    }
                    if (animations != null && !animations.containsKey(name)) {
                        error(key + ".animation", "model " + model + " has no animation called " + name
                                + "; both models play it, so the swap doesn't jump");
                    }
                }
                Object effect = entry.get("effect");
                if (effect != null && !(effect instanceof String name && effects.containsKey(name))
                        && !yaml.contains("effects." + effect)) { // a declared but broken effect has its own error
                    error(key + ".effect", "no effect called " + effect + " under effects");
                }
                double swap = entryNumber(key + ".swap-at", entry.get("swap-at"), 0, true);
                Object invulnerable = entry.containsKey("invulnerable") ? entry.get("invulnerable") : Boolean.TRUE;
                if (!(invulnerable instanceof Boolean)) {
                    error(key + ".invulnerable", invulnerable instanceof String s && s.equalsIgnoreCase("TODO")
                            ? "still TODO" : "expected true or false, got " + invulnerable);
                }
                Timeline summons = phaseSummons(key + ".summons", entry.get("summons"), length, effects);
                String phaseName = null;
                if (entry.containsKey("display-name")) {
                    Object text = entry.get("display-name");
                    if (text instanceof String s && !s.isBlank()) {
                        phaseName = s;
                    } else {
                        error(key + ".display-name", "expected text, got " + text);
                    }
                }
                if (errors.size() > before || length == null) {
                    continue;
                }
                int swapTick = Ticks.of(swap);
                if (swapTick > length) {
                    error(key + ".swap-at", swap + " s is after the animation ends (" + Ticks.seconds(length) + " s)");
                    continue;
                }
                phases.add(new Phase(at, (String) model, (String) animation, length, (String) effect, swapTick,
                        (Boolean) invulnerable, summons, phaseName));
            }
            phases.sort(Comparator.comparingDouble(Phase::atHealth).reversed());
            return phases;
        }

        /** {@code bar:} in mob.yml; null when the mob has no boss bar. */
        Bar bar() {
            if (!yaml.contains("bar")) {
                return null;
            }
            if (!(yaml.get("bar") instanceof ConfigurationSection)) {
                error("bar", "expected a block with range, duel-only and colours, got " + yaml.get("bar"));
                return null;
            }
            onlyKeys("bar", Set.of("range", "duel-only", "colours"), "bar has range, duel-only and colours");
            double range = Bar.DEFAULT_RANGE;
            if (yaml.contains("bar.range")) {
                Object value = yaml.get("bar.range");
                if (value instanceof Number n && Double.isFinite(n.doubleValue()) && n.doubleValue() > 0
                        && n.doubleValue() <= 128) {
                    range = n.doubleValue();
                } else {
                    error("bar.range", "must be a number above 0 and at most 128, got " + value);
                }
            }
            boolean duelOnly = false;
            if (yaml.contains("bar.duel-only")) {
                Object value = yaml.get("bar.duel-only");
                if (value instanceof Boolean b) {
                    duelOnly = b;
                } else {
                    error("bar.duel-only", "expected true or false, got " + value);
                }
            }
            Map<Integer, Integer> colours = new LinkedHashMap<>();
            if (yaml.contains("bar.colours")) {
                ConfigurationSection section = yaml.getConfigurationSection("bar.colours");
                if (section == null) {
                    error("bar.colours", "expected phase numbers mapped to colours, such as 1: \"#c0392b\"");
                } else {
                    for (String phase : section.getKeys(false)) {
                        int number;
                        try {
                            number = Integer.parseInt(phase);
                        } catch (NumberFormatException e) {
                            number = -1;
                        }
                        if (number < 1) {
                            error("bar.colours." + phase, "expected a phase number from 1 up, got " + phase);
                            continue;
                        }
                        Color colour = color("bar.colours." + phase, section.get(phase));
                        if (colour != null) {
                            colours.put(number, colour.asRGB());
                        }
                    }
                }
            }
            return new Bar(range, duelOnly, colours);
        }

        /** {@code ai:} in mob.yml. Every key is optional. */
        Ai ai(Map<String, Integer> modelAnimations) {
            String death = yaml.getString("ai.death-animation", "death");
            if (modelAnimations != null && !modelAnimations.containsKey(death)) {
                if (yaml.contains("ai.death-animation")) {
                    error("ai.death-animation", "the model has no animation called " + death);
                }
                death = null; // dies without one
            }
            if (yaml.contains("ai")) {
                onlyKeys("ai", AI_KEYS, "ai has " + String.join(", ", new TreeSet<>(AI_KEYS)));
            }
            Ai.Move move = move(modelAnimations);
            Ai.KeepDistance keep = keepDistance();
            if (keep != null && move.mode() == Ai.Mode.FLY) {
                error("ai.keep-distance", "a flying mob circles its target; set ai.move.circle, or use mode: hover");
            }
            if (yaml.contains("ai.wander") && yaml.contains("ai.patrol")) {
                error("ai.patrol", "give wander or patrol, not both");
            }
            if (yaml.contains("ai.targeting") && yaml.getBoolean("ai.duel", false)) {
                error("ai.targeting", "a duel keeps its one target; remove targeting or duel");
            }
            Ai.Wander wander = wander();
            Ai.Patrol patrol = patrol();
            Ai.ReturnHome home = returnHome();
            double roams = wander != null ? wander.radius() : patrol != null ? patrol.reach() : 0;
            if (home != null && roams > home.range()) {
                error("ai.return-home.range", "must reach as far as it wanders or patrols (" + roams + "), got " + home.range());
            }
            return new Ai(
                    optionalNumber("ai.aggro-range", 24),
                    optionalNumber("ai.leash-range", 48),
                    optionalNumber("ai.turn-speed", 180),
                    Ticks.of(optionalNumber("ai.recover", 0.8)),
                    death,
                    Ticks.of(optionalNumber("ai.corpse", 3)),
                    yaml.getBoolean("ai.duel", false),
                    targeting(), keep, retreat(), wander, patrol, home, move);
        }

        /** {@code key} as a multiple of walk speed, 1 if left out. */
        private double pace(String key) {
            return above0(key, 1, MAX_PACE);
        }

        private double above0(String key, double fallback, double max) {
            return yaml.contains(key) ? number(key, 0, false, max, "above 0 and at most " + max) : fallback;
        }

        private double upTo(String key, double fallback, double max) {
            return yaml.contains(key) ? number(key, 0, true, max, "from 0 to " + max) : fallback;
        }

        /** {@code key: [min, max]}, or null after an error. */
        private double[] span(String key, String what) {
            if (!(yaml.get(key) instanceof List<?> pair) || pair.size() != 2 || !(pair.get(0) instanceof Number a)
                    || !(pair.get(1) instanceof Number b) || a.doubleValue() < 0 || b.doubleValue() < a.doubleValue()) {
                error(key, "expected [min, max] " + what + ", got " + yaml.get(key));
                return null;
            }
            return new double[] {a.doubleValue(), b.doubleValue()};
        }

        private Ai.Targeting targeting() {
            if (!yaml.contains("ai.targeting")) {
                return null;
            }
            onlyKeys("ai.targeting", Set.of("pick", "stick"), "targeting has pick and stick");
            Object raw = yaml.get("ai.targeting.pick");
            Ai.Pick pick = choice("ai.targeting.pick", raw instanceof String text ? text.replace('-', '_') : raw, Ai.Pick.class,
                    "nearest, last-attacker, lowest-health or random");
            return new Ai.Targeting(pick, Ticks.of(optionalNumber("ai.targeting.stick", 5)));
        }

        private Ai.KeepDistance keepDistance() {
            if (!yaml.contains("ai.keep-distance")) {
                return null;
            }
            onlyKeys("ai.keep-distance", Set.of("range", "strafe", "switch"), "keep-distance has range, strafe and switch");
            double[] range = span("ai.keep-distance.range", "blocks from the target");
            double strafe = upTo("ai.keep-distance.strafe", 0, MAX_PACE);
            int flip = Ticks.of(optionalNumber("ai.keep-distance.switch", 3));
            return range == null ? null : new Ai.KeepDistance(range[0], range[1], strafe, Math.max(1, flip));
        }

        private Ai.Retreat retreat() {
            if (!yaml.contains("ai.retreat")) {
                return null;
            }
            onlyKeys("ai.retreat", Set.of("below", "seconds", "cooldown", "speed"), "retreat has below, seconds, cooldown and speed");
            return new Ai.Retreat(number("ai.retreat.below", 0, false, 1, "above 0 and at most 1"),
                    Ticks.of(positive("ai.retreat.seconds")), Ticks.of(optionalNumber("ai.retreat.cooldown", 20)),
                    pace("ai.retreat.speed"));
        }

        private Ai.Wander wander() {
            if (!yaml.contains("ai.wander")) {
                return null;
            }
            onlyKeys("ai.wander", Set.of("radius", "pause", "speed"), "wander has radius, pause and speed");
            double[] pause = yaml.contains("ai.wander.pause") ? span("ai.wander.pause", "seconds") : new double[] {2, 6};
            double radius = positive("ai.wander.radius");
            double speed = pace("ai.wander.speed");
            return pause == null ? null : new Ai.Wander(radius, Ticks.of(pause[0]), Ticks.of(pause[1]), speed);
        }

        private Ai.Patrol patrol() {
            if (!yaml.contains("ai.patrol")) {
                return null;
            }
            onlyKeys("ai.patrol", Set.of("points", "pause", "speed", "order"), "patrol has points, pause, speed and order");
            List<Ai.Point> points = new ArrayList<>();
            List<?> raw = yaml.getList("ai.patrol.points");
            if (raw == null || raw.isEmpty()) {
                error("ai.patrol.points", "expected a list of [x, y, z] offsets from where it was spawned");
            } else {
                for (int i = 0; i < raw.size(); i++) {
                    if (raw.get(i) instanceof List<?> p && p.size() == 3 && p.get(0) instanceof Number x
                            && p.get(1) instanceof Number y && p.get(2) instanceof Number z) {
                        points.add(new Ai.Point(x.doubleValue(), y.doubleValue(), z.doubleValue()));
                    } else {
                        error("ai.patrol.points[" + i + "]", "expected [x, y, z], got " + raw.get(i));
                    }
                }
            }
            Object order = yaml.get("ai.patrol.order", "loop");
            if (!order.equals("loop") && !order.equals("back")) {
                error("ai.patrol.order", "expected loop or back, got " + order);
            }
            return new Ai.Patrol(points, Ticks.of(optionalNumber("ai.patrol.pause", 2)), pace("ai.patrol.speed"),
                    order.equals("back"));
        }

        private Ai.ReturnHome returnHome() {
            if (!yaml.contains("ai.return-home")) {
                return null;
            }
            onlyKeys("ai.return-home", Set.of("range", "heal", "speed"), "return-home has range, heal and speed");
            return new Ai.ReturnHome(positive("ai.return-home.range"), upTo("ai.return-home.heal", 0.1, 1),
                    pace("ai.return-home.speed"));
        }

        private Ai.Move move(Map<String, Integer> modelAnimations) {
            if (!yaml.contains("ai.move")) {
                return Ai.Move.DEFAULT;
            }
            onlyKeys("ai.move", Set.of("mode", "jump", "height", "climb", "circle", "animation"),
                    "move has mode, jump, height, climb, circle and animation");
            Ai.Mode mode = choice("ai.move.mode", yaml.get("ai.move.mode", "walk"), Ai.Mode.class, "walk, fly, hover or swim");
            boolean flies = mode == Ai.Mode.FLY || mode == Ai.Mode.HOVER;
            if (flies && yaml.contains("ai.move.jump")) {
                error("ai.move.jump", "only a mob that walks jumps");
            }
            if (!flies && yaml.contains("ai.move.height")) {
                error("ai.move.height", "only for mode: fly or hover");
            }
            if (mode != Ai.Mode.FLY && yaml.contains("ai.move.circle")) {
                error("ai.move.circle", "only for mode: fly");
            }
            String animation = reactionAnimation("ai.move.animation", modelAnimations);
            return new Ai.Move(mode == null ? Ai.Mode.WALK : mode, upTo("ai.move.jump", 0, MAX_JUMP),
                    flies ? upTo("ai.move.height", 3, MAX_FLY_HEIGHT) : 0, above0("ai.move.climb", 3, MAX_CLIMB) / 20,
                    above0("ai.move.circle", 6, MAX_CIRCLE), animation == null ? Ai.Move.WALK : animation);
        }

        /** {@code rise: [[seconds, blocks], ...]}: height above take-off. It ends where it started. */
        private MotionCurve rise(String key, Integer length) {
            MotionCurve rise = motion(key);
            if (rise == null) {
                return null;
            }
            double end = rise.endSeconds();
            if (rise.at(end) != 0) {
                error(key, "must end at 0 blocks, back where it took off; it ends at " + rise.at(end));
            }
            if (length != null && Ticks.of(end) > length) {
                error(key, "ends at " + end + " s, after the " + Ticks.seconds(length) + " s animation");
            }
            String mode = yaml.getString("ai.move.mode", "walk").toLowerCase(Locale.ROOT);
            if (rise.lowest() < 0 && !mode.equals("fly") && !mode.equals("hover")) {
                error(key, "only a mob with ai.move.mode fly or hover can go below where it took off");
            }
            if (rise.highest() > MAX_RISE || rise.lowest() < -MAX_RISE) {
                error(key, "at most " + MAX_RISE + " blocks");
            }
            return rise;
        }

        /** {@code { at: 1.2, blink: { to: behind, distance: 3, from-effect: puff, to-effect: puff } }}. */
        private BlinkCue blink(String key, Map<?, ?> entry, Integer length, Map<String, EffectDefinition> effects) {
            int before = errors.size();
            int tick = cueTick(key + ".at", entry.get("at"), length);
            onlyKeys(key, entry, Set.of("at", "blink"), "a blink entry has at and blink");
            Map<?, ?> m = asMap(entry.get("blink"));
            String k = key + ".blink";
            if (m == null) {
                error(k, "expected { to, distance, from-effect, to-effect }, got " + entry.get("blink"));
                return null;
            }
            onlyKeys(k, m, Set.of("to", "distance", "from-effect", "to-effect"), "a blink has to, distance, from-effect and to-effect");
            BlinkCue.To to = choice(k + ".to", m.get("to"), BlinkCue.To.class, "behind, front, random, away or home");
            double distance = to == BlinkCue.To.HOME ? 0
                    : atMost(k + ".distance", number(k, m, "distance", Double.NaN, 0, false), MAX_BLINK);
            String from = landingEffect(k + ".from-effect", m.get("from-effect"), effects);
            String there = landingEffect(k + ".to-effect", m.get("to-effect"), effects);
            return errors.size() > before ? null : new BlinkCue(tick, to, distance, from, there);
        }

        /** {@code { at: 1.2, summon: hound, count: 3, ring: 4, limit: 6 }}. The ring is round {@code offset}, if given. */
        private SummonCue summon(String key, Map<?, ?> entry, Integer length, Map<String, EffectDefinition> effects) {
            int before = errors.size();
            onlyKeys(key, entry, SUMMON_KEYS,
                    "a summon entry has at, summon, count, offset, ring, limit, share-target, dies-with-owner and effect");
            int tick = cueTick(key + ".at", entry.get("at"), length);
            String mob = entry.get("summon") instanceof String name ? name : "";
            if (!mob.matches("([a-z0-9_.-]+:)?[a-z0-9_]+") || !summonable.test(mob)) {
                error(key + ".summon", "expected a mob id, or a vanilla mob such as minecraft:zombie; there is no "
                        + entry.get("summon"));
            }
            int count = whole(key, entry, "count", 1, MAX_SUMMON_COUNT);
            Offset offset = entry.containsKey("offset") ? offset(key + ".offset", entry.get("offset")) : Offset.ZERO;
            if (offset != null && Math.hypot(Math.hypot(offset.forward(), offset.right()), offset.up()) > MAX_SUMMON_REACH) {
                error(key + ".offset", "at most " + MAX_SUMMON_REACH + " blocks away");
            }
            // With no ring given, a group still gets a little room, or they stand inside each other.
            double fallback = !entry.containsKey("offset") ? 2 : count == 1 ? 0 : 1;
            double ring = atMost(key + ".ring", number(key, entry, "ring", fallback, 0, true), MAX_SUMMON_REACH);
            int limit = whole(key, entry, "limit", count, MAX_SUMMON_LIMIT);
            boolean share = !entry.containsKey("share-target") || flag(key, entry, "share-target");
            boolean dies = !entry.containsKey("dies-with-owner") || flag(key, entry, "dies-with-owner");
            String effect = landingEffect(key + ".effect", entry.get("effect"), effects);
            return errors.size() > before ? null : new SummonCue(tick, mob, count, offset, ring, limit, share, dies, effect);
        }

        /** {@code name} in {@code map}: a whole number from 1 to {@code max}, or {@code fallback} if left out. */
        private int whole(String key, Map<?, ?> map, String name, int fallback, int max) {
            Object raw = or(map, name, fallback);
            if (raw instanceof Integer n && n >= 1 && n <= max) {
                return n;
            }
            error(key + "." + name, "expected a whole number from 1 to " + max + ", got " + raw);
            return fallback;
        }

        /** {@code phases[i].summons}: summon entries timed along the phase animation; {@code at} is 0 if left out. */
        private Timeline phaseSummons(String key, Object raw, Integer length, Map<String, EffectDefinition> effects) {
            if (raw == null) {
                return Timeline.EMPTY;
            }
            if (!(raw instanceof List<?> items)) {
                error(key, "expected a list of summon entries, got " + raw);
                return Timeline.EMPTY;
            }
            List<Cue> cues = new ArrayList<>();
            for (int i = 0; i < items.size(); i++) {
                String at = key + "[" + i + "]";
                if (!(items.get(i) instanceof Map<?, ?> item)) {
                    error(at, "expected { at, summon, count, ring, limit }, got " + items.get(i));
                    continue;
                }
                Map<Object, Object> entry = new LinkedHashMap<>(item);
                entry.putIfAbsent("at", 0);
                SummonCue cue = summon(at, entry, length, effects);
                if (cue != null) {
                    cues.add(cue);
                }
            }
            return new Timeline(cues);
        }

        /** mob.yml {@code reactions:} and each attack's {@code staggerable} (Doc.md 8.4). */
        Reactions reactions(Map<String, Integer> modelAnimations, Map<String, EffectDefinition> effects,
                Set<String> attackNames) {
            Set<String> steadfast = new HashSet<>();
            for (String attack : attackNames) {
                String key = "attacks." + attack + ".staggerable";
                if (yaml.contains(key)) {
                    if (!(yaml.get(key) instanceof Boolean b)) {
                        error(key, "expected true or false, got " + yaml.get(key));
                    } else if (!b) {
                        steadfast.add(attack);
                    }
                }
            }
            if (!yaml.contains("reactions")) {
                return new Reactions(null, null, null, Reactions.Tint.DEFAULT, steadfast);
            }
            ConfigurationSection section = yaml.getConfigurationSection("reactions");
            if (section == null) {
                error("reactions", "expected hurt, poise, enrage and tint, got " + yaml.get("reactions"));
                return Reactions.DEFAULT;
            }
            onlyKeys("reactions", section, Set.of("hurt", "poise", "enrage", "tint"),
                    "reactions has hurt, poise, enrage and tint");
            Reactions.Hurt hurt = null;
            if (section.contains("hurt")) {
                onlyKeys("reactions.hurt", Set.of("animation", "cooldown"), "hurt has animation and cooldown");
                hurt = new Reactions.Hurt(reactionAnimation("reactions.hurt.animation", modelAnimations),
                        Ticks.of(optionalNumber("reactions.hurt.cooldown", 1)));
            }
            Reactions.Poise poise = null;
            if (section.contains("poise")) {
                onlyKeys("reactions.poise", Set.of("damage", "window", "animation", "seconds", "cooldown"),
                        "poise has damage, window, animation, seconds and cooldown");
                poise = new Reactions.Poise(positive("reactions.poise.damage"),
                        Ticks.of(positive("reactions.poise.window")),
                        reactionAnimation("reactions.poise.animation", modelAnimations),
                        Ticks.of(positive("reactions.poise.seconds")),
                        Ticks.of(optionalNumber("reactions.poise.cooldown", 10)));
            }
            Reactions.Enrage enrage = null;
            if (section.contains("enrage")) {
                onlyKeys("reactions.enrage", Set.of("below", "speed", "cooldowns", "animation", "effect"),
                        "enrage has below, speed, cooldowns, animation and effect");
                double below = number("reactions.enrage.below", 0, false, 1, "above 0 and at most 1");
                double speed = yaml.contains("reactions.enrage.speed")
                        ? number("reactions.enrage.speed", 0, false, MAX_ENRAGE_SPEED, "above 0 and at most " + MAX_ENRAGE_SPEED) : 1;
                double cooldowns = yaml.contains("reactions.enrage.cooldowns")
                        ? number("reactions.enrage.cooldowns", 0, true, 10, "from 0 to 10") : 1;
                String effect = null;
                if (yaml.contains("reactions.enrage.effect")) {
                    effect = string("reactions.enrage.effect");
                    if (effect != null && !effects.containsKey(effect)) {
                        error("reactions.enrage.effect", "no effect called " + effect + " under effects:");
                        effect = null;
                    }
                }
                enrage = new Reactions.Enrage(below, speed, cooldowns,
                        reactionAnimation("reactions.enrage.animation", modelAnimations), effect);
            }
            Reactions.Tint tint = Reactions.Tint.DEFAULT;
            if (section.contains("tint")) {
                Object raw = section.get("tint");
                if (raw instanceof Boolean b && !b || "off".equals(raw)) {
                    tint = null; // YAML reads a bare off as false
                } else if (section.isConfigurationSection("tint")) {
                    onlyKeys("reactions.tint", Set.of("color", "seconds"), "tint has color and seconds, or is off");
                    Color color = yaml.contains("reactions.tint.color")
                            ? color("reactions.tint.color", yaml.get("reactions.tint.color")) : null;
                    double seconds = optionalNumber("reactions.tint.seconds", 0.5);
                    tint = new Reactions.Tint(color == null ? Reactions.Tint.DEFAULT.rgb() : color.asRGB(),
                            Math.max(1, Ticks.of(seconds)));
                } else {
                    error("reactions.tint", "expected { color, seconds } or off, got " + raw);
                }
            }
            return new Reactions(hurt, poise, enrage, tint, steadfast);
        }

        private void onlyKeys(String key, ConfigurationSection parent, Set<String> allowed, String what) {
            for (String name : parent.getKeys(false)) {
                if (!allowed.contains(name)) {
                    error(key + "." + name, what);
                }
            }
        }

        private void onlyKeys(String key, Set<String> allowed, String what) {
            ConfigurationSection section = yaml.getConfigurationSection(key);
            if (section == null) {
                error(key, what + ", got " + yaml.get(key));
                return;
            }
            onlyKeys(key, section, allowed, what);
        }

        /** An optional animation the model must have; null if left out or missing (with an error). */
        private String reactionAnimation(String key, Map<String, Integer> modelAnimations) {
            if (!yaml.contains(key)) {
                return null;
            }
            String name = string(key);
            if (name != null && modelAnimations != null && !modelAnimations.containsKey(name)) {
                error(key, "the model has no animation called " + name);
                return null;
            }
            return name;
        }

        private MotionCurve motion(String key) {
            List<?> points = yaml.getList(key);
            if (points == null || points.isEmpty()) {
                error(key, "expected a list of [seconds, blocks] pairs");
                return null;
            }
            double[] seconds = new double[points.size()];
            double[] blocks = new double[points.size()];
            for (int i = 0; i < points.size(); i++) {
                if (!(points.get(i) instanceof List<?> pair) || pair.size() != 2
                        || !(pair.get(0) instanceof Number s) || !(pair.get(1) instanceof Number b)) {
                    error(key + "[" + i + "]", "expected [seconds, blocks], got " + points.get(i));
                    return null;
                }
                seconds[i] = s.doubleValue();
                blocks[i] = b.doubleValue();
            }
            try {
                return new MotionCurve(seconds, blocks);
            } catch (IllegalArgumentException e) {
                error(key, e.getMessage());
                return null;
            }
        }

        private Cue cue(String key, Map<?, ?> entry, Map<String, EffectDefinition> effects, Integer length) {
            Object effect = entry.get("effect");
            Object at = entry.get("at");
            if (!(effect instanceof String name) || !effects.containsKey(name)) {
                // An effect that is declared but broken already has its own error.
                if (!yaml.contains("effects." + effect)) {
                    error(key + ".effect", "no effect called " + effect + " under effects");
                }
                return null;
            }
            if (!(at instanceof Number seconds) || seconds.doubleValue() < 0) {
                error(key + ".at", at instanceof String s && s.strip().equalsIgnoreCase("TODO")
                        ? "still TODO" : "expected seconds >= 0, got " + at);
                return null;
            }
            int tick = Ticks.of(seconds.doubleValue());
            if (length != null && tick > length) {
                error(key + ".at", seconds + " s is after the animation ends (" + Ticks.seconds(length) + " s)");
                return null;
            }
            Offset offset = entry.containsKey("offset") ? offset(key + ".offset", entry.get("offset")) : Offset.ZERO;
            return offset == null ? null : new EffectCue(tick, name, offset);
        }

        /**
         * {@code sounds:} in mob.yml: the sounds of animations that aren't attacks, by animation. A looping
         * animation plays them again each time round.
         */
        Map<String, List<SoundCue>> animationSounds(Map<String, Integer> modelAnimations, Set<String> bones) {
            Map<String, List<SoundCue>> sounds = new LinkedHashMap<>();
            ConfigurationSection section = yaml.getConfigurationSection("sounds");
            if (section == null) {
                if (yaml.contains("sounds")) {
                    error("sounds", "expected animation names, each with a list of sounds");
                }
                return sounds;
            }
            Map<String, String> attackAnimations = new HashMap<>();
            ConfigurationSection attackSection = yaml.getConfigurationSection("attacks");
            if (attackSection != null) {
                for (String attack : attackSection.getKeys(false)) {
                    String animation = attackSection.getString(attack + ".animation");
                    if (animation != null) {
                        attackAnimations.putIfAbsent(animation, attack);
                    }
                }
            }
            for (String animation : section.getKeys(false)) {
                String key = "sounds." + animation;
                Integer length = modelAnimations == null ? null : modelAnimations.get(animation);
                if (modelAnimations != null && length == null) {
                    error(key, "the model has no animation called " + animation);
                    continue;
                }
                if (attackAnimations.containsKey(animation)) {
                    error(key, "attack " + attackAnimations.get(animation) + " plays " + animation
                            + "; put its sounds in attacks." + attackAnimations.get(animation) + ".timeline");
                    continue;
                }
                List<Map<?, ?>> entries = yaml.getMapList(key);
                if (entries.isEmpty()) {
                    error(key, "expected a list of sounds, got " + yaml.get(key));
                    continue;
                }
                List<SoundCue> cues = new ArrayList<>();
                for (int i = 0; i < entries.size(); i++) {
                    SoundCue cue = sound(key + "[" + i + "]", entries.get(i), length, bones, false);
                    if (cue != null) {
                        cues.add(cue);
                    }
                }
                cues.sort(Comparator.comparingInt(SoundCue::tick));
                sounds.put(animation, cues);
            }
            return sounds;
        }

        /**
         * {@code { at: 1.5, sound: entity.ravager.step, volume: 1, pitch: 1, bone: left_paw }}. Volume and
         * pitch default to 1. {@code every} (seconds) repeats it, for effects only.
         */
        private SoundCue sound(String key, Map<?, ?> entry, Integer length, Set<String> bones, boolean repeats) {
            int before = errors.size();
            for (Object name : entry.keySet()) {
                if (!SOUND_KEYS.contains(String.valueOf(name))) {
                    error(key + "." + name, "a sound entry has at, sound, volume, pitch, bone" + (repeats ? " and every" : ""));
                }
            }
            String sound = soundKey(key + ".sound", entry.get("sound"));
            Object at = entry.get("at");
            int tick = -1;
            if (!(at instanceof Number seconds) || seconds.doubleValue() < 0) {
                error(key + ".at", at instanceof String s && s.strip().equalsIgnoreCase("TODO")
                        ? "still TODO" : "expected seconds >= 0, got " + at);
            } else {
                tick = Ticks.of(seconds.doubleValue());
                if (length != null && tick > length) {
                    error(key + ".at", seconds + " s is after the end (" + Ticks.seconds(length) + " s)");
                }
            }
            double volume = entry.containsKey("volume") ? entryNumber(key + ".volume", entry.get("volume"), 0, false) : 1;
            if (volume > MAX_VOLUME) {
                error(key + ".volume", "must be at most " + MAX_VOLUME + " (heard " + (int) (16 * MAX_VOLUME)
                        + " blocks away), got " + volume);
            }
            double pitch = entry.containsKey("pitch") ? entryNumber(key + ".pitch", entry.get("pitch"), 0, false) : 1;
            if (pitch < MIN_PITCH || pitch > MAX_PITCH) {
                error(key + ".pitch", "must be between " + MIN_PITCH + " and " + MAX_PITCH + " (the client clamps it), got " + pitch);
            }
            String bone = entry.containsKey("bone") ? bone(key + ".bone", entry.get("bone"), bones) : null;
            int every = 0;
            if (entry.containsKey("every")) {
                if (!repeats) {
                    error(key + ".every", "only effect sounds repeat; looping animations repeat their sounds by themselves");
                } else {
                    every = Math.max(1, Ticks.of(entryNumber(key + ".every", entry.get("every"), 0, false)));
                }
            }
            if (errors.size() > before) {
                return null;
            }
            return new SoundCue(tick, sound, (float) volume, (float) pitch, bone, every);
        }

        private String bone(String key, Object raw, Set<String> bones) {
            if (!(raw instanceof String name) || name.isBlank()) {
                error(key, "expected a bone name, got " + raw);
                return null;
            }
            if (!bones.isEmpty() && !bones.contains(name.toLowerCase(Locale.ROOT))) {
                error(key, "no bone called " + name + " (bone names are written without their tags, such as h_)");
                return null;
            }
            return name;
        }

        /**
         * {@code { at: 1.2, particle: end_rod, count: 2, spread: 0.1, speed: 0, bone: bell, trail: 0.4 }}.
         * At a bone, or at {@code offset} [forward, right, up] from the feet. {@code trail} (seconds) emits it
         * every tick for that long, along the bone's path. The particle's data comes from color, to-color,
         * size, block or item, whichever it needs.
         */
        private ParticleCue particle(String key, Map<?, ?> entry, Integer length, Set<String> bones) {
            int before = errors.size();
            for (Object name : entry.keySet()) {
                if (!PARTICLE_KEYS.contains(String.valueOf(name))) {
                    error(key + "." + name, "a particle entry has at, particle, count, spread, speed, bone or offset,"
                            + " trail, and color, to-color, size, block or item for its data");
                }
            }
            Particle particle = particleType(key + ".particle", entry.get("particle"));
            Object at = entry.get("at");
            int tick = -1;
            if (!(at instanceof Number seconds) || seconds.doubleValue() < 0) {
                error(key + ".at", at instanceof String s && s.strip().equalsIgnoreCase("TODO")
                        ? "still TODO" : "expected seconds >= 0, got " + at);
            } else {
                tick = Ticks.of(seconds.doubleValue());
                if (length != null && tick > length) {
                    error(key + ".at", seconds + " s is after the end (" + Ticks.seconds(length) + " s)");
                }
            }
            int count = 1;
            if (entry.containsKey("count")) {
                double n = entryNumber(key + ".count", entry.get("count"), 1, true);
                if (n != Math.rint(n) || n > MAX_PARTICLE_COUNT) {
                    error(key + ".count", "must be a whole number from 1 to " + MAX_PARTICLE_COUNT + ", got " + entry.get("count"));
                }
                count = (int) n;
            }
            double spread = entry.containsKey("spread") ? entryNumber(key + ".spread", entry.get("spread"), 0, true) : 0;
            if (spread > MAX_SPREAD) {
                error(key + ".spread", "must be at most " + MAX_SPREAD + " blocks, got " + spread);
            }
            double speed = entry.containsKey("speed") ? entryNumber(key + ".speed", entry.get("speed"), 0, true) : 0;
            if (speed > MAX_PARTICLE_SPEED) {
                error(key + ".speed", "must be at most " + MAX_PARTICLE_SPEED + ", got " + speed);
            }
            String bone = null;
            Offset offset = Offset.ZERO;
            if (entry.containsKey("bone") && entry.containsKey("offset")) {
                error(key, "give a bone or an offset, not both");
            } else if (entry.containsKey("bone")) {
                bone = bone(key + ".bone", entry.get("bone"), bones);
            } else if (entry.containsKey("offset")) {
                offset = offset(key + ".offset", entry.get("offset"));
            }
            int trail = 0;
            if (entry.containsKey("trail")) {
                trail = Ticks.of(entryNumber(key + ".trail", entry.get("trail"), 0, false));
                if (!entry.containsKey("bone")) {
                    error(key + ".trail", "a trail follows a bone; give bone");
                } else if (length != null && tick >= 0 && tick + trail > length) {
                    error(key + ".trail", "runs past the end of the animation (" + Ticks.seconds(length) + " s)");
                }
            }
            Object data = particle == null ? null : particleData(key, particle, entry);
            if (errors.size() > before) {
                return null;
            }
            return new ParticleCue(tick, particle, data, count, spread, speed, bone, offset, trail);
        }

        private Particle particleType(String key, Object raw) {
            if (!(raw instanceof String text) || text.isBlank() || text.strip().equalsIgnoreCase("TODO")) {
                error(key, raw == null ? "missing" : raw instanceof String ? "still TODO" : "expected a particle name, got " + raw);
                return null;
            }
            String full = text.contains(":") ? text.toLowerCase(Locale.ROOT) : "minecraft:" + text.toLowerCase(Locale.ROOT);
            Particle particle = PARTICLES.get(full);
            if (particle == null) {
                error(key, "no particle called " + full);
            }
            return particle;
        }

        /** The data {@code particle} needs, from the entry's data keys; a key it can't use is an error. */
        private Object particleData(String key, Particle particle, Map<?, ?> entry) {
            Class<?> type = particle.getDataType();
            Set<String> wanted = switch (type.getSimpleName()) {
                case "Void" -> Set.of();
                case "DustOptions" -> Set.of("color", "size");
                case "DustTransition" -> Set.of("color", "to-color", "size");
                case "Color" -> Set.of("color");
                case "BlockData" -> Set.of("block");
                case "ItemStack" -> Set.of("item");
                default -> null;
            };
            String name = particle.getKey().getKey();
            if (wanted == null) {
                error(key + ".particle", name + " needs " + type.getSimpleName() + " data, which mob.yml can't give yet");
                return null;
            }
            for (Object k : entry.keySet()) {
                if (PARTICLE_DATA_KEYS.contains(String.valueOf(k)) && !wanted.contains(String.valueOf(k))) {
                    error(key + "." + k, name + (wanted.isEmpty() ? " takes no data" : " takes " + String.join(", ", new TreeSet<>(wanted))));
                }
            }
            return switch (type.getSimpleName()) {
                case "DustOptions" -> {
                    Color color = color(key + ".color", entry.get("color"));
                    float size = dustSize(key, entry);
                    yield color == null ? null : new Particle.DustOptions(color, size);
                }
                case "DustTransition" -> {
                    Color from = color(key + ".color", entry.get("color"));
                    Color to = color(key + ".to-color", entry.get("to-color"));
                    float size = dustSize(key, entry);
                    yield from == null || to == null ? null : new Particle.DustTransition(from, to, size);
                }
                case "Color" -> color(key + ".color", entry.get("color"));
                case "BlockData" -> blockData(key + ".block", entry.get("block"));
                case "ItemStack" -> {
                    Material item = material(key + ".item", entry.get("item"));
                    yield item == null ? null : new ItemStack(item);
                }
                default -> null;
            };
        }

        private float dustSize(String key, Map<?, ?> entry) {
            if (!entry.containsKey("size")) {
                return 1;
            }
            double size = entryNumber(key + ".size", entry.get("size"), MIN_DUST_SIZE, true);
            if (size > MAX_DUST_SIZE) {
                error(key + ".size", "must be at most " + MAX_DUST_SIZE + ", got " + size);
            }
            return (float) size;
        }

        private Color color(String key, Object raw) {
            if (!(raw instanceof String text) || !COLOR.matcher(text).matches()) {
                error(key, raw == null ? "missing: give a colour such as \"#ffaa00\"" : "expected a colour such as \"#ffaa00\", got " + raw);
                return null;
            }
            return Color.fromRGB(Integer.parseInt(text.substring(1), 16));
        }

        private BlockData blockData(String key, Object raw) {
            Material material = material(key, raw);
            if (material == null) {
                return null;
            }
            if (!material.isBlock()) {
                error(key, material.getKey() + " is not a block");
                return null;
            }
            return material.createBlockData();
        }

        /** {@code hitbox:}: the body's size, and with {@code mode: bones} how its parts take hits. */
        MobDefinition.Hitbox hitbox(String model, Set<String> bones, Map<String, EffectDefinition> effects) {
            double width = positive("hitbox.width"), height = positive("hitbox.height");
            ConfigurationSection section = yaml.getConfigurationSection("hitbox");
            if (section == null) {
                return new MobDefinition.Hitbox(width, height, false, Map.of());
            }
            onlyKeys("hitbox", section, Set.of("width", "height", "mode", "parts"), "hitbox has width, height, mode and parts");
            String mode = section.contains("mode") ? string("hitbox.mode") : "entity";
            if ("bones".equals(mode)) {
                Set<String> hitboxes = hitboxBones(model);
                return new MobDefinition.Hitbox(width, height, true, hitParts(hitboxes, bones, effects));
            }
            if (mode != null && !mode.equals("entity")) {
                error("hitbox.mode", "must be entity or bones, got " + mode);
            } else if (section.contains("parts")) {
                error("hitbox.parts", "needs mode: bones");
            }
            return new MobDefinition.Hitbox(width, height, false, Map.of());
        }

        /** The hitbox bones of every model the mob wears; each model needs at least one. */
        private Set<String> hitboxBones(String model) {
            Map<String, String> worn = new LinkedHashMap<>();
            if (model != null) {
                worn.put("model", model);
            }
            List<Map<?, ?>> phases = yaml.getMapList("phases");
            for (int i = 0; i < phases.size(); i++) {
                if (phases.get(i).get("model") instanceof String other) {
                    worn.put("phases[" + i + "].model", other);
                }
            }
            Set<String> all = new HashSet<>();
            worn.forEach((key, name) -> models.hitboxBones(name).ifPresent(found -> {
                if (found.isEmpty()) {
                    error("hitbox.mode", "bones needs hitbox bones, and " + key + " " + name
                            + " has none; list them under hitboxes in build.json");
                } else if (hitboxLimit > 0 && found.size() > hitboxLimit) {
                    error("hitbox.mode", key + " " + name + " has " + found.size() + " hitbox bones, over the limit of "
                            + hitboxLimit + " (limits.hitboxes-per-mob)");
                }
                all.addAll(found);
            }));
            return all;
        }

        private Map<String, HitPart> hitParts(Set<String> hitboxes, Set<String> bones, Map<String, EffectDefinition> effects) {
            Map<String, HitPart> parts = new LinkedHashMap<>();
            if (!yaml.contains("hitbox.parts")) {
                return parts;
            }
            if (!(asMap(yaml.get("hitbox.parts")) instanceof Map<?, ?> map)) {
                error("hitbox.parts", "expected hitbox bones, each with damage and break, got " + yaml.get("hitbox.parts"));
                return parts;
            }
            map.forEach((bone, raw) -> {
                String name = String.valueOf(bone).toLowerCase(Locale.ROOT);
                String key = "hitbox.parts." + bone;
                if (!hitboxes.isEmpty() && !hitboxes.contains(name)) {
                    error(key, "no hitbox bone called " + bone + "; the model has " + new TreeSet<>(hitboxes));
                    return;
                }
                if (!(raw instanceof Map<?, ?> part)) {
                    error(key, "expected { damage, break }, got " + raw);
                    return;
                }
                onlyKeys(key, part, Set.of("damage", "break"), "a part has damage and break");
                double damage = atMost(key + ".damage", number(key, part, "damage", 1, 0, true), MAX_PART_DAMAGE);
                HitPart.Break breaks = part.containsKey("break")
                        ? partBreak(key + ".break", asMap(part.get("break")), name, damage, bones, effects) : null;
                parts.put(name, new HitPart(damage, breaks));
            });
            return parts;
        }

        private HitPart.Break partBreak(String key, Map<?, ?> map, String part, double damage, Set<String> bones,
                Map<String, EffectDefinition> effects) {
            if (map == null) {
                error(key, "expected { health, hide, effect, damage-after }");
                return null;
            }
            onlyKeys(key, map, Set.of("health", "hide", "effect", "damage-after"),
                    "break has health, hide, effect and damage-after");
            double health = number(key, map, "health", Double.NaN, 0, false);
            Set<String> hide = map.containsKey("hide") ? boneSet(key + ".hide", map.get("hide"), bones) : Set.of(part);
            String effect = landingEffect(key + ".effect", map.get("effect"), effects);
            double after = atMost(key + ".damage-after", number(key, map, "damage-after", damage, 0, true), MAX_PART_DAMAGE);
            return new HitPart.Break(health, hide, effect, after);
        }

        /** {@code held:} and {@code hidden:}: how the mob looks while no attack changes it. */
        Look look(Set<String> bones) {
            Look look = Look.PLAIN;
            if (yaml.contains("held")) {
                if (asMap(yaml.get("held")) instanceof Map<?, ?> held) {
                    onlyKeys("held", held, Set.of("right", "left"), "held has right and left");
                    for (HeldItem.Hand hand : HeldItem.Hand.values()) {
                        String side = hand.name().toLowerCase(Locale.ROOT);
                        Object raw = held.get(side);
                        if (raw instanceof Map<?, ?> map) {
                            onlyKeys("held." + side, map, Set.of("item", "item-model"), "a held item has item and item-model");
                            look = look.holding(hand, heldItem("held." + side, map.get("item"), map.get("item-model")));
                        } else if (raw != null) {
                            look = look.holding(hand, heldItem("held." + side, raw, null));
                        }
                    }
                } else {
                    error("held", "expected { right, left }, got " + yaml.get("held"));
                }
            }
            return yaml.contains("hidden") ? look.hiding(boneSet("hidden", yaml.get("hidden"), bones)) : look;
        }

        /** {@code { at, hold: item, hand, item-model, keep }}, {@code { at, show: bones, keep }} or the same with hide. */
        private LookCue look(String key, Map<?, ?> entry, Integer length, Set<String> bones) {
            int before = errors.size();
            int tick = cueTick(key + ".at", entry.get("at"), length);
            boolean keep = flag(key, entry, "keep");
            LookCue cue;
            if (entry.containsKey("hold")) {
                onlyKeys(key, entry, Set.of("at", "hold", "hand", "item-model", "keep"), "hold has at, hand, item-model and keep");
                HeldItem.Hand hand = choice(key + ".hand", or(entry, "hand", "right"), HeldItem.Hand.class, "right or left");
                cue = new LookCue.Hold(tick, hand, heldItem(key + ".hold", entry.get("hold"), entry.get("item-model")), keep);
            } else {
                String kind = entry.containsKey("show") ? "show" : "hide";
                onlyKeys(key, entry, Set.of("at", kind, "keep"), kind + " has at and keep");
                Set<String> names = boneSet(key + "." + kind, entry.get(kind), bones);
                cue = kind.equals("show") ? new LookCue.Show(tick, names, keep) : new LookCue.Hide(tick, names, keep);
            }
            return errors.size() > before ? null : cue;
        }

        private HeldItem heldItem(String key, Object raw, Object itemModel) {
            if ("none".equals(raw)) {
                return HeldItem.NONE;
            }
            Material material = material(key, raw);
            if (material != null && !material.isItem()) {
                error(key, raw + " can't be held");
            }
            NamespacedKey model = null;
            if (itemModel != null) {
                model = itemModel instanceof String text ? NamespacedKey.fromString(text) : null;
                if (model == null) {
                    error(key, "item-model must be a key such as infinityengine:flame_sword, got " + itemModel);
                }
            }
            return material == null ? HeldItem.NONE : new HeldItem(material, model);
        }

        /** One bone name or a list of them, in lower case. */
        private Set<String> boneSet(String key, Object raw, Set<String> bones) {
            List<?> names = raw instanceof List<?> list ? list : raw == null ? List.of() : List.of(raw);
            if (names.isEmpty()) {
                error(key, "expected a bone name or a list of them");
            }
            Set<String> out = new HashSet<>();
            for (Object name : names) {
                String bone = bone(key, name, bones);
                if (bone != null) {
                    out.add(bone.toLowerCase(Locale.ROOT));
                }
            }
            return out;
        }

        private Material material(String key, Object raw) {
            Material material = raw instanceof String text ? Material.matchMaterial(text) : null;
            if (material == null) {
                error(key, raw == null ? "missing" : "no block or item called " + raw);
            }
            return material;
        }

        /** A sound key with its namespace; vanilla keys must exist, pack keys are checked by mobtool pack. */
        private String soundKey(String key, Object raw) {
            if (!(raw instanceof String text) || text.isBlank() || text.strip().equalsIgnoreCase("TODO")) {
                error(key, raw == null ? "missing" : raw instanceof String ? "still TODO" : "expected a sound key, got " + raw);
                return null;
            }
            if (!SOUND_KEY.matcher(text).matches()) {
                error(key, "'" + text + "' is not a sound key: use lowercase letters, digits and _ . - /, with an optional namespace:");
                return null;
            }
            String full = text.contains(":") ? text : "minecraft:" + text;
            if (full.startsWith("minecraft:") && !vanillaSound.test(full)) {
                error(key, "no vanilla sound called " + full + "; a sound from our pack needs its namespace, such as infinityengine:");
                return null;
            }
            return full;
        }

        Map<String, Integer> model(String key, String model) {
            var animations = models.animations(model);
            if (animations.isEmpty()) {
                error(key, "no model called " + model + " is loaded");
                return null;
            }
            return animations.get();
        }

        /** A section as a plain map, nested sections included, so mob.yml's maps read the same everywhere. */
        private Map<?, ?> asMap(Object raw) {
            if (raw instanceof ConfigurationSection section) {
                Map<String, Object> out = new LinkedHashMap<>();
                for (String k : section.getKeys(false)) {
                    Object value = section.get(k);
                    out.put(k, value instanceof ConfigurationSection ? asMap(value) : value);
                }
                return out;
            }
            return raw instanceof Map<?, ?> map ? map : null;
        }

        /** {@code name} in {@code map}: a number at least {@code min}, or {@code fallback} if left out (NaN: required). */
        private double number(String key, Map<?, ?> map, String name, double fallback, double min, boolean minAllowed) {
            if (!map.containsKey(name)) {
                if (Double.isNaN(fallback)) {
                    error(key + "." + name, "missing");
                }
                return fallback;
            }
            return entryNumber(key + "." + name, map.get(name), min, minAllowed);
        }

        private double atMost(String key, double value, double max) {
            if (value > max) {
                error(key, "must be at most " + max + ", got " + value);
            }
            return value;
        }

        private static Object or(Map<?, ?> map, String name, Object fallback) {
            return map.containsKey(name) ? map.get(name) : fallback;
        }

        private boolean flag(String key, Map<?, ?> map, String name) {
            Object value = or(map, name, Boolean.FALSE);
            if (!(value instanceof Boolean b)) {
                error(key + "." + name, "expected true or false, got " + value);
                return false;
            }
            return b;
        }

        /** A particle given as its name or as a particle entry without at, bone, offset or trail. */
        private ParticleCue particleSpec(String key, Object raw, Set<String> extra) {
            Map<Object, Object> entry = new LinkedHashMap<>();
            if (raw instanceof String name) {
                entry.put("particle", name);
            } else if (asMap(raw) instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    if (!extra.contains(String.valueOf(e.getKey()))) {
                        entry.put(e.getKey(), e.getValue());
                    }
                }
            } else {
                error(key, "expected a particle name or { particle, count, ... }, got " + raw);
                return null;
            }
            if (entry.containsKey("at") || entry.containsKey("bone") || entry.containsKey("offset") || entry.containsKey("trail")) {
                error(key, "these particles go where the attack is: no at, bone, offset or trail");
                return null;
            }
            entry.put("at", 0);
            return particle(key, entry, null, Set.of());
        }

        /** An effect a projectile or strike may start where it lands: it must stay put (anchor: world). */
        private String landingEffect(String key, Object raw, Map<String, EffectDefinition> effects) {
            if (raw == null) {
                return null;
            }
            EffectDefinition effect = raw instanceof String name ? effects.get(name) : null;
            if (effect == null) {
                if (!yaml.contains("effects." + raw)) {
                    error(key, "no effect called " + raw + " under effects");
                }
                return null;
            }
            if (effect.anchor() != Anchor.WORLD) {
                error(key, raw + " has anchor " + effect.anchor().name().toLowerCase(Locale.ROOT)
                        + "; an effect where something lands needs anchor: world");
                return null;
            }
            return effect.id();
        }

        /** {@code projectiles.<name>}: see mob-yml.md. Speeds in blocks per second, times in seconds. */
        ProjectileDefinition projectile(String key, String name, Map<String, EffectDefinition> effects) {
            int before = errors.size();
            Map<?, ?> p = asMap(yaml.get(key));
            if (p == null) {
                error(key, "expected a projectile such as { speed: 18, damage: 8, particles: end_rod }, got " + yaml.get(key));
                return null;
            }
            onlyKeys(key, p, PROJECTILE_KEYS, "a projectile has model, animation, particles, speed, path, gravity, turn,"
                    + " range, life, radius, damage, on-hit, on-block, bounces and burst");
            String model = null, animation = null;
            if (p.containsKey("model")) {
                model = p.get("model") instanceof String text ? text : null;
                Object anim = p.get("animation");
                animation = anim instanceof String text ? text : null;
                if (model == null) {
                    error(key + ".model", "expected a model name, got " + p.get("model"));
                } else if (animation == null) {
                    error(key + ".animation", anim == null ? "missing: a projectile model needs its animation" : "expected an animation name, got " + anim);
                } else {
                    Map<String, Integer> animations = model(key + ".model", model);
                    if (animations != null && !animations.containsKey(animation)) {
                        error(key + ".animation", "model " + model + " has no animation called " + animation);
                    }
                }
            } else if (p.containsKey("animation")) {
                error(key + ".animation", "an animation needs a model");
            }
            ParticleCue trail = null;
            int trailEvery = 1;
            if (p.containsKey("particles")) {
                trail = particleSpec(key + ".particles", p.get("particles"), Set.of("every"));
                Map<?, ?> spec = asMap(p.get("particles"));
                if (spec != null && spec.containsKey("every")) {
                    trailEvery = Math.max(1, Ticks.of(entryNumber(key + ".particles.every", spec.get("every"), 0, false)));
                }
            } else if (model == null) {
                error(key, "give it a model or particles, or nobody will see it");
            }
            double speed = atMost(key + ".speed", number(key, p, "speed", Double.NaN, 0, false), MAX_PROJECTILE_SPEED) / 20;
            ProjectileDefinition.Path path = choice(key + ".path", or(p, "path", "straight"),
                    ProjectileDefinition.Path.class, "straight, arc or homing");
            double gravity = 0, turn = 0;
            if (p.containsKey("gravity") && path != ProjectileDefinition.Path.ARC) {
                error(key + ".gravity", "only an arc falls; set path: arc");
            } else if (path == ProjectileDefinition.Path.ARC) {
                gravity = atMost(key + ".gravity", number(key, p, "gravity", 0.05, 0, false), 1);
            }
            if (p.containsKey("turn") && path != ProjectileDefinition.Path.HOMING) {
                error(key + ".turn", "only a homing projectile turns; set path: homing");
            } else if (path == ProjectileDefinition.Path.HOMING) {
                turn = Math.toRadians(atMost(key + ".turn", number(key, p, "turn", Double.NaN, 0, false), 3600)) / 20;
            }
            if (!p.containsKey("range") && !p.containsKey("life")) {
                error(key, "give it a range (blocks) or a life (seconds), or both");
            }
            double range = atMost(key + ".range", number(key, p, "range", MAX_RANGED_REACH * 2, 0, false), 256);
            double life = atMost(key + ".life", number(key, p, "life", MAX_PROJECTILE_LIFE, 0, false), MAX_PROJECTILE_LIFE);
            double radius = atMost(key + ".radius", number(key, p, "radius", 0.3, 0, false), 4);
            double damage = number(key, p, "damage", Double.NaN, 0, true);
            List<HitEffect> onHit = p.containsKey("on-hit") ? onHit(key + ".on-hit", p.get("on-hit"), effects) : List.of();
            ProjectileDefinition.OnBlock onBlock = choice(key + ".on-block", or(p, "on-block", "stop"),
                    ProjectileDefinition.OnBlock.class, "stop, bounce or burst");
            int bounces = 0;
            if (p.containsKey("bounces") && onBlock != ProjectileDefinition.OnBlock.BOUNCE) {
                error(key + ".bounces", "only on-block: bounce bounces");
            } else if (onBlock == ProjectileDefinition.OnBlock.BOUNCE) {
                double n = atMost(key + ".bounces", number(key, p, "bounces", 1, 1, true), MAX_BOUNCES);
                if (n != Math.rint(n)) {
                    error(key + ".bounces", "must be a whole number, got " + n);
                }
                bounces = (int) n;
            }
            ProjectileDefinition.Burst burst = null;
            if (p.containsKey("burst") && onBlock != ProjectileDefinition.OnBlock.BURST) {
                error(key + ".burst", "only on-block: burst bursts");
            } else if (onBlock == ProjectileDefinition.OnBlock.BURST) {
                Map<?, ?> b = asMap(p.get("burst"));
                if (b == null) {
                    error(key + ".burst", p.containsKey("burst") ? "expected { radius, damage, effect, on-hit }, got " + p.get("burst")
                            : "missing: on-block: burst needs a burst");
                } else {
                    String bk = key + ".burst";
                    onlyKeys(bk, b, Set.of("radius", "damage", "effect", "on-hit"), "a burst has radius, damage, effect and on-hit");
                    double burstRadius = atMost(bk + ".radius", number(bk, b, "radius", Double.NaN, 0, false), 16);
                    double burstDamage = number(bk, b, "damage", Double.NaN, 0, true);
                    String effect = landingEffect(bk + ".effect", b.get("effect"), effects);
                    List<HitEffect> burstHit = b.containsKey("on-hit") ? onHit(bk + ".on-hit", b.get("on-hit"), effects) : List.of();
                    burst = new ProjectileDefinition.Burst(burstRadius, burstDamage, effect, burstHit);
                }
            }
            if (errors.size() > before) {
                return null;
            }
            return new ProjectileDefinition(name, model, animation, trail, trailEvery, speed, path, gravity, turn, range,
                    Ticks.of(life), radius, damage, onHit, onBlock, bounces, burst);
        }

        private <E extends Enum<E>> E choice(String key, Object raw, Class<E> type, String allowed) {
            if (raw instanceof String text) {
                try {
                    return Enum.valueOf(type, text.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    // falls through to the error
                }
            }
            error(key, "expected " + allowed + ", got " + raw);
            return null;
        }

        /** {@code at} as one tick within the animation, or -1 after an error. */
        private int cueTick(String key, Object at, Integer length) {
            if (!(at instanceof Number seconds) || seconds.doubleValue() < 0) {
                error(key, at instanceof String s && s.strip().equalsIgnoreCase("TODO") ? "still TODO" : "expected seconds >= 0, got " + at);
                return -1;
            }
            int tick = Ticks.of(seconds.doubleValue());
            if (length != null && tick > length) {
                error(key, seconds + " s is after the animation ends (" + Ticks.seconds(length) + " s)");
                return -1;
            }
            return tick;
        }

        /** A timeline entry with projectile, wave, strike or beam. */
        private RangedCue ranged(String key, Map<?, ?> entry, Integer length, Map<String, EffectDefinition> effects,
                Map<String, ProjectileDefinition> projectiles, Set<String> bones) {
            int before = errors.size();
            int tick = cueTick(key + ".at", entry.get("at"), length);
            RangedCue cue;
            if (entry.containsKey("projectile")) {
                onlyKeys(key, entry, Set.of("at", "projectile", "bone", "offset", "aim", "count", "spread"),
                        "a projectile entry has at, projectile, bone or offset, aim, count and spread");
                Object name = entry.get("projectile");
                if (!(name instanceof String text) || !projectiles.containsKey(text)) {
                    if (!yaml.contains("projectiles." + name)) {
                        error(key + ".projectile", "no projectile called " + name + " under projectiles");
                    }
                    return null;
                }
                String bone = null;
                Offset offset = Offset.ZERO;
                if (entry.containsKey("bone") && entry.containsKey("offset")) {
                    error(key, "give a bone or an offset, not both");
                } else if (entry.containsKey("bone")) {
                    bone = bone(key + ".bone", entry.get("bone"), bones);
                } else if (entry.containsKey("offset")) {
                    offset = offset(key + ".offset", entry.get("offset"));
                }
                RangedCue.Aim aim = choice(key + ".aim", or(entry, "aim", "target"), RangedCue.Aim.class, "target or forward");
                double count = atMost(key + ".count", number(key, entry, "count", 1, 1, true), MAX_PROJECTILE_COUNT);
                if (count != Math.rint(count)) {
                    error(key + ".count", "must be a whole number, got " + count);
                }
                double spread = atMost(key + ".spread", number(key, entry, "spread", 0, 0, true), 360);
                cue = new RangedCue.Projectile(tick, text, bone, offset, aim, (int) count, spread);
            } else {
                String kind = entry.containsKey("wave") ? "wave" : entry.containsKey("strike") ? "strike" : "beam";
                onlyKeys(key, entry, Set.of("at", kind), "a " + kind + " entry has at and " + kind);
                Map<?, ?> m = asMap(entry.get(kind));
                String k = key + "." + kind;
                if (m == null) {
                    error(k, "expected a map of its settings, got " + entry.get(kind));
                    return null;
                }
                cue = switch (kind) {
                    case "wave" -> wave(k, m, tick, effects);
                    case "strike" -> strike(k, m, tick, effects);
                    default -> beam(k, m, tick, effects, bones);
                };
            }
            return errors.size() > before ? null : cue;
        }

        private RangedCue.Wave wave(String key, Map<?, ?> m, int tick, Map<String, EffectDefinition> effects) {
            onlyKeys(key, m, Set.of("speed", "reach", "width", "height", "damage", "particle", "offset", "on-hit"),
                    "a wave has speed, reach, width, height, damage, particle, offset and on-hit");
            double speed = atMost(key + ".speed", number(key, m, "speed", Double.NaN, 0, false), MAX_PROJECTILE_SPEED) / 20;
            double reach = atMost(key + ".reach", number(key, m, "reach", Double.NaN, 0, false), MAX_RANGED_REACH);
            double width = atMost(key + ".width", number(key, m, "width", 1, 0, false), 8);
            double height = atMost(key + ".height", number(key, m, "height", 1, 0, false), 16);
            double damage = number(key, m, "damage", Double.NaN, 0, true);
            ParticleCue particle = m.containsKey("particle") ? particleSpec(key + ".particle", m.get("particle"), Set.of()) : null;
            Offset offset = m.containsKey("offset") ? offset(key + ".offset", m.get("offset")) : Offset.ZERO;
            List<HitEffect> onHit = m.containsKey("on-hit") ? onHit(key + ".on-hit", m.get("on-hit"), effects) : List.of();
            return new RangedCue.Wave(tick, offset, speed, reach, width, height, damage, particle, onHit);
        }

        private RangedCue.Strike strike(String key, Map<?, ?> m, int tick, Map<String, EffectDefinition> effects) {
            onlyKeys(key, m, Set.of("delay", "radius", "height", "damage", "warn", "effect", "offset", "on-hit"),
                    "a strike has delay, radius, height, damage, warn, effect, offset and on-hit");
            double delay = atMost(key + ".delay", number(key, m, "delay", Double.NaN, 0, false), 10);
            double radius = atMost(key + ".radius", number(key, m, "radius", Double.NaN, 0, false), 16);
            double height = atMost(key + ".height", number(key, m, "height", 3, 0, false), 16);
            double damage = number(key, m, "damage", Double.NaN, 0, true);
            ParticleCue warn = m.containsKey("warn") ? particleSpec(key + ".warn", m.get("warn"), Set.of()) : WARNING;
            String effect = landingEffect(key + ".effect", m.get("effect"), effects);
            Offset offset = m.containsKey("offset") ? offset(key + ".offset", m.get("offset")) : Offset.ZERO;
            List<HitEffect> onHit = m.containsKey("on-hit") ? onHit(key + ".on-hit", m.get("on-hit"), effects) : List.of();
            return new RangedCue.Strike(tick, offset, Math.max(1, Ticks.of(delay)), radius, height, damage, warn, effect, onHit);
        }

        private RangedCue.Beam beam(String key, Map<?, ?> m, int tick, Map<String, EffectDefinition> effects, Set<String> bones) {
            onlyKeys(key, m, Set.of("bone", "offset", "length", "width", "warn", "seconds", "damage", "every", "track",
                    "particle", "on-hit"), "a beam has bone or offset, length, width, warn, seconds, damage, every, track,"
                    + " particle and on-hit");
            String bone = null;
            Offset offset = Offset.ZERO;
            if (m.containsKey("bone") && m.containsKey("offset")) {
                error(key, "give a bone or an offset, not both");
            } else if (m.containsKey("bone")) {
                bone = bone(key + ".bone", m.get("bone"), bones);
            } else if (m.containsKey("offset")) {
                offset = offset(key + ".offset", m.get("offset"));
            }
            double length = atMost(key + ".length", number(key, m, "length", Double.NaN, 0, false), MAX_RANGED_REACH);
            double width = atMost(key + ".width", number(key, m, "width", 0.6, 0, false), 8);
            double warn = atMost(key + ".warn", number(key, m, "warn", 0, 0, true), 10);
            double seconds = atMost(key + ".seconds", number(key, m, "seconds", Double.NaN, 0, false), 30);
            double damage = number(key, m, "damage", Double.NaN, 0, true);
            double every = atMost(key + ".every", number(key, m, "every", MIN_BEAM_EVERY, 0, false), 30);
            if (every < MIN_BEAM_EVERY) {
                error(key + ".every", "must be at least " + MIN_BEAM_EVERY + " s: a player can't be hurt again for 10 ticks,"
                        + " so faster hits of the same damage are cancelled; raise damage instead");
            }
            boolean track = flag(key, m, "track");
            ParticleCue particle = particleSpec(key + ".particle", or(m, "particle", "end_rod"), Set.of());
            List<HitEffect> onHit = m.containsKey("on-hit") ? onHit(key + ".on-hit", m.get("on-hit"), effects) : List.of();
            return new RangedCue.Beam(tick, bone, offset, length, width, Ticks.of(warn), Math.max(1, Ticks.of(seconds)),
                    damage, Math.max(1, Ticks.of(every)), track, particle, WARNING, onHit);
        }

        EffectDefinition effect(String key, String name) {
            int before = errors.size();
            String model = string(key + ".model");
            String animation = string(key + ".animation");
            double life = positive(key + ".life");
            String anchorText = string(key + ".anchor");
            Anchor anchor = null;
            if (anchorText != null) {
                try {
                    anchor = Anchor.valueOf(anchorText.toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException e) {
                    error(key + ".anchor", "must be follow, world or target, got " + anchorText);
                }
            }
            if (model != null) {
                Map<String, Integer> animations = model(key + ".model", model);
                if (animations != null && animation != null && !animations.containsKey(animation)) {
                    error(key + ".animation", "model " + model + " has no animation called " + animation);
                }
            }
            List<SoundCue> sounds = new ArrayList<>();
            if (yaml.contains(key + ".sounds")) {
                List<Map<?, ?>> entries = yaml.getMapList(key + ".sounds");
                if (entries.isEmpty()) {
                    error(key + ".sounds", "expected a list of sounds, got " + yaml.get(key + ".sounds"));
                }
                Set<String> bones = model == null ? Set.of() : models.boneNames(model).orElse(Set.of());
                int lifeTicks = Double.isNaN(life) ? Integer.MAX_VALUE : Ticks.of(life);
                for (int i = 0; i < entries.size(); i++) {
                    SoundCue cue = sound(key + ".sounds[" + i + "]", entries.get(i), lifeTicks, bones, true);
                    if (cue != null) {
                        sounds.add(cue);
                    }
                }
            }
            if (errors.size() > before) {
                return null;
            }
            return new EffectDefinition(name, model, animation, Ticks.of(life), anchor, sounds);
        }
    }
}
