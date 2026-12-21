package dev.infinityengine.mob;

import dev.infinityengine.attack.AttackChooser;
import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.define.Ai;
import dev.infinityengine.define.EffectDefinition;
import dev.infinityengine.define.HitPart;
import dev.infinityengine.define.LoopMode;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.define.Phase;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.mob.MobInstance.State;
import dev.infinityengine.timeline.Sequence;
import dev.infinityengine.timeline.SoundCue;
import dev.infinityengine.timeline.SummonCue;
import dev.infinityengine.timeline.Timeline;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;

/**
 * The state machine of Doc.md 5.2, for every live mob, from the plugin's one tick: IDLE until a player
 * comes close, CHASE, ATTACK and RECOVER, TRANSITION on a phase threshold, and DEAD, which holds the death
 * pose and then removes the mob. {@link Behaviours} has the rest: RETREAT, WANDER, PATROL and RETURN. Main
 * thread only.
 */
public final class MobBrain implements Listener {
    private static final int WHITE = 0xFFFFFF;

    private final MobManager mobs;
    private final AttackRunner attacks;
    private final EffectManager effects;
    private final ModelEngine engine;
    private final LongSupplier clock;
    /** Phase changes in progress, by mob id. */
    private final Map<String, Transition> transitions = new HashMap<>();
    /** Dying mobs: the tick each one is removed, by mob id. */
    private final Map<String, Long> removeAt = new HashMap<>();
    private final Mover mover;
    private final Behaviours behaviours;

    private record Transition(Phase phase, int toPhase, ModelEngine.Handle next, Timeline.Cursor summons) {
    }

    public MobBrain(MobManager mobs, AttackRunner attacks, EffectManager effects, ModelEngine engine, LongSupplier clock) {
        this.mobs = mobs;
        this.attacks = attacks;
        this.effects = effects;
        this.engine = engine;
        this.clock = clock;
        this.mover = new Mover(attacks.probe(), this::walk, MobBrain::stopWalking);
        this.behaviours = new Behaviours(mover);
    }

    /**
     * Mobs removed per tick at most; the rest wait for the next tick. Each removal closes a BetterModel
     * tracker, which sends remove packets to every viewer: 0.2 to 6 ms with 10 players watching, and
     * 12 hounds dying together took 22 to 44 ms in one tick (load test, 2026-12-17).
     */
    static final int REMOVALS_PER_TICK = 2;
    private int removalsLeft;

    public void tick() {
        long now = clock.getAsLong();
        removalsLeft = REMOVALS_PER_TICK;
        mobs.forgetUnloaded();
        transitions.keySet().removeIf(id -> mobs.get(id).isEmpty()); // unloaded or removed mid-change
        removeAt.keySet().removeIf(id -> mobs.get(id).isEmpty());
        for (MobInstance mob : List.copyOf(mobs.live())) {
            if (mob.debug() == MobInstance.Debug.HITBOX && now % 4 == 0) {
                if (mob.definition().hitbox().bones()) {
                    mob.model().hitboxes().values().forEach(box -> DebugDraw.box(mob.entity().getWorld(), box));
                } else {
                    DebugDraw.box(mob.entity().getWorld(), mob.entity().getBoundingBox());
                }
            }
            if (now % 20 == 0) {
                // BetterModel makes a model's hitboxes after attaching it, so unwanted ones come back with every
                // new model: a phase change, a refresh or a restart.
                dropHitboxes(mob);
            }
            sound(mob, now);
            untint(mob, now);
            mover.contain(mob, now);
            switch (mob.state()) {
                case TRANSITION -> changing(mob, now);
                case DEAD -> dead(mob, now);
                case REACT -> reacting(mob, now);
                default -> {
                    if (enrage(mob, now)) {
                        continue;
                    }
                    if (mob.ai() && mob.entity().hasAI()) { // a posed mob has its AI paused
                        think(mob, now);
                    } else if (mob.state() == State.ATTACK && attacks.running(mob) == null) {
                        mob.state(State.IDLE, now); // a forced attack on a mob without AI ended
                    }
                }
            }
        }
        attacks.summoner().tick();
    }

    // ---- what it does this tick, unless it is changing phase, dying or staggered

