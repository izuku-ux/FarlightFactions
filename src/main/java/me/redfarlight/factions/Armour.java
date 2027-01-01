package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.Material;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.block.Action;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Full-set powers for Armoursmiths
public class Armour implements Listener {
    private final FarlightFactions plugin;
    private final Teams teams;
    private final Legendary legendary;
    private final Map<UUID, Long> phantomReady = new HashMap<>();
    private final Map<UUID, Long> stormReady = new HashMap<>();
    private final Map<UUID, Long> fireReady = new HashMap<>();
    private final Map<UUID, Integer> hidden = new HashMap<>(); // player -> which vanish this is
    private int vanishCount;
    private final Set<UUID> fireChosen = new HashSet<>();
    private final Map<UUID, Long> taps = new HashMap<>();

    public Armour(FarlightFactions plugin, Teams teams, Legendary legendary) {
        this.plugin = plugin;
        this.teams = teams;
        this.legendary = legendary;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 10L);
    }

    // True if an Armoursmith is wearing all four pieces
    private boolean set(Player p) {
        if (plugin.factionOf(p) != Faction.ARMOURSMITH) return false;
        for (ItemStack piece : p.getInventory().getArmorContents()) {
            if (legendary.typeOf(piece) != Weapon.ARMOUR) return false;
        }
        return true;
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            removeNetherite(p);
            removeWrongFaction(p);
            boolean on = set(p);
            modifier(p, Attribute.MAX_HEALTH, "titan_health", 8, AttributeModifier.Operation.ADD_NUMBER, on);
            modifier(p, Attribute.KNOCKBACK_RESISTANCE, "titan_knockback", 0.4, AttributeModifier.Operation.ADD_NUMBER, on);
            if (!on && hidden.containsKey(p.getUniqueId())) reveal(p); // took the armour off while vanished
        }
    }

    private static boolean netheriteArmour(ItemStack item) {
        if (item == null) return false;
        String name = item.getType().name();
        return name.startsWith("NETHERITE_") && (name.endsWith("_HELMET") || name.endsWith("_CHESTPLATE")
                || name.endsWith("_LEGGINGS") || name.endsWith("_BOOTS"));
    }

    // No netherite armour on this server: anything already owned turns into diamond, keeping enchants
    private void removeNetherite(Player p) {
        ItemStack[] items = p.getInventory().getContents();
        for (int i = 0; i < items.length; i++) {
            if (!netheriteArmour(items[i])) continue;
            Material diamond = Material.valueOf(items[i].getType().name().replace("NETHERITE_", "DIAMOND_"));
            p.getInventory().setItem(i, items[i].withType(diamond));
        }
    }

    @EventHandler
    public void onSmithing(PrepareSmithingEvent e) {
        if (netheriteArmour(e.getResult())) e.setResult(null);
    }

    // Other factions can't wear legendary armour
    private void removeWrongFaction(Player p) {
        if (plugin.factionOf(p) == Faction.ARMOURSMITH) return;
        ItemStack[] armour = p.getInventory().getArmorContents();
        boolean changed = false;
        for (int i = 0; i < armour.length; i++) {
            Weapon w = legendary.typeOf(armour[i]);
            if (w == null || !w.isArmour()) continue;
            p.getWorld().dropItemNaturally(p.getLocation(), armour[i]);
            armour[i] = null;
            changed = true;
        }
        if (changed) p.getInventory().setArmorContents(armour);
    }

    private void modifier(Player p, Attribute attribute, String name, double amount,
                          AttributeModifier.Operation operation, boolean on) {
        AttributeInstance instance = p.getAttribute(attribute);
        if (instance == null) return;
        NamespacedKey key = new NamespacedKey(plugin, name);
        boolean has = instance.getModifier(key) != null;
        if (on && !has) instance.addTransientModifier(new AttributeModifier(key, amount, operation));
        if (!on && has) instance.removeModifier(key);
    }

    // Second Life: once a day, a full set saves you like a totem. A real totem is used first
    @EventHandler(priority = EventPriority.HIGH)
    public void onResurrect(EntityResurrectEvent e) {
        if (!e.isCancelled() || !(e.getEntity() instanceof Player p) || !set(p)) return;
        NamespacedKey key = new NamespacedKey(plugin, "second_life");
        long now = System.currentTimeMillis();
        if (now - p.getPersistentDataContainer().getOrDefault(key, PersistentDataType.LONG, 0L) < 24L * 60 * 60 * 1000) return;
        p.getPersistentDataContainer().set(key, PersistentDataType.LONG, now);
        e.setCancelled(false);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline() || p.isDead()) return;
            var max = p.getAttribute(Attribute.MAX_HEALTH);
            if (max != null) p.setHealth(Math.min(10, max.getValue()));
            p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
            p.playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 1f, 1f);
            p.sendMessage(Component.text("Second Life saved you! It recharges in 24 hours.", NamedTextColor.GOLD));
        });
    }

    // Sneak + left-click switches, sneak + right-click casts (holding a sword or nothing)
    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack held = p.getInventory().getItemInMainHand();
        if (!p.isSneaking() || !set(p)) return;
        if (!held.getType().isAir() && !held.getType().name().endsWith("_SWORD")) return;
        boolean fire = fireChosen.contains(p.getUniqueId());
        if (e.getAction() == Action.LEFT_CLICK_AIR || e.getAction() == Action.LEFT_CLICK_BLOCK) {
            fire = !fire;
            if (fire) fireChosen.add(p.getUniqueId());
            else fireChosen.remove(p.getUniqueId());
            p.sendActionBar(Component.text(fire ? "Fire Immunity" : "Vanish", NamedTextColor.GOLD));
        } else if (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            if (fire) fireShield(p);
            else vanish(p);
        }
    }

    // Bedrock players: double-tap sneak casts
    @EventHandler
    public void onDoubleSneak(PlayerToggleSneakEvent e) {
        Player p = e.getPlayer();
        if (!e.isSneaking() || p.getUniqueId().getMostSignificantBits() != 0 || !set(p)) return;
        Material held = p.getInventory().getItemInMainHand().getType();
        if (!held.isAir() && !held.name().endsWith("_SWORD")) return;
        long now = System.currentTimeMillis();
        boolean twice = now - taps.getOrDefault(p.getUniqueId(), 0L) < 500;
        taps.put(p.getUniqueId(), now);
        if (!twice) return;
        taps.remove(p.getUniqueId());
        if (fireChosen.contains(p.getUniqueId())) fireShield(p);
        else vanish(p);
    }

    // True if the power is still recharging
    private boolean cooling(Player p, Map<UUID, Long> ready, String name) {
        long left = ready.getOrDefault(p.getUniqueId(), 0L) - System.currentTimeMillis();
        if (left <= 0) return false;
        p.sendActionBar(Component.text(name + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
        return true;
    }

    private void vanish(Player p) {
        if (cooling(p, phantomReady, "Vanish")) return;
        phantomReady.put(p.getUniqueId(), System.currentTimeMillis() + 120_000);
        int vanish = ++vanishCount;
        hidden.put(p.getUniqueId(), vanish);
        // Invisibility alone still shows armour, so hide the player from non-teammates
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other != p && !teams.areTeammates(p.getUniqueId(), other.getUniqueId())) other.hidePlayer(plugin, p);
        }
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 20 * 60, 0, false, false));
        p.sendActionBar(Component.text("Vanished", NamedTextColor.GRAY));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (hidden.getOrDefault(p.getUniqueId(), 0) == vanish) reveal(p);
        }, 20L * 60);
    }

    private void fireShield(Player p) {
        if (cooling(p, fireReady, "Fire Immunity")) return;
        fireReady.put(p.getUniqueId(), System.currentTimeMillis() + 180_000);
        p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 20 * 60, 0, false, false));
        p.setFireTicks(0);
        p.sendActionBar(Component.text("Fire Immunity!", NamedTextColor.GOLD));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        reveal(e.getEntity());
    }

    public void reveal(Player p) {
        if (hidden.remove(p.getUniqueId()) == null) return;
        for (Player other : Bukkit.getOnlinePlayers()) other.showPlayer(plugin, p);
        p.removePotionEffect(PotionEffectType.INVISIBILITY);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        for (UUID id : hidden.keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) e.getPlayer().hidePlayer(plugin, p);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        // Attacking breaks the vanish, including with arrows
        if (e.getDamageSource().getCausingEntity() instanceof Player hitter) reveal(hitter);
        if (!(e.getEntity() instanceof Player p)) return;
        if (!set(p)) return;
        if (!(e.getDamageSource().getCausingEntity() instanceof LivingEntity attacker) || attacker == p) return;
        if (ThreadLocalRandom.current().nextDouble() < 0.35) attacker.setFireTicks(60); // burning thorns
        long now = System.currentTimeMillis();
        if (now >= stormReady.getOrDefault(p.getUniqueId(), 0L)
                && ThreadLocalRandom.current().nextDouble() < 0.35) {
            stormReady.put(p.getUniqueId(), now + 3000);
            attacker.getWorld().strikeLightningEffect(attacker.getLocation());
            attacker.damage(4); // no source, so it can't loop between two wearers
        }
    }
}
