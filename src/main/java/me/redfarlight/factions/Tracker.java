package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

// /legendary: how many of each legendary exist
public class Tracker implements CommandExecutor {
    private final Legendary legendary;

    public Tracker(Legendary legendary) {
        this.legendary = legendary;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sender.sendMessage(Component.text("Legendaries forged", NamedTextColor.GOLD));
        for (Weapon w : Weapon.values()) {
            if (w.isArmour()) continue;
            int made = legendary.count(w);
            sender.sendMessage(Component.text(w.title + ": " + made + "/" + w.limit()
                    + (made >= w.limit() ? " (all taken)" : ""), made > 0 ? NamedTextColor.YELLOW : NamedTextColor.GRAY));
        }
        return true;
    }
}
