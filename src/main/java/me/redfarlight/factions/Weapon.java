package me.redfarlight.factions;

import org.bukkit.Material;

// One of each exists on the whole server: 5 maces and 7 swords
public enum Weapon {
    METEOR("Meteor Mace", Material.MACE, "Sneak + use: leap and slam", 30),
    GRAVITY("Gravity Mace", Material.MACE, "Sneak + use: pull enemies in", 30),
    FROST("Frost Mace", Material.MACE, "Sneak + use: freeze enemies for 2s", 35),
    THUNDER("Thunder Mace", Material.MACE, "Sneak + use: lightning on enemies", 35),
    VOID("Void Mace", Material.MACE, "Sneak + use: block shields and pearls", 40),
    DASH("Dash Blade", Material.NETHERITE_SWORD, "Sneak + use: dash strike", 15),
    LIFESTEAL("Blood Blade", Material.NETHERITE_SWORD, "Sneak + use: hits heal you for 8s", 40),
    VENOM("Venom Blade", Material.NETHERITE_SWORD, "Sneak + use: poison hits for 10s", 30),
    WITHER("Wither Blade", Material.NETHERITE_SWORD, "Sneak + use: wither hits for 10s", 30),
    SHADOW("Shadow Blade", Material.NETHERITE_SWORD, "Sneak + use: teleport behind your target", 25),
    MIRROR("Mirror Blade", Material.NETHERITE_SWORD, "Sneak + use: reflect melee hits for 3s", 30),
    LASTSTAND("Last Stand", Material.NETHERITE_SWORD, "Passive: more damage at 4 hearts or less", 0);

    public final String title, ability;
    public final Material base;
    public final int cooldown;

    Weapon(String title, Material base, String ability, int cooldown) {
        this.title = title;
        this.base = base;
        this.ability = ability;
        this.cooldown = cooldown;
    }

    public boolean isMace() {
        return base == Material.MACE;
    }
}
