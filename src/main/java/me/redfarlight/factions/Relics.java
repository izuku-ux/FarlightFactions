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
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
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
    private final Map<UUID, Boolean> soaring = new HashMap<>(); // could already fly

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
        repeat(50, tick -> {
            if (tick % 5 != 0) return; // 10 waves of 10, to spare the server
            for (int i = 0; i < 10; i++) {
                Location from = at.clone().add(random.nextDouble(-10, 10), random.nextDouble(10, 18),
                        random.nextDouble(-10, 10));
                at.getWorld().spawn(from, TNTPrimed.class, tnt -> {
                    tnt.setSource(p);
                    tnt.setFuseTicks(random.nextInt(40, 70));
                    tnt.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, p.getUniqueId().toString());
                });
            }
        }, () -> { });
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
            Debris.boom(at, 8, 100);
            Debris.crater(p, at, 5);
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
        long until = System.currentTimeMillis() + 10_000;
        for (LivingEntity t : targets) {
            stopped.put(t.getUniqueId(), until);
            if (t instanceof Mob mob && mob.hasAI()) {
                mob.setAI(false);
                sleeping.add(mob);
            }
        }
        Map<Projectile, Vector> held = new HashMap<>();
        repeat(200, tick -> {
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

    // Follows the Mage for 7 seconds: hits enemies and strikes all over
    private boolean storm(Player p) {
        repeat(140, t -> {
            if (!p.isOnline() || p.isDead()) return;
            ThreadLocalRandom random = ThreadLocalRandom.current();
            if (t % 4 == 0) {
                Location spot = p.getLocation().add(random.nextDouble(-25, 25), 0, random.nextDouble(-25, 25));
                p.getWorld().strikeLightningEffect(p.getWorld().getHighestBlockAt(spot).getLocation().add(0.5, 1, 0.5));
            }
            if (t % 20 != 0) return;
            for (LivingEntity e : enemies(p, 25)) {
                if (mine(p, e)) continue;
                e.getWorld().strikeLightningEffect(e.getLocation());
                e.damage(4, p); // 2 hearts
            }
        }, () -> { });
        return true;
    }

    private boolean dragon(Player p) {
        boolean flew = p.getAllowFlight();
        soaring.put(p.getUniqueId(), flew);
        p.setAllowFlight(true);
        p.setVelocity(new Vector(0, 1.3, 0));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, 1f);
        repeat(200, t -> {
            if (!soaring.containsKey(p.getUniqueId()) || p.isDead()) return;
            if (t >= 15) { // hang in the air
                p.setGravity(false);
                p.setVelocity(new Vector());
                p.setFallDistance(0);
            }
            if (t % 5 != 0) return;
            var seen = p.getTargetBlockExact(50);
            if (seen == null) return;
            Location at = seen.getLocation().add(0.5, 1, 0.5);
            at.getWorld().spawnParticle(Particle.WITCH, at, 120, 2.5, 0.4, 2.5, 0);
            Vector line = at.toVector().subtract(p.getEyeLocation().toVector());
            for (double d = 0.1; d < 1; d += 0.05) {
                p.getWorld().spawnParticle(Particle.WITCH,
                        p.getEyeLocation().add(line.clone().multiply(d)), 3, 0.2, 0.2, 0.2, 0);
            }
            for (LivingEntity e : enemiesAt(p, at, 4)) {
                stopped.put(e.getUniqueId(), System.currentTimeMillis() + 2000);
                e.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 6));
                if (t % 10 == 0) e.damage(4, p);
            }
        }, () -> land(p));
        return true;
    }

    private void land(Player p) {
        Boolean flew = soaring.remove(p.getUniqueId());
        if (flew == null) return;
        p.setGravity(true);
        p.setAllowFlight(flew);
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 160, 0));
    }

    @EventHandler(ignoreCancelled = true)
    public void onSoaringDamage(EntityDamageEvent e) {
        if (soaring.containsKey(e.getEntity().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onSoaringShot(ProjectileHitEvent e) {
        if (e.getHitEntity() != null && soaring.containsKey(e.getHitEntity().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onSoaringQuit(PlayerQuitEvent e) {
        land(e.getPlayer());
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
        for (Mob mob : army) {
            mob.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 600, 1));
            mob.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 600, 1));
            var range = mob.getAttribute(Attribute.FOLLOW_RANGE);
            if (range != null) range.setBaseValue(128);
        }
        Map<Mob, Player> prey = new HashMap<>();
        repeat(600, t -> {
            if (t % 10 != 0) return;
            for (Mob mob : army) {
                if (mob.isDead()) continue;
                Player target = prey.get(mob);
                if (target == null || !huntable(target, mob)) { // lock on to the nearest enemy player
                    target = mob.getWorld().getPlayers().stream()
                            .filter(x -> !ally(p, x) && huntable(x, mob)
                                    && x.getLocation().distanceSquared(mob.getLocation()) < 40 * 40)
                            .min(Comparator.comparingDouble(x -> x.getLocation().distanceSquared(mob.getLocation())))
                            .orElse(null);
                    if (target != null) prey.put(mob, target);
                }
                if (target != null) {
                    if (target.getLocation().distanceSquared(mob.getLocation()) > 20 * 20) { // catch up
                        mob.teleport(target.getLocation().add(ThreadLocalRandom.current().nextDouble(-3, 3), 0,
                                ThreadLocalRandom.current().nextDouble(-3, 3)));
                    }
                    mob.setTarget(target);
                } else {
                    mob.setTarget(enemiesAt(p, mob.getLocation(), 16).stream()
                            .filter(x -> x instanceof Monster).findFirst().orElse(null));
                }
            }
        }, () -> {
            army.forEach(Entity::remove);
            minions.removeAll(army);
        });
        return true;
    }

    private boolean huntable(Player target, Mob mob) {
        return target.isOnline() && !target.isDead() && target.getWorld() == mob.getWorld()
                && target.getGameMode() == GameMode.SURVIVAL;
    }

    @EventHandler(ignoreCancelled = true)
    public void onDoomBlast(EntityExplodeEvent e) {
        if (e.getEntity() instanceof TNTPrimed && e.getEntity().getPersistentDataContainer().has(ownerKey)) {
            Debris.boom(e.getLocation(), 4, 3);
        }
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
        for (UUID id : new ArrayList<>(soaring.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) land(p);
        }
        minions.forEach(Entity::remove);
        new ArrayList<>(sleeping).forEach(this::wake);
    }
}
