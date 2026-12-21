package dev.infinityengine.define;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * An item a mob holds, shown on its model's {@code ri_} or {@code li_} bones.
 *
 * @param model the item model to draw it with ({@code item-model}), or null for the item's own
 */
public record HeldItem(Material material, NamespacedKey model) {

    public static final HeldItem NONE = new HeldItem(Material.AIR, null);

    public enum Hand {
        RIGHT, LEFT
    }

    /** The item itself, or null for an empty hand. */
    public ItemStack stack() {
        if (material == Material.AIR) {
            return null;
        }
        ItemStack stack = new ItemStack(material);
        if (model != null) {
            ItemMeta meta = stack.getItemMeta();
            meta.setItemModel(model);
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
