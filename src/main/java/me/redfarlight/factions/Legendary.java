package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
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
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.*;

// The Meteor Mace: limited, Weaponsmith only
public class Legendary implements Listener {
    public static final int LIMIT = 5;
    private static final long ABILITY_MS = 30_000;

    private final FarlightFactions plugin;
    private final Teams teams;
    private final NamespacedKey key;
    private final File file;
    private final Set<String> issued = new HashSet<>();
    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Set<UUID> leaping = new HashSet<>();

    public Legendary(FarlightFactions plugin, Teams teams) {
        this.plugin = plugin;
        this.teams = teams;
        this.key = new NamespacedKey(plugin, "meteor_mace");
        this.file = new File(plugin.getDataFolder(), "legendaries.yml");
        issued.addAll(YamlConfiguration.loadConfiguration(file).getStringList("meteor_mace"));
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        yml.set("meteor_mace", new ArrayList<>(issued));
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save legendaries: " + ex.getMessage());
        }
    }

    public int issuedCount() {
        return issued.size();
    }

    public boolean isLegendary(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    // Keeps any enchantments from the mace used to forge it
    public ItemStack create(ItemStack base) {
        String id = UUID.randomUUID().toString();
        ItemStack item = new ItemStack(Material.MACE);
        item.addUnsafeEnchantments(base.getEnchantments());
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Meteor Mace", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text("Sneak + use: leap and slam", NamedTextColor.GRAY),
                Component.text("Weaponsmiths only", NamedTextColor.RED)));
        meta.setUnbreakable(true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        item.setItemMeta(meta);
        issued.add(id);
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
                p.sendMessage(Component.text("Your Meteor Mace returned to the forge.", NamedTextColor.RED));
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

    // Covers mace items moved into the wrong hands through chests
    @EventHandler(ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && !mayUse(p)
                && isLegendary(p.getInventory().getItemInMainHand())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && leaping.contains(e.getEntity().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !isLegendary(e.getItem())) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player p = e.getPlayer();
        if (!p.isSneaking() || !mayUse(p)) return;
        long left = cooldowns.getOrDefault(p.getUniqueId(), 0L) - System.currentTimeMillis();
        if (left > 0) {
            p.sendActionBar(Component.text("Meteor ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        cooldowns.put(p.getUniqueId(), System.currentTimeMillis() + ABILITY_MS);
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
        for (Entity near : p.getNearbyEntities(5, 3, 5)) {
            if (!(near instanceof LivingEntity target)) continue;
            if (near instanceof Player other && teams.allied(p.getUniqueId(), other.getUniqueId())) continue;
            target.damage(6, p);
            Vector away = target.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            if (away.lengthSquared() > 0.01) away.normalize();
            target.setVelocity(away.multiply(1.2).setY(0.6));
        }
    }
}
