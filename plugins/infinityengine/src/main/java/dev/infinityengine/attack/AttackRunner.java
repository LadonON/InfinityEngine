package dev.infinityengine.attack;

import dev.infinityengine.define.Anchor;
import dev.infinityengine.define.EffectDefinition;
import dev.infinityengine.define.ProjectileDefinition;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.ParticlePlayer;
import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.mob.DebugDraw;
import dev.infinityengine.mob.Facing;
import dev.infinityengine.mob.Ground;
import dev.infinityengine.mob.Shift;
import dev.infinityengine.timeline.BlinkCue;
import dev.infinityengine.timeline.Cue;
import dev.infinityengine.timeline.EffectCue;
import dev.infinityengine.timeline.SoundCue;
import dev.infinityengine.timeline.SummonCue;
import dev.infinityengine.timeline.DamageWindow;
import dev.infinityengine.timeline.HitEffect;
import dev.infinityengine.timeline.HitShape;
import dev.infinityengine.timeline.LookCue;
import dev.infinityengine.timeline.Offset;
import dev.infinityengine.timeline.ParticleCue;
import dev.infinityengine.timeline.RangedCue;
import dev.infinityengine.timeline.Playback;
import dev.infinityengine.timeline.Sequence;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.bukkit.Location;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Plays attacks on live mobs: the animation, its effect cues, its damage windows, and the movement the
 * animation leaves to the plugin (Doc.md 3, rows 16 to 22). Everything runs from the plugin's tick on
 * the main thread.
 */
public final class AttackRunner {
    /** The mob stops turning this long before its first blow, so a last-moment dodge works. */
    private static final int WIND_UP = 6;

    private final EffectManager effects;
    private final LongSupplier clock;
    private final CombatLog log = new CombatLog();
    private final HitWatch hits = new HitWatch();
    private final Ranged ranged;
    private final WorldProbe probe;
    private final Summoner summoner;
    /** By mob id, not instance: a refresh re-creates the instance for the same mob. */
    private final Map<String, Run> runs = new HashMap<>();

    public AttackRunner(EffectManager effects, LongSupplier clock) {
        this(effects, clock, WorldProbe.BUKKIT, 0, 0);
    }

    /** The last two cap the projectiles, waves, strikes and beams out at once; 0 for no cap. */
    public AttackRunner(EffectManager effects, LongSupplier clock, WorldProbe probe, int rangedPerMob, int rangedPerWorld) {
        this(effects, clock, probe, rangedPerMob, rangedPerWorld, Summoner.NONE);
    }

    public AttackRunner(EffectManager effects, LongSupplier clock, WorldProbe probe, int rangedPerMob, int rangedPerWorld,
            Summoner summoner) {
        this.summoner = summoner;
        this.effects = effects;
        this.clock = clock;
        this.probe = probe;
        this.ranged = new Ranged(this, effects, clock, probe, rangedPerMob, rangedPerWorld);
    }

    /** How this runner, and the mobs' own movement, see the world. */
    public WorldProbe probe() {
        return probe;
    }

    public Summoner summoner() {
        return summoner;
    }

    /** Projectiles, waves, strikes and beams in flight. Register it: it drops them when their world unloads. */
    public Ranged ranged() {
        return ranged;
    }

    /** A living player in survival or adventure; in a duel, only the mob's target. */
    static boolean canHit(Player player, boolean duel, LivingEntity duelTarget) {
        return (!duel || player == duelTarget) && !player.isDead()
                && (player.getGameMode() == GameMode.SURVIVAL || player.getGameMode() == GameMode.ADVENTURE);
    }

    /** Register this listener: it tells strikes whether their damage landed. */
    public HitWatch hits() {
        return hits;
    }

    /**
     * Starts {@code attack} on {@code mob}, ending whatever it was doing.
     *
     * @param target who the attack is aimed at; may be null
     * @param freezeAt freeze the animation, its effects and its motion at this tick (for {@code /ie pose}),
     *        or -1 to play normally
     */
    public Run start(MobInstance mob, Sequence attack, LivingEntity target, int freezeAt) {
        cancel(mob, true);
        Run run = new Run(mob, attack, target, freezeAt);
        runs.put(mob.id(), run);
        if (freezeAt >= 0) {
            mob.model().pose(attack.animation(), freezeAt);
        } else {
            mob.model().play(attack.animation(), mob.definition().loopMode(attack.animation()));
        }
        run.playback.start(run);
        return run;
    }

