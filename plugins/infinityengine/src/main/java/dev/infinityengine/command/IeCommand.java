package dev.infinityengine.command;

import dev.infinityengine.InfinityEngine;
import dev.infinityengine.attack.Ranged;
import dev.infinityengine.define.Box;
import dev.infinityengine.define.EffectDefinition;
import dev.infinityengine.define.LoopMode;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.define.Reactions;
import dev.infinityengine.define.Ticks;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.timeline.BlinkCue;
import dev.infinityengine.timeline.EffectCue;
import dev.infinityengine.timeline.HitEffect;
import dev.infinityengine.timeline.LookCue;
import dev.infinityengine.timeline.ParticleCue;
import dev.infinityengine.timeline.RangedCue;
import dev.infinityengine.timeline.Sequence;
import dev.infinityengine.timeline.SoundCue;
import dev.infinityengine.timeline.SummonCue;
import dev.infinityengine.place.PropManager;
import dev.infinityengine.spawn.Spawns;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

/**
 * /ie. Works the same from the console, RCON and players, and always answers with one "IE {json}" line
 * (Doc.md 5.4). Main thread only.
 */
public final class IeCommand implements TabExecutor {
    private static String describe(HitEffect effect) {
        return switch (effect) {
            case HitEffect.Push push -> (push.direction() == HitEffect.Direction.TOWARD ? "pull " : "knockback ")
                    + push.strength() + (push.direction() == HitEffect.Direction.TOWARD ? ""
                            : " " + push.direction().name().toLowerCase(Locale.ROOT));
            case HitEffect.Potion potion -> potion.key() + " " + (potion.amplifier() + 1) + " " + Ticks.seconds(potion.ticks()) + "s";
            case HitEffect.Fire fire -> "fire " + Ticks.seconds(fire.ticks()) + "s";
            case HitEffect.Sound sound -> "sound " + sound.cue().sound();
            case HitEffect.Particles particles -> "particle " + particles.cue().particle().getKey().getKey();
            case HitEffect.Model model -> "effect " + model.effect();
        };
    }

    private static final int PAGE = 20;
    /** A fighting mob's row is about 300 bytes, so 20 of them overran the 4 KB reply (milestone 6). */
    private static final int LIST_PAGE = 10;
    private static final double SPAWN_AHEAD = 8;
    private static final List<String> SUBCOMMANDS = List.of("list", "info", "doctor", "spawn", "place", "move", "remove",
            "play", "pose", "attack", "phase", "break", "kill", "debug", "hits", "sounds", "spawns", "fx", "cam", "stats", "validate", "refresh");
    private static final List<String> SPAWN_ACTIONS = List.of("list", "info", "enable", "disable", "trigger");
    private static final List<String> SIDES = List.of("front", "back", "left", "right", "top");

    private final InfinityEngine plugin;

    public IeCommand(InfinityEngine plugin) {
        this.plugin = plugin;
    }

    /** A bad argument; its message becomes the reply's error. */
    private static final class Usage extends RuntimeException {
        Usage(String message) {
            super(message, null, false, false);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Reply reply;
        try {
            reply = run(sender, args);
        } catch (Usage | IllegalStateException | IllegalArgumentException e) {
            reply = Reply.error(e.getMessage());
        }
        if (reply != null) {
            reply.send(sender);
        }
        return true;
    }

    private Reply run(CommandSender sender, String[] a) {
        if (a.length == 0) {
            return Reply.ok().with("commands", SUBCOMMANDS);
        }
        String[] rest = Arrays.copyOfRange(a, 1, a.length);
        return switch (a[0].toLowerCase(Locale.ROOT)) {
            case "list" -> list(rest);
            case "info" -> info(rest);
            case "doctor" -> doctor(rest);
            case "spawn" -> spawn(sender, rest);
            case "place" -> place(rest);
            case "move" -> move(rest);
            case "remove" -> remove(rest);
            case "play" -> play(rest);
            case "pose" -> pose(rest);
            case "attack" -> attack(rest);
            case "phase" -> phase(rest);
            case "break" -> breakPart(rest);
            case "kill" -> kill(rest);
            case "debug" -> debug(rest);
            case "hits" -> hits(rest);
            case "sounds" -> sounds(rest);
            case "spawns" -> spawns(rest);
            case "fx" -> fx(rest);
            case "cam" -> cam(sender, rest);
            case "stats" -> stats();
            case "validate" -> validate(rest);
            case "refresh" -> refresh(sender);
            default -> throw new Usage("unknown subcommand " + a[0] + "; try one of " + SUBCOMMANDS);
        };
    }

    // ---- arguments

    private static void need(String[] a, int count, String usage) {
        if (a.length < count) {
            throw new Usage("usage: /ie " + usage);
        }
    }

    private static double number(String text, String what) {
        try {
            double d = Double.parseDouble(text);
            if (!Double.isFinite(d)) {
                throw new NumberFormatException();
            }
            return d;
        } catch (NumberFormatException e) {
            throw new Usage(what + " must be a number, got " + text);
        }
    }

    /** world x y z [yaw], starting at a[from]. */
    private static Location location(String[] a, int from) {
        return location(null, a, from);
    }

    /**
     * world x y z [yaw], starting at a[from]. With a base, "~" or "~2" is relative to it, as in vanilla commands,
     * and "~" for the world means the base's world.
     */
    private static Location location(Location base, String[] a, int from) {
        World world = base != null && a[from].equals("~") ? base.getWorld() : Bukkit.getWorld(a[from]);
        if (world == null) {
            throw new Usage("no world called " + a[from]);
        }
        float yaw = a.length > from + 4 ? (float) number(a[from + 4], "yaw") : 0;
        return new Location(world, coordinate(a[from + 1], base == null ? null : base.getX(), "x"),
                coordinate(a[from + 2], base == null ? null : base.getY(), "y"),
                coordinate(a[from + 3], base == null ? null : base.getZ(), "z"), yaw, 0);
    }

    static double coordinate(String text, Double base, String what) {
        if (!text.startsWith("~")) {
            return number(text, what);
        }
        if (base == null) {
            throw new Usage(what + ": ~ works only for a player");
        }
        return text.length() == 1 ? base : base + number(text.substring(1), what);
    }

