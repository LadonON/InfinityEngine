package dev.infinityengine.attack;

import dev.infinityengine.define.EffectDefinition;
import dev.infinityengine.define.LoopMode;
import dev.infinityengine.define.ProjectileDefinition;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.timeline.HitEffect;
import dev.infinityengine.timeline.ParticleCue;
import dev.infinityengine.timeline.RangedCue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldUnloadEvent;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Projectiles, ground waves, strikes and beams in flight (Doc.md 8.5). Infinity Engine moves each one
 * itself once per tick; none is a vanilla entity. Everything a mob has out ends when it dies or is
 * removed; a projectile also ends at an unloaded chunk, since rays read those as air. Main thread only.
 */
public final class Ranged implements Listener {
    /** Particles along a line or ring: one spawn a block, one packet each to every player in range. */
    private static final int MAX_POINTS = 48;
    /** Lines and rings are drawn every this many ticks; the particles outlive the gap. */
    private static final int DRAW_EVERY = 2, WARN_RING_EVERY = 4;
    /** How far a player may move in a tick beyond the shape, so a test against last tick's box still lands. */
    private static final double PLAYER_SLACK = 0.3;

    private static final Consumer<String> NOTHING = reason -> { };

    private final AttackRunner attacks;
    private final EffectManager effects;
    private final LongSupplier clock;
    private final WorldProbe probe;
    private final int perMob;
    private final int perWorld;
    private final List<Shot> shots = new ArrayList<>();
    /** Each world's players, read once a tick. */
    private final Map<World, List<Player>> players = new HashMap<>();
    private long capped;

    Ranged(AttackRunner attacks, EffectManager effects, LongSupplier clock, WorldProbe probe, int perMob, int perWorld) {
        this.attacks = attacks;
        this.effects = effects;
        this.clock = clock;
        this.probe = probe;
        this.perMob = perMob;
        this.perWorld = perWorld;
    }

    /** Something a mob sent out. {@code run} is the attack that started it, so it can end with it. */
    public abstract sealed class Shot permits Bolt, Wave, Strike, Beam {
        final MobInstance mob;
        final Object run;
        final World world;
        final String attack;
        int age;

        Shot(MobInstance mob, Object run, World world, String attack) {
            this.mob = mob;
            this.run = run;
            this.world = world;
            this.attack = attack;
        }

        /** @return true once it is over */
        abstract boolean tick(long now);

        /** Whether cutting its attack short ends it too: strikes still waiting and beams do. */
        boolean endsWithAttack() {
            return false;
        }

        void close() {
        }

        public abstract String kind();

        public MobInstance mob() {
            return mob;
        }

        public abstract Vector position();
    }

    /** Checks the caps; past one, records why in {@code skipped} and returns false. */
    private boolean room(MobInstance mob, World world, String name, List<String> skipped) {
        int mine = 0, inWorld = 0;
        for (Shot s : shots) {
            if (s.mob.id().equals(mob.id())) {
                mine++;
            }
            if (s.world.equals(world)) {
                inWorld++;
            }
        }
        if (perMob > 0 && mine >= perMob) {
            capped++;
            skipped.add(name + ": the mob already has " + perMob + " ranged attacks out (limits.ranged-per-mob)");
            return false;
        }
        if (perWorld > 0 && inWorld >= perWorld) {
            capped++;
            skipped.add(name + ": world " + world.getName() + " already has " + perWorld + " (limits.ranged-per-world)");
            return false;
        }
        return true;
    }

    void fire(MobInstance mob, Object run, String attack, ProjectileDefinition projectile, Location from,
            Vector direction, LivingEntity target, List<String> skipped) {
        if (room(mob, from.getWorld(), projectile.id(), skipped)) {
            shots.add(new Bolt(mob, run, attack, projectile, from, direction, target));
        }
    }

    void wave(MobInstance mob, Object run, String attack, RangedCue.Wave cue, Location centre, List<String> skipped) {
        if (room(mob, centre.getWorld(), "wave", skipped)) {
            shots.add(new Wave(mob, run, attack, cue, centre));
        }
    }