    void think(MobInstance mob, long now) {
        Ai ai = mob.definition().ai();
        switch (mob.state()) {
            case ATTACK -> {
                if (attacks.running(mob) == null) {
                    mob.state(State.RECOVER, now);
                }
                return;
            }
            case RECOVER -> {
                if (now - mob.stateSince() < recoverTicks(mob)) {
                    return;
                }
                mob.state(State.CHASE, now);
            }
            default -> {
            }
        }
        if (mover.hopping(mob, now)) {
            return;
        }
        if (mob.state() == State.RETURN) {
            behaviours.goHome(mob, now);
            return;
        }
        LivingEntity target = Targeting.choose(mob, now);
        if (mob.state() == State.RETREAT) {
            behaviours.retreat(mob, target, now);
            return;
        }
        if (target == null) {
            behaviours.idle(mob, now);
            return;
        }
        if (mob.state() != State.CHASE) {
            mob.state(State.CHASE, now);
        }
        if (behaviours.flee(mob, now)) {
            return;
        }
        double distance = distance(mob.entity(), target);
        String pick = AttackChooser.choose(mob.definition().rules(), distance, mob.phase(), now, mob.readyAt(),
                ThreadLocalRandom.current()::nextDouble);
        if (pick != null) {
            attack(mob, pick, target, now);
            return;
        }
        behaviours.engage(mob, target, distance, now);
    }

    private void walk(MobInstance mob, long now) {
        if (!mob.walking() || mob.walkingAt() != mob.speed()) {
            String gait = gait(mob);
            mob.model().play(gait, mob.definition().loopMode(gait), mob.speed());
            mob.walking(true);
            startSounds(mob, gait, now);
        }
    }

    /** The animation it moves with. */
    private static String gait(MobInstance mob) {
        return mob.definition().ai().move().animation();
    }

    private static void stopWalking(MobInstance mob) {
        mob.pace(1);
        if (mob.walking()) {
            mob.model().stop(gait(mob));
            mob.walking(false);
            mob.soundIdle();
        }
    }

    // ---- sounds of the animation playing (attacks have their own, in their timelines)

    /**
     * Plays mob.yml {@code sounds:} for what the body plays now. A looping animation plays its sounds
     * again each time round, counted from when it started, so footsteps stay on the stride.
     */
    void sound(MobInstance mob, long now) {
        if (mob.idleSince() < 0) {
            mob.idleSince(now); // the model's idle starts with the model
            if (mob.soundingSince() < 0) {
                mob.soundIdle();
            }
        }
        MobDefinition definition = mob.definition();
        String animation = mob.sounding();
        if (definition.sounds().isEmpty() || animation == null || mob.state() == State.ATTACK
                || !mob.entity().isValid() || !mob.firstSoundOf(now, animation)) {
            return;
        }
        List<SoundCue> cues = definition.sounds(animation);
        if (cues.isEmpty()) {
            return;
        }
        // An enraged walk plays faster, so its sounds go by the animation's own ticks, not the server's.
        double speed = animation.equals(gait(mob)) ? mob.speed() : 1;
        long ticks = now - mob.soundingSince();
        long last = ticks == 0 ? -1 : animationTick(ticks - 1, speed);
        long reached = animationTick(ticks, speed);
        if (reached == last) {
            return; // slower than authored: this server tick reaches no new animation tick
        }
        int length = 0;
        if (definition.loopMode(animation) == LoopMode.LOOP) {
            length = engine.animations(mob.model().model()).map(a -> a.getOrDefault(animation, 0)).orElse(0);
            if (length <= 0) {
                return;
            }
            if (last >= 0 && reached / length != last / length) {
                // BetterModel loops on its own clock, which drifts against ours a little every cycle (seen in
                // game, 2026-12-18). Restarting the loop on our tick keeps the feet and the footsteps together.
                mob.model().play(animation, LoopMode.LOOP, speed);
            }
        }
        for (long tick = last + 1; tick <= reached; tick++) {
            long elapsed = length > 0 ? tick % length : tick;
            for (SoundCue cue : cues) {
                // In a loop the last tick is the first one again: a step at 1.19 s of a 1.2 s walk is tick 0.
                int at = length > 0 ? cue.tick() % length : cue.tick();
                if (at == elapsed) {
                    effects.sounds().play(cue, mob.entity().getLocation(), mob.model(), animation, now,
                            mob.id() + " " + animation, (int) elapsed);
                }
            }
        }
    }

    /** The animation tick {@code ticks} server ticks in, at {@code speed}; the small bias stops 0.3 * 10 landing on 2. */
    static long animationTick(long ticks, double speed) {
        return (long) Math.floor(ticks * speed + 1e-9);
    }

    /** {@code animation} starts now: its sounds at 0 s play at once, the rest on later ticks. */
    private void startSounds(MobInstance mob, String animation, long now) {
        mob.sounding(animation, now);
        sound(mob, now);
    }