    private MobDefinition mob(String id) {
        return plugin.definitions().get(id).orElseThrow(() -> {
            List<String> errors = plugin.definitions().errors(id);
            return new Usage(errors.isEmpty() ? "no mob called " + id : "mob " + id + " is disabled: " + errors.get(0));
        });
    }

    /** A live mob or prop by id. */
    private record Target(MobInstance mob, PropManager.Placed prop) {
        ModelEngine.Handle model() {
            if (mob != null) {
                return mob.model();
            }
            return prop.model().orElseThrow(() -> new Usage("prop " + prop.prop().id() + " isn't shown: its world isn't loaded"));
        }

        Location location() {
            if (mob != null) {
                return mob.entity().getLocation();
            }
            var p = prop.prop();
            World world = Bukkit.getWorld(p.world());
            if (world == null) {
                throw new Usage("prop " + p.id() + " is in world " + p.world() + ", which isn't loaded");
            }
            return new Location(world, p.x(), p.y(), p.z(), p.yaw(), 0);
        }

        double height() {
            return mob != null ? mob.definition().hitbox().height() : 2 * prop.prop().scale();
        }

        Map<String, Integer> animations(ModelEngine engine) {
            return engine.animations(model().model()).orElse(Map.of());
        }
    }

    private Target target(String id) {
        Optional<MobInstance> mob = plugin.mobs().get(id);
        if (mob.isPresent()) {
            return new Target(mob.get(), null);
        }
        return plugin.props().get(id).map(p -> new Target(null, p))
                .orElseThrow(() -> new Usage("no live mob or prop with id " + id + "; see /ie list"));
    }

    private static Map<String, Object> describe(Location l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("world", l.getWorld().getName());
        m.put("x", round(l.getX()));
        m.put("y", round(l.getY()));
        m.put("z", round(l.getZ()));
        m.put("yaw", round(l.getYaw()));
        return m;
    }

    private static double round(double d) {
        return Math.round(d * 100) / 100.0;
    }

    // ---- subcommands

