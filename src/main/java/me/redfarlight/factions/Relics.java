package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Mage relic powers
public class Relics implements Listener {
    private final FarlightFactions plugin;
    private final Teams teams;
    private final NamespacedKey ownerKey;
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Map<UUID, Long> stopped = new HashMap<>();
    private final Set<Mob> sleeping = new HashSet<>();
    private final Set<Mob> minions = new HashSet<>();
    private int souls;

    public Relics(FarlightFactions plugin, Teams teams) {
        this.plugin = plugin;
        this.teams = teams;
        this.ownerKey = new NamespacedKey(plugin, "summoner");
    }

    public void use(Player p, Weapon w) {
        String id = p.getUniqueId() + ":" + w.name();
        long left = cooldowns.getOrDefault(id, 0L) - System.currentTimeMillis();
        if (left > 0) {
            p.sendActionBar(Component.text(w.title + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED));
            return;
        }
        int seconds = switch (w) {
            case DOOM -> doom(p) ? 60 : 0;
            case BLACKHOLE -> blackHole(p) ? 90 : 0;
            case TIMESTOP -> timeStop(p) ? 120 : 0;
            case DRAGON -> dragon(p) ? 90 : 0;
            case UNDEAD -> undead(p) ? 180 : 0;
            case SOULSWAP -> soulSwap(p) ? 90 : 0;
            case STORM -> storm(p) ? 120 : 0;
            default -> 0;
        };
        if (seconds == 0) return; // nothing happened, so no cooldown
        cooldowns.put(id, System.currentTimeMillis() + seconds * 1000L);
        p.sendActionBar(Component.text(w.title + "!", NamedTextColor.GOLD));
    }

    private boolean ally(Player p, Entity e) {
        return e == p || (e instanceof Player other && teams.allied(p.getUniqueId(), other.getUniqueId()));
    }

    private List<LivingEntity> enemies(Player p, double range) {
        List<LivingEntity> found = new ArrayList<>();
        for (Entity near : p.getNearbyEntities(range, range, range)) {
            if (near instanceof LivingEntity t && !(near instanceof ArmorStand) && !ally(p, near)) found.add(t);
        }
        return found;
    }

    private Location aim(Player p, int range) {
        var block = p.getTargetBlockExact(range);
        if (block == null) {
            p.sendActionBar(Component.text("Look at a block within " + range + " blocks", NamedTextColor.RED));
            return null;
        }
        return block.getLocation().add(0.5, 1, 0.5);
    }

    private List<LivingEntity> enemiesAt(Player p, Location at, double range) {
        List<LivingEntity> found = new ArrayList<>();
        for (Entity near : at.getWorld().getNearbyEntities(at, range, range, range)) {
            if (near instanceof LivingEntity t && !(near instanceof ArmorStand) && !ally(p, near) && !mine(p, near)) {
                found.add(t);
            }
        }
        return found;
    }

