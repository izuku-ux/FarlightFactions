package me.redfarlight.factions;

import org.bukkit.Material;

// One legendary of each kind; the powers live in Power and Relics
public enum Weapon {
    MACE("Farlight Mace", Material.MACE, "Sneak + left-click: switch. Sneak + use: cast", 5),
    SWORD("Farlight Sword", Material.NETHERITE_SWORD, "Sneak + left-click: switch. Sneak + use: cast", 7),
    AXE("Farlight Axe", Material.NETHERITE_AXE, "Sneak + left-click: switch. Sneak + use: cast", 10),
    BOW("Farlight Bow", Material.BOW, "Sneak + left-click: switch. Every shot uses the power", 15),
    ARMOUR("Farlight Armour", Material.DIAMOND_CHESTPLATE, "Full set. Sneak + left-click: switch. Sneak + use: cast", 0),
    DOOM("Doom Relic", Material.FIRE_CHARGE, "Sneak + use: rain TNT where you look", 5),
    BLACKHOLE("Black Hole Relic", Material.ENDER_EYE, "Sneak + use: drag enemies in, then launch them", 5),
    TIMESTOP("Time Stop Relic", Material.CLOCK, "Sneak + use: freeze enemies and arrows", 4),
    DRAGON("Dragon Relic", Material.DRAGON_BREATH, "Sneak + use: soar and scorch the ground", 5),
    UNDEAD("Undead King Relic", Material.BONE, "Sneak + use: summon an army", 5),
    SOULSWAP("Soul Swap Relic", Material.ECHO_SHARD, "Sneak + use: swap places and steal hearts", 6),
    STORM("Storm Relic", Material.LIGHTNING_ROD, "Sneak + use: 5 seconds of lightning on enemies", 5);

    public static final int ARMOUR_SETS_PER_PLAYER = 2;

    public final String title, ability;
    public final Material base;
    private final int limit;

    Weapon(String title, Material base, String ability, int limit) {
        this.title = title;
        this.base = base;
        this.ability = ability;
        this.limit = limit;
    }

    // null for names saved by older versions
    public static Weapon named(String name) {
        for (Weapon w : values()) if (w.name().equals(name)) return w;
        return null;
    }

    // Steel, War, Arcane
    public int[] cost() {
        if (isArmour()) return new int[]{5, 2, 1}; // per piece
        if (isRelic()) return new int[]{8, 4, 20};
        if (this == MACE) return new int[]{12, 30, 8};
        if (this == BOW) return new int[]{6, 15, 4};
        return new int[]{8, 20, 4};
    }

    public String baseName() {
        return input().name().toLowerCase().replace('_', ' ');
    }

    public boolean isArmour() {
        return this == ARMOUR;
    }

    public boolean isRelic() {
        return ordinal() >= DOOM.ordinal();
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
        return 1;
    }

    // How many can exist on the server (not used for armour)
    public int limit() {
        return limit;
    }
}
