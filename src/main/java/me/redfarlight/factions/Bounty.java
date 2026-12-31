package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class Bounty implements Listener, CommandExecutor {
    private static final String[] KINDS = {"diamonds", "steel", "war", "arcane"};

    private final FarlightFactions plugin;
    private final Teams teams;
    private final Shards shards;
    private final File file;
    private final YamlConfiguration yml;

    public Bounty(FarlightFactions plugin, Teams teams, Shards shards) {
        this.plugin = plugin;
        this.teams = teams;
        this.shards = shards;
        this.file = new File(plugin.getDataFolder(), "bounties.yml");
        this.yml = YamlConfiguration.loadConfiguration(file);
    }

    private void save() {
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save bounties: " + ex.getMessage());
        }
    }

    private static void error(Player p, String text) {
        p.sendMessage(Component.text(text, NamedTextColor.RED));
    }

    private String describe(String id) {
        List<String> parts = new ArrayList<>();
        for (String kind : KINDS) {
            int amount = yml.getInt(id + "." + kind);
            if (amount > 0) parts.add(amount + " " + (kind.equals("diamonds") ? kind : kind + " shards"));
        }
        return String.join(", ", parts);
    }

    private int total(String id) {
        int sum = 0;
        for (String kind : KINDS) sum += yml.getInt(id + "." + kind);
        return sum;
    }

    // /bounty list, or /bounty set <player> <amount> [diamonds|steel|war|arcane]
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1 && args[0].equalsIgnoreCase("list")) {
            if (yml.getKeys(false).isEmpty()) sender.sendMessage("There are no bounties yet.");
            yml.getKeys(false).stream().sorted((a, b) -> total(b) - total(a)).limit(10).forEach(id ->
                    sender.sendMessage(Component.text(yml.getString(id + ".name") + ": " + describe(id), NamedTextColor.GOLD)));
            return true;
        }
        if (!(sender instanceof Player p) || args.length < 3 || !args[0].equalsIgnoreCase("set")) {
            sender.sendMessage("/bounty set <player> <amount> [diamonds|steel|war|arcane]  or  /bounty list");
            return true;
        }
        OfflinePlayer target = Bukkit.getPlayerExact(args[1]);
        if (target == null) target = Bukkit.getOfflinePlayerIfCached(args[1]);
        String kind = args.length > 3 ? args[3].toLowerCase(Locale.ROOT) : "diamonds";
        int amount;
        try {
            amount = Integer.parseInt(args[2]);
        } catch (NumberFormatException ex) {
            error(p, "The amount must be a number.");
            return true;
        }
        int minimum = kind.equals("diamonds") ? 10 : 5;

        if (target == null) error(p, "That player hasn't joined this server.");
        else if (target.getUniqueId().equals(p.getUniqueId())) error(p, "You can't put a bounty on yourself.");
        else if (Newbie.isProtected(target.getPlayer())) error(p, "That player still has newbie protection.");
        else if (!Arrays.asList(KINDS).contains(kind)) error(p, "Choose diamonds, steel, war or arcane.");
        else if (amount < minimum) error(p, "The minimum is " + minimum + ".");
        else if (!pay(p, kind, amount)) error(p, "You don't have that many.");
        else {
            String id = target.getUniqueId().toString();
            yml.set(id + ".name", target.getName() == null ? args[1] : target.getName());
            yml.set(id + "." + kind, yml.getInt(id + "." + kind) + amount);
            save();
            Bukkit.broadcast(Component.text("BOUNTY: " + yml.getString(id + ".name") + " is worth "
                    + describe(id) + "!", NamedTextColor.GOLD));
        }
        return true;
    }

    // Takes the items from the player, only if they have enough
    private boolean pay(Player p, String kind, int amount) {
        if (kind.equals("diamonds")) {
            ItemStack wanted = new ItemStack(Material.DIAMOND);
            if (!p.getInventory().containsAtLeast(wanted, amount)) return false;
            wanted.setAmount(amount);
            p.getInventory().removeItem(wanted);
            return true;
        }
        Shards.Type type = Shards.Type.valueOf(kind.toUpperCase(Locale.ROOT));
        if (shards.count(p, type) < amount) return false;
        shards.take(p, type, amount);
        return true;
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();
        String id = victim.getUniqueId().toString();
        if (killer == null || killer == victim || !yml.contains(id)
                || teams.allied(killer.getUniqueId(), victim.getUniqueId())) return;

        String reward = describe(id);
        for (String kind : KINDS) {
            int left = yml.getInt(id + "." + kind);
            while (left > 0) {
                int stack = Math.min(left, 64);
                ItemStack item = kind.equals("diamonds") ? new ItemStack(Material.DIAMOND, stack)
                        : shards.create(Shards.Type.valueOf(kind.toUpperCase(Locale.ROOT)), stack);
                for (ItemStack rest : killer.getInventory().addItem(item).values()) {
                    killer.getWorld().dropItemNaturally(killer.getLocation(), rest);
                }
                left -= stack;
            }
        }
        yml.set(id, null);
        save();
        Bukkit.broadcast(Component.text(killer.getName() + " claimed the bounty on " + victim.getName()
                + ": " + reward, NamedTextColor.GOLD));
    }
}
