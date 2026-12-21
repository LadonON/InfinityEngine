package dev.infinityengine.attack;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;

class OnHitTest {
    private ServerMock server;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void onHitReachesEachTargetOncePerWindow() {
        OnHitLedger ledger = new OnHitLedger();
        UUID ana = UUID.randomUUID(), ben = UUID.randomUUID();
        assertTrue(ledger.due(0, ana, true, true));
        assertFalse(ledger.due(0, ana, true, true), "the window hits again next tick: no second dose");
        assertTrue(ledger.due(0, ben, true, true));
        assertTrue(ledger.due(1, ana, true, true), "the next window is a new hit");
    }

    @Test
    void nothingWhenTheDamageDidNotLandOrTheMobDied() {
        OnHitLedger ledger = new OnHitLedger();
        UUID ana = UUID.randomUUID();
        assertFalse(ledger.due(0, ana, false, true), "blocked or cancelled");
        assertFalse(ledger.due(0, ana, true, false), "the mob died in the exchange");
        assertTrue(ledger.due(0, ana, true, true), "a blocked tick doesn't use up the window");
    }

    @Test
    void aDuelHitsOnlyItsTarget() {
        PlayerMock target = server.addPlayer();
        PlayerMock bystander = server.addPlayer();
        assertTrue(AttackRunner.canHit(target, true, target));
        assertFalse(AttackRunner.canHit(bystander, true, target));
        assertTrue(AttackRunner.canHit(bystander, false, target));
        bystander.setGameMode(GameMode.CREATIVE);
        assertFalse(AttackRunner.canHit(bystander, false, target));
    }

    @Test
    void theWatchSeesWhetherTheDamageLanded() {
        HitWatch watch = new HitWatch();
        var plugin = MockBukkit.createMockPlugin();
        server.getPluginManager().registerEvents(watch, plugin);
        PlayerMock player = server.addPlayer();
        assertTrue(watch.landed(player, () -> player.damage(2, DamageSource.builder(DamageType.MOB_ATTACK).build())));
        assertFalse(watch.landed(player, () -> { }), "no damage, nothing landed");

        player.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.RESISTANCE, 200, 4));
        assertTrue(watch.landed(player, () -> player.damage(2, DamageSource.builder(DamageType.MOB_ATTACK).build())),
                "resistance soaking it all up still counts, as vanilla knockback does");

        server.getPluginManager().registerEvents(new Listener() {
            @EventHandler
            public void cancel(EntityDamageEvent event) {
                event.setCancelled(true);
            }
        }, plugin);
        assertFalse(watch.landed(player, () -> player.damage(2, DamageSource.builder(DamageType.MOB_ATTACK).build())), "another plugin cancelled it");
    }
}
