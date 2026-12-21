package dev.infinityengine.mob;

import dev.infinityengine.define.Box;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.engine.ModelEngine;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;

/**
 * One live mob: its definition, its hidden base entity, the model on it, and where its AI is.
 * Main thread only.
 */
public final class MobInstance {

    /** Doc.md 5.2. SPAWN goes straight to IDLE: Vaelen has no spawn animation. */
    public enum State {
        IDLE, CHASE, ATTACK, RECOVER, TRANSITION, DEAD,
        /** What it does with no target, or instead of fighting (Doc.md 8.6). */
        WANDER, PATROL, RETURN, RETREAT,
        /** Staggered, or playing its enrage animation: it stands and doesn't attack (Doc.md 8.4). */
        REACT
    }

    /** What /ie debug draws around this mob. */
    public enum Debug {
        OFF, HITBOX, DAMAGE
    }

    private final String id;
    private final MobDefinition definition;
    private final Mob entity;
    private final boolean ai;
    private ModelEngine.Handle model;
    private int phase;
    private State state = State.IDLE;
    private long stateSince;
    private LivingEntity target;
    private final Map<String, Long> readyAt = new HashMap<>();
    private Debug debug = Debug.OFF;
    /** Where the model, the hit shapes and the effects face. The plugin alone turns it. */
    private float yaw;
    private boolean walking;
    /** The animation whose mob.yml sounds play, and the tick it started; null is silent (posed). */
    private String sounding = IDLE;
    private long soundingSince = -1;
    /** Tick the current model's idle loop began, or -1 until the brain first sees the mob. */
    private long idleSince = -1;
    /** The last tick and animation sounds were played for, so a change mid-tick can't play a cue twice. */
    private long soundedAt = -1;
    private String soundedFor;
    private final Reacting reacting = new Reacting();
    private final Moving moving = new Moving();
    /** Where it belongs: where it was spawned, or last put by command. */
    private Location home;
    /** The box it can't leave, or null (Doc.md 8.8). */
    private Box arena;
    /** The id of the spawns/*.yml that brought it in, or null. */
    private String spawn;
    /** How fast it moves now, as a share of its walk speed; behaviours set it. */
    private double pace = 1;
    /** The speed its walk animation was started at. */
    private double walkingAt;
    private boolean airborne;
    /** Falls until this tick do no damage: it was let go in the air by its own leap or flight. */
    private long fallGuard = -1;

    private final Appearance appearance;
    /** Damage each breakable part has taken. */
    private final Map<String, Double> partDamage = new HashMap<>();
    /** The last hit on a hitbox bone, until the damage it does is dealt with. */
    private PartHit partHit;
    /** Who last hit it other than by a sweep, and when. */
    private UUID struckBy;
    private long struckAt = -1;

    /** @param attacker null if nobody caused it */
    private record PartHit(String bone, UUID attacker, long tick) {
    }

    static final String IDLE = "idle";

    MobInstance(String id, MobDefinition definition, Mob entity, ModelEngine.Handle model, int phase, boolean ai) {
        this.id = id;
        this.definition = definition;
        this.entity = entity;
        this.model = model;
        this.phase = phase;
        this.ai = ai;
        this.home = entity.getLocation();
        this.appearance = new Appearance(this);
        face(entity.getLocation().getYaw());
    }

    public String id() {
        return id;
    }

    public MobDefinition definition() {
        return definition;
    }

    public Mob entity() {
        return entity;
    }

    public ModelEngine.Handle model() {
        return model;
    }

    void model(ModelEngine.Handle model) {
        this.model = model;
        model.face(yaw);
        appearance.dress(model);
    }

    /** What it holds and shows, and its broken parts. */
    public Appearance appearance() {
        return appearance;
    }

    void partHit(String bone, Entity attacker, long now) {
        partHit = new PartHit(bone, attacker == null ? null : attacker.getUniqueId(), now);
    }

    /** The bone a hit by {@code attacker} this tick landed on, once; null if it landed on none. */
    String takePartHit(Entity attacker, long now) {
        PartHit hit = partHit;
        partHit = null;
        return hit != null && hit.tick() == now
                && Objects.equals(hit.attacker(), attacker == null ? null : attacker.getUniqueId()) ? hit.bone() : null;
    }

    /** Adds to the damage {@code part} has taken; returns the total. */
    double hurtPart(String part, double damage) {
        return partDamage.merge(part, damage, Double::sum);
    }

    void struck(Entity attacker, long now) {
        struckBy = attacker.getUniqueId();
        struckAt = now;
    }

    boolean struckThisTick(Entity attacker, long now) {
        return struckAt == now && attacker.getUniqueId().equals(struckBy);
    }

    public float yaw() {
        return yaw;
    }

    /** Faces {@code yaw} at once: the model, and the base entity so vanilla and the effects agree. */
    public void face(float yaw) {
        this.yaw = yaw;
        model.face(yaw);
        entity.setRotation(yaw, 0);
        entity.setBodyYaw(yaw);
    }

    /** Turns towards {@code want} by at most {@code maxDegrees}; returns how far is still left to turn. */
    public double turn(float want, double maxDegrees) {
        float next = Facing.toward(yaw, want, maxDegrees);
        if (next != yaw) {
            face(next);
        }
        return Math.abs(Facing.difference(yaw, want));
    }

