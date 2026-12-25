package me.redfarlight.factions;

import org.bukkit.Material;

// One of each exists on the whole server: 5 maces, 7 swords, 7 axes and 10 bows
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
    LASTSTAND("Last Stand", Material.NETHERITE_SWORD, "Passive: more damage at 4 hearts or less", 0),
    SKY("Sky Splitter", Material.NETHERITE_AXE, "Sneak + use: mace mode for 30s", 300),
    BREAKER("Shield Breaker", Material.NETHERITE_AXE, "Sneak + use: hits disable shields for 8s", 30),
    THROW("Returning Axe", Material.NETHERITE_AXE, "Sneak + use: throw at your target", 15),
    EARTH("Earth Splitter", Material.NETHERITE_AXE, "Sneak + use: crack the ground ahead", 30),
    BERSERK("Berserker Axe", Material.NETHERITE_AXE, "Sneak + use: strength and speed for 8s", 60),
    QUAKE("Shockwave Axe", Material.NETHERITE_AXE, "Sneak + use: blast enemies away", 30),
    STUN("Stun Axe", Material.NETHERITE_AXE, "Sneak + use: next hit stuns", 25),
    HAWKEYE("Hawkeye Bow", Material.BOW, "Passive: sneak to zoom", 0),
    HOMING("Seeker Bow", Material.BOW, "Sneak + full draw: homing arrow", 20),
    BLAST("Blast Bow", Material.BOW, "Sneak + full draw: explosive arrow", 25),
    WARP("Warp Bow", Material.BOW, "Sneak + full draw: teleport to the arrow", 30),
    ICE("Frost Bow", Material.BOW, "Sneak + full draw: freezing arrow", 25),
    GRAPPLE("Grapple Bow", Material.BOW, "Sneak + full draw: pull yourself", 15),
    TRIPLE("Triple Bow", Material.BOW, "Sneak + full draw: three arrows", 15),
    TOXIC("Toxic Bow", Material.BOW, "Sneak + full draw: poison arrow", 20),
    STORM("Storm Bow", Material.BOW, "Sneak + full draw: lightning arrow", 30),
    FLOAT("Float Bow", Material.BOW, "Sneak + full draw: lifts the target", 25);

    public final String title, ability;
    public final Material base;
    public final int cooldown;

    Weapon(String title, Material base, String ability, int cooldown) {
        this.title = title;
        this.base = base;
        this.ability = ability;
        this.cooldown = cooldown;
    }

    // Steel, War, Arcane
    public int[] cost() {
        if (isMace()) return new int[]{12, 30, 8};
        if (base == Material.BOW) return new int[]{6, 15, 4};
        return new int[]{8, 20, 4};
    }

    public String baseName() {
        return base.name().toLowerCase().replace('_', ' ');
    }

    public boolean isMace() {
        return base == Material.MACE;
    }
}
