package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public class FarlightFactions extends JavaPlugin implements Listener {
    private static final int MAX_CHANGES = 3;
    private static final long COOLDOWN_MS = 24L * 60 * 60 * 1000;

    private NamespacedKey factionKey, changesKey, lastKey;
    private Legendary legendary;
    private Relics relics;
    private Boss boss;

    // pending == null means the picker; otherwise the "are you sure?" screen
    private static final class Menu implements InventoryHolder {
        final Faction pending;
        Inventory inventory;
        Menu(Faction pending) { this.pending = pending; }
        @Override public Inventory getInventory() { return inventory; }
    }

    @Override
    public void onEnable() {
        factionKey = new NamespacedKey(this, "faction");
        changesKey = new NamespacedKey(this, "changes");
        lastKey = new NamespacedKey(this, "last_change");
        getServer().getPluginManager().registerEvents(this, this);
        Teams teams = new Teams(this);
        getServer().getPluginManager().registerEvents(teams, this);
        getCommand("team").setExecutor(teams);
        Shards shards = new Shards(this, teams);
        getServer().getPluginManager().registerEvents(shards, this);
        getCommand("shards").setExecutor(shards);
        saveDefaultConfig();
        legendary = new Legendary(this, teams);
        getServer().getPluginManager().registerEvents(legendary, this);
        getServer().getPluginManager().registerEvents(new Debris(this), this);
        getServer().getPluginManager().registerEvents(new Scope(this, legendary), this);
        getServer().getScheduler().runTaskTimer(this, new Models(this, legendary), 20L, 20L);
        Armour armour = new Armour(this, teams, legendary);
        getServer().getPluginManager().registerEvents(armour, this);
        relics = new Relics(this, teams);
        legendary.setRelics(relics);
        getServer().getPluginManager().registerEvents(relics, this);
        getServer().getPluginManager().registerEvents(new Forge(this, shards, teams, legendary), this);
        Newbie newbie = new Newbie();
        getServer().getPluginManager().registerEvents(newbie, this);
        getCommand("newbie").setExecutor(newbie);
        Bounty bounty = new Bounty(this, teams, shards);
        getServer().getPluginManager().registerEvents(bounty, this);
        getCommand("bounty").setExecutor(bounty);
        boss = new Boss(this, shards);
        getServer().getPluginManager().registerEvents(boss, this);
        getCommand("boss").setExecutor(boss);
        getCommand("legendary").setExecutor(new Tracker(legendary));
    }

    @Override
    public void onDisable() {
        if (relics != null) relics.clearAll();
        if (boss != null) boss.end();
    }

    // Saved on the player, so it survives restarts
    public Faction factionOf(Player p) {
        String name = p.getPersistentDataContainer().get(factionKey, PersistentDataType.STRING);
        return name == null ? null : Faction.valueOf(name);
    }

    private int changesUsed(Player p) {
        return p.getPersistentDataContainer().getOrDefault(changesKey, PersistentDataType.INTEGER, 0);
    }

    private boolean canChange(Player p) {
        if (changesUsed(p) >= MAX_CHANGES) {
            p.sendMessage(Component.text("Your faction is permanent now.", NamedTextColor.RED));
            return false;
        }
        long last = p.getPersistentDataContainer().getOrDefault(lastKey, PersistentDataType.LONG, 0L);
        long left = last + COOLDOWN_MS - System.currentTimeMillis();
        if (left > 0) {
            p.sendMessage(Component.text("You can change again in " + (left / 3_600_000 + 1) + " hour(s) or less.", NamedTextColor.RED));
            return false;
        }
        return true;
    }

    private ItemStack button(Material material, String name) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.GOLD));
        item.setItemMeta(meta);
        return item;
    }

    private void openPicker(Player p) {
        String title = factionOf(p) == null ? "FarlightSMP: choose a faction"
                : "Changes left: " + (MAX_CHANGES - changesUsed(p));
        Menu menu = new Menu(null);
        menu.inventory = getServer().createInventory(menu, 27, Component.text(title));
        for (Faction f : Faction.values()) {
            ItemStack choice = button(f.icon, f.title);
            ItemMeta meta = choice.getItemMeta();
            Models.apply(meta, switch (f) {
                case ARMOURSMITH -> "chestplate";
                case WEAPONSMITH -> "sword";
                case MAGE -> "relic_black_hole";
            });
            choice.setItemMeta(meta);
            menu.inventory.setItem(f.slot, choice);
        }
        p.openInventory(menu.inventory);
    }

    private void openConfirm(Player p, Faction f) {
        boolean finalChoice = factionOf(p) != null && changesUsed(p) == MAX_CHANGES - 1;
        Menu menu = new Menu(f);
        menu.inventory = getServer().createInventory(menu, 27,
                Component.text(finalChoice ? "FOREVER: " + f.title + "?" : "Join " + f.title + "?"));
        menu.inventory.setItem(11, button(Material.LIME_WOOL, "Yes"));
        menu.inventory.setItem(15, button(Material.RED_WOOL, "No"));
        p.openInventory(menu.inventory);
    }

    private void join(Player p, Faction f) {
        if (factionOf(p) != null) {
            if (!canChange(p)) return;
            legendary.reclaim(p);
            p.getPersistentDataContainer().set(changesKey, PersistentDataType.INTEGER, changesUsed(p) + 1);
            p.getPersistentDataContainer().set(lastKey, PersistentDataType.LONG, System.currentTimeMillis());
        }
        p.getPersistentDataContainer().set(factionKey, PersistentDataType.STRING, f.name());
        p.sendMessage(Component.text("You are now a " + f.title + "!", NamedTextColor.GREEN));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // Admin: clears the 24 hour wait and gives back all changes
        if (args.length >= 1 && args[0].equalsIgnoreCase("reset")) {
            if (!sender.hasPermission("farlight.admin")) {
                sender.sendMessage(Component.text("Only ops can do that.", NamedTextColor.RED));
                return true;
            }
            Player target = args.length > 1 ? getServer().getPlayerExact(args[1])
                    : sender instanceof Player self ? self : null;
            if (target == null) {
                sender.sendMessage(Component.text("That player isn't online.", NamedTextColor.RED));
                return true;
            }
            target.getPersistentDataContainer().remove(lastKey);
            target.getPersistentDataContainer().remove(changesKey);
            sender.sendMessage(Component.text("Faction changes reset for " + target.getName(), NamedTextColor.GREEN));
            return true;
        }
        if (!(sender instanceof Player p)) return true;
        Faction current = factionOf(p);
        if (current == null) {
            openPicker(p);
        } else if (args.length == 1 && args[0].equalsIgnoreCase("change")) {
            if (canChange(p)) openPicker(p);
        } else {
            p.sendMessage("Faction: " + current.title + " | Changes left: " + (MAX_CHANGES - changesUsed(p)));
        }
        return true;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (factionOf(p) == null) getServer().getScheduler().runTaskLater(this, () -> {
            if (p.isOnline() && factionOf(p) == null) openPicker(p);
        }, 20L);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int slot = e.getRawSlot();
        getServer().getScheduler().runTask(this, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder() != menu) return;
            if (menu.pending == null) {
                for (Faction f : Faction.values()) {
                    if (f.slot == slot && f != factionOf(p)) openConfirm(p, f);
                }
            } else if (slot == 11) {
                join(p, menu.pending);
                p.closeInventory();
            } else if (slot == 15) {
                openPicker(p);
            }
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // Reopen the menu if a new player tries to close it
    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) return;
        if (!(e.getPlayer() instanceof Player p) || factionOf(p) != null) return;
        if (e.getReason() == InventoryCloseEvent.Reason.DISCONNECT) return;
        getServer().getScheduler().runTask(this, () -> {
            if (p.isOnline() && factionOf(p) == null
                    && !(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)) openPicker(p);
        });
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        if (factionOf(e.getPlayer()) == null && e.hasChangedPosition()) e.setCancelled(true);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && factionOf(p) == null) e.setCancelled(true);
    }
}
