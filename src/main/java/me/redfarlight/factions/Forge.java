package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class Forge implements Listener {
    private record Site(UUID world, int x, int y, int z, UUID label) {
        boolean at(Block b) {
            return b.getWorld().getUID().equals(world) && b.getX() == x && b.getY() == y && b.getZ() == z;
        }
    }

    private static final class Menu implements InventoryHolder {
        Inventory inventory;
        @Override public Inventory getInventory() { return inventory; }
    }

    private final FarlightFactions plugin;
    private final Shards shards;
    private final NamespacedKey itemKey;
    private final File file;
    private final Map<Faction, Site> sites = new EnumMap<>(Faction.class);

    public Forge(FarlightFactions plugin, Shards shards) {
        this.plugin = plugin;
        this.shards = shards;
        this.itemKey = new NamespacedKey(plugin, "forge");
        this.file = new File(plugin.getDataFolder(), "forges.yml");

        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        for (String name : yml.getKeys(false)) {
            sites.put(Faction.valueOf(name), new Site(
                    UUID.fromString(yml.getString(name + ".world")),
                    yml.getInt(name + ".x"), yml.getInt(name + ".y"), yml.getInt(name + ".z"),
                    UUID.fromString(yml.getString(name + ".label"))));
        }

        NamespacedKey recipeKey = new NamespacedKey(plugin, "the_forge");
        ShapedRecipe recipe = new ShapedRecipe(recipeKey, forgeItem());
        recipe.shape("IDI", "DSD", "III");
        recipe.setIngredient('I', Material.IRON_BLOCK);
        recipe.setIngredient('D', Material.DIAMOND);
        recipe.setIngredient('S', Material.SMITHING_TABLE);
        Bukkit.addRecipe(recipe);

        Bukkit.getScheduler().runTaskTimer(plugin, this::particles, 20L, 20L);
    }

    private ItemStack forgeItem() {
        ItemStack item = new ItemStack(Material.SMITHING_TABLE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("The Forge", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private void save() {
        YamlConfiguration yml = new YamlConfiguration();
        sites.forEach((faction, s) -> {
            yml.set(faction.name() + ".world", s.world().toString());
            yml.set(faction.name() + ".x", s.x());
            yml.set(faction.name() + ".y", s.y());
            yml.set(faction.name() + ".z", s.z());
            yml.set(faction.name() + ".label", s.label().toString());
        });
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save forges: " + ex.getMessage());
        }
    }

    private Faction ownerOf(Block b) {
        for (Map.Entry<Faction, Site> entry : sites.entrySet()) {
            if (entry.getValue().at(b)) return entry.getKey();
        }
        return null;
    }

    private void particles() {
        for (Site s : sites.values()) {
            World world = Bukkit.getWorld(s.world());
            if (world == null || !world.isChunkLoaded(s.x() >> 4, s.z() >> 4)) continue;
            world.spawnParticle(Particle.ENCHANT, s.x() + 0.5, s.y() + 1.5, s.z() + 0.5, 20, 0.3, 0.3, 0.3, 0.5);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        ItemStack item = e.getItemInHand();
        if (!item.hasItemMeta() || !item.getItemMeta().getPersistentDataContainer().has(itemKey)) return;
        Player p = e.getPlayer();
        Faction faction = plugin.factionOf(p);
        if (faction == null || sites.containsKey(faction)) {
            e.setCancelled(true);
            p.sendMessage(Component.text("Your faction already has a Forge.", NamedTextColor.RED));
            return;
        }
        Block b = e.getBlockPlaced();
        TextDisplay label = b.getWorld().spawn(b.getLocation().add(0.5, 1.8, 0.5), TextDisplay.class, d -> {
            d.text(Component.text("The Forge\n" + faction.title, NamedTextColor.GOLD));
            d.setBillboard(Display.Billboard.CENTER);
        });
        sites.put(faction, new Site(b.getWorld().getUID(), b.getX(), b.getY(), b.getZ(), label.getUniqueId()));
        save();
        Bukkit.broadcast(Component.text("The " + faction.title + " Forge has been built!", NamedTextColor.GOLD));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        Faction owner = ownerOf(b);
        if (owner == null) return;
        Entity label = Bukkit.getEntity(sites.get(owner).label());
        if (label != null) label.remove();
        sites.remove(owner);
        save();
        e.setDropItems(false);
        b.getWorld().dropItemNaturally(b.getLocation(), forgeItem());
        Bukkit.broadcast(Component.text("The " + owner.title + " Forge was broken!", NamedTextColor.RED));
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Faction owner = ownerOf(e.getClickedBlock());
        if (owner == null) return;
        Player p = e.getPlayer();
        if (p.isSneaking() && e.getItem() != null) return; // allow building against it
        e.setCancelled(true);
        if (plugin.factionOf(p) != owner) {
            p.sendMessage(Component.text("This Forge belongs to the " + owner.title + "s.", NamedTextColor.RED));
            return;
        }
        open(p, owner);
    }

    private void open(Player p, Faction faction) {
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, 27, Component.text("The Forge: " + faction.title));
        int slot = 11;
        for (Shards.Type type : Shards.Type.values()) {
            ItemStack icon = new ItemStack(type.material);
            ItemMeta meta = icon.getItemMeta();
            meta.displayName(Component.text("You have " + shards.count(p, type) + " " + type.title + "(s)", type.color));
            meta.lore(List.of(Component.text("Forging unlocks in the next update", NamedTextColor.GRAY)));
            icon.setItemMeta(meta);
            menu.inventory.setItem(slot, icon);
            slot += 2;
        }
        p.openInventory(menu.inventory);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // Keep the Forge safe from explosions, pistons and fire
    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> ownerOf(b) != null);
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> ownerOf(b) != null);
    }

    @EventHandler
    public void onPush(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> ownerOf(b) != null)) e.setCancelled(true);
    }

    @EventHandler
    public void onPull(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> ownerOf(b) != null)) e.setCancelled(true);
    }

    @EventHandler
    public void onBurn(BlockBurnEvent e) {
        if (ownerOf(e.getBlock()) != null) e.setCancelled(true);
    }
}