    void strike(MobInstance mob, Object run, String attack, RangedCue.Strike cue, Location centre, List<String> skipped) {
        if (room(mob, centre.getWorld(), "strike", skipped)) {
            shots.add(new Strike(mob, run, attack, cue, centre));
        }
    }

    void beam(MobInstance mob, Object run, String attack, RangedCue.Beam cue, Location from, Vector direction,
            LivingEntity target, List<String> skipped) {
        if (room(mob, from.getWorld(), "beam", skipped)) {
            shots.add(new Beam(mob, run, attack, cue, from, direction, target));
        }
    }

    public void tick() {
        long now = clock.getAsLong();
        players.clear();
        // Over a copy: a hit can cancel an attack and its shots from inside shot.tick,
        // when a plugin that listens to the damage hits the mob back and staggers it.
        for (Shot shot : List.copyOf(shots)) {
            if (shots.contains(shot) && (!shot.mob.alive() || !shot.mob.entity().isValid() || shot.tick(now))) {
                end(shot);
            }
        }
    }

    /** Closes {@code shot}, unless something already ended it. */
    private void end(Shot shot) {
        if (shots.remove(shot)) {
            shot.close();
        }
    }

    /** Ends what {@code run} started that ends with it. Projectiles and waves already out keep going. */
    void cancel(Object run) {
        shots.removeIf(shot -> {
            boolean ends = shot.run == run && shot.endsWithAttack();
            if (ends) {
                shot.close();
            }
            return ends;
        });
    }

    public int removeAll() {
        int n = shots.size();
        shots.forEach(Shot::close);
        shots.clear();
        return n;
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        shots.removeIf(shot -> {
            boolean gone = shot.world.equals(event.getWorld());
            if (gone) {
                shot.close();
            }
            return gone;
        });
        players.remove(event.getWorld());
    }

    public List<Shot> live() {
        return List.copyOf(shots);
    }

    public int count() {
        return shots.size();
    }

    /** Ranged attacks the caps skipped since the plugin started. */
    public long capped() {
        return capped;
    }

    // ---- shared by every kind ----

    private List<Player> players(World world) {
        return players.computeIfAbsent(world, World::getPlayers);
    }

    private boolean canHit(MobInstance mob, Player player) {
        return AttackRunner.canHit(player, mob.definition().ai().duel(), mob.target());
    }

    private void hit(Shot shot, Player player, double damage, DamageType type, Vector from, Vector facing,
            List<HitEffect> onHit) {
        Location at = new Location(shot.world, from.getX(), from.getY(), from.getZ());
        boolean landed = attacks.hurt(shot.mob, player, damage, type, at, shot.attack + " " + shot.kind());
        if (landed && !onHit.isEmpty() && shot.mob.alive()) {
            attacks.onHit(shot.mob, onHit, player, at, facing, shot, shot.mob.id() + " " + shot.attack + " on-hit",
                    NOTHING);
        }
    }

    private void particle(Shot shot, ParticleCue cue, double x, double y, double z) {
        effects.particles().burst(cue, shot.mob.id(), new Location(shot.world, x, y, z));
    }

    /** Particles from {@code from} to {@code to}, a block apart. */
    private void line(Shot shot, ParticleCue cue, Vector from, Vector to) {
        double length = from.distance(to);
        int points = Math.min(MAX_POINTS, Math.max(1, (int) Math.ceil(length)));
        for (int i = 0; i <= points; i++) {
            double f = (double) i / points;
            particle(shot, cue, from.getX() + (to.getX() - from.getX()) * f, from.getY() + (to.getY() - from.getY()) * f,
                    from.getZ() + (to.getZ() - from.getZ()) * f);
        }
    }

    /** Particles round a level circle, about a block apart. */
    private void ring(Shot shot, ParticleCue cue, Vector centre, double radius) {
        int points = Math.min(MAX_POINTS, Math.max(8, (int) Math.ceil(2 * Math.PI * radius)));
        for (int i = 0; i < points; i++) {
            double a = 2 * Math.PI * i / points;
            particle(shot, cue, centre.getX() + Math.cos(a) * radius, centre.getY(), centre.getZ() + Math.sin(a) * radius);
        }
    }

