package me.redfarlight.factions;

import org.bukkit.Material;

// One of each weapon exists; armour sets and relics have 4 to 6 of each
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
    FLOAT("Float Bow", Material.BOW, "Sneak + full draw: lifts the target", 25),
    TITAN("Titan Set", Material.NETHERITE_CHESTPLATE, "Full set: 4 extra hearts, less knockback, slower", 0),
    PHANTOM("Phantom Set", Material.NETHERITE_CHESTPLATE, "Full set: sneak to vanish for 3s, take more damage", 0),
    STORM_ARMOUR("Stormguard Set", Material.NETHERITE_CHESTPLATE, "Full set: lightning may hit attackers", 0),
    EMBER("Ember Set", Material.NETHERITE_CHESTPLATE, "Full set: fireproof, burns attackers, weak in water", 0),
    LIFE("Life Relic", Material.GHAST_TEAR, "Sneak + use: heal you and teammates", 45),
    SPACE("Space Relic", Material.ECHO_SHARD, "Sneak + use: teleport or pull a teammate", 25),
    TIME("Time Relic", Material.CLOCK, "Sneak + use: slow nearby enemies", 40),
    NATURE("Nature Relic", Material.SLIME_BALL, "Sneak + use: trap enemies in cobwebs", 30),
    WARD("Ward Relic", Material.HEART_OF_THE_SEA, "Sneak + use: dome that blocks arrows", 60),
    SIGHT("Sight Relic", Material.COMPASS, "Sneak + use: reveal enemies nearby", 45);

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
        if (isArmour()) return new int[]{20, 8, 4};
        if (isRelic()) return new int[]{8, 4, 20};
        if (isMace()) return new int[]{12, 30, 8};
        if (base == Material.BOW) return new int[]{6, 15, 4};
        return new int[]{8, 20, 4};
    }

    public String baseName() {
        return input().name().toLowerCase().replace('_', ' ');
    }

    public boolean isArmour() {
        return base == Material.NETHERITE_CHESTPLATE;
    }

    public boolean isRelic() {
        return ordinal() >= LIFE.ordinal();
    }

    public Faction faction() {
        return isArmour() ? Faction.ARMOURSMITH : isRelic() ? Faction.MAGE : Faction.WEAPONSMITH;
    }

    // The normal item the Forge asks for
    public Material input() {
        return isRelic() ? Material.AMETHYST_BLOCK : base;
    }

    // Items made per forge
    public int pieces() {
        return isArmour() ? 4 : 1;
    }

    // How many can exist on the server
    public int limit() {
        return switch (this) {
            case TITAN, PHANTOM, STORM_ARMOUR, EMBER, LIFE, SPACE, WARD -> 5;
            case TIME -> 4;
            case NATURE, SIGHT -> 6;
            default -> 1;
        };
    }

    public boolean isMace() {
        return base == Material.MACE;
    }
}