    /** An animation started by command: its sounds play from now. */
    public void played(MobInstance mob, String animation) {
        startSounds(mob, animation, clock.getAsLong());
    }

    /** Posed: silent until {@link #released}. */
    public void posed(MobInstance mob) {
        mob.sounding(null, 0);
    }

    public void released(MobInstance mob) {
        mob.soundIdle();
    }

    /** Stops all movement: the plugin's and the pathfinder's. */
    private void halt(MobInstance mob) {
        mover.halt(mob, clock.getAsLong());
    }

    /**
     * Flat distance from the mob's centre to the near side of the target: the same measure its damage
     * shapes use, so an attack only starts when it can reach.
     */
    private static double distance(LivingEntity mob, LivingEntity target) {
        Location la = mob.getLocation();
        Location lb = target.getLocation();
        double centres = Math.hypot(la.getX() - lb.getX(), la.getZ() - lb.getZ());
        return Math.max(0, centres - target.getWidth() / 2);
    }

    /** Starts an attack and its cooldown, which counts from when the attack ends. */
    public void attack(MobInstance mob, String name, LivingEntity target, long now) {
        Sequence attack = mob.definition().attacks().get(name);
        var rules = mob.definition().rules().get(name);
        halt(mob);
        if (rules != null) {
            mob.readyAt().put(name, now + attack.lengthTicks() + Math.round(rules.cooldownTicks() * mob.cooldownFactor()));
        }
        mob.target(target);
        attacks.start(mob, attack, target, -1);
        mob.state(State.ATTACK, now);
    }

    // ---- TRANSITION

    /**
     * Starts the change to {@code toPhase}: the current model plays the phase animation, and the next
     * phase's model plays it too, hidden, until the swap moment.
     */
    public void transition(MobInstance mob, int toPhase) {
        if (!mob.alive() || toPhase <= mob.phase() || toPhase > mob.definition().phases().size() + 1) {
            throw new IllegalStateException("mob " + mob.id() + " is in phase " + mob.phase() + " of "
                    + (mob.definition().phases().size() + 1) + "; it can't change to " + toPhase);
        }
        long now = clock.getAsLong();
        abandon(mob, transitions.remove(mob.id()));
        attacks.cancel(mob, false);
        halt(mob);
        Phase phase = mob.definition().phases().get(toPhase - 2);
        mob.model().play(phase.animation(), LoopMode.ONCE);
        startSounds(mob, phase.animation(), now);
        ModelEngine.Handle next = engine.attachHidden(mob.entity(), phase.model(), mob.definition().sightTrace());
        next.face(mob.yaw());
        next.play(phase.animation(), LoopMode.ONCE);
        if (phase.effect() != null) {
            EffectDefinition effect = mob.definition().effects().get(phase.effect());
            Location feet = mob.entity().getLocation();
            feet.setYaw(mob.yaw());
            feet.setPitch(0);
            try {
                effects.spawn(effect, feet, now, mob, null, -1, mob, mob.model().displays() + next.displays());
            } catch (IllegalStateException full) {
                // A cap is reached; the change itself still happens.
            }
        }
        transitions.put(mob.id(), new Transition(phase, toPhase, next, phase.summons().cursor()));
        mob.state(State.TRANSITION, now);
        if (phase.swapTick() == 0) {
            swap(mob);
        }
    }

    private void changing(MobInstance mob, long now) {
        Transition t = transitions.get(mob.id());
        long elapsed = now - mob.stateSince();
        if (t != null) {
            t.summons().advanceTo((int) elapsed, cue -> attacks.summoner().summon(mob, (SummonCue) cue, skipped -> {
            }));
        }
        if (t != null && elapsed >= t.phase().swapTick() && mob.phase() < t.toPhase()) {
            swap(mob);
        }
        if (t == null || elapsed >= t.phase().animationTicks()) {
            transitions.remove(mob.id());
            mob.soundIdle();
            mob.state(mob.ai() ? State.RECOVER : State.IDLE, now);
        }
    }

    /** The next phase's model, already mid-animation, takes over from the old one. */
    private void swap(MobInstance mob) {
        Transition t = transitions.get(mob.id());
        ModelEngine.Handle old = mob.model();
        t.next().show();
        mob.idleSince(mob.stateSince()); // the next model was attached, and began its idle, when the change started
        mobs.phase(mob, t.toPhase(), t.next());
        old.close();
    }

