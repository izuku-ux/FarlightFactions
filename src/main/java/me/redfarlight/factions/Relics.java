package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.*;

// Mage relic powers. use() returns false if nothing happened, so no cooldown is wasted
public class Relics implements Listener {
    private final FarlightFactions plugin;
    private final Teams teams;
    private final Armour armour;
    private final Set<Block> webs = new HashSet<>();

    public Relics(FarlightFactions plugin, Teams teams, Armour armour) {
        this.plugin = plugin;
        this.teams = teams;
        this.armour = armour;
    }

    public boolean use(Player p, Weapon w) {
        return switch (w) {
            case LIFE -> life(p);
            case SPACE -> space(p);
            case TIME -> time(p);
            case NATURE -> nature(p);
            case WARD -> ward(p);
            case SIGHT -> sight(p);
            default -> false;
        };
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

    private boolean life(Player p) {
        List<Player> healed = new ArrayList<>(List.of(p));
        for (Entity near : p.getNearbyEntities(8, 4, 8)) {
            if (near instanceof Player other && teams.areTeammates(p.getUniqueId(), other.getUniqueId())) healed.add(other);
        }
        for (Player t : healed) {
            if (t.isDead()) continue;
            var max = t.getAttribute(Attribute.MAX_HEALTH);
            if (max != null) t.setHealth(Math.min(max.getValue(), t.getHealth() + 8));
            t.getWorld().spawnParticle(Particle.HEART, t.getLocation().add(0, 2, 0), 5, 0.4, 0.3, 0.4);
        }
        return true;
    }

    private boolean space(Player p) {
        if (p.getTargetEntity(20) instanceof Player mate && teams.areTeammates(p.getUniqueId(), mate.getUniqueId())) {
            mate.teleport(p.getLocation());
            return true;
        }
        Vector step = p.getLocation().getDirection();
        Location best = null;
        for (int i = 1; i <= 8; i++) {
            Location to = p.getLocation().add(step.clone().multiply(i));
            if (!to.getBlock().isPassable() || !to.clone().add(0, 1, 0).getBlock().isPassable()) break;
            best = to;
        }
        if (best == null) {
            p.sendActionBar(Component.text("No room to teleport", NamedTextColor.RED));
            return false;
        }
        p.teleport(best);
        p.setFallDistance(0);
        p.getWorld().playSound(best, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
        return true;
    }

    private boolean time(Player p) {
        for (LivingEntity t : enemies(p, 8)) {
            t.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 2));
        }
        p.getWorld().spawnParticle(Particle.ENCHANT, p.getLocation(), 200, 4, 1, 4, 0.1);
        return true;
    }

    private boolean nature(Player p) {
        List<LivingEntity> targets = enemies(p, 8);
        if (targets.isEmpty()) {
            p.sendActionBar(Component.text("No enemies in range", NamedTextColor.RED));
            return false;
        }
        List<Block> placed = new ArrayList<>();
        for (LivingEntity t : targets) {
            for (int y = 0; y <= 1; y++) {
                Block b = t.getLocation().add(0, y, 0).getBlock();
                if (!b.getType().isAir()) continue; // never overwrite builds
                b.setType(Material.COBWEB, false);
                webs.add(b);
                placed.add(b);
            }
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> placed.forEach(this::clear), 100L);
        return true;
    }

    private void clear(Block b) {
        if (webs.remove(b) && b.getType() == Material.COBWEB) b.setType(Material.AIR, false);
    }

    public void clearAll() {
        new ArrayList<>(webs).forEach(this::clear);
    }

    private boolean ward(Player p) {
        Location centre = p.getLocation().add(0, 1, 0);
        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                if (++ticks > 120) {
                    cancel();
                    return;
                }
                for (Entity near : centre.getWorld().getNearbyEntities(centre, 5, 5, 5)) {
                    if (!(near instanceof AbstractArrow arrow) || arrow.isInBlock()) continue;
                    if (arrow.getShooter() instanceof Player shooter && ally(p, shooter)) continue;
                    if (arrow instanceof Trident) {
                        // Bounce tridents, so nobody loses theirs
                        Vector out = arrow.getLocation().toVector().subtract(centre.toVector());
                        if (arrow.getVelocity().dot(out) < 0) arrow.setVelocity(arrow.getVelocity().multiply(-0.3));
                    } else {
                        arrow.remove();
                    }
                }
                if (ticks % 5 != 0) return;
                for (int i = 0; i < 32; i++) {
                    double angle = i * Math.PI / 16;
                    for (double height = 0; height <= 1.2; height += 0.4) {
                        centre.getWorld().spawnParticle(Particle.END_ROD, centre.clone().add(
                                5 * Math.cos(height) * Math.cos(angle), 5 * Math.sin(height),
                                5 * Math.cos(height) * Math.sin(angle)), 1, 0, 0, 0, 0);
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
        return true;
    }

    private boolean sight(Player p) {
        for (LivingEntity t : enemies(p, 30)) {
            if (t instanceof Player other) armour.reveal(other);
            t.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 120, 0));
        }
        return true;
    }

    // Temporary webs never drop string
    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (webs.remove(e.getBlock())) e.setDropItems(false);
    }

    @EventHandler
    public void onFlow(BlockFromToEvent e) {
        if (webs.contains(e.getToBlock())) e.setCancelled(true);
    }

    @EventHandler
    public void onPush(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(webs::contains)) e.setCancelled(true);
    }

    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(webs::contains);
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(webs::contains);
    }
}
