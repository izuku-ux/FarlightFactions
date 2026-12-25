package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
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

// Legendary items: each one belongs to a single faction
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
        Bukkit.getScheduler().runTaskTimer(plugin, this::zoom, 5L, 5L);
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

    public int count(Weapon w) {
        return (int) issued.values().stream().filter(x -> x == w).count();
    }

    private Relics relics;

    public void setRelics(Relics relics) {
        this.relics = relics;
    }

    public Weapon typeOf(ItemStack item) {
        if (!isLegendary(item)) return null;
        String type = item.getItemMeta().getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        return type == null ? Weapon.METEOR : Weapon.valueOf(type);
    }

    public boolean isLegendary(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    // Keeps any enchantments from the item used to forge it. Armour makes four pieces
    public List<ItemStack> create(Weapon w, ItemStack base) {
        List<ItemStack> made = new ArrayList<>();
        if (w.isArmour()) {
            String set = w.title.replace(" Set", "");
            made.add(piece(w, Material.NETHERITE_HELMET, set + " Helmet", base));
            made.add(piece(w, Material.NETHERITE_CHESTPLATE, set + " Chestplate", base));
            made.add(piece(w, Material.NETHERITE_LEGGINGS, set + " Leggings", base));
            made.add(piece(w, Material.NETHERITE_BOOTS, set + " Boots", base));
        } else {
            made.add(piece(w, w.base, w.title, base));
        }
        save();
        return made;
    }

    private ItemStack piece(Weapon w, Material material, String name, ItemStack base) {
        String id = UUID.randomUUID().toString();
        ItemStack item = new ItemStack(material);
        base.getEnchantments().forEach((enchantment, level) -> {
            if (enchantment.canEnchantItem(item)) item.addUnsafeEnchantment(enchantment, level);
        });
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text(w.ability, NamedTextColor.GRAY),
                Component.text(w.faction().title + "s only", NamedTextColor.RED)));
        meta.setUnbreakable(true);
        if (w.isRelic()) meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, id);
        meta.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, w.name());
        item.setItemMeta(meta);
        issued.put(id, w);
        return item;
    }

    private void free(ItemStack item) {
        issued.remove(item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING));
        save();
    }

    // Used when someone switches faction: their items can be forged again
    public void reclaim(Player p) {
        for (Inventory inv : List.of(p.getInventory(), p.getEnderChest())) {
            for (int i = 0; i < inv.getSize(); i++) {
                ItemStack item = inv.getItem(i);
                if (!isLegendary(item)) continue;
                free(item);
                inv.setItem(i, null);
                p.sendMessage(Component.text("Your legendary item returned to the forge.", NamedTextColor.RED));
            }
        }
    }

    private boolean mayUse(Entity e, Weapon w) {
        return e instanceof Player p && plugin.factionOf(p) == w.faction();
    }

    @EventHandler
    public void onPickup(EntityPickupItemEvent e) {
        Weapon w = typeOf(e.getItem().getItemStack());
        if (w != null && !mayUse(e.getEntity(), w)) e.setCancelled(true);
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
        Weapon w = typeOf(p.getInventory().getItemInMainHand());
        return w != null && mayUse(p, w) ? w : null;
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
        if (!mayUse(p, w)) {
            e.setCancelled(true);
            return;
        }
        if (!(e.getEntity() instanceof LivingEntity target)) return;
        if (target instanceof Player other && teams.allied(p.getUniqueId(), other.getUniqueId())) return;

        if (w == Weapon.LASTSTAND && p.getHealth() <= 8) e.setDamage(e.getDamage() * 1.5);
        if (!buffed(p, w)) return;
        if (w == Weapon.SKY && p.getFallDistance() > 1.5f) { // same idea as a mace smash
            double fall = p.getFallDistance();
            double extra = fall <= 3 ? fall * 4 : fall <= 8 ? 12 + (fall - 3) * 2 : 22 + (fall - 8);
            e.setDamage(e.getDamage() + Math.min(extra, 30));
            p.setFallDistance(0);
            p.getWorld().playSound(target.getLocation(), Sound.ITEM_MACE_SMASH_GROUND, 1f, 1f);
        }
        if (w == Weapon.BREAKER && target instanceof Player other) other.setCooldown(Material.SHIELD, 100);
        if (w == Weapon.STUN) {
            freeze(target);
            buffs.remove(slot(p, w));
        }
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
        Weapon w = typeOf(e.getItem());
        if (w.isRelic()) e.setUseItemInHand(Event.Result.DENY);
        if (!p.isSneaking() || !mayUse(p, w)) return;
        if (w.cooldown == 0 || w.base == Material.BOW) return;
        e.setUseInteractedBlock(Event.Result.DENY); // don't strip logs while using a power
        long left = cooldowns.getOrDefault(slot(p, w), 0L) - System.currentTimeMillis();
        if (left > 0) {
            p.sendActionBar(Component.text(w.title + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        if (w.isRelic()) {
            long carried = Arrays.stream(p.getInventory().getContents())
                    .map(this::typeOf).filter(x -> x != null && x.isRelic()).count();
            if (carried > 2) {
                p.sendActionBar(Component.text("You can only carry 2 relics", NamedTextColor.RED));
                return;
            }
            if (!relics.use(p, w)) return;
        }
        if (w == Weapon.SHADOW && !shadowStep(p)) return; // no target, no cooldown
        if (w == Weapon.THROW && !throwAxe(p)) return;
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
            case SKY -> {
                buffs.put(slot(p, w), System.currentTimeMillis() + 30_000);
                p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 600, 3));
            }
            case BREAKER, STUN -> buffs.put(slot(p, w), System.currentTimeMillis() + 8000);
            case BERSERK -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 160, 0));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 160, 1));
            }
            case EARTH -> earthSplit(p);
            case QUAKE -> slam(p);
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

    private void freeze(LivingEntity t) {
        t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 6));
        frozen.put(t.getUniqueId(), System.currentTimeMillis() + 2000);
    }

    private boolean ally(Player p, Entity e) {
        return e == p || (e instanceof Player other && teams.allied(p.getUniqueId(), other.getUniqueId()));
    }

    private boolean throwAxe(Player p) {
        if (p.getTargetEntity(20) instanceof LivingEntity target && !ally(p, target)
                && !(target instanceof ArmorStand)) {
            target.damage(9, p);
            target.getWorld().spawnParticle(Particle.SWEEP_ATTACK, target.getLocation().add(0, 1, 0), 3);
            p.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_THROW, 1f, 0.8f);
            return true;
        }
        p.sendActionBar(Component.text("No target in range", NamedTextColor.RED));
        return false;
    }

    private void earthSplit(Player p) {
        Vector step = p.getLocation().getDirection().setY(0).normalize();
        Set<UUID> hit = new HashSet<>();
        for (int i = 1; i <= 10; i++) {
            Location at = p.getLocation().add(step.clone().multiply(i));
            p.getWorld().spawnParticle(Particle.EXPLOSION, at, 1);
            for (Entity near : p.getWorld().getNearbyEntities(at, 1.5, 2, 1.5)) {
                if (near instanceof LivingEntity t && !(near instanceof ArmorStand) && !ally(p, near)
                        && hit.add(near.getUniqueId())) {
                    t.damage(7, p);
                    t.setVelocity(new Vector(0, 0.8, 0));
                }
            }
        }
    }

    // Hawkeye: heavy slowness narrows the view, which works as a zoom on Java
    private void zoom() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isSneaking() && held(p) == Weapon.HAWKEYE) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 10, 5, false, false));
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        Weapon w = typeOf(e.getBow());
        if (w == null || !(e.getEntity() instanceof Player p)) return;
        if (!mayUse(p, w)) {
            e.setCancelled(true);
            return;
        }
        if (w.cooldown == 0 || !p.isSneaking() || e.getForce() < 0.95f
                || !(e.getProjectile() instanceof AbstractArrow arrow)) return;
        long left = cooldowns.getOrDefault(slot(p, w), 0L) - System.currentTimeMillis();
        if (left > 0) {
            p.sendActionBar(Component.text(w.title + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        cooldowns.put(slot(p, w), System.currentTimeMillis() + w.cooldown * 1000L);
        arrow.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, w.name());
        if (w == Weapon.HOMING) home(p, arrow);
        if (w == Weapon.TRIPLE) {
            for (double angle : new double[]{-0.15, 0.15}) {
                Arrow extra = p.launchProjectile(Arrow.class, arrow.getVelocity().rotateAroundY(angle));
                extra.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            }
        }
    }

    // Turns only a little each tick, so it can still be dodged
    private void home(Player p, AbstractArrow arrow) {
        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (++ticks > 60 || arrow.isDead() || arrow.isInBlock()) {
                    cancel();
                    return;
                }
                LivingEntity target = null;
                double best = Double.MAX_VALUE;
                for (LivingEntity t : enemies(p, arrow, 6)) {
                    double d = t.getLocation().distanceSquared(arrow.getLocation());
                    if (d < best && p.hasLineOfSight(t)) {
                        best = d;
                        target = t;
                    }
                }
                if (target == null) return;
                Vector v = arrow.getVelocity();
                double speed = v.length();
                Vector want = target.getEyeLocation().toVector().subtract(arrow.getLocation().toVector()).normalize();
                arrow.setVelocity(v.normalize().multiply(0.8).add(want.multiply(0.2)).normalize().multiply(speed));
            }
        }.runTaskTimer(plugin, 2L, 1L);
    }

    @EventHandler
    public void onArrowHit(ProjectileHitEvent e) {
        String type = e.getEntity().getPersistentDataContainer().get(typeKey, PersistentDataType.STRING);
        if (type == null || !(e.getEntity().getShooter() instanceof Player p)) return;
        e.getEntity().getPersistentDataContainer().remove(typeKey);
        Weapon w = Weapon.valueOf(type);
        Location at = e.getEntity().getLocation();
        LivingEntity target = e.getHitEntity() instanceof LivingEntity t && !ally(p, t) ? t : null;

        switch (w) {
            case BLAST -> {
                at.getWorld().spawnParticle(Particle.EXPLOSION, at, 6, 1, 1, 1);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
                for (LivingEntity t : enemies(p, e.getEntity(), 4)) t.damage(6, p); // no block damage
            }
            case WARP -> {
                Location to = at.clone().setDirection(p.getLocation().getDirection());
                if (to.getBlock().isPassable() && to.clone().add(0, 1, 0).getBlock().isPassable()) p.teleport(to);
                else p.sendActionBar(Component.text("No room to teleport there", NamedTextColor.RED));
            }
            case GRAPPLE -> {
                Vector pull = at.toVector().subtract(p.getLocation().toVector());
                leaping.add(p.getUniqueId());
                p.setVelocity(pull.normalize().multiply(Math.min(2.2, pull.length() / 8 + 0.5)).add(new Vector(0, 0.3, 0)));
                Bukkit.getScheduler().runTaskLater(plugin, () -> leaping.remove(p.getUniqueId()), 80L);
            }
            case ICE -> {
                if (target != null) freeze(target);
            }
            case TOXIC -> {
                if (target != null) target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 100, 1));
            }
            case STORM -> {
                at.getWorld().strikeLightningEffect(at);
                if (target != null) target.damage(6, p);
            }
            case FLOAT -> {
                if (target != null) target.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 40, 2));
            }
            default -> { }
        }
    }
}
