package dev.infinityengine.define;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

class DefinitionParserTest {

    private static final ModelCatalog MODELS = model -> Optional.ofNullable(Map.of(
            "boss", Map.of("idle", 96, "walk", 32, "death", 172, "dash", 120, "transition", 112),
            "boss2", Map.of("idle", 96, "transition", 112),
            "fx_slam", Map.of("ground_slam", 44)).get(model));

    private final DefinitionParser parser = new DefinitionParser(MODELS, Set.of("HUSK", "ZOMBIE")::contains,
            Set.of("minecraft:entity.ravager.step", "minecraft:block.bell.use")::contains);

    private static final String GOOD = """
            id: boss
            base: husk
            model: boss
            sight-trace: false
            stats: { health: 400, armor: 10, knockback-resistance: 1.0 }
            hitbox: { width: 2.0, height: 6.0 }
            walk-speed: 1.375
            animations:
              idle: loop
              death: hold
            effects:
              slam: { model: fx_slam, animation: ground_slam, life: 2.2, anchor: world }
            ai:
              duel: true
              recover: 0.5
            attacks:
              dash:
                animation: dash
                lock-facing-at: 1.84
                motion: [[1.84, 0.1], [2.0, 1.0], [3.6, 16.3]]
                range: [6, 18]
                cooldown: 10
                phases: [2]
                timeline:
                  - { at: 1.84, effect: slam, offset: [6.25, -0.06, 0] }
                  - { at: [1.84, 3.6], damage: 10, shape: body, radius: 0.5 }
            phases:
              - { at-health: 200, model: boss2, animation: transition, effect: slam, swap-at: 2.0, invulnerable: true }
            """;

    private DefinitionParser.Result parse(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return parser.parse(yaml, "mobs/boss/mob.yml");
    }

    @Test
    void goodFileLoads() throws Exception {
        var result = parse(GOOD);
        assertTrue(result.ok(), result.errors().toString());
        MobDefinition mob = result.definition();
        assertEquals("HUSK", mob.base());
        assertEquals(LoopMode.HOLD, mob.loopMode("death"));
        assertEquals(LoopMode.ONCE, mob.loopMode("walk"), "unlisted animations play once");
        assertEquals(44, mob.effects().get("slam").lifeTicks());
        assertEquals(Anchor.WORLD, mob.effects().get("slam").anchor());
    }

    @Test
    void schemaVersionAcceptsLegacyAndCurrentFiles() throws Exception {
        assertTrue(parse(GOOD).ok());
        assertTrue(parse("schema-version: 1\n" + GOOD).ok());
    }

    @Test
    void unsupportedSchemaVersionsExplainHowToRecover() throws Exception {
        for (String version : List.of("0", "2", "999", "future", "1.5")) {
            var result = parse("schema-version: " + version + "\n" + GOOD);
            assertFalse(result.ok(), version);
            assertTrue(result.errors().get(0).contains("schema-version"));
            assertTrue(result.errors().get(0).contains("matching engine version"));
        }
    }

    @Test
    void attacksBecomeSequencesWithDamageWindows() throws Exception {
        var result = parse(GOOD);
        assertTrue(result.ok(), result.errors().toString());
        var dash = result.definition().attacks().get("dash");
        assertEquals(120, dash.lengthTicks());
        assertEquals(37, dash.lockFacingTick());
        assertEquals(1, dash.timeline().cues().size(), "the damage entry is not a cue");
        assertEquals(1, dash.damage().size());
        var window = dash.damage().get(0);
        assertEquals(37, window.startTick());
        assertEquals(72, window.endTick());
        assertEquals(10, window.damage());
        assertEquals(dev.infinityengine.timeline.HitShape.Kind.BODY, window.shape().kind());
        assertEquals(6.0, window.shape().height(), "height defaults to the mob's hitbox");
        assertTrue(window.oncePerTarget());
        assertEquals(37, dash.timeline().cues().get(0).tick());
        assertEquals(6.25, ((dev.infinityengine.timeline.EffectCue) dash.timeline().cues().get(0)).offset().forward());
        assertEquals(16.3, dash.motion().atTick(72), 1e-9);
    }

    @Test
    void rulesPhasesAndAiAreRead() throws Exception {
        MobDefinition mob = parse(GOOD).definition();
        var rules = mob.rules().get("dash");
        assertEquals(6, rules.minRange());
        assertEquals(200, rules.cooldownTicks());
        assertEquals(java.util.Set.of(2), rules.phases());
        assertEquals(1, mob.phases().size());
        assertEquals("boss2", mob.model(2));
        assertEquals("boss", mob.model(1));
        assertEquals(40, mob.next(1).swapTick());
        assertEquals(null, mob.next(2));
        assertTrue(mob.ai().duel());
        assertEquals(10, mob.ai().recoverTicks());
        assertEquals("death", mob.ai().deathAnimation());
        assertEquals(24, mob.ai().aggroRange(), "left out: the default");
    }

