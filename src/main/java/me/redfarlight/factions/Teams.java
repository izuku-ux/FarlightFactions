package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class Teams implements CommandExecutor, Listener {
    private static final int MAX_SIZE = 5;
    private static final long INVITE_MS = 60_000;
    private static final long TRUCE_MS = 5 * 60_000;

    private record Invite(UUID from, long expires) {}

    private final FarlightFactions plugin;
    private final File file;
    private final List<List<UUID>> teams = new ArrayList<>(); // first member is the leader
    private final Map<UUID, Invite> invites = new HashMap<>();
    private final Map<Set<UUID>, Long> truces = new HashMap<>();

    public Teams(FarlightFactions plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "teams.yml");
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        for (String key : yml.getKeys(false)) {
            List<UUID> team = new ArrayList<>();
            for (String id : yml.getStringList(key)) team.add(UUID.fromString(id));
            teams.add(team);
        }
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (int i = 0; i < teams.size(); i++) {
            yml.set("team" + i, teams.get(i).stream().map(UUID::toString).toList());
        }
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save teams: " + ex.getMessage());
        }
    }

    private List<UUID> teamOf(UUID id) {
        for (List<UUID> team : teams) if (team.contains(id)) return team;
        return null;
    }

    // Abilities and heals will use this later
    public boolean areTeammates(UUID a, UUID b) {
        List<UUID> team = teamOf(a);
        return team != null && team.contains(b);
    }

    // Teammates, or in the 5-minute truce after leaving
    public boolean allied(UUID a, UUID b) {
        // Newbie protection also stops abilities from touching them, both ways
        if (!a.equals(b) && (Newbie.isProtected(a) || Newbie.isProtected(b))) return true;
        return areTeammates(a, b) || truces.getOrDefault(Set.of(a, b), 0L) > System.currentTimeMillis();
    }

    private static void say(Player p, String text, NamedTextColor color) {
        p.sendMessage(Component.text(text, color));
    }

    private static String nameOf(UUID id) {
        String name = Bukkit.getOfflinePlayer(id).getName();
        return name == null ? "unknown" : name;
    }

    private void remove(List<UUID> team, UUID id) {
        team.remove(id);
        for (UUID other : team) truces.put(Set.of(id, other), System.currentTimeMillis() + TRUCE_MS);
        if (team.size() < 2) teams.remove(team);
        save();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        UUID me = p.getUniqueId();
        List<UUID> team = teamOf(me);
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "info";

        switch (sub) {
            case "invite" -> {
                Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : null;
                if (target == null || target == p) say(p, "Name another online player.", NamedTextColor.RED);
                else if (team != null && !team.get(0).equals(me)) say(p, "Only the leader can invite.", NamedTextColor.RED);
                else if (team != null && team.size() >= MAX_SIZE) say(p, "Your team is full.", NamedTextColor.RED);
                else if (teamOf(target.getUniqueId()) != null) say(p, "They are already in a team.", NamedTextColor.RED);
                else {
                    invites.put(target.getUniqueId(), new Invite(me, System.currentTimeMillis() + INVITE_MS));
                    say(p, "Invite sent to " + target.getName() + ".", NamedTextColor.GREEN);
                    say(target, p.getName() + " invited you. Type /team accept within 60 seconds.", NamedTextColor.GOLD);
                }
            }
            case "accept" -> {
                Invite invite = invites.remove(me);
                if (invite == null || invite.expires() < System.currentTimeMillis()) {
                    say(p, "You have no active invite.", NamedTextColor.RED);
                } else if (team != null) {
                    say(p, "Leave your team first.", NamedTextColor.RED);
                } else {
                    List<UUID> host = teamOf(invite.from());
                    if (host != null && (host.size() >= MAX_SIZE || !host.get(0).equals(invite.from()))) {
                        say(p, "That invite is no longer valid.", NamedTextColor.RED);
                        return true;
                    }
                    if (host == null) {
                        host = new ArrayList<>(List.of(invite.from()));
                        teams.add(host);
                    }
                    host.add(me);
                    save();
                    for (UUID id : host) {
                        Player member = Bukkit.getPlayer(id);
                        if (member != null) say(member, p.getName() + " joined the team.", NamedTextColor.GREEN);
                    }
                }
            }
            case "leave" -> {
                if (team == null) say(p, "You are not in a team.", NamedTextColor.RED);
                else {
                    remove(team, me);
                    say(p, "You left. No damage between you and old teammates for 5 minutes.", NamedTextColor.YELLOW);
                }
            }
            case "kick" -> {
                if (team == null || !team.get(0).equals(me)) say(p, "Only a team leader can kick.", NamedTextColor.RED);
                else {
                    UUID target = args.length < 2 ? null : team.stream()
                            .filter(id -> !id.equals(me) && nameOf(id).equalsIgnoreCase(args[1]))
                            .findFirst().orElse(null);
                    if (target == null) say(p, "That player is not in your team.", NamedTextColor.RED);
                    else {
                        remove(team, target);
                        say(p, "Kicked " + args[1] + ".", NamedTextColor.YELLOW);
                        Player kicked = Bukkit.getPlayer(target);
                        if (kicked != null) say(kicked, "You were kicked from the team.", NamedTextColor.RED);
                    }
                }
            }
            case "info" -> {
                if (team == null) say(p, "No team. Use /team invite <player>.", NamedTextColor.GRAY);
                else say(p, "Team (leader first): "
                        + String.join(", ", team.stream().map(Teams::nameOf).toList()), NamedTextColor.AQUA);
            }
            default -> say(p, "/team invite, accept, leave, kick, info", NamedTextColor.GRAY);
        }
        return true;
    }

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        if (!(e.getDamageSource().getCausingEntity() instanceof Player attacker) || attacker == victim) return;
        UUID a = attacker.getUniqueId(), b = victim.getUniqueId();
        Long truce = truces.get(Set.of(a, b));
        if (areTeammates(a, b) || (truce != null && truce > System.currentTimeMillis())) e.setCancelled(true);
    }
}