    // Runs "step" every tick for "length" ticks
    private void repeat(int length, java.util.function.IntConsumer step, Runnable end) {
        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (ticks >= length) {
                    cancel();
                    end.run();
                    return;
                }
                step.accept(ticks++);
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private boolean doom(Player p) {
        Location at = aim(p, 40);
        if (at == null) return false;
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < 25; i++) {
            Location from = at.clone().add(random.nextDouble(-8, 8), random.nextDouble(10, 15), random.nextDouble(-8, 8));
            at.getWorld().spawn(from, TNTPrimed.class, tnt -> {
                tnt.setSource(p);
                tnt.setFuseTicks(random.nextInt(40, 70));
                tnt.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, p.getUniqueId().toString());
            });
        }
        return true;
    }

    private boolean blackHole(Player p) {
        Location at = aim(p, 30);
        if (at == null) return false;
        at.add(0, 1, 0);
        repeat(100, t -> {
            at.getWorld().spawnParticle(Particle.PORTAL, at, 40, 0.5, 0.5, 0.5, 2);
            for (LivingEntity e : enemiesAt(p, at, 10)) {
                Vector in = at.toVector().subtract(e.getLocation().toVector());
                if (in.lengthSquared() > 1) e.setVelocity(in.normalize().multiply(0.45));
            }
        }, () -> {
            at.getWorld().spawnParticle(Particle.EXPLOSION, at, 10, 2, 1, 2);
            at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
            for (LivingEntity e : enemiesAt(p, at, 6)) {
                e.damage(10, p);
                e.setVelocity(new Vector(0, 1.4, 0));
            }
        });
        return true;
    }

    private boolean timeStop(Player p) {
        Location centre = p.getLocation();
        List<LivingEntity> targets = enemiesAt(p, centre, 10);
        long until = System.currentTimeMillis() + 4000;
        for (LivingEntity t : targets) {
            stopped.put(t.getUniqueId(), until);
            if (t instanceof Mob mob && mob.hasAI()) {
                mob.setAI(false);
                sleeping.add(mob);
            }
        }
        Map<Projectile, Vector> held = new HashMap<>();
        repeat(80, tick -> {
            if (tick % 5 == 0) centre.getWorld().spawnParticle(Particle.END_ROD, centre, 40, 6, 2, 6, 0);
            for (Entity near : centre.getWorld().getNearbyEntities(centre, 10, 10, 10)) {
                if (!(near instanceof Projectile shot) || held.containsKey(shot)) continue;
                if (shot.getShooter() instanceof Player shooter && ally(p, shooter)) continue;
                if (shot instanceof AbstractArrow arrow && arrow.isInBlock()) continue;
                held.put(shot, shot.getVelocity());
                shot.setGravity(false);
            }
            held.keySet().forEach(shot -> shot.setVelocity(new Vector()));
        }, () -> {
            held.forEach((shot, velocity) -> {
                shot.setGravity(true);
                shot.setVelocity(velocity);
            });
            targets.forEach(this::wake);
        });
        return true;
    }

    private void wake(LivingEntity t) {
        if (t instanceof Mob mob && sleeping.remove(mob)) mob.setAI(true);
    }

    private boolean isStopped(Entity e) {
        return stopped.getOrDefault(e.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    @EventHandler
    public void onStoppedMove(PlayerMoveEvent e) {
        if (e.hasChangedPosition() && isStopped(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void onStoppedUse(PlayerInteractEvent e) {
        if (isStopped(e.getPlayer())) e.setCancelled(true);
    }

    // Follows the Mage: one strike a second for five seconds
    private boolean storm(Player p) {
        repeat(100, t -> {
            if (t % 20 != 0 || !p.isOnline() || p.isDead()) return;
            for (LivingEntity e : enemies(p, 10)) {
                if (mine(p, e)) continue;
                e.getWorld().strikeLightningEffect(e.getLocation());
                e.damage(3, p);
            }
        }, () -> { });
        return true;
    }

    private boolean dragon(Player p) {
        p.setVelocity(new Vector(0, 1.6, 0));
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 200, 0));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || p.isDead()) return;
            var seen = p.getTargetBlockExact(40);
            Location at = seen != null ? seen.getLocation().add(0.5, 1, 0.5)
                    : p.getWorld().getHighestBlockAt(p.getLocation()).getLocation().add(0.5, 1, 0.5);
            at.getWorld().playSound(at, Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, 1f);
            repeat(100, t -> {
                if (t % 5 == 0) at.getWorld().spawnParticle(Particle.WITCH, at, 150, 4, 0.5, 4, 0);
                if (t % 10 == 0) enemiesAt(p, at, 7).forEach(e -> e.damage(4, p));
            }, () -> { });
        }, 20L);
        return true;
    }

    private boolean undead(Player p) {
        List<Mob> army = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            Location at = p.getLocation().add(2 * Math.cos(i * Math.PI * 2 / 9), 0, 2 * Math.sin(i * Math.PI * 2 / 9));
            if (!at.getBlock().isPassable()) at = p.getLocation();
            Class<? extends Mob> type = i % 3 == 0 ? Zombie.class : i % 3 == 1 ? Skeleton.class : WitherSkeleton.class;
            army.add(p.getWorld().spawn(at, type, mob -> {
                mob.setPersistent(false);
                mob.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, p.getUniqueId().toString());
                if (mob instanceof Zombie zombie) zombie.setAdult();
                var gear = mob.getEquipment();
                gear.setHelmet(new ItemStack(Material.NETHERITE_HELMET));
                gear.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
                gear.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));
                gear.setBoots(new ItemStack(Material.NETHERITE_BOOTS));
                gear.setItemInMainHand(new ItemStack(mob instanceof Zombie ? Material.IRON_SWORD
                        : mob instanceof WitherSkeleton ? Material.STONE_SWORD : Material.BOW));
                gear.setLeggingsDropChance(0);
                gear.setBootsDropChance(0);
                gear.setHelmetDropChance(0);
                gear.setChestplateDropChance(0);
                gear.setItemInMainHandDropChance(0);
            }));
        }
        minions.addAll(army);
        repeat(600, t -> {
            if (t % 20 != 0) return;
            for (Mob mob : army) {
                if (mob.isDead()) continue;
                LivingEntity best = null;
                double near = Double.MAX_VALUE;
                for (LivingEntity e : enemiesAt(p, mob.getLocation(), 16)) {
                    if (!(e instanceof Player || e instanceof Monster)) continue;
                    if (e instanceof Player other && other.getGameMode() != GameMode.SURVIVAL) continue;
                    double d = e.getLocation().distanceSquared(mob.getLocation());
                    if (d < near) {
                        near = d;
                        best = e;
                    }
                }
                mob.setTarget(best);
            }
        }, () -> {
            army.forEach(Entity::remove);
            minions.removeAll(army);
        });
        return true;
    }

    // True if the entity is one of this player's summons
    private boolean mine(Player p, Entity e) {
        return p.getUniqueId().toString().equals(e.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING));
    }

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent e) {
        String owner = e.getEntity().getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (owner == null || !(e.getTarget() instanceof LivingEntity target)) return;
        if (friendly(UUID.fromString(owner), target)) e.setCancelled(true);
    }

    private boolean friendly(UUID owner, Entity e) {
        if (owner.toString().equals(e.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING))) return true;
        return e instanceof Player other && (other.getUniqueId().equals(owner)
                || teams.allied(owner, other.getUniqueId()));
    }

    @EventHandler
    public void onMinionDeath(EntityDeathEvent e) {
        if (e.getEntity() instanceof Mob mob && minions.contains(mob)) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    // Time-stopped players can't hit; your TNT and army never hurt your team
    @EventHandler(ignoreCancelled = true)
    public void onRelicDamage(EntityDamageByEntityEvent e) {
        if (isStopped(e.getDamager())) {
            e.setCancelled(true);
            return;
        }
        Entity source = e.getDamageSource().getCausingEntity();
        for (Entity from : new Entity[]{e.getDamager(), source}) {
            if (from == null) continue;
            String owner = from.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
            if (owner != null && friendly(UUID.fromString(owner), e.getEntity())) e.setCancelled(true);
        }
    }

    private boolean soulSwap(Player p) {
        if (!(p.getTargetEntity(20) instanceof LivingEntity target) || target instanceof ArmorStand || ally(p, target)) {
            p.sendActionBar(Component.text("No enemy in sight", NamedTextColor.RED));
            return false;
        }
        Location mineAt = p.getLocation();
        Location theirs = target.getLocation();
        p.teleport(theirs);
        target.teleport(mineAt);
        AttributeInstance own = p.getAttribute(Attribute.MAX_HEALTH);
        AttributeInstance other = target.getAttribute(Attribute.MAX_HEALTH);
        if (own == null || other == null) return true;
        double amount = Math.max(0, Math.min(8, other.getValue() - 2));
        NamespacedKey soul = new NamespacedKey(plugin, "soul_" + (++souls));
        other.addTransientModifier(new AttributeModifier(soul, -amount, AttributeModifier.Operation.ADD_NUMBER));
        own.addTransientModifier(new AttributeModifier(soul, amount, AttributeModifier.Operation.ADD_NUMBER));
        if (target.getHealth() > other.getValue()) target.setHealth(other.getValue());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            other.removeModifier(soul);
            own.removeModifier(soul);
            if (p.isOnline() && p.getHealth() > own.getValue()) p.setHealth(own.getValue());
        }, 400L);
        return true;
    }

    public void clearAll() {
        minions.forEach(Entity::remove);
        new ArrayList<>(sleeping).forEach(this::wake);
    }
}