    @Test
    void barAndDisplayNameAreOptional() throws Exception {
        MobDefinition plain = parse(GOOD).definition();
        assertEquals("boss", plain.displayName(), "no display-name: the mob id");
        assertEquals(null, plain.bar(), "no bar block: not a boss");
        assertEquals("boss", plain.displayName(1));

        MobDefinition boss = parse(GOOD
                .replace("walk-speed: 1.375", "display-name: \"Vaelen, the Tide\"\nbar: { range: 32, duel-only: true, colours: { 1: \"#112233\", 2: \"#445566\" } }\nwalk-speed: 1.375")
                .replace("swap-at: 2.0, invulnerable: true", "swap-at: 2.0, invulnerable: true, display-name: \"Vaelen, the Drowned\""))
                .definition();
        assertEquals("Vaelen, the Tide", boss.displayName());
        assertEquals("Vaelen, the Tide", boss.displayName(1));
        assertEquals("Vaelen, the Drowned", boss.displayName(2), "phase display-name replaces the mob's");
        assertEquals(32, boss.bar().range());
        assertTrue(boss.bar().duelOnly());
        assertEquals(0x112233, boss.bar().colour(1));
        assertEquals(0x445566, boss.bar().colour(2));
        assertEquals(Bar.VIOLET, boss.bar().colour(3), "later phases default to violet");
    }

    @Test
    void barDefaultsMatchTheLayout() throws Exception {
        MobDefinition mob = parse(GOOD.replace("walk-speed: 1.375", "bar: {}\nwalk-speed: 1.375")).definition();
        assertEquals(Bar.DEFAULT_RANGE, mob.bar().range());
        assertFalse(mob.bar().duelOnly());
        assertEquals(Bar.CRIMSON, mob.bar().colour(1));
        assertEquals(Bar.VIOLET, mob.bar().colour(2));
    }

