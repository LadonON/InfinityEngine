package dev.infinityengine.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

class ArenaMenuTest {
    private ServerMock server;
    private WorldMock world;
    private ArenaMenu menu;
    private PlayerMock player;

    @BeforeEach
    void setUp() {
        server = MockBukkit.mock();
        world = server.addSimpleWorld("world");
        JavaPlugin plugin = MockBukkit.createMockPlugin();
        menu = new ArenaMenu(plugin);
        server.getPluginManager().registerEvents(menu, plugin);
        player = server.addPlayer();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void commandOpensTheMenuWithTwoSeparatedButtons() {
        assertTrue(menu.onCommand(player, null, "arena", new String[] {"menu"}));
        Inventory top = player.getOpenInventory().getTopInventory();
        assertEquals("Cinderwake Arena", PlainTextComponentSerializer.plainText().serialize(player.getOpenInventory().title()));
        assertEquals(27, top.getSize());
        ItemStack enter = top.getItem(ArenaMenu.ENTER_SLOT);
        ItemStack close = top.getItem(ArenaMenu.CLOSE_SLOT);
        assertNotNull(enter);
        assertNotNull(close);
        assertEquals(Material.PAPER, enter.getType());
        assertEquals("Enter arena", PlainTextComponentSerializer.plainText().serialize(enter.getItemMeta().displayName()));
        assertEquals("Close", PlainTextComponentSerializer.plainText().serialize(close.getItemMeta().displayName()));
        assertEquals("infinityengine:arena_enter", enter.getItemMeta().getItemModel().toString());
        assertEquals("infinityengine:arena_close", close.getItemMeta().getItemModel().toString());
        for (int slot : new int[] {12, 13, 14}) {
            assertNull(top.getItem(slot));
        }
        assertNull(top.getItem(0));
    }

    @Test
    void enterTeleportsToTheArenaEntryAndCloses() {
        Inventory opened = menu.open(player);
        assertTrue(menu.enter(player));
        Location at = player.getLocation();
        assertEquals(world, at.getWorld());
        assertEquals(5200.5, at.getX());
        assertEquals(150.0, at.getY());
        assertEquals(5188.5, at.getZ());
        assertEquals(0f, at.getYaw());
        assertNotEquals(opened, player.getOpenInventory().getTopInventory());
    }

    @Test
    void nonPlayerCannotOpenTheMenu() {
        var console = server.getConsoleSender();
        assertTrue(menu.onCommand(console, null, "arena", new String[] {"menu"}));
        assertTrue(PlainTextComponentSerializer.plainText().serialize(console.nextComponentMessage()).contains("Only a player"));
    }
}