    public void tick() {
        // Over a copy: a blow can cancel attacks from inside playback.tick, when a
        // plugin that listens to the damage hits the mob back and staggers it.
        for (Run run : List.copyOf(runs.values())) {
            if (runs.get(run.mob.id()) != run) {
                continue;
            }
            if (!run.mob.entity().isValid()) {
                effects.end(run, true);
                runs.remove(run.mob.id(), run);
                continue;
            }
            if (run.frozen()) {
                continue;
            }
            run.aim();
            run.playback.tick(run);
            if (run.playback.done() && runs.remove(run.mob.id(), run)) {
                run.mob.appearance().revert();
            }
        }
        ranged.tick();
    }

    /**
     * Stops {@code mob}'s attack. Its follow effects always end with it (Doc.md 3, row 20); a posed
     * attack's world effects end too, since they are frozen and would never expire.
     */
    public boolean cancel(MobInstance mob, boolean all) {
        Run run = runs.remove(mob.id());
        if (run == null) {
            return false;
        }
        effects.end(run, !all && run.freezeAt < 0);
        ranged.cancel(run);
        run.letGo();
        if (mob.entity().isValid()) {
            mob.appearance().revert();
        }
        if (run.freezeAt < 0 && mob.entity().isValid()) {
            mob.model().stop(run.attack().animation());
        }
        return true;
    }

    public CombatLog log() {
        return log;
    }

    public Run running(MobInstance mob) {
        return runs.get(mob.id());
    }

    public int count() {
        return runs.size();
    }

    public void cancelAll() {
        for (Run run : List.copyOf(runs.values())) {
            cancel(run.mob, true);
        }
        ranged.removeAll();
    }

    /**
     * Damages {@code player} as {@code mob}, from {@code from} if given (where knockback and a shield's angle
     * are measured from), and logs it. Returns whether the damage landed.
     */
    boolean hurt(MobInstance mob, Player player, double amount, DamageType type, Location from, String attack, int window) {
        LivingEntity self = mob.entity();
        DamageSource.Builder source = DamageSource.builder(type).withCausingEntity(self).withDirectEntity(self);
        if (from != null) {
            source.withDamageLocation(from);
        }
        DamageSource built = source.build();
        double before = player.getHealth();
        boolean landed = hits.landed(player, () -> player.damage(amount, built));
        log.add(new CombatLog.Hit(clock.getAsLong(), mob.id(), attack, window, player.getName(), amount, before,
                Math.max(0, player.getHealth())));
        return landed;
    }

    /** A ranged hit: logged with no window. */
    boolean hurt(MobInstance mob, Player player, double amount, DamageType type, Location from, String attack) {
        return hurt(mob, player, amount, type, from, attack, -1);
    }

    /**
     * Applies {@code list} to {@code player}, after the damage so a push adds to vanilla's own knockback
     * instead of replacing it. Pushes go away from {@code from}; {@code facing} is the way the blow travels.
     */
    void onHit(MobInstance mob, List<HitEffect> list, Player player, Location from, Vector facing, Object owner,
            String label, Consumer<String> skipped) {
        Location body = player.getLocation().add(0, player.getHeight() * 0.5, 0);
        long now = clock.getAsLong();
        for (HitEffect effect : list) {
            switch (effect) {
                case HitEffect.Push push -> push(push, player, from, facing);
                case HitEffect.Potion potion -> {
                    PotionEffectType type = Registry.MOB_EFFECT.get(NamespacedKey.fromString(potion.key()));
                    // The short constructor makes it ambient (faint, beacon-style particles); a boss's curse should show.
                    player.addPotionEffect(new PotionEffect(type, potion.ticks(), potion.amplifier(), false, true, true));
                }
                case HitEffect.Fire fire -> player.setFireTicks(Math.max(player.getFireTicks(), fire.ticks()));
                case HitEffect.Sound sound -> effects.sounds().play(sound.cue(), body, null, null, now, label, 0);
                case HitEffect.Particles particles -> effects.particles().start(particles.cue(), owner,
                        new ParticlePlayer.Source(mob.id(), () -> body, null, null, () -> 0), now);
                case HitEffect.Model model -> {
                    try {
                        effects.spawn(mob.definition().effects().get(model.effect()), targetSpot(player, from, facing),
                                now, owner, null, -1, mob, mob.model().displays());
                    } catch (IllegalStateException full) {
                        skipped.accept(model.effect() + ": " + full.getMessage());
                    }
                }
            }
        }
    }

