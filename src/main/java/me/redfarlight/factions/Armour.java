package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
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
    private final Map<UUID, Integer> hidden = new HashMap<>(); // player -> which vanish this is
    private int vanishCount;
    private final Map<UUID, Long> lastSneak = new HashMap<>();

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
            removeWrongFaction(p);
            boolean on = set(p);
            modifier(p, Attribute.MAX_HEALTH, "titan_health", 8, AttributeModifier.Operation.ADD_NUMBER, on);
            modifier(p, Attribute.KNOCKBACK_RESISTANCE, "titan_knockback", 0.4, AttributeModifier.Operation.ADD_NUMBER, on);
            if (on) p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 40, 0, false, false));
        }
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

    @EventHandler
    public void onSneak(PlayerToggleSneakEvent e) {
        Player p = e.getPlayer();
        if (!e.isSneaking() || !set(p)) return;
        long now = System.currentTimeMillis();
        long last = lastSneak.getOrDefault(p.getUniqueId(), 0L);
        lastSneak.put(p.getUniqueId(), now);
        if (now - last > 400) return; // needs a double tap
        if (now < phantomReady.getOrDefault(p.getUniqueId(), 0L)) return;
        phantomReady.put(p.getUniqueId(), now + 15_000);
        int vanish = ++vanishCount;
        hidden.put(p.getUniqueId(), vanish);
        // Invisibility alone still shows armour, so hide the player from non-teammates
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other != p && !teams.areTeammates(p.getUniqueId(), other.getUniqueId())) other.hidePlayer(plugin, p);
        }
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 60, 0, false, false));
        p.sendActionBar(Component.text("Vanished", NamedTextColor.GRAY));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (hidden.getOrDefault(p.getUniqueId(), 0) == vanish) reveal(p);
        }, 60L);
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
        if (e.getDamager() instanceof Player attacker) reveal(attacker); // attacking breaks the vanish
        if (!(e.getEntity() instanceof Player p)) return;
        if (!set(p)) return;
        if (!(e.getDamageSource().getCausingEntity() instanceof LivingEntity attacker) || attacker == p) return;
        attacker.setFireTicks(60);
        long now = System.currentTimeMillis();
        if (now >= stormReady.getOrDefault(p.getUniqueId(), 0L)
                && ThreadLocalRandom.current().nextDouble() < 0.35) {
            stormReady.put(p.getUniqueId(), now + 3000);
            attacker.getWorld().strikeLightningEffect(attacker.getLocation());
            attacker.damage(4); // no source, so it can't loop between two wearers
        }
    }
}
