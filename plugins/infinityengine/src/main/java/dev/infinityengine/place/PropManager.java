package dev.infinityengine.place;

import dev.infinityengine.define.LoopMode;
import dev.infinityengine.engine.ModelEngine;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/**
 * Permanent props. The list lives in placements.yml and is written on one background thread, in order,
 * after every change. A prop whose world isn't loaded waits for it. Main thread only, apart from the writer.
 */
public final class PropManager implements Listener {

    /** A prop and, while its world is loaded, its model. */
    public static final class Placed {
        private Prop prop;
        private ModelEngine.Handle model;

        Placed(Prop prop) {
            this.prop = prop;
        }

        public Prop prop() {
            return prop;
        }

        public Optional<ModelEngine.Handle> model() {
            return Optional.ofNullable(model);
        }
    }

    private final ModelEngine engine;
    private final PlacementStore store;
    private final Logger log;
    private final int perWorldLimit;
    private final Map<String, Placed> props = new LinkedHashMap<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "InfinityEngine-placements");
        t.setDaemon(true);
        return t;
    });

    public PropManager(ModelEngine engine, PlacementStore store, Logger log, int perWorldLimit) {
        this.engine = engine;
        this.store = store;
        this.log = log;
        this.perWorldLimit = perWorldLimit;
    }

    public Collection<Placed> all() {
        return props.values();
    }

    public Optional<Placed> get(String id) {
        return Optional.ofNullable(props.get(id));
    }

    /** Replaces the props with what was read from disk and shows those in loaded worlds. */
    public void load(List<Prop> loaded) {
        closeAll();
        for (Prop prop : loaded) {
            props.put(prop.id(), new Placed(prop));
        }
        props.values().forEach(this::show);
    }

    private void show(Placed placed) {
        if (placed.model != null && !placed.model.closed()) {
            return;
        }
        Prop p = placed.prop;
        World world = Bukkit.getWorld(p.world());
        if (world == null) {
            return;
        }
        if (!engine.models().contains(p.model())) {
            log.warning("Prop " + p.id() + " uses model " + p.model() + ", which isn't loaded; it stays saved but hidden");
            return;
        }
        placed.model = engine.place(new Location(world, p.x(), p.y(), p.z(), p.yaw(), 0), p.model(), p.scale());
        if (p.animation() != null) {
            placed.model.play(p.animation(), LoopMode.LOOP);
        }
    }

    public Placed place(String model, Location at, float scale, String animation) {
        long inWorld = props.values().stream().filter(x -> x.prop.world().equals(at.getWorld().getName())).count();
        if (inWorld >= perWorldLimit) {
            throw new IllegalStateException("world " + at.getWorld().getName() + " already has " + perWorldLimit
                    + " props (limits.props-per-world)");
        }
        String id;
        do {
            id = HexFormat.of().toHexDigits(ThreadLocalRandom.current().nextInt());
        } while (props.containsKey(id));
        Placed placed = new Placed(new Prop(id, model, at.getWorld().getName(), at.getX(), at.getY(), at.getZ(),
                at.getYaw(), scale, animation));
        props.put(id, placed);
        show(placed);
        save();
        return placed;
    }

    public void move(Placed placed, Location to) {
        boolean sameWorld = to.getWorld().getName().equals(placed.prop.world());
        placed.prop = placed.prop.moved(to.getWorld().getName(), to.getX(), to.getY(), to.getZ(), to.getYaw());
        if (placed.model != null && sameWorld) {
            placed.model.moveTo(to);
        } else {
            hide(placed);
            show(placed);
        }
        save();
    }

    public void remove(Placed placed) {
        props.remove(placed.prop.id());
        hide(placed);
        save();
    }

    public int removeAll() {
        int n = props.size();
        closeAll();
        props.clear();
        save();
        return n;
    }

    private static void hide(Placed placed) {
        if (placed.model != null) {
            placed.model.close();
            placed.model = null;
        }
    }

    /** Hides every prop but keeps the list; used on disable and before a reload. */
    public void closeAll() {
        props.values().forEach(PropManager::hide);
    }

    private void save() {
        List<Prop> snapshot = new ArrayList<>(props.size());
        props.values().forEach(p -> snapshot.add(p.prop));
        writer.execute(() -> {
            try {
                store.save(snapshot);
            } catch (Exception e) {
                log.log(Level.SEVERE, "Could not save placements.yml", e);
            }
        });
    }

    /** Waits briefly for pending writes, so a stop right after /ie place doesn't lose it. */
    public void shutdown() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warning("placements.yml was still being written at shutdown");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        props.values().stream().filter(p -> p.prop.world().equals(event.getWorld().getName())).forEach(this::show);
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        props.values().stream().filter(p -> p.prop.world().equals(event.getWorld().getName())).forEach(PropManager::hide);
    }
}