    private static void push(HitEffect.Push push, Player player, Location from, Vector facing) {
        Location at = player.getLocation();
        double awayX = from.getX() - at.getX(), awayZ = from.getZ() - at.getZ();
        if (awayX * awayX + awayZ * awayZ < 1e-6) {
            // Standing on the spot it came from: no "away", so push along its facing instead.
            awayX = -facing.getX();
            awayZ = -facing.getZ();
        }
        // knockback(strength, x, z) pushes away from (x, z): it is the direction the blow came from.
        switch (push.direction()) {
            case AWAY -> player.knockback(push.strength(), awayX, awayZ);
            case TOWARD -> player.knockback(push.strength(), -awayX, -awayZ);
            case FACING -> player.knockback(push.strength(), -facing.getX(), -facing.getZ());
            // knockback lifts at most 0.4 on the ground, so set the climb directly.
            case UP -> {
                Vector v = player.getVelocity();
                player.setVelocity(v.setY(Math.max(v.getY(), push.strength())));
            }
        }
    }

    /** Chest height on {@code victim}, facing the way the blow travels from {@code from}. */
    private static Location targetSpot(LivingEntity victim, Location from, Vector facing) {
        Location at = victim.getLocation().add(0, victim.getHeight() * 0.6, 0);
        Vector blow = at.toVector().subtract(from.toVector());
        at.setDirection(blow.setY(0).lengthSquared() < 1e-6 ? facing : blow);
        at.setPitch(0);
        return at;
    }

    /** One attack in progress. */
    public final class Run implements Playback.Actions {
        private final MobInstance mob;
        private final Playback playback;
        private final LivingEntity target;
        private final int freezeAt;
        private boolean locked;
        private double travelled;
        /** The height a leap or dive is measured from; NaN until it starts. */
        private double takeoff = Double.NaN;
        private final List<String> skipped = new ArrayList<>();
        private final int aimUntil;
        private final HitShape blow;
        /** Who each damage window has already hit, by window index. */
        private final Map<Integer, Set<UUID>> struck = new HashMap<>();
        private final OnHitLedger onHit = new OnHitLedger();

        private Run(MobInstance mob, Sequence attack, LivingEntity target, int freezeAt) {
            this.mob = mob;
            this.playback = new Playback(attack);
            this.target = target;
            this.freezeAt = freezeAt;
            this.aimUntil = attack.aimUntilTick(WIND_UP);
            this.blow = attack.firstBlow(); // aim() runs every tick of the wind-up: look it up once
        }

        public Sequence attack() {
            return playback.sequence();
        }

        public int tick() {
            return playback.tick();
        }

        public double travelled() {
            return travelled;
        }

        public boolean blocked() {
            return playback.blocked();
        }

        /** Cues that could not start, with the reason. */
        public List<String> skipped() {
            return List.copyOf(skipped);
        }

        boolean frozen() {
            return freezeAt >= 0 && playback.tick() >= freezeAt;
        }

        /** The mob's feet, facing the way the attack faces. */
        private Location feet() {
            Location at = mob.entity().getLocation();
            at.setYaw(mob.yaw());
            at.setPitch(0);
            return at;
        }

        private Location place(Offset offset) {
            double[] d = offset.rotate(mob.yaw());
            return feet().add(d[0], d[1], d[2]);
        }

        /**
         * While winding up, keep turning towards the target at the mob's turn speed, so that the first
         * blow (not the body) lines up with it. This is the only turning an attack does: after it the blow
         * goes where the model faces, so a dodge works.
         */
        void aim() {
            if (freezeAt >= 0 || locked || playback.tick() >= aimUntil || target == null || !target.isValid()
                    || !target.getWorld().equals(mob.entity().getWorld())) {
                return;
            }
            Location from = mob.entity().getLocation();
            Location to = target.getLocation();
            double dx = to.getX() - from.getX();
            double dz = to.getZ() - from.getZ();
            if (dx * dx + dz * dz > 1e-6) {
                double correction = blow == null ? 0 : blow.aimCorrection(Math.sqrt(dx * dx + dz * dz));
                mob.turn((float) (Facing.yaw(dx, dz) + correction), mob.definition().ai().turnSpeed() / 20);
            }
        }