    private Reply list(String[] a) {
        String what = a.length > 0 ? a[0].toLowerCase(Locale.ROOT) : "live";
        int page = a.length > 1 ? (int) number(a[1], "page") : 1;
        List<Object> rows = new ArrayList<>();
        switch (what) {
            case "mobs" -> plugin.definitions().all().forEach(d -> rows.add(Map.of("id", d.id(), "model", d.model())));
            case "effects" -> plugin.definitions().all().forEach(d -> d.effects().values().forEach(e ->
                    rows.add(Map.of("effect", d.id() + ":" + e.id(), "model", e.model()))));
            case "live" -> {
                plugin.mobs().live().forEach(m -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", m.id());
                    row.put("kind", "mob");
                    row.put("mob", m.definition().id());
                    row.put("entity", m.entity().getUniqueId().toString()); // for vanilla commands: damage, effect
                    row.putAll(describe(m.entity().getLocation()));
                    row.put("state", m.state().name().toLowerCase(Locale.ROOT));
                    row.put("phase", m.phase());
                    row.put("health", round(m.entity().getHealth()));
                    row.put("ai", m.ai() && m.entity().hasAI());
                    if (plugin.summons().owner(m.entity()) != null) {
                        row.put("summoned-by", plugin.summons().owner(m.entity()));
                    }
                    if (m.spawn() != null) {
                        row.put("spawn", m.spawn());
                    }
                    if (m.reacting().enraged()) {
                        row.put("enraged", true);
                    }
                    if (m.reacting().reason() != null) {
                        row.put("reacting", m.reacting().reason());
                    }
                    if (!m.appearance().broken().isEmpty()) {
                        row.put("broken", m.appearance().broken());
                    }
                    if (m.target() != null) {
                        row.put("target", m.target().getName());
                    }
                    Location at = m.entity().getLocation();
                    row.put("from-home", round(m.fromHome(at.getX(), at.getZ())));
                    if (m.airborne()) {
                        row.put("airborne", true);
                    }
                    var run = plugin.attacks().running(m);
                    if (run != null) {
                        row.put("attack", run.attack().name());
                        row.put("attack-at", Ticks.seconds(run.tick()));
                        row.put("travelled", round(run.travelled()));
                        row.put("blocked", run.blocked());
                        if (!run.skipped().isEmpty()) {
                            row.put("skipped", run.skipped());
                        }
                    }
                    rows.add(row);
                });
                plugin.props().all().forEach(p -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", p.prop().id());
                    row.put("kind", "prop");
                    row.put("model", p.prop().model());
                    row.put("world", p.prop().world());
                    row.put("x", round(p.prop().x()));
                    row.put("y", round(p.prop().y()));
                    row.put("z", round(p.prop().z()));
                    row.put("shown", p.model().isPresent());
                    rows.add(row);
                });
                plugin.effects().live().forEach(e -> rows.add(Map.of("kind", "effect", "effect", e.definition().id(),
                        "ticks-left", e.frozen() ? "frozen" : e.endTick() - plugin.tick())));
                plugin.attacks().ranged().live().forEach(shot -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("kind", "ranged");
                    row.put("what", shot.kind());
                    row.put("mob", shot.mob().id());
                    var at = shot.position();
                    row.put("at", List.of(round(at.getX()), round(at.getY()), round(at.getZ())));
                    if (shot instanceof Ranged.Bolt bolt) {
                        var v = bolt.velocity();
                        row.put("velocity", List.of(round(v.getX()), round(v.getY()), round(v.getZ())));
                        row.put("travelled", round(bolt.travelled()));
                    } else if (shot instanceof Ranged.Wave wave) {
                        row.put("radius", round(wave.radius()));
                    } else if (shot instanceof Ranged.Beam beam) {
                        var end = beam.end();
                        row.put("end", List.of(round(end.getX()), round(end.getY()), round(end.getZ())));
                    }
                    rows.add(row);
                });
            }
            default -> throw new Usage("usage: /ie list [live|mobs|effects] [page]");
        }
        return paged(what, rows, page);
    }

    private static Reply paged(String what, List<Object> rows, int page) {
        int pages = Math.max(1, (rows.size() + LIST_PAGE - 1) / LIST_PAGE);
        if (page < 1 || page > pages) {
            throw new Usage("page must be 1 to " + pages);
        }
        return Reply.ok().with("list", what).with("page", page).with("pages", pages).with("total", rows.size())
                .with("items", rows.subList((page - 1) * LIST_PAGE, Math.min(rows.size(), page * LIST_PAGE)));
    }

    private Reply doctor(String[] a) {
        need(a, 1, "doctor <instance or mob> [stride width height displays pack-hash]");
        MobInstance live = plugin.mobs().get(a[0]).orElseGet(() -> {
            var matches = plugin.mobs().live().stream().filter(m -> m.definition().id().equals(a[0])).toList();
            if (matches.size() != 1) {
                throw new Usage("found " + matches.size() + " live instances of " + a[0] + ", use /ie list and an instance id");
            }
            return matches.getFirst();
        });
        var d = live.definition();
        var base = live.entity();
        var box = base.getBoundingBox();
        var pack = Bukkit.getServer().getServerResourcePack();
        String hash = pack == null ? "" : pack.getHash();
        int cap = plugin.getConfig().getInt("limits.displays-per-mob", 360);
        int displays = live.model().displays();
        List<String> warnings = new ArrayList<>();
        if (!base.isInvisible()) {
            warnings.add("base entity has no invisibility flag, verify client masking");
        }
        if (cap > 0 && displays > cap) {
            warnings.add("display cap exceeded");
        }
        if (a.length > 1) {
            need(a, 6, "doctor <instance> <stride or 0> <width> <height> <displays> <pack-hash>");
            compareModel(warnings, d.walkSpeed(), box.getWidthX(), box.getHeight(), displays, hash,
                    number(a[1], "stride"), number(a[2], "width"), number(a[3], "height"),
                    number(a[4], "displays"), a[5]);
        }
        return Reply.ok().with("id", live.id()).with("mob", d.id()).with("model", live.model().model())
                .with("base-invisible", base.isInvisible()).with("light", base.getLocation().getBlock().getLightLevel())
                .with("walk-speed", d.walkSpeed()).with("hitbox", hitbox(d))
                .with("base-size", List.of(round(box.getWidthX()), round(box.getHeight())))
                .with("displays", displays).with("cap", cap).with("pack-hash", hash)
                .with("warnings", warnings).with("visual-check", "verify base masking and night brightness on client");
    }

    static void compareModel(List<String> warnings, double speed, double width, double height, int displays, String hash,
                             double stride, double modelWidth, double modelHeight, double budget, String expectedHash) {
        if (stride > 0 && Math.abs(speed - stride) > stride * 0.1) {
            warnings.add("walk speed differs from stride by over 10%");
        }
        if (Math.abs(width - modelWidth) > modelWidth * 0.25 || Math.abs(height - modelHeight) > modelHeight * 0.25) {
            warnings.add("base dimensions differ from model by over 25%");
        }
        if (displays > budget) {
            warnings.add("display budget exceeded");
        }
        if (hash == null || hash.isBlank() || !hash.equalsIgnoreCase(expectedHash)) {
            warnings.add("pack hash mismatch");
        }
    }

    private Reply info(String[] a) {
        need(a, 1, "info <mob>");
        MobDefinition d = mob(a[0]);
        ModelEngine engine = plugin.engine();
        Map<String, Object> animations = new LinkedHashMap<>();
        engine.animations(d.model()).orElse(Map.of()).forEach((name, ticks) ->
                animations.put(name, Map.of("seconds", Ticks.seconds(ticks), "mode", d.loopMode(name).name().toLowerCase(Locale.ROOT))));
        Map<String, Object> effects = new LinkedHashMap<>();
        int worst = engine.bones(d.model());
        for (EffectDefinition e : d.effects().values()) {
            int bones = engine.bones(e.model());
            worst += bones;
            effects.put(e.id(), Map.of("model", e.model(), "animation", e.animation(), "life", Ticks.seconds(e.lifeTicks()),
                    "anchor", e.anchor().name().toLowerCase(Locale.ROOT), "bones", bones));
        }
        Map<String, Object> attacks = new LinkedHashMap<>();
        d.attacks().forEach((name, attack) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("animation", attack.animation());
            row.put("seconds", Ticks.seconds(attack.lengthTicks()));
            row.put("cues", attack.timeline().cues().stream()
                    .map(c -> (switch (c) {
                        case EffectCue e -> e.effect();
                        case SoundCue sound -> "sound " + sound.sound();
                        case ParticleCue particle -> "particle " + particle.particle().getKey().getKey()
                                + (particle.trailTicks() > 0 ? " trail" : "");
                        case RangedCue.Projectile p -> "projectile " + p.projectile() + (p.count() > 1 ? " x" + p.count() : "");
                        case RangedCue.Wave w -> "wave";
                        case RangedCue.Strike strike -> "strike";
                        case RangedCue.Beam beam -> "beam";
                        case BlinkCue blink -> "blink " + blink.to().name().toLowerCase(Locale.ROOT);
                        case SummonCue summon -> describe(summon);
                        case LookCue.Hold hold -> "hold " + hold.item().material().getKey().getKey();
                        case LookCue.Show show -> "show " + String.join(", ", show.bones());
                        case LookCue.Hide hide -> "hide " + String.join(", ", hide.bones());
                    })
                            + "@" + Ticks.seconds(c.tick())).toList());
            if (attack.motion() != null) {
                row.put("travels", attack.motion().at(attack.motion().endSeconds()));
            }
            row.put("damage", attack.damage().stream().map(w -> w.damage() + "@" + Ticks.seconds(w.startTick()) + "-"
                    + Ticks.seconds(w.endTick()) + " " + w.shape().kind().name().toLowerCase(Locale.ROOT)
                    + (w.onHit().isEmpty() ? "" : " on-hit " + w.onHit().stream().map(IeCommand::describe)
                            .collect(Collectors.joining(", ")))).toList());
            var rules = d.rules().get(name);
            if (rules != null) {
                row.put("range", List.of(rules.minRange(), rules.maxRange()));
                row.put("cooldown", Ticks.seconds(rules.cooldownTicks()));
                row.put("phases", rules.phases().stream().sorted().toList());
            } else {
                row.put("chosen-by-ai", false);
            }
            attacks.put(name, row);
        });
        Map<String, Object> projectiles = new LinkedHashMap<>();
        d.projectiles().forEach((name, p) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("look", p.model() != null ? p.model() : "particles");
            row.put("speed", round(p.speed() * 20));
            row.put("path", p.path().name().toLowerCase(Locale.ROOT));
            row.put("damage", p.damage());
            row.put("on-block", p.onBlock().name().toLowerCase(Locale.ROOT));
            if (!p.warnings().isEmpty()) {
                row.put("warnings", p.warnings());
            }
            projectiles.put(name, row);
        });
        List<Object> phases = new ArrayList<>();
        d.phases().forEach(p -> phases.add(Map.of("at-health", p.atHealth(), "model", p.model(), "animation", p.animation(),
                "swap-at", Ticks.seconds(p.swapTick()), "invulnerable", p.invulnerable(), "summons", p.summons().cues().stream()
                        .map(c -> describe((SummonCue) c) + "@" + Ticks.seconds(c.tick())).toList())));
        return Reply.ok().with("mob", d.id()).with("file", d.source()).with("base", d.base()).with("model", d.model())
                .with("health", d.stats().health()).with("phases", phases)
                .with("hitbox", hitbox(d)).with("bones", engine.bones(d.model())).with("animations", animations).with("attacks", attacks)
                .with("effects", effects).with("projectiles", projectiles).with("reactions", reactions(d.reactions())).with("worst-case-bones", worst);
    }

    private Map<String, Object> hitbox(MobDefinition d) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("mode", d.hitbox().bones() ? "bones" : "entity");
        row.put("width", d.hitbox().width());
        row.put("height", d.hitbox().height());
        if (d.hitbox().bones()) {
            plugin.engine().hitboxBones(d.model()).ifPresent(bones -> row.put("bones", bones.stream().sorted().toList()));
            Map<String, Object> parts = new LinkedHashMap<>();
            d.hitbox().parts().forEach((bone, part) -> parts.put(bone, part.breaks() == null ? Map.of("damage", part.damage())
                    : Map.of("damage", part.damage(), "breaks-at", part.breaks().health(), "hides", part.breaks().hide())));
            row.put("parts", parts);
        }
        return row;
    }

    private static String describe(SummonCue cue) {
        return "summon " + cue.mob() + (cue.count() > 1 ? " x" + cue.count() : "") + " limit " + cue.limit();
    }

    private Reply spawn(CommandSender sender, String[] a) {
        boolean noAi = Arrays.asList(a).contains("--no-ai");
        String[] plain = Arrays.stream(a).filter(s -> !s.equals("--no-ai")).toArray(String[]::new);
        Location base = sender instanceof Player p ? p.getLocation() : null;
        if (base == null || plain.length != 1) {
            need(plain, 5, "spawn <mob> [<world|~> <x> <y> <z> [yaw]] [--no-ai]");
        }
        MobDefinition d = mob(plain[0]);
        Location at = plain.length == 1 ? inFrontOf(base) : location(base, plain, 1);
        MobInstance m = plugin.mobs().spawn(d, at, noAi);
        return Reply.ok().with("id", m.id()).with("mob", d.id()).with("ai", !noAi)
                .with("bones", m.model().displays()).with("at", describe(m.entity().getLocation()));
    }

    /** SPAWN_AHEAD blocks along the player's flat facing, on the highest block there, turned to face them. */
    private static Location inFrontOf(Location player) {
        Vector ahead = player.getDirection().setY(0);
        if (ahead.lengthSquared() < 1e-6) {
            ahead = new Vector(0, 0, 1);
        }
        Location at = player.clone().add(ahead.normalize().multiply(SPAWN_AHEAD));
        at.setY(at.getWorld().getHighestBlockYAt(at) + 1);
        at.setYaw(player.getYaw() + 180);
        at.setPitch(0);
        return at;
    }

    private Reply place(String[] a) {
        need(a, 5, "place <model> <world> <x> <y> <z> [yaw] [scale] [animation]");
        String model = a[0];
        if (!plugin.engine().models().contains(model)) {
            throw new Usage("no model called " + model + " is loaded");
        }
        float scale = a.length > 6 ? (float) number(a[6], "scale") : 1f;
        if (scale <= 0 || scale > 16) {
            throw new Usage("scale must be above 0 and at most 16");
        }
        String animation = a.length > 7 ? a[7] : null;
        if (animation != null && !plugin.engine().animations(model).orElse(Map.of()).containsKey(animation)) {
            throw new Usage("model " + model + " has no animation called " + animation);
        }
        var placed = plugin.props().place(model, location(a, 1), scale, animation);
        return Reply.ok().with("id", placed.prop().id()).with("model", model)
                .with("bones", placed.model().map(ModelEngine.Handle::displays).orElse(0));
    }

    private Reply move(String[] a) {
        need(a, 5, "move <id> <world> <x> <y> <z> [yaw]");
        Target t = target(a[0]);
        Location to = location(a, 1);
        if (t.mob() != null) {
            var arena = t.mob().arena();
            if (arena != null && (!to.getWorld().equals(t.mob().entity().getWorld()) || !arena.contains(to.getX(), to.getY(), to.getZ(), 0))) {
                throw new Usage("that is outside its arena, which it can't leave");
            }
            t.mob().entity().teleport(to);
            t.mob().face(to.getYaw());
            plugin.mobs().home(t.mob(), to); // it belongs where it was put
        } else {
            plugin.props().move(t.prop(), to);
        }
        return Reply.ok().with("id", a[0]).with("at", describe(to));
    }

    private Reply remove(String[] a) {
        need(a, 1, "remove <id|all>");
        if (a[0].equalsIgnoreCase("all")) {
            plugin.attacks().cancelAll();
            int mobs = plugin.mobs().removeAll();
            int props = plugin.props().removeAll();
            int effects = plugin.effects().removeAll();
            var census = plugin.engine().census();
            return Reply.ok().with("removed", Map.of("mobs", mobs, "props", props, "effects", effects))
                    .with("trackers-left", census.trackers()).with("displays-left", census.displays());
        }
        Target t = target(a[0]);
        if (t.mob() != null) {
            plugin.attacks().cancel(t.mob(), true);
            plugin.mobs().remove(t.mob());
        } else {
            plugin.props().remove(t.prop());
        }
        return Reply.ok().with("removed", a[0]);
    }

    private Reply play(String[] a) {
        need(a, 2, "play <id> <animation>");
        Target t = target(a[0]);
        Map<String, Integer> animations = t.animations(plugin.engine());
        if (!animations.containsKey(a[1])) {
            throw new Usage("no animation called " + a[1] + "; the model has " + animations.keySet());
        }
        var mode = t.mob() != null ? t.mob().definition().loopMode(a[1]) : LoopMode.LOOP;
        if (t.mob() != null) {
            plugin.attacks().cancel(t.mob(), true);
            plugin.brain().played(t.mob(), a[1]);
        }
        t.model().play(a[1], mode);
        return Reply.ok().with("id", a[0]).with("animation", a[1]).with("mode", mode.name().toLowerCase(Locale.ROOT))
                .with("seconds", Ticks.seconds(animations.get(a[1])));
    }

    private Reply pose(String[] a) {
        need(a, 2, "pose <id> <animation|attack> <seconds> [player], or pose <id> off");
        Target t = target(a[0]);
        if (a[1].equalsIgnoreCase("off")) {
            if (t.mob() != null) {
                plugin.attacks().cancel(t.mob(), true);
                t.mob().entity().setAI(t.mob().ai());
                plugin.brain().released(t.mob());
            }
            t.model().release();
            return Reply.ok().with("id", a[0]).with("pose", "off");
        }
        need(a, 3, "pose <id> <animation|attack> <seconds> [player]");
        if (t.mob() != null && t.mob().definition().attacks().containsKey(a[1])) {
            return poseAttack(t.mob(), a);
        }
        Map<String, Integer> animations = t.animations(plugin.engine());
        Integer length = animations.get(a[1]);
        if (length == null) {
            throw new Usage("no animation called " + a[1] + "; the model has " + animations.keySet());
        }
        int tick = Ticks.of(number(a[2], "seconds"));
        if (tick < 0 || tick > length) {
            throw new Usage(a[1] + " is " + Ticks.seconds(length) + " s long; pick 0 to that");
        }
        if (t.mob() != null) {
            plugin.attacks().cancel(t.mob(), true);
            t.mob().entity().setAI(false);
            plugin.brain().posed(t.mob());
        }
        t.model().pose(a[1], tick);
        return Reply.ok().with("id", a[0]).with("animation", a[1]).with("tick", tick).with("seconds", Ticks.seconds(tick))
                .with("note", "plays to the frame, then freezes, in " + Ticks.seconds(tick) + " s; can land one tick off");
    }

    /** Runs an attack with its cues and motion, frozen at one moment: the way to check cue timing. */
    private Reply poseAttack(MobInstance mob, String[] a) {
        Sequence attack = mob.definition().attacks().get(a[1]);
        int tick = Ticks.of(number(a[2], "seconds"));
        if (tick < 0 || tick > attack.lengthTicks()) {
            throw new Usage(a[1] + " is " + Ticks.seconds(attack.lengthTicks()) + " s long; pick 0 to that");
        }
        mob.entity().setAI(false);
        plugin.brain().posed(mob);
        var run = plugin.attacks().start(mob, attack, a.length > 3 ? player(a[3]) : null, tick);
        return Reply.ok().with("id", mob.id()).with("attack", a[1]).with("tick", tick).with("seconds", Ticks.seconds(tick))
                .with("skipped", run.skipped())
                .with("note", "plays to the frame with its effects and motion, then freezes, in " + Ticks.seconds(tick)
                        + " s; /ie pose " + mob.id() + " off ends it");
    }

    private Reply attack(String[] a) {
        need(a, 2, "attack <id> <attack> [player], or attack <id> stop");
        MobInstance mob = liveMob(a[0]);
        if (!mob.alive() || mob.state() == MobInstance.State.TRANSITION) {
            throw new Usage("mob " + a[0] + " is " + mob.state().name().toLowerCase(Locale.ROOT) + " and can't attack");
        }
        if (a[1].equalsIgnoreCase("stop")) {
            return Reply.ok().with("id", a[0]).with("stopped", plugin.attacks().cancel(mob, false));
        }
        Sequence attack = mob.definition().attacks().get(a[1]);
        if (attack == null) {
            throw new Usage("mob " + mob.definition().id() + " has no attack called " + a[1] + "; it has "
                    + mob.definition().attacks().keySet());
        }
        plugin.brain().attack(mob, a[1], a.length > 2 ? player(a[2]) : mob.target(), plugin.tick());
        var run = plugin.attacks().running(mob);
        return Reply.ok().with("id", a[0]).with("attack", a[1]).with("seconds", Ticks.seconds(attack.lengthTicks()))
                .with("skipped", run.skipped());
    }

    private MobInstance liveMob(String id) {
        return plugin.mobs().get(id).orElseThrow(() -> new Usage("no live mob with id " + id + "; see /ie list"));
    }

    private Reply phase(String[] a) {
        need(a, 2, "phase <id> <phase>");
        MobInstance mob = liveMob(a[0]);
        int to = (int) number(a[1], "phase");
        int from = mob.phase();
        var phases = mob.definition().phases();
        if (to > from && to <= phases.size() + 1) {
            double threshold = phases.get(to - 2).atHealth();
            if (mob.entity().getHealth() > threshold) {
                mob.entity().setHealth(threshold); // as if a hit had brought it there
            }
        }
        plugin.brain().transition(mob, to);
        return Reply.ok().with("id", a[0]).with("from", from).with("to", to).with("health", round(mob.entity().getHealth()));
    }

    /** Breaks a part as enough damage would. */
    private Reply breakPart(String[] a) {
        need(a, 2, "break <id> <part>");
        MobInstance mob = liveMob(a[0]);
        String bone = a[1].toLowerCase(Locale.ROOT);
        var part = mob.definition().hitbox().parts().get(bone);
        if (part == null || part.breaks() == null) {
            throw new Usage("mob " + mob.definition().id() + " has no breakable part called " + a[1]);
        }
        if (mob.appearance().broken().contains(bone)) {
            throw new Usage(a[1] + " is already broken");
        }
        plugin.brain().breakPart(mob, bone);
        return Reply.ok().with("id", a[0]).with("broken", mob.appearance().broken());
    }

    private Reply kill(String[] a) {
        need(a, 1, "kill <id>");
        MobInstance mob = liveMob(a[0]);
        if (!mob.alive()) {
            throw new Usage("mob " + a[0] + " is already dead");
        }
        plugin.brain().die(mob);
        return Reply.ok().with("id", a[0]).with("state", "dead").with("death", mob.definition().ai().deathAnimation());
    }

    private Reply debug(String[] a) {
        need(a, 2, "debug <id> <hitbox|damage|off>");
        MobInstance mob = liveMob(a[0]);
        MobInstance.Debug mode;
        try {
            mode = MobInstance.Debug.valueOf(a[1].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new Usage("debug mode must be hitbox, damage or off");
        }
        mob.debug(mode);
        Reply reply = Reply.ok().with("id", a[0]).with("debug", mode.name().toLowerCase(Locale.ROOT));
        if (mob.definition().hitbox().bones()) {
            Map<String, Object> parts = new LinkedHashMap<>(); // centre x, bottom y, centre z, width, height, depth
            mob.model().hitboxes().forEach((bone, b) -> parts.put(bone, List.of(round(b.getCenterX()), round(b.getMinY()),
                    round(b.getCenterZ()), round(b.getWidthX()), round(b.getHeight()), round(b.getWidthZ()))));
            return reply.with("parts", parts);
        }
        var box = mob.entity().getBoundingBox();
        return reply.with("hitbox", Map.of("width", round(box.getWidthX()), "height", round(box.getHeight())));
    }

    /** The last hits mobs dealt, newest last: /ie hits [id] [clear]. */
    private Reply hits(String[] a) {
        if (a.length > 0 && a[a.length - 1].equalsIgnoreCase("clear")) {
            plugin.attacks().log().clear();
            return Reply.ok().with("cleared", true);
        }
        String only = a.length > 0 ? a[0] : null;
        List<Object> rows = new ArrayList<>();
        for (var hit : plugin.attacks().log().all()) {
            if (only == null || hit.mob().equals(only)) {
                rows.add(Map.of("tick", hit.tick(), "mob", hit.mob(), "attack", hit.attack(), "window", hit.window(),
                        "target", hit.target(), "damage", hit.damage(), "health-before", round(hit.healthBefore()),
                        "health-after", round(hit.healthAfter())));
            }
        }
        List<Object> last = rows.subList(Math.max(0, rows.size() - PAGE), rows.size());
        return Reply.ok().with("total", rows.size()).with("hits", last);
    }

    /** mob.yml {@code reactions:} as /ie info shows them. */
    private static Map<String, Object> reactions(Reactions r) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (r.hurt() != null) {
            out.put("hurt", (r.hurt().animation() == null ? "no animation" : r.hurt().animation())
                    + ", every " + Ticks.seconds(r.hurt().cooldownTicks()) + "s");
        }
        if (r.poise() != null) {
            var p = r.poise();
            out.put("poise", p.damage() + " in " + Ticks.seconds(p.windowTicks()) + "s staggers for "
                    + Ticks.seconds(p.staggerTicks()) + "s" + (p.animation() == null ? "" : " (" + p.animation() + ")")
                    + ", then " + Ticks.seconds(p.cooldownTicks()) + "s immune");
        }
        if (r.enrage() != null) {
            var e = r.enrage();
            out.put("enrage", "below " + Math.round(e.below() * 100) + "%: speed x" + e.speed() + ", cooldowns x" + e.cooldowns()
                    + (e.animation() == null ? "" : ", " + e.animation()) + (e.effect() == null ? "" : ", effect " + e.effect()));
        }
        out.put("tint", r.tint() == null ? "off" : String.format("#%06x for %ss", r.tint().rgb(), Ticks.seconds(r.tint().ticks())));
        if (!r.steadfast().isEmpty()) {
            out.put("not-staggerable", List.copyOf(r.steadfast()));
        }
        return out;
    }

    /**
     * The last sounds played, newest last: /ie sounds [id] [clear]. {@code at} is the tick of the animation
     * or effect that played it, to check a sound lands on its frame.
     */
    private Reply sounds(String[] a) {
        var sounds = plugin.effects().sounds();
        if (a.length > 0 && a[a.length - 1].equalsIgnoreCase("clear")) {
            sounds.clear();
            return Reply.ok().with("cleared", true);
        }
        String only = a.length > 0 ? a[0] + " " : null;
        List<Object> rows = new ArrayList<>();
        for (var played : sounds.log()) {
            if (only == null || played.source().startsWith(only)) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("tick", played.tick());
                row.put("source", played.source());
                row.put("at", played.at());
                row.put("sound", played.sound());
                if (played.bone() != null) {
                    row.put("bone", played.bone());
                    row.put("at-bone", played.atBone());
                    row.put("offset", List.of(round(played.dx()), round(played.dy()), round(played.dz())));
                }
                rows.add(row);
            }
        }
        List<Object> last = rows.subList(Math.max(0, rows.size() - PAGE), rows.size());
        return Reply.ok().with("total", rows.size()).with("sounds", last);
    }

    /** spawns/*.yml: what there is, what one is doing, and turning one on, off or setting it off (Doc.md 8.8). */
    private Reply spawns(String[] a) {
        String action = a.length == 0 ? "list" : a[0].toLowerCase(Locale.ROOT);
        var spawns = plugin.spawns();
        if (action.equals("list")) {
            List<Object> rows = new ArrayList<>();
            spawns.all().forEach(s -> {
                var d = s.definition();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("id", d.id());
                row.put("mob", d.mob());
                row.put("enabled", spawns.enabled(d.id()));
                row.put("alive", spawns.alive(d.id()));
                row.put("limit", d.limit());
                row.put("when", d.triggers().names());
                row.put("arena", d.arena() != null);
                rows.add(row);
            });
            spawns.errors().forEach((id, errors) -> rows.add(Map.of("id", id, "error", errors.getFirst())));
            return paged("spawns", rows, a.length > 1 ? (int) number(a[1], "page") : 1);
        }
        if (!SPAWN_ACTIONS.contains(action)) {
            throw new Usage("usage: /ie spawns [list [page]|info <id>|enable <id>|disable <id>|trigger <id> [--force]]");
        }
        need(a, 2, "spawns " + action + " <id>");
        var spawn = spawns.get(a[1]).orElseThrow(() -> {
            List<String> errors = spawns.errors().get(a[1]);
            return new Usage(errors == null ? "no spawn called " + a[1] + "; see /ie spawns" : "spawn " + a[1] + " has errors: " + errors.getFirst());
        });
        String id = spawn.definition().id();
        return switch (action) {
            case "info" -> info(spawn);
            case "trigger" -> {
                boolean force = a.length > 2 && a[2].equals("--force");
                var outcome = spawns.trigger(spawn, force);
                Reply reply = Reply.ok().with("id", id).with("on-their-way", outcome.queued());
                yield outcome.refused() == null ? reply : reply.with("refused", outcome.refused());
            }
            default -> {
                spawns.enable(spawn, action.equals("enable"));
                yield Reply.ok().with("id", id).with("enabled", spawns.enabled(id));
            }
        };
    }

    private Reply info(Spawns.Active spawn) {
        var spawns = plugin.spawns();
        var d = spawn.definition();
        var place = d.place();
        Reply reply = Reply.ok().with("id", d.id()).with("mob", d.mob()).with("enabled", spawns.enabled(d.id()))
                .with("world", place.world()).with("at", List.of(round(place.x()), round(place.y()), round(place.z())));
        if (place.box() != null) {
            reply.with("box", describe(place.box()));
        } else if (place.radius() > 0) {
            reply.with("radius", place.radius());
        }
        Map<String, Object> when = new LinkedHashMap<>();
        var t = d.triggers();
        if (t.entering()) {
            when.put("player-enters", t.enterBox() != null ? describe(t.enterBox()) : t.enterRadius());
        }
        if (t.everyTicks() > 0) {
            when.put("timer", Ticks.seconds(t.everyTicks()));
        }
        if (t.redstone() != null) {
            when.put("redstone", List.of(t.redstone().x(), t.redstone().y(), t.redstone().z()));
        }
        reply.with("when", when).with("count", d.count()).with("limit", d.limit()).with("respawn", d.respawnSeconds());
        var c = d.conditions();
        if (c.fromTime() != c.toTime()) {
            reply.with("time", List.of(c.fromTime(), c.toTime()));
        }
        if (c.countsPlayers()) {
            reply.with("players", Map.of("min", c.minPlayers(), "max", c.maxPlayers() == Integer.MAX_VALUE ? "any" : c.maxPlayers(),
                    "within", c.within()));
        }
        if (d.arena() != null) {
            reply.with("arena", describe(d.arena()));
        }
        return reply.with("alive", spawns.alive(d.id())).with("respawning", spawns.respawning(d.id())).with("last", spawn.last());
    }

    private static List<Object> describe(Box box) {
        return List.of(List.of(box.minX(), box.minY(), box.minZ()), List.of(box.maxX(), box.maxY(), box.maxZ()));
    }

    private static Player player(String name) {
        Player player = Bukkit.getPlayerExact(name);
        if (player == null) {
            throw new Usage("no player called " + name + " is online");
        }
        return player;
    }

    private Reply fx(String[] a) {
        need(a, 1, "fx <mob:effect> <world> <x> <y> <z> [yaw] [--pose <seconds>], or fx clear");
        if (a[0].equalsIgnoreCase("clear")) {
            return Reply.ok().with("cleared", plugin.effects().removeAll());
        }
        List<String> args = new ArrayList<>(Arrays.asList(a));
        int freeze = -1;
        int flag = args.indexOf("--pose");
        if (flag >= 0) {
            if (flag + 1 >= args.size()) {
                throw new Usage("--pose needs the seconds to freeze at");
            }
            freeze = Ticks.of(number(args.get(flag + 1), "seconds"));
            args.subList(flag, flag + 2).clear();
        }
        String[] plain = args.toArray(String[]::new);
        need(plain, 5, "fx <mob:effect> <world> <x> <y> <z> [yaw] [--pose <seconds>]");
        EffectDefinition effect = effect(plain[0]);
        if (freeze > effect.lifeTicks()) {
            throw new Usage(plain[0] + " lives " + Ticks.seconds(effect.lifeTicks()) + " s; pick 0 to that");
        }
        var live = plugin.effects().spawn(effect, location(plain, 1), plugin.tick(), null, null, freeze, null, 0);
        Reply reply = Reply.ok().with("effect", plain[0]).with("model", effect.model())
                .with("life", Ticks.seconds(effect.lifeTicks())).with("bones", live.model().displays());
        return freeze < 0 ? reply : reply.with("frozen-at", Ticks.seconds(freeze)).with("note", "/ie fx clear removes it");
    }

    private EffectDefinition effect(String name) {
        String[] parts = name.split(":", 2);
        if (parts.length == 2) {
            return Optional.ofNullable(mob(parts[0]).effects().get(parts[1]))
                    .orElseThrow(() -> new Usage("mob " + parts[0] + " has no effect called " + parts[1]));
        }
        List<EffectDefinition> found = plugin.definitions().all().stream()
                .map(d -> d.effects().get(name)).filter(Objects::nonNull).toList();
        if (found.size() != 1) {
            throw new Usage(found.isEmpty() ? "no effect called " + name : name + " is ambiguous; write mob:" + name);
        }
        return found.get(0);
    }

    private Reply cam(CommandSender sender, String[] a) {
        need(a, 2, "cam <id> <front|back|left|right|top> [distance] [player]");
        Target t = target(a[0]);
        String side = a[1].toLowerCase(Locale.ROOT);
        if (!SIDES.contains(side)) {
            throw new Usage("side must be one of " + SIDES);
        }
        double height = t.height();
        double distance = a.length > 2 ? number(a[2], "distance") : Math.max(4, height * 1.2);
        Player player;
        if (a.length > 3) {
            player = Bukkit.getPlayerExact(a[3]);
            if (player == null) {
                throw new Usage("no player called " + a[3] + " is online");
            }
        } else if (sender instanceof Player p) {
            player = p;
        } else {
            throw new Usage("from the console, name the player: cam <id> <side> <distance> <player>");
        }
        Location base = t.location();
        Location center = base.clone().add(0, height / 2, 0);
        Vector facing = new Vector(-Math.sin(Math.toRadians(base.getYaw())), 0, Math.cos(Math.toRadians(base.getYaw())));
        Vector offset = switch (side) {
            case "front" -> facing.clone();
            case "back" -> facing.clone().multiply(-1);
            case "left" -> new Vector(facing.getZ(), 0, -facing.getX());
            case "right" -> new Vector(-facing.getZ(), 0, facing.getX());
            default -> new Vector(0, 1, 0);
        };
        Location eye = center.clone().add(offset.multiply(distance));
        Vector look = center.toVector().subtract(eye.toVector());
        if (side.equals("top")) {
            look = new Vector(0, -1, 0.0001);
        }
        eye.setDirection(look);
        Location feet = eye.clone().subtract(0, player.getEyeHeight(), 0);
        player.teleport(feet);
        if (player.getAllowFlight()) {
            player.setFlying(true); // otherwise the camera falls away from its spot
        }
        return Reply.ok().with("id", a[0]).with("side", side).with("player", player.getName()).with("camera", describe(eye))
                .with("pitch", round(eye.getPitch()));
    }

    private Reply stats() {
        var census = plugin.engine().census();
        Map<String, Long> states = new LinkedHashMap<>();
        plugin.mobs().live().forEach(m -> states.merge(m.state().name().toLowerCase(Locale.ROOT), 1L, Long::sum));
        return Reply.ok().with("mobs", plugin.mobs().live().size()).with("states", states).with("props", plugin.props().all().size())
                .with("effects", plugin.effects().count()).with("capped-effects", plugin.effects().capped())
                .with("attacks", plugin.attacks().count())
                .with("ranged", plugin.attacks().ranged().count()).with("capped-ranged", plugin.attacks().ranged().capped())
                .with("summons", plugin.summons().count()).with("capped-summons", plugin.summons().capped())
                .with("sounds", plugin.effects().sounds().played()).with("capped-sounds", plugin.effects().sounds().capped())
                .with("particles", plugin.effects().particles().spawned())
                .with("capped-particles", plugin.effects().particles().capped())
                .with("trails", plugin.effects().particles().trails())
                .with("bars", plugin.hud().bars()).with("bar-viewers", plugin.hud().viewers())
                .with("nametags", plugin.hud().nametags())
                .with("trackers", census.trackers())
                .with("displays", census.displays())
                .with("task-us", Map.of("avg", round(plugin.timer().averageMicros()), "p50", round(plugin.timer().percentileMicros(50)),
                        "p95", round(plugin.timer().percentileMicros(95)), "max", round(plugin.timer().maxMicros())))
                .with("tick", plugin.tick());
    }

    private Reply validate(String[] a) {
        if (a.length > 0) {
            MobDefinition mob = plugin.definitions().get(a[0]).orElse(null);
            return Reply.ok().with("mob", a[0]).with("valid", mob != null).with("errors", plugin.definitions().errors(a[0]))
                    .with("warnings", mob == null ? List.of() : mob.warnings());
        }
        List<String> errors = plugin.definitions().errors().values().stream().flatMap(List::stream).limit(15).toList();
        return Reply.ok().with("loaded", plugin.definitions().all().stream().map(MobDefinition::id).toList())
                .with("disabled", plugin.definitions().errors().keySet()).with("errors", errors)
                .with("warnings", plugin.definitions().all().stream()
                        .flatMap(mob -> mob.warnings().stream().map(w -> mob.id() + ": " + w)).limit(15).toList())
                .with("spawns", plugin.spawns().all().stream().map(s -> s.definition().id()).toList())
                .with("spawn-errors", plugin.spawns().errors().values().stream().flatMap(List::stream).limit(15).toList());
    }

    private Reply refresh(CommandSender sender) {
        plugin.refresh(() -> Reply.ok().with("refreshed", true).with("loaded", plugin.definitions().all().size())
                .with("disabled", plugin.definitions().errors().size()).with("spawns", plugin.spawns().all().size())
                .with("spawn-errors", plugin.spawns().errors().size()).send(sender));
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] a) {
        if (a.length == 1) {
            return filter(SUBCOMMANDS.stream(), a[0]);
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (a.length == 2) {
            return switch (sub) {
                case "doctor" -> filter(Stream.concat(plugin.mobs().live().stream().map(MobInstance::id),
                        plugin.mobs().live().stream().map(m -> m.definition().id())).distinct(), a[1]);
                case "info", "spawn", "validate" -> filter(plugin.definitions().all().stream().map(MobDefinition::id), a[1]);
                case "place" -> filter(plugin.engine().models().stream(), a[1]);
                case "spawns" -> filter(SPAWN_ACTIONS.stream(), a[1]);
                case "list" -> filter(Stream.of("live", "mobs", "effects"), a[1]);
                case "move", "remove", "play", "pose", "cam", "attack", "phase", "break", "kill", "debug", "hits", "sounds" -> filter(Stream.concat(Stream.concat(
                        plugin.mobs().live().stream().map(MobInstance::id),
                        plugin.props().all().stream().map(p -> p.prop().id())), Stream.of("all")), a[1]);
                default -> List.of();
            };
        }
        if (a.length == 3 && sub.equals("spawns")) {
            return filter(plugin.spawns().all().stream().map(s -> s.definition().id()), a[2]);
        }
        if (a.length == 3 && sub.equals("cam")) {
            return filter(SIDES.stream(), a[2]);
        }
        if (a.length == 3 && sub.equals("debug")) {
            return filter(Stream.of("hitbox", "damage", "off"), a[2]);
        }
        if (a.length == 3 && (sub.equals("attack") || sub.equals("pose"))) {
            return plugin.mobs().get(a[1]).map(m -> filter(m.definition().attacks().keySet().stream(), a[2]))
                    .orElse(List.of());
        }
        return List.of();
    }

    private static List<String> filter(Stream<String> options, String prefix) {
        return options.filter(s -> s.startsWith(prefix.toLowerCase(Locale.ROOT))).sorted().toList();
    }
}
