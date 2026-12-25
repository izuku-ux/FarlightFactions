package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.*;

// Legendary weapons: one of each, Weaponsmith only
public class Legendary implements Listener {
    private final FarlightFactions plugin;
    private final Teams teams;
    private final NamespacedKey key; // unique item id (name kept from 0.4)
    private final NamespacedKey typeKey;
    private final File file;
    private final Map<String, Weapon> issued = new HashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<String, Long> buffs = new HashMap<>();
    private final Map<UUID, Long> frozen = new HashMap<>();
    private final Set<UUID> leaping = new HashSet<>();

    public Legendary(FarlightFactions plugin, Teams teams) {
        this.plugin = plugin;
        this.teams = teams;
        this.key = new NamespacedKey(plugin, "meteor_mace");
        this.file = new File(plugin.getDataFolder(), "legendaries.yml");
        this.typeKey = new NamespacedKey(plugin, "weapon");
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        for (String id : yml.getStringList("meteor_mace")) issued.put(id, Weapon.METEOR); // from 0.4
        var section = yml.getConfigurationSection("issued");
        if (section != null) {
            for (String id : section.getKeys(false)) issued.put(id, Weapon.valueOf(section.getString(id)));
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        issued.forEach((id, w) -> yml.set("issued." + id, w.name()));
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save legendaries: " + ex.getMessage());
        }
    }

    public boolean exists(Weapon w) {
        return issued.containsValue(w);
    }

    public Weapon typeOf(ItemStack item) {
        if (!isLegendary(item)) return null;
        String type = item.getItemMeta().getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        return type == null ? Weapon.METEOR : Weapon.valueOf(type);
    }