        @Override
        public void strike(int index, DamageWindow window) {
            if (!mob.alive() || freezeAt >= 0) {
                return;
            }
            LivingEntity self = mob.entity();
            Location at = self.getLocation();
            double half = mob.definition().hitbox().width() / 2;
            HitShape shape = window.shape();
            if (mob.debug() == MobInstance.Debug.DAMAGE) {
                DebugDraw.shape(at.getWorld(), shape, at.getX(), at.getY(), at.getZ(), mob.yaw(), half);
            }
            double reach = shape.reach(half);
            Set<UUID> hit = struck.computeIfAbsent(index, i -> new HashSet<>());
            for (Player player : at.getWorld().getNearbyPlayers(at, reach, shape.height() + Math.abs(shape.offset().up()) + 2)) {
                if (!canHit(player, mob.definition().ai().duel(), mob.target())
                        || (window.oncePerTarget() && hit.contains(player.getUniqueId()))) {
                    continue;
                }
                BoundingBox b = player.getBoundingBox();
                var box = new HitShape.Box(b.getMinX(), b.getMinY(), b.getMinZ(), b.getMaxX(), b.getMaxY(), b.getMaxZ());
                if (!shape.hits(at.getX(), at.getY(), at.getZ(), mob.yaw(), half, box)) {
                    continue;
                }
                hit.add(player.getUniqueId());
                boolean landed = hurt(mob, player, window.damage(), DamageType.MOB_ATTACK, null, attack().name(), index);
                if (!window.onHit().isEmpty() && onHit.due(index, player.getUniqueId(), landed, mob.alive())) {
                    AttackRunner.this.onHit(mob, window.onHit(), player, self.getLocation(), feet().getDirection(), this,
                            mob.id() + " " + attack().name() + " on-hit", skipped::add);
                }
            }
        }

        @Override
        public void cue(Cue cue) {
            switch (cue) {
                case EffectCue effect -> effect(effect);
                case SoundCue sound -> sound(sound);
                case ParticleCue particles -> particles(particles);
                case RangedCue ranged -> ranged(ranged);
                case BlinkCue blink -> blink(blink);
                case LookCue look -> mob.appearance().change(look);
                case SummonCue summon -> {
                    if (freezeAt < 0 && mob.alive()) {
                        summoner.summon(mob, summon, skipped::add);
                    }
                }
            }
        }

        /** Vanishes here and appears there, turned to the target. It stays put if nowhere near there fits. */
        private void blink(BlinkCue cue) {
            if (freezeAt >= 0 || !mob.alive()) {
                return;
            }
            Location to = Blink.find(probe, mob, hasTarget() ? target : null, cue, ThreadLocalRandom.current()::nextDouble);
            if (to == null) {
                skipped.add("blink " + cue.to().name().toLowerCase(Locale.ROOT) + ": nowhere to land");
                return;
            }
            blinkEffect(cue.fromEffect());
            mob.entity().teleport(to);
            mob.face(to.getYaw());
            if (!Double.isNaN(takeoff)) {
                takeoff = to.getY();
            }
            blinkEffect(cue.toEffect());
        }

        private void blinkEffect(String name) {
            if (name != null) {
                spawn(mob.definition().effects().get(name), name, feet(), Offset.ZERO);
            }
        }

        /** Sends out a projectile, wave, strike or beam. Nothing leaves a posed or dead mob. */
        private void ranged(RangedCue cue) {
            if (freezeAt >= 0 || !mob.alive()) {
                return;
            }
            String name = attack().name();
            switch (cue) {
                case RangedCue.Projectile p -> {
                    ProjectileDefinition projectile = mob.definition().projectiles().get(p.projectile());
                    Location from = origin(p.bone(), p.offset());
                    double yaw = mob.yaw(), pitch = 0;
                    if (p.aim() == RangedCue.Aim.TARGET && hasTarget()) {
                        Vector to = targetBody().subtract(from.toVector());
                        double across = Math.hypot(to.getX(), to.getZ());
                        if (across > 1e-6) {
                            yaw = Facing.yaw(to.getX(), to.getZ());
                        }
                        pitch = projectile.path() == ProjectileDefinition.Path.ARC
                                ? Flight.launchPitch(across, to.getY(), projectile.speed(), projectile.gravity(), projectile.lifeTicks())
                                : Math.atan2(to.getY(), across);
                    }
                    for (int i = 0; i < p.count(); i++) {
                        double fan = p.count() == 1 ? 0 : -p.spread() / 2 + p.spread() * i / (p.count() - 1);
                        ranged.fire(mob, this, name, projectile, from, Flight.direction(yaw + fan, pitch),
                                hasTarget() ? target : null, skipped);
                    }
                }
                case RangedCue.Wave w -> ranged.wave(mob, this, name, w, place(w.offset()), skipped);
                case RangedCue.Strike s -> ranged.strike(mob, this, name, s,
                        hasTarget() ? target.getLocation() : place(s.offset()), skipped);
                case RangedCue.Beam b -> {
                    Location from = origin(b.bone(), b.offset());
                    Vector direction = hasTarget() ? targetBody().subtract(from.toVector()) : feet().getDirection();
                    if (direction.lengthSquared() < 1e-9) {
                        direction = feet().getDirection();
                    }
                    ranged.beam(mob, this, name, b, from, direction, hasTarget() ? target : null, skipped);
                }
            }
        }

