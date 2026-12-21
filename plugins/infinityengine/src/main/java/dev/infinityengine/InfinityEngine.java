package dev.infinityengine;

import dev.infinityengine.attack.AttackRunner;
import dev.infinityengine.attack.WorldProbe;
import dev.infinityengine.bundle.Bundle;
import dev.infinityengine.bundle.PackHost;
import dev.infinityengine.command.IeCommand;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.engine.BetterModelEngine;
import dev.infinityengine.engine.BonePaths;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.fx.EffectManager;
import dev.infinityengine.fx.ParticlePlayer;
import dev.infinityengine.fx.ParticleSender;
import dev.infinityengine.fx.SoundPlayer;
import dev.infinityengine.fx.SoundSender;
import dev.infinityengine.mob.MobBrain;
import dev.infinityengine.mob.MobManager;
import dev.infinityengine.mob.Summons;
import dev.infinityengine.place.PlacementStore;
import dev.infinityengine.place.Prop;
import dev.infinityengine.place.PropManager;
import dev.infinityengine.spawn.SpawnStore;
import dev.infinityengine.spawn.Spawns;
import dev.infinityengine.ui.ArenaMenu;
import dev.infinityengine.ui.MobHud;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import kr.toxicity.model.api.BetterModel;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

public class InfinityEngine extends JavaPlugin {
    /** Blocks within which players see props and effects. */
    private static final double VIEW_RANGE = 64;

    private ModelEngine engine;
    private DefinitionRegistry definitions;
    private MobManager mobs;
    private PropManager props;
    private EffectManager effects;
    private Summons summons;
    private MobHud hud;
    private SpawnStore spawnStore;
    private Spawns spawns;
    private AttackRunner attacks;
    private MobBrain brain;
    private BukkitTask ticker;
    private long tick;
    private final TickTimer timer = new TickTimer();
    private final StepClock clock = new StepClock(System::nanoTime);
    private Bundle bundle;
    private boolean bundleFailed;
    private PackHost packHost;
    private boolean packHostStopping;

    @Override
    public void onLoad() {
        try {
            bundle = Bundle.read(this);
            if (bundle == null) return;
            bundle.install(this, getServer().getPluginManager().getPlugin("BetterModel"));
        } catch (IOException | RuntimeException e) {
            bundleFailed = true;
            getLogger().log(Level.SEVERE, "Could not install the InfinityEngine bundle", e);
        }
    }

    @Override
    public void onEnable() {
        if (bundleFailed) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        if (bundle != null && (!"bettermodel".equals(BetterModel.config().namespace())
                || BetterModel.config().pack().useObfuscation())) {
            getLogger().severe("The bundled pack requires BetterModel namespace: bettermodel and pack.use-obfuscation: false. "
                    + "Change BetterModel/config.yml and restart.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        saveDefaultConfig();
        engine = new BetterModelEngine(this, VIEW_RANGE, getConfig().getDouble("animation-range", 48));
        definitions = new DefinitionRegistry(mobsFolder(), engine, getConfig().getInt("limits.hitboxes-per-mob", 32));
        mobs = new MobManager(this, engine, definitions, getConfig().getInt("limits.mobs-per-world", 20));
        props = new PropManager(engine, new PlacementStore(getDataFolder().toPath().resolve("placements.yml")),
                getLogger(), getConfig().getInt("limits.props-per-world", 200));
        effects = new EffectManager(engine, getConfig().getInt("limits.effects-per-world", 60),
                getConfig().getInt("limits.displays-per-mob", 360),
                new SoundPlayer(getConfig().getInt("limits.sounds-per-tick", 32), new SoundSender(engine::send)),
                new ParticlePlayer(getConfig().getInt("limits.particles-per-mob-per-second", 400),
                        new ParticleSender(getConfig().getDouble("animation-range", 48), engine::send)));
        summons = new Summons(this, mobs, definitions, effects, WorldProbe.BUKKIT, () -> tick,
                getConfig().getInt("limits.summons-per-mob", 8), getConfig().getInt("limits.summons-per-world", 20));
        attacks = new AttackRunner(effects, () -> tick, WorldProbe.BUKKIT, getConfig().getInt("limits.ranged-per-mob", 12),
                getConfig().getInt("limits.ranged-per-world", 60), summons);
        brain = new MobBrain(mobs, attacks, effects, engine, () -> tick);
        engine.onHit(brain::partHit);
        hud = new MobHud(mobs);
        spawnStore = new SpawnStore(getDataFolder().toPath());
        spawns = new Spawns(mobs, definitions, spawnStore, WorldProbe.BUKKIT, getLogger(), () -> tick, System::currentTimeMillis,
                getConfig().getInt("limits.spawns", 200));
        getServer().getPluginManager().registerEvents(mobs, this);
        getServer().getPluginManager().registerEvents(brain, this);
        getServer().getPluginManager().registerEvents(hud, this);
        getServer().getPluginManager().registerEvents(props, this);
        getServer().getPluginManager().registerEvents(attacks.hits(), this);
        getServer().getPluginManager().registerEvents(attacks.ranged(), this);
        getServer().getPluginManager().registerEvents(summons, this);
        getServer().getPluginManager().registerEvents(spawns, this);

        IeCommand command = new IeCommand(this);
        PluginCommand ie = getCommand("ie");
        ie.setExecutor(command);
        ie.setTabCompleter(command);

        ArenaMenu arenaMenu = new ArenaMenu(this);
        getServer().getPluginManager().registerEvents(arenaMenu, this);
        PluginCommand arena = getCommand("arena");
        arena.setExecutor(arenaMenu);
        arena.setTabCompleter(arenaMenu);

        // One task ticks everything (Doc.md 5.1).
        ticker = getServer().getScheduler().runTaskTimer(this, this::tickAll, 1, 1);
        // Wait for the first tick: BetterModel finishes loading models while the server starts.
        getServer().getScheduler().runTask(this, () -> refresh(null));
        startPackHosting();
    }

    private void startPackHosting() {
        var settings = getConfig().getConfigurationSection("resource-pack-host");
        if (settings == null || !settings.getBoolean("enabled")) return;
        if (bundle == null) {
            getLogger().warning("Resource pack hosting needs a bundled plugin and its matching ZIP.");
            return;
        }
        var options = new PackHost.Settings(settings.getString("bind-address", "127.0.0.1"),
                settings.getInt("port", 8766), settings.getString("public-url", "http://127.0.0.1:8766/pack.zip"),
                settings.getInt("max-downloads", 4), settings.getBoolean("required"));
        Path dataFolder = getDataFolder().toPath();
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            try {
                attachPackHost(PackHost.start(dataFolder, bundle, options), options.publicUrl());
            } catch (IOException | RuntimeException e) {
                getLogger().log(Level.SEVERE, "Could not serve the bundled resource pack", e);
            }
        });
    }

