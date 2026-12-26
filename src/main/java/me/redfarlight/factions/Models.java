package me.redfarlight.factions;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

// Points custom items at the resource pack, including ones made before this version
public class Models implements Runnable {
    private final NamespacedKey shardKey;
    private final Legendary legendary;
    private final NamespacedKey forgeKey;

    public Models(FarlightFactions plugin, Legendary legendary) {
        this.shardKey = new NamespacedKey(plugin, "shard");
        this.legendary = legendary;
        this.forgeKey = new NamespacedKey(plugin, "forge");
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
            case STORM -> "relic_storm";
            default -> null;
        };
    }

    static void apply(ItemMeta meta, String model) {
        if (model != null) meta.setItemModel(new NamespacedKey("farlight", model));
    }

    // Armour needs both an inventory icon and a worn texture
    static void armour(ItemMeta meta, Material material) {
        String piece = material.name().toLowerCase().replace("diamond_", "");
        apply(meta, piece);
        var worn = meta.getEquippable();
        worn.setSlot(material.getEquipmentSlot());
        worn.setModel(new NamespacedKey("farlight", "black"));
        worn.setEquipSound(Sound.ITEM_ARMOR_EQUIP_DIAMOND);
        meta.setEquippable(worn);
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
                if (w != null && w.isArmour()) {
                    armour(meta, item.getType());
                    item.setItemMeta(meta);
                    continue;
                }
                if (meta.getPersistentDataContainer().has(forgeKey)) {
                    apply(meta, "forge");
                    item.setItemMeta(meta);
                    continue;
                }
                String model = shard != null ? shard.toLowerCase() + "_shard" : w == null ? null : name(w);
                if (model == null) continue;
                apply(meta, model);
                item.setItemMeta(meta);
            }
        }
    }
}