    public boolean isLegendary(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    // Keeps any enchantments from the item used to forge it
    public ItemStack create(Weapon w, ItemStack base) {
        String id = UUID.randomUUID().toString();
        ItemStack item = new ItemStack(w.base);
        item.addUnsafeEnchantments(base.getEnchantments());
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(w.title, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text(w.ability, NamedTextColor.GRAY),
                Component.text("Weaponsmiths only", NamedTextColor.RED)));
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        meta.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, w.name());
        item.setItemMeta(meta);
        issued.put(id, w);
        save();
        return item;
    }

    private void free(ItemStack item) {
        issued.remove(item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING));
        save();
    }

    // Used when a Weaponsmith switches faction: the mace can be forged again
    public void reclaim(Player p) {
        for (Inventory inv : List.of(p.getInventory(), p.getEnderChest())) {
            for (int i = 0; i < inv.getSize(); i++) {
                ItemStack item = inv.getItem(i);
                if (!isLegendary(item)) continue;
                free(item);
                inv.setItem(i, null);
                p.sendMessage(Component.text("Your legendary weapon returned to the forge.", NamedTextColor.RED));
            }
        }
    }

    private boolean mayUse(Entity e) {
        return e instanceof Player p && plugin.factionOf(p) == Faction.WEAPONSMITH;
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        if (isLegendary(e.getItem().getItemStack()) && !mayUse(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onHopper(InventoryPickupItemEvent e) {
        if (isLegendary(e.getItem().getItemStack())) e.setCancelled(true);
    }

    // Dropped legendaries never despawn or burn
    @EventHandler
    public void onSpawn(ItemSpawnEvent e) {
        Item item = e.getEntity();
        if (!isLegendary(item.getItemStack())) return;
        item.setUnlimitedLifetime(true);
        item.setInvulnerable(true);
        item.setGlowing(true);
    }

    // Lost in the void: the slot opens up again
    @EventHandler
    public void onRemove(EntityRemoveEvent e) {
        if (e.getCause() == EntityRemoveEvent.Cause.OUT_OF_WORLD && e.getEntity() instanceof Item item
                && isLegendary(item.getItemStack())) {
            free(item.getItemStack());
        }
    }

    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack item : e.getInventory().getMatrix()) {
            if (isLegendary(item)) e.getInventory().setResult(null);
        }
    }

    private static String slot(Player p, Weapon w) {
        return p.getUniqueId() + ":" + w.name();
    }

    private boolean buffed(Player p, Weapon w) {
        return buffs.getOrDefault(slot(p, w), 0L) > System.currentTimeMillis();
    }

    private Weapon held(Player p) {
        return mayUse(p) ? typeOf(p.getInventory().getItemInMainHand()) : null;
    }

    // Blocks wrong-faction use, and applies the on-hit powers
    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK
                && e.getCause() != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) return;

        // Mirror Blade: the victim is parrying
        if (e.getEntity() instanceof Player victim && e.getDamager() instanceof LivingEntity attacker
                && held(victim) == Weapon.MIRROR && buffed(victim, Weapon.MIRROR)) {
            e.setCancelled(true);
            attacker.damage(e.getDamage() * 0.6); // no source, so it can't bounce back and forth
            return;
        }

        if (!(e.getDamager() instanceof Player p)) return;
        Weapon w = typeOf(p.getInventory().getItemInMainHand());
        if (w == null) return;
        if (!mayUse(p)) {
            e.setCancelled(true);
            return;
        }
        if (!(e.getEntity() instanceof LivingEntity target)) return;
        if (target instanceof Player other && teams.allied(p.getUniqueId(), other.getUniqueId())) return;

        if (w == Weapon.LASTSTAND && p.getHealth() <= 8) e.setDamage(e.getDamage() * 1.5);
        if (!buffed(p, w)) return;
        if (w == Weapon.LIFESTEAL) p.heal(e.getFinalDamage() * 0.3);
        if (w == Weapon.VENOM) target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 80, 1));
        if (w == Weapon.WITHER) target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 80, 1));
    }

    @EventHandler
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && leaping.contains(e.getEntity().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onFrozenMove(PlayerMoveEvent e) {
        if (e.hasChangedPosition()
                && frozen.getOrDefault(e.getPlayer().getUniqueId(), 0L) > System.currentTimeMillis()) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !isLegendary(e.getItem())) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!p.isSneaking() || !mayUse(p)) return;
        Weapon w = typeOf(e.getItem());
        if (w.cooldown == 0) return;
        long left = cooldowns.getOrDefault(slot(p, w), 0L) - System.currentTimeMillis();
        if (left > 0) {
            p.sendActionBar(Component.text(w.title + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        if (w == Weapon.SHADOW && !shadowStep(p)) return; // no target, no cooldown
        cooldowns.put(slot(p, w), System.currentTimeMillis() + w.cooldown * 1000L);
        p.sendActionBar(Component.text(w.title + "!", NamedTextColor.GOLD));

        switch (w) {
            case METEOR -> leap(p);
            case GRAVITY -> {
                for (LivingEntity t : enemies(p, p, 8)) {
                    Vector in = p.getLocation().toVector().subtract(t.getLocation().toVector());
                    if (in.lengthSquared() > 1) t.setVelocity(in.normalize().multiply(1.2).setY(0.4));
                }
            }
            case FROST -> {
                for (LivingEntity t : enemies(p, p, 5)) {
                    t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 6));
                    t.setFreezeTicks(140);
                    frozen.put(t.getUniqueId(), System.currentTimeMillis() + 2000);
                }
            }
            case THUNDER -> {
                for (LivingEntity t : enemies(p, p, 5)) {
                    t.getWorld().strikeLightningEffect(t.getLocation()); // no fire damage to builds
                    t.damage(6, p);
                }
            }
            case VOID -> {
                for (LivingEntity t : enemies(p, p, 6)) {
                    if (!(t instanceof Player other)) continue;
                    other.setCooldown(Material.SHIELD, 120);
                    other.setCooldown(Material.ENDER_PEARL, 120);
                }
            }
            case DASH -> dash(p);
            case LIFESTEAL -> buffs.put(slot(p, w), System.currentTimeMillis() + 8000);
            case VENOM, WITHER -> buffs.put(slot(p, w), System.currentTimeMillis() + 10_000);
            case MIRROR -> buffs.put(slot(p, w), System.currentTimeMillis() + 3000);
            default -> { }
        }
    }

    // Living things near "center" that are not the user or their team
    private List<LivingEntity> enemies(Player p, Entity center, double range) {
        List<LivingEntity> found = new ArrayList<>();
        for (Entity near : center.getNearbyEntities(range, 3, range)) {
            if (near == p || !(near instanceof LivingEntity target) || near instanceof ArmorStand) continue;
            if (near instanceof Player other && teams.allied(p.getUniqueId(), other.getUniqueId())) continue;
            found.add(target);
        }
        return found;
    }

    private boolean shadowStep(Player p) {
        if (p.getTargetEntity(12) instanceof LivingEntity target) {
            Location behind = target.getLocation().subtract(
                    target.getLocation().getDirection().setY(0).normalize().multiply(1.5));
            if (behind.getBlock().isPassable() && behind.clone().add(0, 1, 0).getBlock().isPassable()) {
                p.teleport(behind);
                return true;
            }
        }
        p.sendActionBar(Component.text("No target with space behind it", NamedTextColor.RED));
        return false;
    }

    private void dash(Player p) {
        p.setVelocity(p.getLocation().getDirection().multiply(1.6).setY(0.2));
        Set<UUID> hit = new HashSet<>();
        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (++ticks > 8 || !p.isOnline() || p.isDead()) {
                    cancel();
                    return;
                }
                for (LivingEntity t : enemies(p, p, 2)) {
                    if (hit.add(t.getUniqueId())) t.damage(7, p);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void leap(Player p) {
        leaping.add(p.getUniqueId());
        p.setVelocity(p.getLocation().getDirection().setY(0).multiply(0.6).add(new Vector(0, 1.1, 0)));

        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                ticks++;
                boolean landed = ticks > 8 && ((Entity) p).isOnGround();
                if (!p.isOnline() || p.isDead() || ticks > 100) {
                    end();
                } else if (landed) {
                    slam(p);
                    end();
                }
            }

            private void end() {
                cancel();
                // Short delay so the landing itself does no fall damage
                Bukkit.getScheduler().runTaskLater(plugin, () -> leaping.remove(p.getUniqueId()), 10L);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void slam(Player p) {
        p.getWorld().spawnParticle(Particle.EXPLOSION, p.getLocation(), 8, 2, 0.2, 2);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
        for (LivingEntity target : enemies(p, p, 5)) {
            target.damage(6, p);
            Vector away = target.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            if (away.lengthSquared() > 0.01) away.normalize();
            target.setVelocity(away.multiply(1.2).setY(0.6));
        }
    }
}