    /**
     * Turns the model only, towards where the base entity faces, by at most {@code maxDegrees}. For when
     * Paper's pathfinder steers: it moves the entity along its own yaw, so that must not be overwritten.
     */
    void followEntity(double maxDegrees) {
        yaw = Facing.toward(yaw, entity.getLocation().getYaw(), maxDegrees);
        model.face(yaw);
    }

    /** Whether the walk animation was started by the plugin and is still playing. */
    boolean walking() {
        return walking;
    }

    void walking(boolean walking) {
        this.walking = walking;
        this.walkingAt = speed();
    }

    double walkingAt() {
        return walkingAt;
    }

    Moving moving() {
        return moving;
    }

    public Location home() {
        return home.clone();
    }

    void home(Location home) {
        this.home = home.clone();
    }

    public Box arena() {
        return arena;
    }

    void arena(Box arena) {
        this.arena = arena;
    }

    public String spawn() {
        return spawn;
    }

    void spawn(String spawn) {
        this.spawn = spawn;
    }

    void pace(double pace) {
        this.pace = pace;
    }

    /** Flat distance from home. */
    public double fromHome(double x, double z) {
        return Math.hypot(x - home.getX(), z - home.getZ());
    }

    /**
     * Whether it may go from one spot to the other: inside {@code ai.return-home.range} and its arena, or, if
     * something pushed it out, back towards them.
     */
    public boolean allows(double fromX, double fromY, double fromZ, double x, double y, double z) {
        if (!arenaAllows(fromX, fromY, fromZ, x, y, z)) {
            return false;
        }
        var tie = definition.ai().returnHome();
        if (tie == null) {
            return true;
        }
        double to = fromHome(x, z);
        return to <= tie.range() || to < fromHome(fromX, fromZ);
    }

    /** The arena's part of {@link #allows}, for moves straight up or down: the range has no height. */
    boolean arenaAllows(double fromX, double fromY, double fromZ, double x, double y, double z) {
        double out = outside(x, y, z);
        return out == 0 || out < outside(fromX, fromY, fromZ);
    }

    /** How far its body would stick out of its arena standing at (x, y, z); 0 if not at all, or it has none. */
    double outside(double x, double y, double z) {
        return arena == null ? 0 : arena.excess(x, y, z, definition.hitbox().width() / 2, definition.hitbox().height());
    }

    /** How far up its body the surface is when it swims. */
    double waterline() {
        return definition.hitbox().height() * 0.4;
    }

    public boolean airborne() {
        return airborne;
    }

    /**
     * The plugin holds the mob up ({@code on}) or lets it go. A flying mob never has gravity; any other falls
     * from where it is let go, unhurt.
     */
    public void airborne(boolean on, long now) {
        if (airborne != on) {
            airborne = on;
            if (!on) {
                entity.setFallDistance(0);
                fallGuard = now + 100;
            }
        }
        boolean gravity = !on && !definition.ai().move().flies();
        if (entity.hasGravity() != gravity) {
            entity.setGravity(gravity);
        }
    }

    /** Drops it for good, flying or not: it is dying. */
    void fall(long now) {
        airborne = false;
        fallGuard = now + 100;
        entity.setGravity(true);
    }

    boolean fallGuarded(long now) {
        return now <= fallGuard;
    }

    /** The animation whose sounds play now (see mob.yml {@code sounds:}), or null for none. */
    public String sounding() {
        return sounding;
    }

    public long soundingSince() {
        return soundingSince;
    }

    void sounding(String animation, long since) {
        this.sounding = animation;
        this.soundingSince = since;
    }

    /** True the first time it is asked for this tick and animation. */
    boolean firstSoundOf(long tick, String animation) {
        if (tick == soundedAt && Objects.equals(animation, soundedFor)) {
            return false;
        }
        soundedAt = tick;
        soundedFor = animation;
        return true;
    }

    long idleSince() {
        return idleSince;
    }

    void idleSince(long tick) {
        this.idleSince = tick;
    }

    /** Back to the idle loop's sounds, in step with the model's idle. */
    void soundIdle() {
        sounding(IDLE, idleSince);
    }

    /** 1 for the first phase. */
    public int phase() {
        return phase;
    }

    void phase(int phase) {
        this.phase = phase;
    }

    /** False for mobs spawned with --no-ai: they only do what commands tell them. */
    public boolean ai() {
        return ai;
    }

    public Reacting reacting() {
        return reacting;
    }

    /** How much faster than authored the mob walks: its enrage speed once enraged, times its pace. */
    public double speed() {
        var enrage = definition.reactions().enrage();
        return reacting.enraged && enrage != null ? enrage.speed() * pace : pace;
    }

    /** What its cooldowns and recovery are multiplied by: its enrage factor once enraged, else 1. */
    public double cooldownFactor() {
        var enrage = definition.reactions().enrage();
        return reacting.enraged && enrage != null ? enrage.cooldowns() : 1;
    }

    public State state() {
        return state;
    }

    /** Server tick the current state began. */
    public long stateSince() {
        return stateSince;
    }

    void state(State state, long now) {
        this.state = state;
        this.stateSince = now;
    }

    public LivingEntity target() {
        return target;
    }

    void target(LivingEntity target) {
        this.target = target;
    }

    /** Server tick each attack's cooldown ends. */
    Map<String, Long> readyAt() {
        return readyAt;
    }

    public Debug debug() {
        return debug;
    }

    public void debug(Debug debug) {
        this.debug = debug;
    }

    public boolean alive() {
        return state != State.DEAD && entity.isValid();
    }
}