    /** A phase change that won't finish: drop the hidden model if it never took over. */
    private static void abandon(MobInstance mob, Transition t) {
        if (t != null && t.next() != mob.model()) {
            t.next().close();
        }
    }

    public boolean invulnerable(MobInstance mob) {
        Transition t = transitions.get(mob.id());
        return mob.state() == State.DEAD || mob.state() == State.RETURN
                || (mob.state() == State.TRANSITION && t != null && t.phase().invulnerable());
    }

    // ---- DEAD

    /** Plays the death animation and holds it; the mob is removed once the hold is over. */
    public void die(MobInstance mob) {
        if (mob.state() == State.DEAD) {
            return;
        }
        long now = clock.getAsLong();
        abandon(mob, transitions.remove(mob.id()));
        attacks.cancel(mob, false);
        halt(mob);
        mob.target(null);
        mobs.dying(mob);
        mob.fall(now);
        String death = mob.definition().ai().deathAnimation();
        int length = 0;
        mob.state(State.DEAD, now); // before the sounds, which skip attacking mobs
        startSounds(mob, death, now);
        if (death != null) {
            mob.model().play(death, LoopMode.HOLD);
            length = engine.animations(mob.model().model()).map(a -> a.getOrDefault(death, 0)).orElse(0);
        }
        removeAt.put(mob.id(), now + length + mob.definition().ai().corpseTicks());
        attacks.summoner().ownerDied(mob, this::die);
    }

    private void dead(MobInstance mob, long now) {
        if (now >= removeAt.getOrDefault(mob.id(), now) && removalsLeft > 0) {
            removalsLeft--;
            removeAt.remove(mob.id());
            mobs.remove(mob);
        }
    }

    // ---- reactions to being hit (Doc.md 8.4)

    /** Puts the model's colour back once the hit tint has run its time. */
    static void untint(MobInstance mob, long now) {
        Reacting r = mob.reacting();
        if (r.tintUntil >= 0 && now >= r.tintUntil) {
            mob.model().tint(WHITE);
            r.tintUntil = -1;
        }
    }

    /** A stagger or the enrage animation is over: the mob carries on. */
    void reacting(MobInstance mob, long now) {
        Reacting r = mob.reacting();
        if (now < r.until) {
            return;
        }
        r.until = -1;
        r.reason = null;
        mob.state(mob.ai() && mob.entity().hasAI() ? State.CHASE : State.IDLE, now);
    }

    /** How long the mob stands after an attack: ai.recover, times its enrage factor once enraged. */
    static double recoverTicks(MobInstance mob) {
        return mob.definition().ai().recoverTicks() * mob.cooldownFactor();
    }

    /**
     * Enrages the mob the first tick it is below its enrage health share and not mid-attack, so the
     * animation never cuts a swing short. Checked every tick, not on damage, so a mob that was hurt before
     * a restart, or healed and hurt by command, enrages too. True if it is now playing its enrage animation.
     */
    boolean enrage(MobInstance mob, long now) {
        var enrage = mob.definition().reactions().enrage();
        Reacting r = mob.reacting();
        if (enrage == null || r.enraged || mob.state() == State.ATTACK
                || mob.entity().getHealth() >= enrage.below() * mob.definition().stats().health()) {
            return false;
        }
        r.enraged = true;
        if (mob.walking()) {
            walk(mob, now); // on at the new pace
        }
        if (enrage.effect() != null) {
            Location feet = mob.entity().getLocation();
            feet.setYaw(mob.yaw());
            feet.setPitch(0);
            try {
                effects.spawn(mob.definition().effects().get(enrage.effect()), feet, now, mob, null, -1, mob,
                        mob.model().displays());
            } catch (IllegalStateException full) {
                // A cap is reached; the mob still enrages.
            }
        }
        int length = enrage.animation() == null ? 0
                : engine.animations(mob.model().model()).map(a -> a.getOrDefault(enrage.animation(), 0)).orElse(0);
        if (length <= 0) {
            return false;
        }
        halt(mob);
        mob.model().play(enrage.animation(), LoopMode.ONCE);
        startSounds(mob, enrage.animation(), now);
        react(mob, "enrage", now + length, now);
        return true;
    }

    private static void react(MobInstance mob, String reason, long until, long now) {
        Reacting r = mob.reacting();
        r.until = until;
        r.reason = reason;
        mob.state(State.REACT, now);
    }