        private boolean hasTarget() {
            return target != null && target.isValid() && !target.isDead()
                    && target.getWorld().equals(mob.entity().getWorld());
        }

        private Vector targetBody() {
            return target.getLocation().toVector().add(new Vector(0, target.getHeight() * 0.5, 0));
        }

        /** At {@code bone} of the model as it is now, or {@code offset} from the feet. */
        private Location origin(String bone, Offset offset) {
            if (bone != null) {
                Location at = mob.model().bone(bone, attack().animation(), playback.tick(), feet());
                if (at != null) {
                    return at;
                }
            }
            return place(offset);
        }

        /** Particles at the mob or a bone, a trail kept going by EffectManager. None while posed, like its sounds. */
        private void particles(ParticleCue cue) {
            if (freezeAt >= 0 || !mob.alive()) {
                return;
            }
            var source = new ParticlePlayer.Source(mob.id(), () -> mob.alive() && mob.entity().isValid() ? feet() : null,
                    mob.model(), attack().animation(), playback::tick);
            effects.particles().start(cue, this, source, clock.getAsLong());
        }

        /** Sounds at the mob, or at a bone of its model. Silent while posed, like its damage. */
        private void sound(SoundCue cue) {
            if (freezeAt >= 0 || !mob.alive()) {
                return;
            }
            effects.sounds().play(cue, feet(), mob.model(), attack().animation(), clock.getAsLong(),
                    mob.id() + " " + attack().name(), playback.tick());
        }

        private void effect(EffectCue cue) {
            EffectDefinition effect = mob.definition().effects().get(cue.effect());
            Location at;
            if (effect.anchor() == Anchor.TARGET) {
                if (target == null || !target.isValid()) {
                    skipped.add(cue.effect() + ": anchored to a target, and this attack has none");
                    return;
                }
                at = targetSpot(target);
            } else {
                at = place(cue.offset());
            }
            spawn(effect, cue.effect(), at, cue.offset());
        }

        /** Chest height on {@code victim}, facing the way the blow travels. */
        private Location targetSpot(LivingEntity victim) {
            return AttackRunner.targetSpot(victim, mob.entity().getLocation(), feet().getDirection());
        }

        private void spawn(EffectDefinition effect, String name, Location at, Offset offset) {
            int freezeAfter = freezeAt < 0 ? -1 : Math.max(0, freezeAt - playback.tick());
            try {
                effects.spawn(effect, at, clock.getAsLong(), this, () -> mob.entity().isValid() ? place(offset) : null,
                        freezeAfter, mob, mob.model().displays());
            } catch (IllegalStateException full) {
                skipped.add(name + ": " + full.getMessage());
            }
        }

        @Override
        public double move(double blocks) {
            double done;
            if (playback.rising() || mob.airborne() || mob.definition().ai().move().flies()) {
                Shift shift = new Shift(probe, mob);
                done = shift.across(mob.yaw(), blocks);
                shift.commit();
            } else {
                done = Ground.step(probe, mob, mob.yaw(), blocks);
            }
            travelled += done;
            return done;
        }

        @Override
        public void lift(double height, boolean last) {
            double y = mob.entity().getLocation().getY();
            if (Double.isNaN(takeoff)) {
                takeoff = y;
                mob.airborne(true, clock.getAsLong());
            }
            Shift shift = new Shift(probe, mob);
            shift.up(takeoff + height - y);
            shift.commit();
            if (last) {
                letGo();
            }
        }

        /** The leap is over, or was cut short: the mob falls from where it is. */
        private void letGo() {
            if (!Double.isNaN(takeoff)) {
                takeoff = Double.NaN;
                mob.airborne(false, clock.getAsLong());
            }
        }

        @Override
        public void lockFacing() {
            locked = true;
        }

        @Override
        public void endFollowEffects() {
            effects.end(this, true);
        }
    }
}