    private synchronized void attachPackHost(PackHost host, String url) {
        if (packHostStopping) {
            host.close();
            return;
        }
        try {
            getServer().getScheduler().runTask(this, () -> {
                getServer().getPluginManager().registerEvents(host, this);
                getServer().getOnlinePlayers().forEach(host::offer);
                getLogger().info("Serving the bundled resource pack at " + url);
            });
            packHost = host;
        } catch (RuntimeException e) {
            host.close();
            throw e;
        }
    }

    private synchronized void stopPackHosting() {
        packHostStopping = true;
        if (packHost != null) packHost.close();
    }

    private Path mobsFolder() {
        return getDataFolder().toPath().resolve(getConfig().getString("mobs-folder", "mobs"));
    }

    private void tickAll() {
        long start = System.nanoTime();
        // A "tick" here is a 50 ms step of BetterModel's animation clock, not a server tick (StepClock).
        for (int i = clock.steps(); i > 0; i--) {
            tick++;
            engine.tick();
            brain.tick();
            hud.tick();
            attacks.tick();
            effects.tick(tick);
            spawns.tick(!summons.spawnedThisTick());
            if (tick % 10 == 0) {
                engine.updateViewers();
            }
        }
        engine.flush();
        timer.record(System.nanoTime() - start);
    }

    /**
     * Re-reads every mob.yml, spawns/*.yml and placements.yml off the main thread, then applies them on it.
     * {@code done} runs afterwards on the main thread, if given.
     */
    public void refresh(Runnable done) {
        getServer().getScheduler().runTaskAsynchronously(this, () -> {
            Map<String, String> texts;
            List<Prop> placed;
            Map<String, String> spawnTexts;
            SpawnStore.State spawnState = SpawnStore.State.EMPTY;
            List<String> pathProblems = new ArrayList<>();
            BonePaths paths;
            try {
                texts = definitions.read();
                paths = BonePaths.read(mobsFolder(), pathProblems);
                placed = new PlacementStore(getDataFolder().toPath().resolve("placements.yml")).load();
                spawnTexts = spawnStore.read();
            } catch (Exception e) {
                getLogger().log(Level.SEVERE, "Could not read mob definitions, spawns or placements", e);
                return;
            }
            try {
                spawnState = spawnStore.readState();
            } catch (Exception e) {
                getLogger().log(Level.SEVERE, "Could not read spawn-state.yml: every spawn is on, with no respawn delay running", e);
            }
            SpawnStore.State state = spawnState;
            getServer().getScheduler().runTask(this, () -> {
                definitions.apply(texts);
                engine.paths(paths);
                definitions.errors().values().forEach(list -> list.forEach(getLogger()::warning));
                definitions.all().forEach(d -> d.warnings().forEach(w -> getLogger().warning(d.source() + ": " + w)));
                pathProblems.forEach(getLogger()::warning);
                getLogger().info("Loaded " + definitions.all().size() + " mobs, " + definitions.errors().size()
                        + " disabled, " + placed.size() + " props, bone paths for " + paths.size() + " models");
                mobs.restoreLoaded();
                props.load(placed);
                spawns.apply(spawnTexts, state);
                spawns.errors().values().forEach(list -> list.forEach(getLogger()::warning));
                getLogger().info("Loaded " + spawns.all().size() + " spawns, " + spawns.errors().size() + " with errors");
                if (done != null) {
                    done.run();
                }
            });
        });
    }

    @Override
    public void onDisable() {
        stopPackHosting();
        if (ticker != null) {
            ticker.cancel();
        }
        if (attacks != null) {
            attacks.cancelAll();
        }
        if (effects != null) {
            effects.removeAll();
        }
        if (props != null) {
            props.closeAll();
            props.shutdown();
        }
        if (summons != null) {
            summons.removeAll();
        }
        if (spawns != null) {
            spawns.shutdown();
        }
        if (hud != null) {
            hud.closeAll();
        }
        if (mobs != null) {
            mobs.closeAll();
        }
        if (engine != null) {
            engine.shutdown();
        }
    }

    public ModelEngine engine() {
        return engine;
    }

    public DefinitionRegistry definitions() {
        return definitions;
    }

    public MobManager mobs() {
        return mobs;
    }

    public PropManager props() {
        return props;
    }

    public EffectManager effects() {
        return effects;
    }

    public Summons summons() {
        return summons;
    }

    public Spawns spawns() {
        return spawns;
    }

    public MobHud hud() {
        return hud;
    }

    public AttackRunner attacks() {
        return attacks;
    }

    public MobBrain brain() {
        return brain;
    }

    public long tick() {
        return tick;
    }

    public TickTimer timer() {
        return timer;
    }
}
