package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.enchantments.Enchantment;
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
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareGrindstoneEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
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
import java.util.concurrent.ThreadLocalRandom;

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
    private final Map<UUID, Long> lastSneak = new HashMap<>();
    private final Map<UUID, UUID> gripped = new HashMap<>(); // victim -> mace holder
    private final Map<UUID, Long> frozen = new HashMap<>();
    private final Set<UUID> leaping = new HashSet<>();

    public Legendary(FarlightFactions plugin, Teams teams) {
        this.plugin = plugin;
        this.teams = teams;
        this.key = new NamespacedKey(plugin, "meteor_mace");
        this.file = new File(plugin.getDataFolder(), "legendaries.yml");
        this.typeKey = new NamespacedKey(plugin, "weapon");
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        var crafted = yml.getConfigurationSection("armour");
        if (crafted != null) {
            for (String id : crafted.getKeys(false)) armourSets.put(id, crafted.getInt(id));
        }
        var section = yml.getConfigurationSection("issued");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                Weapon w = Weapon.named(section.getString(id));
                if (w != null) issued.put(id, w);
            }
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        issued.forEach((id, w) -> yml.set("issued." + id, w.name()));
        armourSets.forEach((id, n) -> yml.set("armour." + id, n));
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
    private final Map<String, Integer> armourSets = new HashMap<>(); // sets each player has forged
    private final Map<String, Long> procs = new HashMap<>();
    private final Map<String, Integer> choice = new HashMap<>();

    public int armourSets(UUID player) {
        return armourSets.getOrDefault(player.toString(), 0);
    }

    public void addArmourSets(UUID player, int change) {
        armourSets.put(player.toString(), Math.max(0, armourSets(player) + change));
        save();
    }

    public void setRelics(Relics relics) {
        this.relics = relics;
    }

    public Weapon typeOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        var data = item.getItemMeta().getPersistentDataContainer();
        if (!data.has(key)) return null;
        String type = data.get(typeKey, PersistentDataType.STRING);
        return type == null ? null : Weapon.named(type);
    }

    // Items from older versions no longer count
    public boolean isLegendary(ItemStack item) {
        return typeOf(item) != null;
    }

    // Keeps any enchantments from the item used to forge it
    public List<ItemStack> create(Weapon w, ItemStack base) {
        List<ItemStack> made = new ArrayList<>();
        if (w.isArmour()) {
            // The item put in the Forge decides which piece comes out
            String part = base.getType().name().substring("DIAMOND_".length()).toLowerCase();
            made.add(piece(w, base.getType(),
                    "Farlight " + Character.toUpperCase(part.charAt(0)) + part.substring(1), base));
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
        if (w.isArmour()) Models.armour(meta, material);
        else Models.apply(meta, Models.name(w));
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

    boolean mayUse(Entity e, Weapon w) {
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

    private static String slot(Player p, Power power) {
        return p.getUniqueId() + ":" + power.name();
    }

    private boolean buffed(Player p, Power power) {
        return buffs.getOrDefault(slot(p, power), 0L) > System.currentTimeMillis();
    }

    private void buff(Player p, Power power, int seconds) {
        buffs.put(slot(p, power), System.currentTimeMillis() + seconds * 1000L);
    }

    // Rolls an on-hit effect, then puts it on cooldown
    private boolean proc(Player p, String name, double chance, int seconds) {
        String id = p.getUniqueId() + ":" + name;
        long now = System.currentTimeMillis();
        if (now < procs.getOrDefault(id, 0L) || ThreadLocalRandom.current().nextDouble() >= chance) return false;
        procs.put(id, now + seconds * 1000L);
        return true;
    }

    private List<Power> powers(Weapon w) {
        return Arrays.stream(Power.values()).filter(x -> x.weapon == w).toList();
    }

    private Power power(Player p, Weapon w) {
        return powers(w).get(choice.getOrDefault(p.getUniqueId() + ":" + w.name(), 0));
    }

    // Each weapon type remembers its own choice
    void cycle(Player p, Weapon w) {
        String id = p.getUniqueId() + ":" + w.name();
        choice.put(id, (choice.getOrDefault(id, 0) + 1) % powers(w).size());
        show(p, power(p, w));
    }

    private void show(Player p, Power power) {
        long left = cooldowns.getOrDefault(slot(p, power), 0L) - System.currentTimeMillis();
        p.sendActionBar(left > 0
                ? Component.text(power.title + " (" + (left / 1000 + 1) + "s)", NamedTextColor.RED)
                : Component.text(power.title, NamedTextColor.GOLD));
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

        // Reflect: the victim is parrying
        if (e.getEntity() instanceof Player victim && e.getDamager() instanceof LivingEntity attacker
                && held(victim) == Weapon.SWORD && buffed(victim, Power.MIRROR)) {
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
        boolean direct = e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK;

        if (w == Weapon.SWORD) {
            if (p.getHealth() <= 8) e.setDamage(e.getDamage() * 1.5);
            p.heal(e.getFinalDamage() * 0.15);
            if (direct && proc(p, "poison", 0.35, 8)) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 80, 1));
            }
            if (direct && proc(p, "wither", 0.30, 10)) {
                target.addPotionEffect(new PotionEffect(PotionEffectType.WITHER, 60, 1));
            }
        }
        if (w == Weapon.MACE && direct) {
            target.getWorld().strikeLightningEffect(target.getLocation()); // every hit, no fire
            e.setDamage(e.getDamage() + 4); // 2 hearts
            if (proc(p, "freeze", 0.25, 20)) freeze(target, 30);
        }
        if (w == Weapon.AXE) {
            if (buffed(p, Power.SKY) && p.getFallDistance() > 1.5f) { // same idea as a mace smash
                double fall = p.getFallDistance();
                double extra = fall <= 3 ? fall * 4 : fall <= 8 ? 12 + (fall - 3) * 2 : 22 + (fall - 8);
                e.setDamage(e.getDamage() + Math.min(extra, 30));
                p.setFallDistance(0);
                p.getWorld().playSound(target.getLocation(), Sound.ITEM_MACE_SMASH_GROUND, 1f, 1f);
            }
            if (buffed(p, Power.BREAKER) && target instanceof Player other) other.setCooldown(Material.SHIELD, 580); // 29s
            if (buffed(p, Power.STUN)) {
                freeze(target, 100);
                buffs.remove(slot(p, Power.STUN));
            }
        }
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
        if (e.getHand() != EquipmentSlot.HAND) return;
        Weapon w = typeOf(e.getItem());
        if (w == null) return;
        Player p = e.getPlayer();
        boolean right = e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK;
        boolean left = e.getAction() == Action.LEFT_CLICK_AIR || e.getAction() == Action.LEFT_CLICK_BLOCK;
        if (right && w.isRelic()) e.setUseItemInHand(Event.Result.DENY);
        if (!p.isSneaking() || !mayUse(p, w) || w.isArmour()) return;
        if (left && !w.isRelic()) cycle(p, w);
        if (!right || w == Weapon.BOW) return;
        e.setUseInteractedBlock(Event.Result.DENY); // don't strip logs while using a power
        cast(p, w);
    }

    // Bedrock players: double-tap sneak uses the selected power
    @EventHandler
    public void onDoubleSneak(PlayerToggleSneakEvent e) {
        Player p = e.getPlayer();
        if (!e.isSneaking() || p.getUniqueId().getMostSignificantBits() != 0) return; // Floodgate IDs
        long now = System.currentTimeMillis();
        boolean twice = now - lastSneak.getOrDefault(p.getUniqueId(), 0L) < 500;
        lastSneak.put(p.getUniqueId(), now);
        if (!twice) return;
        Weapon w = typeOf(p.getInventory().getItemInMainHand());
        if (w == null || w == Weapon.BOW || w.isArmour() || !mayUse(p, w)) return;
        lastSneak.remove(p.getUniqueId());
        cast(p, w);
    }

    private void cast(Player p, Weapon w) {
        if (w.isRelic()) {
            long carried = Arrays.stream(p.getInventory().getContents())
                    .map(this::typeOf).filter(x -> x != null && x.isRelic()).count();
            if (carried > 2) {
                p.sendActionBar(Component.text("You can only carry 2 relics", NamedTextColor.RED));
                return;
            }
            relics.use(p, w);
            return;
        }

        Power power = power(p, w);
        if (cooling(p, power)) return;
        if (power == Power.SHADOW && !shadowStep(p)) return; // no target, no cooldown
        if (power == Power.THROW && !throwAxe(p)) return;
        cooldowns.put(slot(p, power), System.currentTimeMillis() + power.cooldown * 1000L);
        p.sendActionBar(Component.text(power.title + "!", NamedTextColor.GOLD));

        switch (power) {
            case LEAP -> leap(p);
            case PULL -> grip(p);
            case BLOCK -> {
                for (LivingEntity t : enemies(p, p, 6)) {
                    if (!(t instanceof Player other)) continue;
                    other.setCooldown(Material.SHIELD, 120);
                    other.setCooldown(Material.ENDER_PEARL, 120);
                }
            }
            case DASH -> dash(p);
            case MIRROR -> buff(p, power, 3);
            case SKY -> {
                buff(p, power, 30);
                p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 600, 3));
            }
            case BREAKER, STUN -> buff(p, power, 8);
            case BERSERK -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 2400, 1));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 2400, 1));
            }
            case EARTH -> earthSplit(p);
            case QUAKE -> {
                Debris.boom(p.getLocation(), 9, 120);
                slam(p);
            }
            default -> { }
        }
    }

    private boolean cooling(Player p, Power power) {
        long left = cooldowns.getOrDefault(slot(p, power), 0L) - System.currentTimeMillis();
        if (left <= 0) return false;
        p.sendActionBar(Component.text(power.title + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
        return true;
    }

    // A legendary in the right anvil slot would be used up but still count
    @EventHandler
    public void onAnvil(PrepareAnvilEvent e) {
        if (isLegendary(e.getInventory().getItem(1))) e.setResult(null);
    }

    @EventHandler
    public void onGrindstone(PrepareGrindstoneEvent e) {
        ItemStack top = e.getInventory().getItem(0), bottom = e.getInventory().getItem(1);
        if (top != null && bottom != null && (isLegendary(top) || isLegendary(bottom))) e.setResult(null);
    }

    // Legendary armour stays diamond
    @EventHandler
    public void onSmithing(PrepareSmithingEvent e) {
        Weapon w = typeOf(e.getInventory().getItem(1));
        if (w != null && w.isArmour() && e.getResult() != null
                && e.getResult().getType().name().startsWith("NETHERITE_")) {
            e.setResult(null);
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

    // Bliss-style: a flat burst where you look, 2 hearts of true damage to anyone you pass through
    private void dash(Player p) {
        Vector push = p.getLocation().getDirection().multiply(2.6); // a burst wherever you look
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BREEZE_JUMP, 1.5f, 1f);
        Set<UUID> hit = new HashSet<>();
        leaping.add(p.getUniqueId()); // no fall damage afterwards
        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (++ticks > 6 || !p.isOnline() || p.isDead()) {
                    cancel();
                    if (p.isOnline()) p.setVelocity(p.getVelocity().multiply(0.35)); // crisp stop
                    Bukkit.getScheduler().runTaskLater(plugin, () -> leaping.remove(p.getUniqueId()), 60L);
                    return;
                }
                p.setVelocity(push);
                p.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, p.getLocation().add(0, 1, 0), 30, 0.4, 0.5, 0.4, 0.05);
                for (LivingEntity t : enemies(p, p, 2)) {
                    if (t instanceof Player other && (other.getGameMode() == org.bukkit.GameMode.CREATIVE
                            || other.getGameMode() == org.bukkit.GameMode.SPECTATOR)) continue;
                    if (!hit.add(t.getUniqueId())) continue;
                    t.damage(0.1, p); // gives you kill credit
                    if (!t.isDead()) t.setHealth(Math.max(0, t.getHealth() - 4));
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void leap(Player p) {
        leaping.add(p.getUniqueId());
        p.setVelocity(p.getLocation().getDirection().setY(0).multiply(0.6).add(new Vector(0, 1.1, 0)));

        new BukkitRunnable() {
            int ticks;
            double top = p.getLocation().getY();

            @Override
            public void run() {
                ticks++;
                top = Math.max(top, p.getLocation().getY());
                boolean landed = ticks > 8 && ((Entity) p).isOnGround();
                if (!p.isOnline() || p.isDead() || ticks > 100) {
                    end();
                } else if (landed) {
                    shockwave(p, top - p.getLocation().getY());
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

    private void shockwave(Player p, double fall) {
        double extra = fall <= 3 ? fall * 4 : fall <= 8 ? 12 + (fall - 3) * 2 : 22 + (fall - 8);
        int density = p.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.DENSITY);
        double damage = 6 + extra + density * 0.5 * fall;
        p.getWorld().spawnParticle(Particle.EXPLOSION, p.getLocation(), 30, 5, 0.3, 5);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.6f);
        Debris.boom(p.getLocation(), 10, 160);
        for (LivingEntity target : enemies(p, p, 10)) {
            target.damage(damage, p);
            Vector away = target.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
            if (away.lengthSquared() > 0.01) away.normalize();
            target.setVelocity(away.multiply(1.6).setY(0.8));
        }
    }

    // Gravity Pull: victims hang where the mace is pointing and can't do anything
    private void grip(Player p) {
        Map<LivingEntity, Boolean> held = new HashMap<>(); // victim -> could already fly
        for (LivingEntity t : enemies(p, p, 15)) {
            if (gripped.containsKey(t.getUniqueId())) continue;
            gripped.put(t.getUniqueId(), p.getUniqueId());
            boolean flew = t instanceof Player v && v.getAllowFlight();
            if (t instanceof Player v) v.setAllowFlight(true); // stops the server kicking them for flying
            held.put(t, flew);
        }
        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                boolean over = ++ticks > 600 || !p.isOnline() || p.isDead();
                Location point = p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(6));
                held.entrySet().removeIf(entry -> {
                    LivingEntity t = entry.getKey();
                    if (!over && t.isValid() && t.getWorld() == p.getWorld()) {
                        Vector pull = point.toVector().subtract(t.getLocation().toVector()).multiply(0.35);
                        if (pull.length() > 2) pull.normalize().multiply(2);
                        t.setVelocity(pull);
                        t.setFallDistance(0);
                        return false;
                    }
                    release(t, entry.getValue());
                    return true;
                });
                if (held.isEmpty()) cancel();
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void release(LivingEntity t, boolean flew) {
        gripped.remove(t.getUniqueId());
        if (t instanceof Player v) v.setAllowFlight(flew);
        leaping.add(t.getUniqueId()); // no fall damage from being dropped
        Bukkit.getScheduler().runTaskLater(plugin, () -> leaping.remove(t.getUniqueId()), 100L);
    }

    @EventHandler
    public void onGrippedUse(PlayerInteractEvent e) {
        if (gripped.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onGrippedHit(EntityDamageByEntityEvent e) {
        if (gripped.containsKey(e.getDamager().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onGrippedEat(PlayerItemConsumeEvent e) {
        if (gripped.containsKey(e.getPlayer().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onGrippedQuit(PlayerQuitEvent e) {
        if (gripped.remove(e.getPlayer().getUniqueId()) != null) e.getPlayer().setAllowFlight(
                e.getPlayer().getGameMode() == GameMode.CREATIVE);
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

    private void freeze(LivingEntity t, int ticks) {
        t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 6));
        frozen.put(t.getUniqueId(), System.currentTimeMillis() + ticks * 50L);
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

    // Breaks a trench: the block underfoot plus two above
    private void crack(Player p, Location at) {
        for (int y = -1; y <= 1; y++) {
            Block block = at.clone().add(0, y, 0).getBlock();
            float hardness = block.getType().getHardness();
            // Leaves bedrock, obsidian, chests and other containers, and anvils (Forges) alone
            if (block.getType().isAir() || block.isLiquid() || hardness < 0 || hardness >= 50
                    || block.getState() instanceof TileState || Tag.ANVIL.isTagged(block.getType())) continue;
            BlockBreakEvent event = new BlockBreakEvent(block, p); // lets protection plugins say no
            Bukkit.getPluginManager().callEvent(event);
            if (!event.isCancelled()) block.breakNaturally();
        }
    }

    private void earthSplit(Player p) {
        Vector step = p.getLocation().getDirection().setY(0).normalize();
        Set<UUID> hit = new HashSet<>();
        for (int i = 1; i <= 10; i++) {
            Location at = p.getLocation().add(step.clone().multiply(i));
            crack(p, at);
            Debris.boom(at, 2, 6);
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

    @EventHandler(ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        Weapon w = typeOf(e.getBow());
        if (w == null || !(e.getEntity() instanceof Player p)) return;
        if (!mayUse(p, w)) {
            e.setCancelled(true);
            return;
        }
        // Every shot fires the selected power
        if (w != Weapon.BOW || !(e.getProjectile() instanceof AbstractArrow arrow)) return;
        Power power = power(p, w);
        arrow.getPersistentDataContainer().set(typeKey, PersistentDataType.STRING, power.name());
        if (power == Power.HOMING) home(p, arrow);
        if (power == Power.TRIPLE) {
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
        Power power = Power.valueOf(type);
        Location at = e.getEntity().getLocation();
        LivingEntity target = e.getHitEntity() instanceof LivingEntity t && !ally(p, t) ? t : null;

        switch (power) {
            case BLAST -> {
                at.getWorld().spawnParticle(Particle.EXPLOSION, at, 6, 1, 1, 1);
                Debris.boom(at, 5, 60);
                at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
                for (LivingEntity t : enemies(p, e.getEntity(), 4)) later(t, p, 6); // no block damage
            }
            case WARP -> {
                Location to = at.clone().setDirection(p.getLocation().getDirection());
                if (to.getBlock().isPassable() && to.clone().add(0, 1, 0).getBlock().isPassable()) p.teleport(to);
                else p.sendActionBar(Component.text("No room to teleport there", NamedTextColor.RED));
            }
            case GRAPPLE -> grapple(p, at);
            case ICE -> {
                if (target != null) freeze(target, 160);
            }
            case TOXIC -> {
                if (target != null) target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 100, 1));
            }
            case STORM -> {
                at.getWorld().strikeLightningEffect(at);
                if (target != null) later(target, p, 6);
            }
            case FLOAT -> {
                if (target != null) target.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 100, 2));
            }
            default -> { }
        }
    }

    private void later(LivingEntity target, Player p, double damage) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!target.isDead()) target.damage(damage, p);
        }, 11L);
    }

    // Keeps pulling until you arrive, so one nudge can't get lost to ground friction
    private void grapple(Player p, Location hook) {
        leaping.add(p.getUniqueId());
        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (++ticks > 40 || !p.isOnline() || p.isDead() || p.getWorld() != hook.getWorld()
                        || p.getLocation().distanceSquared(hook) < 6) {
                    cancel();
                    Bukkit.getScheduler().runTaskLater(plugin, () -> leaping.remove(p.getUniqueId()), 60L);
                    return;
                }
                Vector pull = hook.toVector().subtract(p.getLocation().toVector()).normalize().multiply(1.2);
                if (ticks < 5) pull.setY(Math.max(pull.getY(), 0.45)); // get off the ground first
                p.setVelocity(pull);
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }
}