    /**
     * Stops the mob's attack at once, with its damage windows and every effect it started, and stands it
     * for the poise's stagger time. Never during a phase change or death, and never in an attack marked
     * {@code staggerable: false}. True if it staggered.
     */
    public boolean stagger(MobInstance mob, long now) {
        var poise = mob.definition().reactions().poise();
        if (poise == null || !mob.alive() || mob.state() == State.TRANSITION || mob.state() == State.REACT) {
            return false;
        }
        var running = attacks.running(mob);
        if (running != null && mob.definition().reactions().steadfast().contains(running.attack().name())) {
            return false;
        }
        attacks.cancel(mob, true);
        halt(mob);
        Reacting r = mob.reacting();
        r.poise.clear();
        r.poiseReadyAt = now + poise.cooldownTicks();
        if (poise.animation() != null) {
            mob.model().play(poise.animation(), LoopMode.ONCE);
            startSounds(mob, poise.animation(), now);
        } else {
            mob.soundIdle(); // or the stopped attack's sound cues would keep playing
        }
        react(mob, "stagger", now + poise.staggerTicks(), now);
        return true;
    }

    /**
     * A hit that landed: tint, flinch, and count it toward the mob's poise. MONITOR, so it sees only hits
     * that got through; a hit that starts a phase change or the death pose is cancelled earlier
     * ({@link #onDamage}), so neither can stagger.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent event) {
        MobInstance mob = mobs.of(event.getEntity()).orElse(null);
        if (mob == null || !mob.alive() || mob.state() == State.TRANSITION) {
            return;
        }
        if (event.getDamageSource().getCausingEntity() instanceof Player player) {
            mob.moving().attacker = player.getUniqueId();
            mob.moving().attackedAt = clock.getAsLong();
        }
        hurt(mob, event.getFinalDamage(), clock.getAsLong());
        String bone = mob.takePartHit(event.getDamageSource().getCausingEntity(), clock.getAsLong());
        if (bone != null) {
            hurtPart(mob, bone, event.getFinalDamage());
        }
    }

    // ---- hits on hitbox bones (Doc.md 8.10)

    /** What a hit on {@code bone} does to the mob: its part's share of the damage, or NaN if it can't be hit. */
    public double partHit(Entity entity, String bone, Entity attacker, double damage) {
        MobInstance mob = mobs.of(entity).orElse(null);
        if (mob == null || !mob.definition().hitbox().bones()) {
            return damage;
        }
        HitPart part = mob.definition().hitbox().parts().get(bone);
        double share = part == null ? 1 : part.multiplier(mob.appearance().broken().contains(bone));
        if (share == 0 || mob.model().hides(bone)) {
            return Double.NaN;
        }
        mob.partHit(bone, attacker, clock.getAsLong());
        return damage * share;
    }

    /** Removes the hitboxes of broken parts, or all of them if the mob is hit on its base entity instead. */
    private static void dropHitboxes(MobInstance mob) {
        Set<String> unwanted = mob.definition().hitbox().bones() ? mob.appearance().lost() : mob.model().hitboxes().keySet();
        if (!unwanted.isEmpty()) {
            mob.model().removeHitboxes(unwanted);
        }
    }

    private void hurtPart(MobInstance mob, String bone, double damage) {
        HitPart part = mob.definition().hitbox().parts().get(bone);
        if (part != null && part.breaks() != null && !mob.appearance().broken().contains(bone)
                && mob.hurtPart(bone, damage) >= part.breaks().health()) {
            breakPart(mob, bone);
        }
    }

    /** Breaks a part: its bones disappear for good, and its effect plays where it was. */
    public void breakPart(MobInstance mob, String bone) {
        HitPart.Break breaks = mob.definition().hitbox().parts().get(bone).breaks();
        Location feet = mob.entity().getLocation();
        Location at = mob.model().bone(bone, null, 0, feet);
        mobs.broken(mob, bone);
        mob.model().removeHitboxes(mob.appearance().lost());
        if (breaks.effect() != null) {
            Location spot = at == null ? feet : at;
            spot.setYaw(mob.yaw());
            spot.setPitch(0);
            try {
                effects.spawn(mob.definition().effects().get(breaks.effect()), spot, clock.getAsLong(), mob, null, -1, mob,
                        mob.model().displays());
            } catch (IllegalStateException full) {
                // A cap is reached; the part still breaks.
            }
        }
    }

    /**
     * A sweep also hits the hitboxes around the one that was struck. Only the struck part counts, or the sweep
     * could land on a weaker part of the same mob.
     */
    private boolean sweepOnTop(MobInstance mob, EntityDamageEvent event) {
        Entity attacker = event.getDamageSource().getCausingEntity();
        if (attacker == null || !mob.definition().hitbox().bones()) {
            return false;
        }
        if (event.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) {
            return mob.struckThisTick(attacker, clock.getAsLong());
        }
        mob.struck(attacker, clock.getAsLong());
        return false;
    }