    private static Vector body(LivingEntity entity) {
        Location at = entity.getLocation();
        return new Vector(at.getX(), at.getY() + entity.getHeight() * 0.5, at.getZ());
    }

    /** Horizontal distance from (x, z) to the nearest point of {@code box}. */
    private static double across(double x, double z, BoundingBox box) {
        double dx = Math.max(Math.max(box.getMinX() - x, 0), x - box.getMaxX());
        double dz = Math.max(Math.max(box.getMinZ() - z, 0), z - box.getMaxZ());
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static boolean spans(BoundingBox box, double bottom, double top) {
        return box.getMinY() < top && box.getMaxY() > bottom;
    }

    private void spawnEffect(Shot shot, String name, Vector at, Vector facing) {
        EffectDefinition effect = name == null ? null : shot.mob.definition().effects().get(name);
        if (effect == null) {
            return;
        }
        Location where = new Location(shot.world, at.getX(), at.getY(), at.getZ());
        if (facing.clone().setY(0).lengthSquared() > 1e-6) {
            where.setDirection(facing.clone().setY(0));
        }
        try {
            effects.spawn(effect, where, clock.getAsLong(), shot, null, -1, shot.mob, shot.mob.model().displays());
        } catch (IllegalStateException full) {
            // The display cap: the effect is skipped, the damage still lands.
        }
    }

    // ---- the four kinds ----

    /** A projectile. */
    public final class Bolt extends Shot {
        private final ProjectileDefinition projectile;
        private final LivingEntity target;
        private final ModelEngine.Handle model;
        private Vector position;
        private Vector velocity;
        private double travelled;
        private int bounces;

        Bolt(MobInstance mob, Object run, String attack, ProjectileDefinition projectile, Location from,
                Vector direction, LivingEntity target) {
            super(mob, run, from.getWorld(), attack);
            this.projectile = projectile;
            this.target = target;
            this.position = from.toVector();
            this.velocity = direction.clone().normalize().multiply(projectile.speed());
            this.bounces = projectile.bounces();
            if (projectile.model() != null) {
                model = effects.engine().launch(located(), projectile.model());
                model.play(projectile.animation(), LoopMode.LOOP);
            } else {
                model = null;
            }
        }

        private Location located() {
            Location at = new Location(world, position.getX(), position.getY(), position.getZ());
            if (velocity.lengthSquared() > 1e-9) {
                at.setDirection(velocity);
            }
            return at;
        }

        @Override
        boolean tick(long now) {
            age++;
            if (age > projectile.lifeTicks() || travelled >= projectile.range()) {
                if (projectile.onBlock() == ProjectileDefinition.OnBlock.BURST) {
                    burst(position, null);
                }
                return true;
            }
            if (projectile.path() == ProjectileDefinition.Path.HOMING && target != null && target.isValid()
                    && !target.isDead() && target.getWorld().equals(world)) {
                velocity = Flight.steer(velocity, body(target).subtract(position), projectile.turn());
            }
            Vector next = position.clone().add(velocity);
            if (!probe.loaded(world, next.getX(), next.getZ())) {
                return true;
            }
            WorldProbe.BlockHit block = probe.block(world, position, next);
            Vector end = block == null ? next : block.at();
            if (hitPlayer(end)) {
                return true;
            }
            if (block != null) {
                switch (projectile.onBlock()) {
                    case STOP -> {
                        return true;
                    }
                    case BURST -> {
                        burst(block.at(), null);
                        return true;
                    }
                    case BOUNCE -> {
                        if (bounces-- <= 0) {
                            return true;
                        }
                        travelled += position.distance(block.at());
                        velocity = Flight.reflect(velocity, block.normal());
                        position = block.at().clone().add(block.normal().clone().multiply(0.05));
                        moved();
                        return false;
                    }
                }
            }
            travelled += velocity.length();
            position = next;
            Flight.afterMove(velocity, projectile.path(), projectile.gravity());
            moved();
            return false;
        }

        private void moved() {
            if (model != null) {
                model.moveTo(located());
            }
            if (projectile.trail() != null && age % projectile.trailEvery() == 0) {
                particle(this, projectile.trail(), position.getX(), position.getY(), position.getZ());
            }
        }

        /** Damages the first player along this tick's path; true if there was one. */
        private boolean hitPlayer(Vector end) {
            double reach = position.distance(end) + projectile.radius() + 3;
            Player first = null;
            double firstAt = 2;
            for (Player player : players(world)) {
                Location at = player.getLocation();
                if (Math.abs(at.getX() - position.getX()) > reach || Math.abs(at.getZ() - position.getZ()) > reach
                        || !canHit(mob, player)) {
                    continue;
                }
                BoundingBox b = player.getBoundingBox();
                double t = Flight.sweep(position, end, projectile.radius(), b.getMinX(), b.getMinY(), b.getMinZ(),
                        b.getMaxX(), b.getMaxY(), b.getMaxZ());
                if (t >= 0 && t < firstAt) {
                    first = player;
                    firstAt = t;
                }
            }
            if (first == null) {
                return false;
            }
            Vector at = position.clone().add(end.clone().subtract(position).multiply(firstAt));
            hit(this, first, projectile.damage(), DamageType.MOB_PROJECTILE, at, velocity, projectile.onHit());
            if (projectile.onBlock() == ProjectileDefinition.OnBlock.BURST) {
                burst(at, first);
            }
            return true;
        }

        private void burst(Vector at, Player spared) {
            ProjectileDefinition.Burst burst = projectile.burst();
            for (Player player : players(world)) {
                if (player == spared || !canHit(mob, player)) {
                    continue;
                }
                BoundingBox b = player.getBoundingBox();
                double dy = Math.max(Math.max(b.getMinY() - at.getY(), 0), at.getY() - b.getMaxY());
                double dxz = across(at.getX(), at.getZ(), b);
                if (dxz * dxz + dy * dy <= burst.radius() * burst.radius()) {
                    hit(this, player, burst.damage(), DamageType.MOB_PROJECTILE, at, velocity, burst.onHit());
                }
            }
            spawnEffect(this, burst.effect(), at, velocity);
        }

        @Override
        void close() {
            if (model != null) {
                model.close();
            }
        }

        @Override
        public String kind() {
            return projectile.id();
        }

        @Override
        public Vector position() {
            return position.clone();
        }

        public Vector velocity() {
            return velocity.clone();
        }

        public double travelled() {
            return travelled;
        }
    }

    /** A ring that grows along the ground and hits each player in its band once. */
    public final class Wave extends Shot {
        private final RangedCue.Wave cue;
        private final Vector centre;
        private final Set<UUID> struck = new HashSet<>();
        private double radius;

        Wave(MobInstance mob, Object run, String attack, RangedCue.Wave cue, Location centre) {
            super(mob, run, centre.getWorld(), attack);
            this.cue = cue;
            this.centre = centre.toVector();
        }

        @Override
        boolean tick(long now) {
            age++;
            double before = radius;
            radius = Math.min(cue.reach(), radius + cue.speed());
            double half = cue.width() / 2 + PLAYER_SLACK;
            for (Player player : players(world)) {
                if (struck.contains(player.getUniqueId()) || !canHit(mob, player)) {
                    continue;
                }
                BoundingBox b = player.getBoundingBox();
                double d = Math.hypot(b.getCenterX() - centre.getX(), b.getCenterZ() - centre.getZ());
                // The band it swept this tick, so a fast wave can't skip over someone.
                if (d >= before - half && d <= radius + half && spans(b, centre.getY() - 0.5, centre.getY() + cue.height())) {
                    struck.add(player.getUniqueId());
                    Vector out = new Vector(b.getCenterX() - centre.getX(), 0, b.getCenterZ() - centre.getZ());
                    hit(this, player, cue.damage(), DamageType.MOB_ATTACK, centre, out, cue.onHit());
                }
            }
            if (cue.particle() != null && (age % DRAW_EVERY == 1 || radius >= cue.reach())) {
                ring(this, cue.particle(), centre.clone().add(new Vector(0, 0.1, 0)), radius);
            }
            return radius >= cue.reach();
        }

        @Override
        public String kind() {
            return "wave";
        }

        @Override
        public Vector position() {
            return centre.clone();
        }

        public double radius() {
            return radius;
        }
    }

    /** A warning ring, then a blow where it was. */
    public final class Strike extends Shot {
        private final RangedCue.Strike cue;
        private final Vector centre;

        Strike(MobInstance mob, Object run, String attack, RangedCue.Strike cue, Location centre) {
            super(mob, run, centre.getWorld(), attack);
            this.cue = cue;
            this.centre = centre.toVector();
        }

        @Override
        boolean tick(long now) {
            age++;
            if (age < cue.delayTicks()) {
                if (cue.warn() != null && age % WARN_RING_EVERY == 1) {
                    Vector ground = centre.clone().add(new Vector(0, 0.1, 0));
                    ring(this, cue.warn(), ground, cue.radius());
                    particle(this, cue.warn(), ground.getX(), ground.getY(), ground.getZ());
                }
                return false;
            }
            for (Player player : players(world)) {
                BoundingBox b = player.getBoundingBox();
                if (canHit(mob, player) && across(centre.getX(), centre.getZ(), b) <= cue.radius()
                        && spans(b, centre.getY() - 0.5, centre.getY() + cue.height())) {
                    Vector out = new Vector(b.getCenterX() - centre.getX(), 0, b.getCenterZ() - centre.getZ());
                    hit(this, player, cue.damage(), DamageType.MOB_ATTACK, centre, out, cue.onHit());
                }
            }
            spawnEffect(this, cue.effect(), centre, mob.entity().getLocation().getDirection());
            return true;
        }

        @Override
        boolean endsWithAttack() {
            return true;
        }

        @Override
        public String kind() {
            return "strike";
        }

        @Override
        public Vector position() {
            return centre.clone();
        }
    }

    /** A warning line, then a line that hurts, stopped by the first block. */
    public final class Beam extends Shot {
        private final RangedCue.Beam cue;
        private final LivingEntity target;
        private final Vector origin;
        private Vector direction;
        private Vector end;

        Beam(MobInstance mob, Object run, String attack, RangedCue.Beam cue, Location from, Vector direction,
                LivingEntity target) {
            super(mob, run, from.getWorld(), attack);
            this.cue = cue;
            this.target = target;
            this.origin = from.toVector();
            this.direction = direction.clone().normalize();
            aimed();
        }

        /** Where the beam stops along its direction. Rays never load chunks. */
        private void aimed() {
            Vector far = origin.clone().add(direction.clone().multiply(cue.length()));
            WorldProbe.BlockHit block = probe.block(world, origin, far);
            end = block == null ? far : block.at();
        }

        @Override
        boolean tick(long now) {
            age++;
            if (cue.track() && target != null && target.isValid() && !target.isDead() && target.getWorld().equals(world)) {
                double turn = Math.toRadians(mob.definition().ai().turnSpeed() / 20);
                direction = Flight.steer(direction, body(target).subtract(origin), turn).normalize();
                aimed();
            }
            boolean warning = age <= cue.warnTicks();
            if (age % DRAW_EVERY == 1) {
                ParticleCue look = warning ? cue.warn() : cue.particle();
                if (look != null) {
                    line(this, look, origin, end);
                }
            }
            int firing = age - cue.warnTicks();
            if (!warning && (firing - 1) % cue.everyTicks() == 0) {
                for (Player player : players(world)) {
                    if (!canHit(mob, player)) {
                        continue;
                    }
                    BoundingBox b = player.getBoundingBox();
                    if (Flight.sweep(origin, end, cue.width() / 2, b.getMinX(), b.getMinY(), b.getMinZ(),
                            b.getMaxX(), b.getMaxY(), b.getMaxZ()) >= 0) {
                        hit(this, player, cue.damage(), DamageType.MOB_ATTACK, origin, direction, cue.onHit());
                    }
                }
            }
            return firing >= cue.ticks();
        }

        @Override
        boolean endsWithAttack() {
            return true;
        }

        @Override
        public String kind() {
            return "beam";
        }

        @Override
        public Vector position() {
            return origin.clone();
        }

        public Vector end() {
            return end.clone();
        }
    }
}
