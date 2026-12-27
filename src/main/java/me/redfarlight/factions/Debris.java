package me.redfarlight.factions;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.TileState;
import org.bukkit.entity.FallingBlock;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.concurrent.ThreadLocalRandom;

// Flying blocks (just for show) and protected block breaking
public class Debris implements Listener {
    private static final String TAG = "farlight_debris";
    private static JavaPlugin plugin;

    public Debris(JavaPlugin owner) {
        plugin = owner;
    }

    // Copies of the ground fly out; the real ground is left alone
    static void boom(Location centre, double radius, int count) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        World world = centre.getWorld();
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble(Math.PI * 2), distance = random.nextDouble(1, radius);
            Location at = centre.clone().add(Math.cos(angle) * distance, 2, Math.sin(angle) * distance);
            Block ground = at.getBlock();
            for (int d = 0; d < 6 && !ground.getType().isSolid(); d++) ground = ground.getRelative(0, -1, 0);
            if (!ground.getType().isSolid()) continue;
            FallingBlock block = world.spawnFallingBlock(ground.getLocation().add(0.5, 1.1, 0.5), ground.getBlockData());
            block.addScoreboardTag(TAG);
            block.setDropItem(false);
            block.setHurtEntities(false);
            block.setVelocity(new Vector(Math.cos(angle) * random.nextDouble(0.2, 0.7),
                    random.nextDouble(0.4, 1.1), Math.sin(angle) * random.nextDouble(0.2, 0.7)));
            Bukkit.getScheduler().runTaskLater(plugin, block::remove, 60L);
        }
    }

    // False for bedrock, obsidian, containers and Forges
    static boolean breakable(Player p, Block block) {
        float hardness = block.getType().getHardness();
        if (block.getType().isAir() || block.isLiquid() || hardness < 0 || hardness >= 50
                || block.getState() instanceof TileState || Tag.ANVIL.isTagged(block.getType())) return false;
        BlockBreakEvent event = new BlockBreakEvent(block, p);
        Bukkit.getPluginManager().callEvent(event);
        return !event.isCancelled();
    }

    static void crater(Player p, Location centre, int radius) {
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x * x + y * y + z * z > radius * radius) continue;
                    Block block = centre.clone().add(x, y, z).getBlock();
                    if (breakable(p, block)) block.setType(Material.AIR);
                }
            }
        }
    }

    @EventHandler
    public void onLand(EntityChangeBlockEvent e) {
        if (!e.getEntity().getScoreboardTags().contains(TAG)) return;
        e.setCancelled(true);
        e.getEntity().remove();
    }
}