    void hurt(MobInstance mob, double damage, long now) {
        var reactions = mob.definition().reactions();
        Reacting r = mob.reacting();
        if (reactions.tint() != null) {
            mob.model().tint(reactions.tint().rgb());
            r.tintUntil = now + reactions.tint().ticks();
        }
        var hurt = reactions.hurt();
        if (hurt != null && now >= r.hurtReadyAt && mob.state() != State.REACT) {
            r.hurtReadyAt = now + hurt.cooldownTicks();
            if (hurt.animation() != null) {
                mob.model().playOver(hurt.animation());
            }
        }
        var poise = reactions.poise();
        if (poise != null && damage > 0 && now >= r.poiseReadyAt && mob.state() != State.REACT
                && r.poise.add(now, damage, poise.windowTicks()) >= poise.damage()) {
            stagger(mob, now);
        }
    }

    // ---- damage taken

    /**
     * Keeps vanilla mobs off ours. They see the base entity: trader llamas spit at Vaelen's husk, and an iron
     * golem took 118 health off him in 12 s (2026-12-18). A refused attacker keeps asking, so this must stay
     * cheap.
     */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        LivingEntity target = event.getTarget();
        if (target != null && !(target instanceof Player) && mobs.of(target).isPresent()) {
            event.setCancelled(true);
        }
    }

    /**
     * A hit by any mob, tamed wolves included. {@link #onTarget} can't stop them all: an arrow or a creeper's
     * blast meant for a player can land here too.
     */
    private static boolean byMob(EntityDamageEvent event) {
        return event.getDamageSource().getCausingEntity() instanceof Mob;
    }

    /** In a duel, a hit from any player but the one it is fighting. */
    private static boolean outsider(MobInstance mob, EntityDamageEvent event) {
        if (!mob.definition().ai().duel() || mob.target() == null || !(event instanceof EntityDamageByEntityEvent byEntity)) {
            return false;
        }
        Player attacker = byEntity.getDamager() instanceof Player p ? p
                : byEntity.getDamageSource().getCausingEntity() instanceof Player p ? p : null;
        return attacker != null && attacker != mob.target();
    }

    /** A hit from a player standing further from its home than the mob goes, or outside its arena: it could never hit back. */
    private static boolean outOfReach(MobInstance mob, EntityDamageEvent event) {
        return event.getDamageSource().getCausingEntity() instanceof Player player && !Targeting.inReach(mob, player);
    }

    /** It was let go in the air by its own leap or flight. */
    private boolean ownFall(MobInstance mob, EntityDamageEvent event) {
        return event.getCause() == EntityDamageEvent.DamageCause.FALL && mob.fallGuarded(clock.getAsLong());
    }

    /**
     * Hits on our mobs. None land from other mobs, from players beyond its range, or during death, the walk
     * home or an invulnerable phase change. A hit across a phase threshold stops there and starts the change,
     * and a lethal hit starts the death pose instead.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        MobInstance mob = mobs.of(event.getEntity()).orElse(null);
        if (mob == null) {
            return;
        }
        if (invulnerable(mob) || byMob(event) || outsider(mob, event) || outOfReach(mob, event) || ownFall(mob, event)
                || sweepOnTop(mob, event)) {
            event.setCancelled(true);
            return;
        }
        Mob entity = mob.entity();
        var outcome = HealthRules.hit(entity.getHealth(), event.getFinalDamage(), mob.definition().next(mob.phase()));
        if (mob.state() == State.TRANSITION && outcome.kind() != HealthRules.Kind.HURT) {
            event.setCancelled(true); // a change in progress can't start another, or end in death
            return;
        }
        switch (outcome.kind()) {
            case HURT -> {
                if (mob.target() == null && event instanceof EntityDamageByEntityEvent byEntity
                        && byEntity.getDamager() instanceof Player player) {
                    mob.target(player); // hit from outside aggro range: go after whoever did it
                }
            }
            case PHASE -> {
                event.setCancelled(true);
                entity.setHealth(outcome.health());
                entity.playHurtAnimation(0);
                transition(mob, mob.phase() + 1);
            }
            case DIE -> {
                event.setCancelled(true);
                entity.playHurtAnimation(0);
                die(mob);
            }
        }
    }
}
