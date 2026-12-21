package dev.infinityengine.define;

import dev.infinityengine.timeline.Sequence;
import dev.infinityengine.timeline.SoundCue;
import java.util.List;
import java.util.Map;

/**
 * A mob as written in its mob.yml, checked and immutable. {@code attacks} hold what happens while each
 * attack plays; {@code rules} say when the AI may choose it. {@code sounds} are the sounds of the
 * animations that aren't attacks (idle, walk, death, phase changes), by animation. {@code projectiles} are
 * what its attacks may fire (Doc.md 8.5).
 */
public record MobDefinition(
        String id,
        String source,
        String base,
        String model,
        boolean sightTrace,
        String displayName,
        Bar bar,
        Stats stats,
        Hitbox hitbox,
        double walkSpeed,
        Map<String, LoopMode> animations,
        Map<String, List<SoundCue>> sounds,
        Map<String, EffectDefinition> effects,
        Map<String, Sequence> attacks,
        Map<String, AttackRules> rules,
        List<Phase> phases,
        Ai ai,
        Reactions reactions,
        Map<String, ProjectileDefinition> projectiles,
        Look look) {

    public MobDefinition {
        animations = Map.copyOf(animations);
        sounds = Map.copyOf(sounds);
        effects = Map.copyOf(effects);
        attacks = Map.copyOf(attacks);
        rules = Map.copyOf(rules);
        phases = List.copyOf(phases);
        projectiles = Map.copyOf(projectiles);
    }

    /** The model the mob wears in {@code phase} (1 is the first). */
    public String model(int phase) {
        return phase <= 1 ? model : phases.get(Math.min(phase, phases.size() + 1) - 2).model();
    }

    /** The name shown on the bar and nametag in {@code phase}: the last one a phase up to it set, else the mob's. */
    public String displayName(int phase) {
        for (int i = Math.min(phase - 1, phases.size()) - 1; i >= 0; i--) {
            String name = phases.get(i).displayName();
            if (name != null) {
                return name;
            }
        }
        return displayName;
    }

    /** The phase change waiting after {@code phase}, or null if it is the last. */
    public Phase next(int phase) {
        return phase - 1 < phases.size() ? phases.get(phase - 1) : null;
    }

    public record Stats(double health, double armor, double knockbackResistance) {
    }

    /**
     * The body's size, for walls, water and body-shaped attacks. With {@code bones}, hits land on the model's
     * hitbox bones instead of a box this size, and {@code parts} says how, by bone.
     */
    public record Hitbox(double width, double height, boolean bones, Map<String, HitPart> parts) {
        public Hitbox {
            parts = Map.copyOf(parts);
        }
    }

    /** The sounds of animation {@code name}, or none. */
    public List<SoundCue> sounds(String animation) {
        return sounds.getOrDefault(animation, List.of());
    }

    /** The loop mode mob.yml sets for an animation, or ONCE if it names none. */
    public LoopMode loopMode(String animation) {
        return animations.getOrDefault(animation, LoopMode.ONCE);
    }

    /** Settings that load but probably don't play as meant, in the order of their names. */
    public List<String> warnings() {
        return projectiles.values().stream().flatMap(p -> p.warnings().stream()).sorted().toList();
    }
}
