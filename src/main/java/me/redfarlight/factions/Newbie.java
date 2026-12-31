package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Statistic;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PotionSplashEvent;

import java.util.UUID;

// First hour of playtime: no PvP in either direction
public class Newbie implements Listener, CommandExecutor {
    private static final int HOUR = 20 * 60 * 60; // ticks

    static boolean isProtected(Player p) {
        return p != null && p.getStatistic(Statistic.PLAY_ONE_MINUTE) < HOUR;
    }

    static boolean isProtected(UUID id) {
        return isProtected(Bukkit.getPlayer(id));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Entity cause = e.getDamageSource().getCausingEntity();
        if (cause == null) cause = e.getDamager();
        if (!(cause instanceof Player attacker) || attacker == victim) return;
        if (!isProtected(victim) && !isProtected(attacker)) return;
        e.setCancelled(true);
        attacker.sendActionBar(Component.text("Newbie protection: no PvP in the first hour", NamedTextColor.YELLOW));
    }

    @EventHandler
    public void onSplash(PotionSplashEvent e) {
        if (!(e.getPotion().getShooter() instanceof Player thrower)) return;
        for (LivingEntity hit : e.getAffectedEntities()) {
            if (hit != thrower && hit instanceof Player victim && (isProtected(thrower) || isProtected(victim))) {
                e.setIntensity(victim, 0);
            }
        }
    }

    // Ops, for testing: /newbie <reset|end> <player>
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Player target = args.length == 2 ? Bukkit.getPlayerExact(args[1]) : null;
        if (target == null || !(args[0].equalsIgnoreCase("reset") || args[0].equalsIgnoreCase("end"))) {
            sender.sendMessage("/newbie <reset|end> <online player>");
            return true;
        }
        boolean reset = args[0].equalsIgnoreCase("reset");
        target.setStatistic(Statistic.PLAY_ONE_MINUTE, reset ? 0 : HOUR);
        sender.sendMessage("Newbie protection " + (reset ? "restarted" : "ended") + " for " + target.getName());
        return true;
    }
}
