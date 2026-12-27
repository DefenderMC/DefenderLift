package smp.defender.lift;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.*;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/** What one places. Echo shards with their own picture, like the parts of the trains, because the game does nothing with those by itself. Nothing can be crafted from them. */
enum Items {
    MOTOR("Lift Motor", Material.BLAST_FURNACE, "Goes on top of the shaft, over its middle", "The shaft is 3 x 3 blocks inside", "Needs a house box with power within 16 blocks"),
    DOOR("Floor Door", Material.IRON_DOOR, "One for each floor, 2 to 10 floors", "Needs a hole of 3 x 3 blocks in the wall of the shaft");

    private static final NamespacedKey KEY = new NamespacedKey("defenderlift", "item");
    final String label;
    /** What it was in 0.2.0. Those still work. */
    private final Material old;
    private final String[] help;
    Items(String label, Material old, String... help) { this.label = label; this.old = old; this.help = help; }

    String model() { return "item_" + name().toLowerCase(Locale.ROOT); }
    ItemStack make(int n) {
        ItemStack i = new ItemStack(Material.ECHO_SHARD, n);
        i.editMeta(m -> {
            m.itemName(Component.text(label, NamedTextColor.AQUA));
            m.lore(Arrays.stream(help).map(h -> (Component) Component.text(h, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)).toList());
            m.setItemModel(new NamespacedKey("stalin", "lift_" + model()));
            m.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, name());
        });
        return i;
    }
    static Items of(ItemStack i) {
        if (i == null || i.getType() != Material.ECHO_SHARD && i.getType() != MOTOR.old && i.getType() != DOOR.old || !i.hasItemMeta()) return null;
        String s = i.getItemMeta().getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
        for (Items t : values()) if (t.name().equals(s)) return t;
        return null;
    }
    /** What does not fit into the pockets lies at their feet. */
    void give(Player p, int n) { if (n > 0) for (ItemStack rest : p.getInventory().addItem(make(n)).values()) p.getWorld().dropItem(p.getLocation(), rest); }
}
