package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.FurnaceExtractEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.world.LootGenerateEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public class Shards implements CommandExecutor, Listener {
    public enum Type {
        STEEL("Steel Shard", Material.IRON_NUGGET, NamedTextColor.GRAY),
        WAR("War Shard", Material.PRISMARINE_SHARD, NamedTextColor.RED),
        ARCANE("Arcane Shard", Material.AMETHYST_SHARD, NamedTextColor.LIGHT_PURPLE);

        final String title;
        final Material material;
        final NamedTextColor color;

        Type(String title, Material material, NamedTextColor color) {
            this.title = title;
            this.material = material;
            this.color = color;
        }
    }

    private static final long PVP_REPEAT_MS = 60 * 60_000;

    private final FarlightFactions plugin;
    private final Teams teams;
    private final NamespacedKey key;
    private final Map<String, Long> recentKills = new HashMap<>();

    public Shards(FarlightFactions plugin, Teams teams) {
        this.plugin = plugin;
        this.teams = teams;
        this.key = new NamespacedKey(plugin, "shard");
    }

    public ItemStack create(Type type, int amount) {
        ItemStack item = new ItemStack(type.material, amount);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text(type.title, type.color).decoration(TextDecoration.ITALIC, false));
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, type.name());
        Models.apply(meta, type.name().toLowerCase() + "_shard");
        item.setItemMeta(meta);
        return item;
    }

    private boolean isShard(ItemStack item) {
        return item != null && item.hasItemMeta()
                && item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    public int count(Player p, Type type) {
        int total = 0;
        for (ItemStack item : p.getInventory().getStorageContents()) {
            if (isShard(item) && type.name().equals(
                    item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING))) {
                total += item.getAmount();
            }
        }
        return total;
    }

    public void take(Player p, Type type, int amount) {
        ItemStack[] items = p.getInventory().getStorageContents();
        for (ItemStack item : items) {
            if (amount <= 0) break;
            if (!isShard(item) || !type.name().equals(
                    item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING))) continue;
            int used = Math.min(amount, item.getAmount());
            item.setAmount(item.getAmount() - used);
            amount -= used;
        }
        p.getInventory().setStorageContents(items);
    }

    private void give(Player p, Type type, int amount) {
        for (ItemStack left : p.getInventory().addItem(create(type, amount)).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), left);
        }
        p.sendMessage(Component.text("+" + amount + " " + type.title, type.color));
    }

    private static boolean roll(double chance) {
        return ThreadLocalRandom.current().nextDouble() < chance;
    }

    // Steel: diamond ore (no Silk Touch)
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMine(BlockBreakEvent e) {
        Material m = e.getBlock().getType();
        if (m != Material.DIAMOND_ORE && m != Material.DEEPSLATE_DIAMOND_ORE) return;
        ItemStack tool = e.getPlayer().getInventory().getItemInMainHand();
        if (!e.isDropItems() || tool.containsEnchantment(Enchantment.SILK_TOUCH)) return;
        if (!e.getBlock().getDrops(tool, e.getPlayer()).isEmpty() && roll(0.25)) give(e.getPlayer(), Type.STEEL, 1);
    }

    // Steel: smelted ancient debris (can't be farmed by placing it again)
    @EventHandler
    public void onSmelt(FurnaceExtractEvent e) {
        if (e.getItemType() == Material.NETHERITE_SCRAP) give(e.getPlayer(), Type.STEEL, e.getItemAmount());
    }

    // War: tough mobs and PvP. Arcane: shulkers and breezes
    @EventHandler
    public void onKill(EntityDeathEvent e) {
        LivingEntity dead = e.getEntity();
        Player killer = dead.getKiller();
        if (killer == null || killer == dead) return;
        if (dead.getPersistentDataContainer().has(new NamespacedKey(plugin, "summoner"))) return;

        if (dead instanceof Player victim) {
            if (teams.areTeammates(killer.getUniqueId(), victim.getUniqueId())) return;
            String pair = killer.getUniqueId() + ":" + victim.getUniqueId();
            long now = System.currentTimeMillis();
            if (now - recentKills.getOrDefault(pair, 0L) < PVP_REPEAT_MS) return;
            recentKills.put(pair, now);
            give(killer, Type.WAR, 2);
            return;
        }

        EntityType t = dead.getType();
        if (t == EntityType.WARDEN || t == EntityType.WITHER) give(killer, Type.WAR, 8);
        else if (t == EntityType.ELDER_GUARDIAN) give(killer, Type.WAR, 4);
        else if ((t == EntityType.WITHER_SKELETON || t == EntityType.PIGLIN_BRUTE
                || t == EntityType.RAVAGER || t == EntityType.EVOKER) && roll(0.25)) give(killer, Type.WAR, 1);
        else if (t == EntityType.SHULKER && roll(0.3)) give(killer, Type.ARCANE, 1);
        else if (t == EntityType.BREEZE && roll(0.4)) give(killer, Type.ARCANE, 1);
    }

    // Arcane: ancient city and end city chests
    @EventHandler
    public void onLoot(LootGenerateEvent e) {
        String table = e.getLootTable().getKey().getKey();
        if (table.contains("ancient_city") || table.contains("end_city")) {
            e.getLoot().add(create(Type.ARCANE, ThreadLocalRandom.current().nextInt(1, 4)));
        }
    }

    // Stop shards being used up as normal materials
    @EventHandler
    public void onCraft(PrepareItemCraftEvent e) {
        for (ItemStack item : e.getInventory().getMatrix()) {
            if (isShard(item)) e.getInventory().setResult(null);
        }
    }

    @EventHandler
    public void onCrafter(CrafterCraftEvent e) {
        if (e.getBlock().getState() instanceof org.bukkit.block.Crafter crafter) {
            for (ItemStack item : crafter.getInventory().getContents()) {
                if (isShard(item)) e.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onSmithing(PrepareSmithingEvent e) {
        for (ItemStack item : e.getInventory().getContents()) {
            if (isShard(item)) e.setResult(null);
        }
    }

    // Admins: /shards <type> [amount], /shards give <player> <type> [amount], /shards reset <player>
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            if (args[0].equalsIgnoreCase("reset")) {
                Player target = Bukkit.getPlayerExact(args[1]);
                target.getPersistentDataContainer().remove(new NamespacedKey(plugin, "last_forge"));
                sender.sendMessage("Daily forge reset for " + target.getName());
                return true;
            }
            boolean toOther = args[0].equalsIgnoreCase("give");
            Player target = toOther ? Bukkit.getPlayerExact(args[1]) : (Player) sender;
            int i = toOther ? 2 : 0;
            Type type = Type.valueOf(args[i].toUpperCase(Locale.ROOT));
            int amount = args.length > i + 1 ? Integer.parseInt(args[i + 1]) : 1;
            amount = Math.max(1, Math.min(amount, 64));
            give(target, type, amount);
            if (toOther) sender.sendMessage("Gave " + amount + " " + type.title + " to " + target.getName());
        } catch (RuntimeException ex) {
            sender.sendMessage("/shards <type> [amount] | give <player> <type> [amount] | reset <player>");
        }
        return true;
    }
}
