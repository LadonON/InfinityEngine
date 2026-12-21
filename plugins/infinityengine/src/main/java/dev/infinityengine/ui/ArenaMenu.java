package dev.infinityengine.ui;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * /arena [menu]: a 27-slot menu with Enter arena in slot 11 and Close in slot 15
 * (layouts/cinderwake_arena.layout.md). Main thread only.
 */
public final class ArenaMenu implements TabExecutor, Listener {
    static final int ENTER_SLOT = 11;
    static final int CLOSE_SLOT = 15;
    private static final int SIZE = 27;
    private static final String TITLE = "Cinderwake Arena";
    private static final NamespacedKey ENTER_MODEL = NamespacedKey.fromString("infinityengine:arena_enter");
    private static final NamespacedKey CLOSE_MODEL = NamespacedKey.fromString("infinityengine:arena_close");

    private final JavaPlugin plugin;

    public ArenaMenu(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    private static final class Menu implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    /** Opens the menu for one player. */
    public Inventory open(Player player) {
        Menu menu = new Menu();
        Inventory inventory = Bukkit.createInventory(menu, SIZE, Component.text(TITLE));
        menu.inventory = inventory;
        inventory.setItem(ENTER_SLOT, button(ENTER_MODEL, "Enter arena", "Teleport to the arena entry"));
        inventory.setItem(CLOSE_SLOT, button(CLOSE_MODEL, "Close", "Dismiss the menu"));
        player.openInventory(inventory);
        return inventory;
    }

    private static ItemStack button(NamespacedKey model, String name, String description) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        meta.setItemModel(model);
        meta.displayName(Component.text(name, NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text(description, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        stack.setItemMeta(meta);
        return stack;
    }

    /** Sends the player to the arena entry point and closes the menu if the teleport works. */
    public boolean enter(Player player) {
        World world = Bukkit.getWorld(plugin.getConfig().getString("arena-menu.world", "world"));
        if (world == null) {
            player.sendMessage(Component.text("The Cinderwake arena world is not loaded.", NamedTextColor.RED));
            return false;
        }
        Location target = new Location(world,
                plugin.getConfig().getDouble("arena-menu.x", 5200.5),
                plugin.getConfig().getDouble("arena-menu.y", 150.0),
                plugin.getConfig().getDouble("arena-menu.z", 5188.5),
                (float) plugin.getConfig().getDouble("arena-menu.yaw", 0.0), 0f);
        if (!player.teleport(target)) {
            player.sendMessage(Component.text("The teleport to the arena failed.", NamedTextColor.RED));
            return false;
        }
        player.closeInventory();
        return true;
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        if (event.getRawSlot() == ENTER_SLOT) {
            enter(player);
        } else if (event.getRawSlot() == CLOSE_SLOT) {
            player.closeInventory();
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Menu) {
            event.setCancelled(true);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only a player can open the arena menu."));
            return true;
        }
        if (args.length > 1 || (args.length == 1 && !args[0].equalsIgnoreCase("menu"))) {
            player.sendMessage(Component.text("Usage: /arena [menu]"));
            return true;
        }
        open(player);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && "menu".startsWith(args[0].toLowerCase())) {
            return List.of("menu");
        }
        return List.of();
    }
}