    @Test
    void badBarEntriesNameTheirKey() throws Exception {
        var result = parse(GOOD.replace("walk-speed: 1.375",
                "display-name: \"  \"\nbar: { range: 0, duel-only: maybe, colours: { 0: \"#112233\", 1: red }, extra: 1 }\nwalk-speed: 1.375"));
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("display-name")), result.errors().toString());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("bar.range")), result.errors().toString());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("bar.duel-only")), result.errors().toString());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("bar.colours.0")), result.errors().toString());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("bar.colours.1")), result.errors().toString());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("bar.extra")), result.errors().toString());
    }

    @Test
    void badCombatEntriesNameTheirKey() throws Exception {
        var result = parse(GOOD
                .replace("shape: body, radius: 0.5", "shape: blob")
                .replace("phases: [2]", "phases: [3]")
                .replace("at-health: 200", "at-health: 500")
                .replace("animation: transition", "animation: idle_only_here"));
        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: phases[0].at-health: must be below stats.health (400.0), got 500.0",
                "mobs/boss/mob.yml: phases[0].animation: the mob's model has no animation called idle_only_here",
                "mobs/boss/mob.yml: phases[0].animation: model boss2 has no animation called idle_only_here; both models play it, so the swap doesn't jump",
                "mobs/boss/mob.yml: attacks.dash.timeline[1].shape: expected arc, circle, line or body, got blob",
                "mobs/boss/mob.yml: attacks.dash.phases: phases are 1 to 2, got 3"),
                result.errors());

        result = parse(GOOD.replace("at: [1.84, 3.6], damage: 10", "at: [1.84, 9], damage: 10"));
        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: attacks.dash.timeline[1].at: ends after the animation (6.0 s)"), result.errors());
    }

    @Test
    void badAttacksNameTheirKey() throws Exception {
        var result = parse(GOOD
                .replace("at: 1.84, effect: slam", "at: 1.84, effect: boom")
                .replace("[3.6, 16.3]", "[1.5, 16.3]"));
        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: attacks.dash.motion: motion times must rise; 1.5 follows 2.0",
                "mobs/boss/mob.yml: attacks.dash.timeline[0].effect: no effect called boom under effects"),
                result.errors());

        result = parse(GOOD.replace("at: 1.84, effect", "at: 7, effect"));
        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: attacks.dash.timeline[0].at: 7 s is after the animation ends (6.0 s)"),
                result.errors());
    }

    @Test
    void everyErrorNamesFileAndKey() throws Exception {
        var result = parse(GOOD
                .replace("health: 400", "health: TODO")
                .replace("death: hold", "death: forever")
                .replace("base: husk", "base: boat")
                .replace("animation: ground_slam", "animation: nope"));
        assertFalse(result.ok());
        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: base: 'boat' is not a living entity type",
                "mobs/boss/mob.yml: stats.health: still TODO",
                "mobs/boss/mob.yml: animations.death: must be once, loop or hold, got forever",
                "mobs/boss/mob.yml: effects.slam.animation: model fx_slam has no animation called nope"),
                result.errors());
    }

    @Test
    void unknownModelAndAnimationAreErrors() throws Exception {
        var result = parse(GOOD.replace("model: boss\n", "model: ghost\n"));
        assertEquals(java.util.List.of("mobs/boss/mob.yml: model: no model called ghost is loaded"), result.errors());

        result = parse(GOOD.replace("idle: loop", "jump: loop"));
        assertEquals(java.util.List.of("mobs/boss/mob.yml: animations.jump: model boss has no animation called jump"),
                result.errors());
    }

    @Test
    void numbersAreRangeChecked() throws Exception {
        var result = parse(GOOD.replace("knockback-resistance: 1.0", "knockback-resistance: 3")
                .replace("width: 2.0", "width: 0"));
        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: stats.knockback-resistance: must be between 0 and 1, got 3.0",
                "mobs/boss/mob.yml: hitbox.width: must be > 0, got 0.0"), result.errors());
    }

    @Test
    void secondsBecomeTicks() {
        assertEquals(37, Ticks.of(1.84));
        assertEquals(0, Ticks.of(0));
        assertEquals(1.85, Ticks.seconds(37));
    }

    // ---- sounds

    private static final ModelCatalog WITH_BONES = new ModelCatalog() {
        @Override
        public Optional<Map<String, Integer>> animations(String model) {
            return MODELS.animations(model);
        }

        @Override
        public Optional<Set<String>> boneNames(String model) {
            return Optional.of(model.equals("fx_slam") ? Set.of("ring") : Set.of("left_paw", "staff_head"));
        }
    };

    private final DefinitionParser boneParser = new DefinitionParser(WITH_BONES, Set.of("HUSK")::contains,
            Set.of("minecraft:entity.ravager.step", "minecraft:block.bell.use")::contains);

    private static final String SOUNDS = GOOD
            .replace("""
                  - { at: 1.84, effect: slam, offset: [6.25, -0.06, 0] }
            """, """
                  - { at: 1.84, effect: slam, offset: [6.25, -0.06, 0] }
                  - { at: 1.80, sound: block.bell.use, volume: 2, pitch: 0.8, bone: Staff_Head }
            """)
            .replace("slam: { model: fx_slam, animation: ground_slam, life: 2.2, anchor: world }",
                    "slam: { model: fx_slam, animation: ground_slam, life: 2.2, anchor: world, sounds: [{ at: 0.5, sound: infinityengine:boss.hum, every: 0.5, bone: ring }] }")
            + """
            sounds:
              walk:
                - { at: 1.2, sound: entity.ravager.step, bone: left_paw }
                - { at: 0.4, sound: entity.ravager.step }
            """;

    private static String withTimeline(String... entries) {
        StringBuilder lines = new StringBuilder("      - { at: 1.84, effect: slam, offset: [6.25, -0.06, 0] }\n");
        for (String entry : entries) {
            lines.append("      - ").append(entry).append('\n');
        }
        return GOOD.replace("      - { at: 1.84, effect: slam, offset: [6.25, -0.06, 0] }\n", lines.toString());
    }

    @Test
    void particlesAreReadWithTheirDataAndDefaults() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(withTimeline(
                "{ at: 1.5, particle: end_rod, count: 2, spread: 0.05, bone: Staff_Head, trail: 0.4 }",
                "{ at: 1.9, particle: minecraft:dust, color: \"#ff8800\", size: 1.5, offset: [6, 0, 0.2] }"));
        var result = boneParser.parse(yaml, "mobs/boss/mob.yml");
        assertTrue(result.ok(), result.errors().toString());
        var particles = result.definition().attacks().get("dash").timeline().cues().stream()
                .filter(c -> c instanceof dev.infinityengine.timeline.ParticleCue)
                .map(c -> (dev.infinityengine.timeline.ParticleCue) c).toList();

        var trail = particles.get(0);
        assertEquals(org.bukkit.Particle.END_ROD, trail.particle());
        assertEquals(30, trail.tick());
        assertEquals(8, trail.trailTicks());
        assertEquals(2, trail.count());
        assertEquals("Staff_Head", trail.bone());
        assertEquals(null, trail.data());

        var dust = particles.get(1);
        assertEquals(new org.bukkit.Particle.DustOptions(org.bukkit.Color.fromRGB(0xff8800), 1.5f).getColor(),
                ((org.bukkit.Particle.DustOptions) dust.data()).getColor());
        assertEquals(1.5f, ((org.bukkit.Particle.DustOptions) dust.data()).getSize());
        assertEquals(1, dust.count(), "count defaults to 1");
        assertEquals(0, dust.speed());
        assertEquals(new dev.infinityengine.timeline.Offset(6, 0, 0.2), dust.offset());
    }

    @Test
    void badParticlesNameTheirKey() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(withTimeline(
                "{ at: 1, particle: sparkles }",
                "{ at: 1, particle: dust, size: 9 }",
                "{ at: 1, particle: end_rod, color: \"#ffffff\", count: 500, glow: true }",
                "{ at: 1, particle: flame, offset: [1, 0, 0], trail: 0.5 }",
                "{ at: 5.5, particle: flame, bone: staff_head, trail: 1 }",
                "{ at: 1, particle: flame, bone: tail }"));
        var errors = boneParser.parse(yaml, "mobs/boss/mob.yml").errors();
        String p = "mobs/boss/mob.yml: attacks.dash.timeline[";
        for (String expected : java.util.List.of(
                p + "1].particle: no particle called minecraft:sparkles",
                p + "2].size: must be at most 4.0, got 9.0",
                p + "2].color: missing: give a colour such as \"#ffaa00\"",
                p + "3].glow: a particle entry has at, particle, count, spread, speed, bone or offset, trail, and color, to-color, size, block or item for its data",
                p + "3].count: must be a whole number from 1 to 100, got 500",
                p + "3].color: end_rod takes no data",
                p + "4].trail: a trail follows a bone; give bone",
                p + "5].trail: runs past the end of the animation (6.0 s)",
                p + "6].bone: no bone called tail (bone names are written without their tags, such as h_)")) {
            assertTrue(errors.contains(expected), "missing: " + expected + "\nin " + errors);
        }
    }

    private final DefinitionParser potionParser = new DefinitionParser(WITH_BONES, Set.of("HUSK")::contains,
            Set.of("minecraft:entity.ravager.step", "minecraft:block.bell.use")::contains,
            Set.of("minecraft:slowness", "minecraft:wither")::contains);

    private static String withOnHit(String onHit) {
        return GOOD.replace("      - { at: [1.84, 3.6], damage: 10, shape: body, radius: 0.5 }\n",
                "      - { at: [1.84, 3.6], damage: 10, shape: body, radius: 0.5, on-hit: " + onHit + " }\n")
                .replace("slam: { model: fx_slam, animation: ground_slam, life: 2.2, anchor: world }",
                        "slam: { model: fx_slam, animation: ground_slam, life: 2.2, anchor: world }\n  mark: { model: fx_slam, animation: ground_slam, life: 1, anchor: target }");
    }

    @Test
    void onHitEffectsAreReadInOrder() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(withOnHit("[{ knockback: 1.2, direction: up }, { pull: 0.5 }, { potion: slowness, seconds: 3, level: 2 },"
                + " { fire: 4 }, { sound: block.bell.use, pitch: 0.8 }, { particle: dust, color: \"#aa0000\", count: 8, spread: 0.3 },"
                + " { effect: mark }, { knockback: 0.6 }]"));
        var result = potionParser.parse(yaml, "mobs/boss/mob.yml");
        assertTrue(result.ok(), result.errors().toString());
        var onHit = result.definition().attacks().get("dash").damage().get(0).onHit();
        assertEquals(new dev.infinityengine.timeline.HitEffect.Push(1.2, dev.infinityengine.timeline.HitEffect.Direction.UP), onHit.get(0));
        assertEquals(new dev.infinityengine.timeline.HitEffect.Push(0.5, dev.infinityengine.timeline.HitEffect.Direction.TOWARD), onHit.get(1));
        assertEquals(new dev.infinityengine.timeline.HitEffect.Potion("minecraft:slowness", 60, 1), onHit.get(2));
        assertEquals(new dev.infinityengine.timeline.HitEffect.Fire(80), onHit.get(3));
        assertEquals("minecraft:block.bell.use", ((dev.infinityengine.timeline.HitEffect.Sound) onHit.get(4)).cue().sound());
        assertEquals(8, ((dev.infinityengine.timeline.HitEffect.Particles) onHit.get(5)).cue().count());
        assertEquals(new dev.infinityengine.timeline.HitEffect.Model("mark"), onHit.get(6));
        assertEquals(dev.infinityengine.timeline.HitEffect.Direction.AWAY,
                ((dev.infinityengine.timeline.HitEffect.Push) onHit.get(7)).direction(), "knockback goes away by default");
    }

    @Test
    void badOnHitEffectsNameTheirKey() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(withOnHit("[{ knockback: 9, direction: sideways }, { potion: levitation, seconds: 0 },"
                + " { fire: 4, damage: 2 }, { sound: block.bell.use, bone: staff_head }, { effect: slam },"
                + " { pull: 1, potion: wither, seconds: 2 }, { particle: flame, trail: 1 }]"));
        var errors = potionParser.parse(yaml, "mobs/boss/mob.yml").errors();
        String p = "mobs/boss/mob.yml: attacks.dash.timeline[1].on-hit[";
        for (String expected : java.util.List.of(
                p + "0].knockback: must be at most 3.0, got 9.0",
                p + "0].direction: expected away, facing or up (pull: for toward the mob), got sideways",
                p + "1].potion: no potion effect called minecraft:levitation",
                p + "1].seconds: must be > 0.0, got 0.0",
                p + "2].damage: fire has only its seconds",
                p + "3]: an on-hit sound plays at the target when it is hit: no at, bone or every",
                p + "4].effect: slam has anchor world; an on-hit effect needs anchor: target",
                p + "5]: each on-hit entry is one of knockback, pull, potion, fire, sound, particle or effect",
                p + "6]: on-hit particles appear on the target when it is hit: no at, bone, offset or trail")) {
            assertTrue(errors.contains(expected), "missing: " + expected + "\nin " + errors);
        }
    }

    @Test
    void aDamageEntryRejectsUnknownKeys() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(GOOD.replace("shape: body, radius: 0.5 }", "shape: body, radius: 0.5, knockback: 2 }"));
        var errors = parser.parse(yaml, "mobs/boss/mob.yml").errors();
        assertTrue(errors.contains("mobs/boss/mob.yml: attacks.dash.timeline[1].knockback: a damage entry has at, damage,"
                + " shape and its sizes, height, offset, once-per-target and on-hit"), errors.toString());
    }

    @Test
    void soundsAreReadWithTheirNamespaceAndDefaults() throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(SOUNDS);
        var result = boneParser.parse(yaml, "mobs/boss/mob.yml");
        assertTrue(result.ok(), result.errors().toString());
        MobDefinition mob = result.definition();

        var bell = mob.attacks().get("dash").timeline().cues().stream()
                .filter(c -> c instanceof dev.infinityengine.timeline.SoundCue).findFirst().orElseThrow();
        assertEquals(new dev.infinityengine.timeline.SoundCue(36, "minecraft:block.bell.use", 2f, 0.8f, "Staff_Head", 0), bell);

        var walk = mob.sounds("walk");
        assertEquals(java.util.List.of(8, 24), walk.stream().map(dev.infinityengine.timeline.SoundCue::tick).toList(),
                "sorted by time");
        assertEquals(1f, walk.get(0).volume(), "volume defaults to 1");
        assertEquals(1f, walk.get(0).pitch(), "pitch defaults to 1");
        assertTrue(mob.sounds("idle").isEmpty());

        var hum = mob.effects().get("slam").sounds().get(0);
        assertEquals("infinityengine:boss.hum", hum.sound(), "a pack sound keeps its namespace and isn't looked up");
        assertEquals(10, hum.everyTicks());
    }

    @Test
    void badSoundsNameTheirKey() throws Exception {
        String bad = SOUNDS
                .replace("sound: block.bell.use, volume: 2, pitch: 0.8, bone: Staff_Head",
                        "sound: block.bell.ring, volume: 20, pitch: 3, bone: tail, every: 1")
                .replace("sound: infinityengine:boss.hum, every: 0.5, bone: ring", "sound: Boss Hum, at: 3")
                .replace("- { at: 0.4, sound: entity.ravager.step }", "- { at: 0.4, sound: entity.ravager.step, effect: slam, loud: true }")
                + """
                  dash:
                    - { at: 1, sound: entity.ravager.step }
                  fly:
                    - { at: 1, sound: entity.ravager.step }
                """;
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(bad);
        var errors = boneParser.parse(yaml, "mobs/boss/mob.yml").errors();
        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: effects.slam.sounds[0].sound: 'Boss Hum' is not a sound key: use lowercase letters, digits and _ . - /, with an optional namespace:",
                "mobs/boss/mob.yml: effects.slam.sounds[0].at: 3 s is after the end (2.2 s)",
                "mobs/boss/mob.yml: attacks.dash.timeline[1].sound: no vanilla sound called minecraft:block.bell.ring; a sound from our pack needs its namespace, such as infinityengine:",
                "mobs/boss/mob.yml: attacks.dash.timeline[1].volume: must be at most 8.0 (heard 128 blocks away), got 20.0",
                "mobs/boss/mob.yml: attacks.dash.timeline[1].pitch: must be between 0.5 and 2.0 (the client clamps it), got 3.0",
                "mobs/boss/mob.yml: attacks.dash.timeline[1].bone: no bone called tail (bone names are written without their tags, such as h_)",
                "mobs/boss/mob.yml: attacks.dash.timeline[1].every: only effect sounds repeat; looping animations repeat their sounds by themselves",
                "mobs/boss/mob.yml: sounds.walk[1].effect: a sound entry has at, sound, volume, pitch, bone",
                "mobs/boss/mob.yml: sounds.walk[1].loud: a sound entry has at, sound, volume, pitch, bone",
                "mobs/boss/mob.yml: sounds.dash: attack dash plays dash; put its sounds in attacks.dash.timeline",
                "mobs/boss/mob.yml: sounds.fly: the model has no animation called fly"),
                errors);
    }

    @Test
    void aTimelineEntryIsOneThing() throws Exception {
        var result = parse(GOOD.replace("- { at: 1.84, effect: slam, offset: [6.25, -0.06, 0] }",
                "- { at: 1.84, effect: slam, sound: entity.ravager.step }"));
        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: attacks.dash.timeline[0]: each entry is an effect, damage, a sound, a particle, a projectile, a wave, a strike, a beam, a blink, a summon, hold, show or hide"), result.errors());
    }

    private static final String RANGED = """
            projectiles:
              bolt: { particles: { particle: end_rod, every: 0.1 }, speed: 18, life: 4, damage: 8 }
              lob: { model: fx_slam, animation: ground_slam, speed: 16, path: arc, range: 20, damage: 6, on-block: burst, burst: { radius: 3, damage: 5, effect: slam } }
              ball: { particles: end_rod, speed: 10, path: homing, turn: 90, range: 30, damage: 2, on-block: bounce }
            """;

    private DefinitionParser.Result parseRanged(String projectiles, String entries) throws InvalidConfigurationException {
        return parse(GOOD.replace("      - { at: [1.84, 3.6], damage: 10, shape: body, radius: 0.5 }\n",
                "      - { at: [1.84, 3.6], damage: 10, shape: body, radius: 0.5 }\n" + entries) + projectiles);
    }

    @Test
    void rangedAttacksAreReadWithTheirDefaults() throws Exception {
        var result = parseRanged(RANGED, """
                      - { at: 1, projectile: bolt, offset: [0, 0, 2], count: 3, spread: 30 }
                      - { at: 1, wave: { speed: 8, reach: 10, damage: 6, particle: end_rod } }
                      - { at: 1, strike: { delay: 1.2, radius: 2.5, damage: 14, effect: slam } }
                      - { at: 1, beam: { length: 20, seconds: 1.5, damage: 4, track: true } }
                """);
        assertTrue(result.ok(), result.errors().toString());
        var p = result.definition().projectiles();
        ProjectileDefinition bolt = p.get("bolt");
        assertEquals(0.9, bolt.speed(), 1e-9, "blocks per tick");
        assertEquals(ProjectileDefinition.Path.STRAIGHT, bolt.path());
        assertEquals(0.3, bolt.radius(), 1e-9, "default hit radius");
        assertEquals(80, bolt.lifeTicks());
        assertEquals(2, bolt.trailEvery());
        assertEquals(ProjectileDefinition.OnBlock.STOP, bolt.onBlock());
        assertEquals(0.05, p.get("lob").gravity(), 1e-9, "an arrow's gravity by default");
        assertEquals(new ProjectileDefinition.Burst(3, 5, "slam", java.util.List.of()), p.get("lob").burst());
        assertEquals(Math.toRadians(4.5), p.get("ball").turn(), 1e-9, "90 degrees a second");
        assertEquals(1, p.get("ball").bounces());
        var cues = result.definition().attacks().get("dash").timeline().cues().stream()
                .filter(dev.infinityengine.timeline.RangedCue.class::isInstance).toList();
        assertEquals(4, cues.size());
        var shot = (dev.infinityengine.timeline.RangedCue.Projectile) cues.get(0);
        assertEquals(dev.infinityengine.timeline.RangedCue.Aim.TARGET, shot.aim(), "aims at the target by default");
        assertEquals(3, shot.count());
        var beam = (dev.infinityengine.timeline.RangedCue.Beam) cues.get(3);
        assertEquals(10, beam.everyTicks(), "0.5 s by default: vanilla immunity cancels faster hits");
        assertEquals(0, beam.warnTicks());
        assertTrue(beam.track());
        assertEquals(java.util.List.of(), bolt.warnings());
    }

    @Test
    void fastShotsAndWideTurnsLoadWithAWarning() throws Exception {
        var result = parseRanged("""
                projectiles:
                  bullet: { particles: end_rod, speed: 120, range: 40, damage: 8 }
                  drifter: { particles: end_rod, speed: 20, path: homing, turn: 30, life: 5, damage: 2 }
                """, "");
        assertTrue(result.ok(), result.errors().toString());
        var p = result.definition().projectiles();
        assertEquals(java.util.List.of("projectiles.bullet: 120 blocks a second is faster than 80; players will barely see it before it lands"),
                p.get("bullet").warnings());
        assertEquals(java.util.List.of("projectiles.drifter: it turns in a circle 76.4 blocks wide and may circle a nearby"
                + " target until it expires. Raise turn or lower speed for tighter tracking"), p.get("drifter").warnings());
        assertEquals(java.util.List.of(p.get("bullet").warnings().getFirst(), p.get("drifter").warnings().getFirst()),
                result.definition().warnings(), "what /ie validate shows");
    }

    @Test
    void badRangedAttacksNameTheirKey() throws Exception {
        var result = parseRanged("""
                projectiles:
                  bolt: { speed: 300, damage: 8, gravity: 0.1, life: 4, speedy: true }
                  lob: { particles: end_rod, model: fx_slam, speed: 16, path: arc, life: 3, damage: 6, on-block: burst }
                  ball: { particles: end_rod, speed: 10, path: homing, life: 3, damage: 2, bounces: 2 }
                """, """
                      - { at: 1, projectile: arrow }
                      - { at: 1, wave: { speed: 8, damage: 6, size: 3 } }
                      - { at: 1, strike: { delay: 1, radius: 2, damage: 3, effect: nothing } }
                      - { at: 1, beam: { length: 10, seconds: 1, damage: 2, every: 0.25 } }
                """);
        var expected = java.util.List.of(
                "projectiles.bolt.speedy: a projectile has model, animation, particles",
                "projectiles.bolt: give it a model or particles, or nobody will see it",
                "projectiles.bolt.speed: must be at most 200.0, got 300.0",
                "projectiles.bolt.gravity: only an arc falls; set path: arc",
                "projectiles.lob.animation: missing: a projectile model needs its animation",
                "projectiles.lob.burst: missing: on-block: burst needs a burst",
                "projectiles.ball.turn: missing",
                "projectiles.ball.bounces: only on-block: bounce bounces",
                "attacks.dash.timeline[2].projectile: no projectile called arrow under projectiles",
                "attacks.dash.timeline[3].wave.size: a wave has speed, reach",
                "attacks.dash.timeline[3].wave.reach: missing",
                "attacks.dash.timeline[4].strike.effect: no effect called nothing under effects",
                "attacks.dash.timeline[5].beam.every: must be at least 0.5 s");
        for (String e : expected) {
            assertTrue(result.errors().stream().anyMatch(got -> got.startsWith("mobs/boss/mob.yml: " + e)),
                    e + " in " + result.errors());
        }
        assertEquals(expected.size(), result.errors().size(), result.errors().toString());
    }

    @Test
    void reactionsAreReadWithTheirDefaults() throws Exception {
        var result = parse(GOOD.replace("    cooldown: 10\n", "    cooldown: 10\n    staggerable: false\n") + """
                reactions:
                  hurt: { animation: walk }
                  poise: { damage: 80, window: 3, seconds: 1.5 }
                  enrage: { below: 0.25, speed: 1.3, effect: slam }
                  tint: { color: "#ff4040" }
                """);
        assertTrue(result.ok(), result.errors().toString());
        Reactions r = result.definition().reactions();
        assertEquals(new Reactions.Hurt("walk", 20), r.hurt(), "1 s cooldown by default");
        assertEquals(new Reactions.Poise(80, 60, null, 30, 200), r.poise(), "no animation; 10 s cooldown by default");
        assertEquals(new Reactions.Enrage(0.25, 1.3, 1, null, "slam"), r.enrage());
        assertEquals(new Reactions.Tint(0xFF4040, 10), r.tint(), "0.5 s by default");
        assertEquals(Set.of("dash"), r.steadfast());
    }

    @Test
    void aMobWithoutReactionsStillFlashesWhenHit() throws Exception {
        var result = parse(GOOD);
        assertEquals(Reactions.DEFAULT, result.definition().reactions());
        result = parse(GOOD + "reactions:\n  tint: off\n");
        assertTrue(result.ok(), result.errors().toString());
        assertEquals(null, result.definition().reactions().tint());
    }

    @Test
    void badReactionsNameTheirKey() throws Exception {
        var errors = parse(GOOD + """
                reactions:
                  hurt: { animation: flinch, cooldown: 1 }
                  poise: { damage: 80, seconds: 1, stun: true }
                  enrage: { below: 1.5, speed: 5, effect: nova }
                  rage: true
                """).errors();
        for (String expected : List.of(
                "reactions.rage: reactions has hurt, poise, enrage and tint",
                "reactions.hurt.animation: the model has no animation called flinch",
                "reactions.poise.stun: poise has damage, window, animation, seconds and cooldown",
                "reactions.poise.window: missing",
                "reactions.enrage.below: must be above 0 and at most 1, got 1.5",
                "reactions.enrage.speed: must be above 0 and at most 3.0, got 5.0",
                "reactions.enrage.effect: no effect called nova under effects:")) {
            assertTrue(errors.contains("mobs/boss/mob.yml: " + expected), expected + " in " + errors);
        }
    }

    private static String withAi(String ai) {
        return GOOD.replace("  duel: true\n  recover: 0.5\n", ai.indent(2));
    }

    @Test
    void behavioursAreReadWithTheirDefaults() throws Exception {
        var result = parse(withAi("""
                targeting: { pick: last-attacker }
                keep-distance: { range: [6, 10] }
                retreat: { below: 0.3, seconds: 4 }
                wander: { radius: 8 }
                return-home: { range: 30 }
                move: { mode: hover, climb: 4 }
                """));
        assertTrue(result.ok(), result.errors().toString());
        Ai ai = result.definition().ai();
        assertEquals(new Ai.Targeting(Ai.Pick.LAST_ATTACKER, 100), ai.targeting());
        assertEquals(new Ai.KeepDistance(6, 10, 0, 60), ai.keepDistance());
        assertEquals(new Ai.Retreat(0.3, 80, 400, 1), ai.retreat());
        assertEquals(new Ai.Wander(8, 40, 120, 1), ai.wander());
        assertEquals(new Ai.ReturnHome(30, 0.1, 1), ai.returnHome());
        assertEquals(new Ai.Move(Ai.Mode.HOVER, 0, 3, 0.2, 6, "walk"), ai.move());

        ai = parse(GOOD).definition().ai();
        assertEquals(null, ai.targeting());
        assertEquals(null, ai.returnHome());
        assertEquals(Ai.Move.DEFAULT, ai.move());
    }

    @Test
    void behavioursThatDontFitNameTheirKey() throws Exception {
        String at = "mobs/boss/mob.yml: ai.";
        record Bad(String ai, String error) {
        }
        for (Bad bad : java.util.List.of(
                new Bad("agro-range: 3", "agro-range: ai has aggro-range, corpse, death-animation, duel, keep-distance, leash-range,"
                        + " move, patrol, recover, retreat, return-home, targeting, turn-speed, wander"),
                new Bad("duel: true\ntargeting: { pick: random }", "targeting: a duel keeps its one target; remove targeting or duel"),
                new Bad("targeting: { pick: tallest }",
                        "targeting.pick: expected nearest, last-attacker, lowest-health or random, got tallest"),
                new Bad("keep-distance: { range: [9, 4] }",
                        "keep-distance.range: expected [min, max] blocks from the target, got [9, 4]"),
                new Bad("keep-distance: { range: [4, 9] }\nmove: { mode: fly }",
                        "keep-distance: a flying mob circles its target; set ai.move.circle, or use mode: hover"),
                new Bad("wander: { radius: 3 }\npatrol: { points: [[1, 0, 1]] }", "patrol: give wander or patrol, not both"),
                new Bad("wander: { radius: 30 }\nreturn-home: { range: 20 }",
                        "return-home.range: must reach as far as it wanders or patrols (30.0), got 20.0"),
                new Bad("move: { mode: walk, height: 3 }", "move.height: only for mode: fly or hover"),
                new Bad("move: { animation: swim }", "move.animation: the model has no animation called swim"))) {
            assertEquals(java.util.List.of(at + bad.error()), parse(withAi(bad.ai())).errors(), bad.ai());
        }
    }

    @Test
    void leapsAndBlinksAreChecked() throws Exception {
        String lock = "    lock-facing-at: 1.84\n";
        assertTrue(GOOD.contains(lock));
        var good = parse(GOOD.replace(lock, lock + "    rise: [[1.84, 0], [2.4, 4], [3.0, 0]]\n")
                .replace("timeline:\n", "timeline:\n      - { at: 1, blink: { to: behind, distance: 3, to-effect: slam } }\n"));
        assertTrue(good.ok(), good.errors().toString());
        var dash = good.definition().attacks().get("dash");
        assertEquals(4, dash.rise().atTick(48), 1e-9);
        assertEquals(new dev.infinityengine.timeline.BlinkCue(20, dev.infinityengine.timeline.BlinkCue.To.BEHIND, 3, null, "slam"),
                dash.timeline().cues().get(0));

        assertEquals(java.util.List.of(
                "mobs/boss/mob.yml: attacks.dash.rise: must end at 0 blocks, back where it took off; it ends at -2.0",
                "mobs/boss/mob.yml: attacks.dash.rise: only a mob with ai.move.mode fly or hover can go below where it took off"),
                parse(GOOD.replace(lock, lock + "    rise: [[1, 0], [2, -2]]\n")).errors());
        assertEquals(java.util.List.of("mobs/boss/mob.yml: attacks.dash.timeline[0].blink.distance: missing"),
                parse(GOOD.replace("timeline:\n", "timeline:\n      - { at: 1, blink: { to: away } }\n")).errors());
    }

    private final DefinitionParser summonParser = new DefinitionParser(MODELS, Set.of("HUSK")::contains, key -> true, key -> true,
            Set.of("hound", "minecraft:zombie")::contains);

    private DefinitionParser.Result summon(String entry) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(GOOD.replace("- { at: 1.84, effect: slam, offset: [6.25, -0.06, 0] }", "- " + entry));
        return summonParser.parse(yaml, "mobs/boss/mob.yml");
    }

    @Test
    void summonEntriesLoad() throws Exception {
        var result = summon("{ at: 1, summon: hound, count: 3, ring: 4, limit: 6, effect: slam, dies-with-owner: false }");
        assertTrue(result.ok(), result.errors().toString());
        assertEquals(new dev.infinityengine.timeline.SummonCue(20, "hound", 3, dev.infinityengine.timeline.Offset.ZERO, 4, 6,
                true, false, "slam"), result.definition().attacks().get("dash").timeline().cues().getFirst());
        result = summon("{ at: 1, summon: 'minecraft:zombie', count: 2, offset: [3, 0, 0] }");
        assertTrue(result.ok(), result.errors().toString());
        var cue = (dev.infinityengine.timeline.SummonCue) result.definition().attacks().get("dash").timeline().cues().getFirst();
        assertEquals(2, cue.limit(), "its count, if left out");
        assertEquals(1, cue.ring(), "a little room round the offset");
    }

    @Test
    void badSummonEntriesNameTheKey() throws Exception {
        Map.of("{ at: 1, summon: cat }", "no cat",
                "{ at: 1, summon: 'minecraft:boat' }", "no minecraft:boat",
                "{ at: 1, summon: hound, count: 0 }", "count: expected a whole number",
                "{ at: 1, summon: hound, count: 1.5 }", "count: expected a whole number",
                "{ at: 1, summon: hound, limit: 51 }", "limit: expected a whole number",
                "{ at: 1, summon: hound, ring: 17 }", "ring: must be at most",
                "{ at: 1, summon: hound, offset: [20, 0, 0] }", "offset: at most",
                "{ at: 1, summon: hound, amount: 3 }", "a summon entry has",
                "{ at: 1, summon: hound, effect: nope }", "no effect called nope",
                "{ summon: hound }", "at: expected seconds").forEach((entry, message) -> {
            try {
                var result = summon(entry);
                assertFalse(result.ok(), entry);
                assertEquals(1, result.errors().size(), result.errors().toString());
                assertTrue(result.errors().getFirst().contains(message), result.errors().toString());
            } catch (InvalidConfigurationException e) {
                throw new AssertionError(entry, e);
            }
        });
    }
}
