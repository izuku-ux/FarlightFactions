package me.redfarlight.factions;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

// Points custom items at the resource pack, including ones made before this version
public class Models implements Runnable {
    private final NamespacedKey shardKey;
    private final Legendary legendary;

    public Models(FarlightFactions plugin, Legendary legendary) {
        this.shardKey = new NamespacedKey(plugin, "shard");
        this.legendary = legendary;
    }

    // null for armour, which keeps the vanilla look for now
    static String name(Weapon w) {
        return switch (w) {
            case MACE -> "mace";
            case SWORD -> "sword";
            case AXE -> "axe";
            case BOW -> "bow";
            case DOOM -> "relic_doom";
            case BLACKHOLE -> "relic_black_hole";
            case TIMESTOP -> "relic_time_stop";
            case DRAGON -> "relic_dragon";
            case UNDEAD -> "relic_undead_king";
            case SOULSWAP -> "relic_soul_swap";
            default -> null;
        };
    }

    static void apply(ItemMeta meta, String model) {
        if (model != null) meta.setItemModel(new NamespacedKey("farlight", model));
    }

    @Override
    public void run() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (ItemStack item : p.getInventory().getContents()) {
                if (item == null || !item.hasItemMeta()) continue;
                ItemMeta meta = item.getItemMeta();
                if (meta.hasItemModel()) continue;
                String shard = meta.getPersistentDataContainer().get(shardKey, PersistentDataType.STRING);
                Weapon w = legendary.typeOf(item);
                String model = shard != null ? shard.toLowerCase() + "_shard" : w == null ? null : name(w);
                if (model == null) continue;
                apply(meta, model);
                item.setItemMeta(meta);
            }
        }
    }
}
