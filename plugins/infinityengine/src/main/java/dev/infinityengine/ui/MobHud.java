package dev.infinityengine.ui;

import dev.infinityengine.define.Bar;
import dev.infinityengine.define.MobDefinition;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.mob.MobManager;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * What players see of a mob's health: the boss bar of a mob with a {@code bar:} block, or the nametag
 * of any other mob whose model has a nametag bone (layouts/boss_bar.layout.md). Main thread only.
 *
 * <p>A bar is shown to players in the same world within {@code bar.range} blocks, or only to the duel
 * target when {@code bar.duel-only} is set. Each tick the eligible players are compared with the current
 * viewers, so leaving range, changing world, dying or logging off hides the bar. The art is rebuilt only
 * when the phase, the lit slots or the name change, so damage sends one update and idle ticks send none.
 * BetterModel never removes a bar or a viewer by itself, so everything is hidden here when a mob dies,
 * is removed, or the plugin disables.
 */
public final class MobHud implements Listener {

    private final MobManager mobs;
    /** HUD state by live mob instance id. */
    private final Map<String, Shown> shown = new HashMap<>();

    /** One mob's bar (null for a nametag-only mob) and what was last sent to it. */
    private static final class Shown {
        final BossBar bar;
        final Set<UUID> viewers = new HashSet<>();
        Art art;
        /** The model last asked for a nametag, whether it has a nametag bone, and what that bone shows. */
        ModelEngine.Handle model;
        boolean tagged;
        Tag tag;

        Shown(BossBar bar) {
            this.bar = bar;
        }
    }

    private record Art(String name, int lit, int rgb) {
    }

    private record Tag(String name, long health, long max, NamedTextColor colour) {
    }

    public MobHud(MobManager mobs) {
        this.mobs = mobs;
    }

    /** Live mobs that have a boss bar, seen by someone or not. */
    public int bars() {
        return (int) shown.values().stream().filter(s -> s.bar != null).count();
    }

    /** Bars on players' screens: a player who sees two bars counts twice. */
    public int viewers() {
        return shown.values().stream().mapToInt(s -> s.viewers.size()).sum();
    }

    /** Live mobs that show a nametag. */
    public int nametags() {
        return (int) shown.values().stream().filter(s -> s.tagged).count();
    }

    /** Runs once per server tick, after the mobs have moved and fought. */
    public void tick() {
        // A mob that left live (removed, unloaded, dead) keeps no bar or nametag.
        shown.entrySet().removeIf(entry -> {
            MobInstance mob = mobs.get(entry.getKey()).orElse(null);
            if (mob != null) {
                return false;
            }
            hideAll(entry.getValue());
            return true;
        });
        for (MobInstance mob : mobs.live()) {
            if (!mob.alive()) {
                Shown state = shown.get(mob.id());
                if (state != null) {
                    hideAll(state);
                    clearTag(state);
                }
                continue;
            }
            Bar bar = mob.definition().bar();
            if (bar != null) {
                bossBar(mob, bar);
            } else {
                nametag(mob);
            }
        }
    }

    // ---- boss bar

    private void bossBar(MobInstance mob, Bar bar) {
        Shown state = shown.get(mob.id());
        if (state == null || state.bar == null) {
            if (state != null) {
                // /ie refresh gave a live mob a bar: the same model would keep its old nametag.
                clearTag(state);
            }
            state = new Shown(BossBar.bossBar(Component.empty(), 0f, BossBar.Color.WHITE, BossBar.Overlay.PROGRESS));
            shown.put(mob.id(), state);
        }
        MobDefinition definition = mob.definition();
        double max = definition.stats().health();
        double health = mob.entity().getHealth();
        String name = definition.displayName(mob.phase());
        int rgb = bar.colour(mob.phase());
        Art art = new Art(name, BossBarText.litSegments(health, max), rgb);
        if (!art.equals(state.art)) {
            state.bar.name(BossBarText.render(name, health, max, rgb));
            state.art = art;
        }

        double rangeSquared = bar.range() * bar.range();
        var at = mob.entity().getLocation();
        var world = mob.entity().getWorld();
        Player duel = bar.duelOnly() && mob.target() instanceof Player target ? target : null;
        for (Player player : Bukkit.getOnlinePlayers()) {
            boolean wanted = player.getWorld().equals(world) && !player.isDead() && player.getHealth() > 0
                    && player.getLocation().distanceSquared(at) <= rangeSquared
                    && (!bar.duelOnly() || (duel != null && duel.getUniqueId().equals(player.getUniqueId())));
            boolean has = state.viewers.contains(player.getUniqueId());
            if (wanted && !has) {
                state.viewers.add(player.getUniqueId());
                player.showBossBar(state.bar);
            } else if (!wanted && has) {
                state.viewers.remove(player.getUniqueId());
                player.hideBossBar(state.bar);
            }
        }
        // In case a quit event was missed: a player who is gone no longer counts as a viewer.
        state.viewers.removeIf(uuid -> Bukkit.getPlayer(uuid) == null);
    }

    /** Hides the bar from every viewer of this mob. */
    private static void hideAll(Shown state) {
        if (state.bar == null) {
            return;
        }
        for (UUID uuid : state.viewers) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                player.hideBossBar(state.bar);
            }
        }
        state.viewers.clear();
    }

    // ---- nametag (mobs without a bar, on a BetterModel bone tagged tag/mtag/ptag)

    private void nametag(MobInstance mob) {
        Shown state = shown.get(mob.id());
        if (state == null || state.bar != null) {
            if (state != null) {
                hideAll(state); // /ie refresh took a live mob's bar away
            }
            state = new Shown(null);
            shown.put(mob.id(), state);
        }
        ModelEngine.Handle model = mob.model();
        if (state.model == model && !state.tagged) {
            return; // no nametag bone; a model's bones never change
        }
        MobDefinition definition = mob.definition();
        double max = definition.stats().health();
        double health = mob.entity().getHealth();
        Tag tag = new Tag(definition.displayName(mob.phase()), Math.round(health), Math.round(max), colour(health, max));
        if (state.model == model && tag.equals(state.tag)) {
            return;
        }
        state.model = model;
        state.tag = tag;
        state.tagged = model.nametag(Component.text(tag.name(), NamedTextColor.WHITE)
                .append(Component.newline())
                .append(Component.text(tag.health() + " / " + tag.max(), tag.colour())));
    }

    private static void clearTag(Shown state) {
        if (state.tagged) {
            state.model.nametag(Component.empty());
            state.tagged = false;
        }
    }

    /** Green above 50 %, yellow from 25 % to 50 %, red below 25 %. */
    static NamedTextColor colour(double health, double max) {
        double share = max > 0 ? health / max : 0;
        if (share > 0.5) {
            return NamedTextColor.GREEN;
        }
        return share >= 0.25 ? NamedTextColor.YELLOW : NamedTextColor.RED;
    }

    // ---- cleanup

    /** A player who quits is removed from every bar at once, so no server player is kept by a bar. */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        for (Shown state : shown.values()) {
            if (state.bar != null && state.viewers.remove(uuid)) {
                event.getPlayer().hideBossBar(state.bar);
            }
        }
    }

    /** Plugin disable: every bar is hidden and dropped. */
    public void closeAll() {
        for (Shown state : shown.values()) {
            hideAll(state);
        }
        shown.clear();
    }
}
