package me.redfarlight.factions;

// Powers you switch between on a weapon. Cooldowns are in seconds
public enum Power {
    LEAP(Weapon.MACE, "Leap and Slam", 30),
    PULL(Weapon.MACE, "Gravity Pull", 60),
    BLOCK(Weapon.MACE, "Shield and Pearl Block", 40),
    DASH(Weapon.SWORD, "Dash", 15),
    SHADOW(Weapon.SWORD, "Shadow Step", 25),
    MIRROR(Weapon.SWORD, "Reflect", 30),
    SKY(Weapon.AXE, "Mace Mode", 300),
    BREAKER(Weapon.AXE, "Shield Breaker", 30),
    THROW(Weapon.AXE, "Axe Throw", 15),
    EARTH(Weapon.AXE, "Earth Split", 30),
    BERSERK(Weapon.AXE, "Berserk", 300),
    QUAKE(Weapon.AXE, "Shockwave", 30),
    STUN(Weapon.AXE, "Stun", 25),
    HOMING(Weapon.BOW, "Seeker Arrow", 20),
    BLAST(Weapon.BOW, "Blast Arrow", 25),
    WARP(Weapon.BOW, "Warp Arrow", 30),
    ICE(Weapon.BOW, "Frost Arrow", 25),
    GRAPPLE(Weapon.BOW, "Grapple", 15),
    TRIPLE(Weapon.BOW, "Triple Shot", 15),
    TOXIC(Weapon.BOW, "Poison Arrow", 20),
    STORM(Weapon.BOW, "Storm Arrow", 30),
    FLOAT(Weapon.BOW, "Float Arrow", 25);

    public final Weapon weapon;
    public final String title;
    public final int cooldown;

    Power(Weapon weapon, String title, int cooldown) {
        this.weapon = weapon;
        this.title = title;
        this.cooldown = cooldown;
    }
}
