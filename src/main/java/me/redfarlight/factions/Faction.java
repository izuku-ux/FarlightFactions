package me.redfarlight.factions;

import org.bukkit.Material;

public enum Faction {
    ARMOURSMITH("Armoursmith", Material.DIAMOND_CHESTPLATE, 11),
    WEAPONSMITH("Weaponsmith", Material.DIAMOND_SWORD, 13),
    MAGE("Mage", Material.ENCHANTED_BOOK, 15);

    public final String title;
    public final Material icon;
    public final int slot;

    Faction(String title, Material icon, int slot) {
        this.title = title;
        this.icon = icon;
        this.slot = slot;
    }
}
