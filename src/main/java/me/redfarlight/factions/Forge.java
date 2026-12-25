package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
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
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class Forge implements Listener {
    // One Forge per player. job fields are null when the Forge is idle.
    private static final class Site {
        final UUID owner, world, label;
        final Faction faction;
        final int x, y, z;
        ItemStack base;   // the mace being forged
        long finishes;

        Site(UUID owner, Faction faction, UUID world, int x, int y, int z, UUID label) {
            this.owner = owner; this.faction = faction; this.world = world;
            this.x = x; this.y = y; this.z = z; this.label = label;
        }

        boolean at(Block b) {
            return b.getWorld().getUID().equals(world) && b.getX() == x && b.getY() == y && b.getZ() == z;
        }
    }

    private static final int STEEL = 12, WAR = 30, ARCANE = 8, MACE_SLOT = 4;
    private static final long DAY_MS = 24L * 60 * 60 * 1000;

    private static final class Menu implements InventoryHolder {
        final Site site;
        Inventory inventory;
        Menu(Site site) { this.site = site; }
        @Override public Inventory getInventory() { return inventory; }
    }

    private final FarlightFactions plugin;
    private final Shards shards;
    private final NamespacedKey itemKey;
    private final File file;
    private final Map<UUID, Site> sites = new HashMap<>(); // by owner
    private final Teams teams;
    private final Legendary legendary;
    private final NamespacedKey lastForgeKey;

    public Forge(FarlightFactions plugin, Shards shards, Teams teams, Legendary legendary) {
        this.plugin = plugin;
        this.shards = shards;
        this.teams = teams;
        this.legendary = legendary;
        this.lastForgeKey = new NamespacedKey(plugin, "last_forge");
        this.itemKey = new NamespacedKey(plugin, "forge");
        this.file = new File(plugin.getDataFolder(), "forges.yml");

        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        for (String id : yml.getKeys(false)) {
            if (id.length() != 36) continue; // old 0.3 per-faction entry
            Site s = new Site(UUID.fromString(id), Faction.valueOf(yml.getString(id + ".faction")),
                    UUID.fromString(yml.getString(id + ".world")),
                    yml.getInt(id + ".x"), yml.getInt(id + ".y"), yml.getInt(id + ".z"),
                    UUID.fromString(yml.getString(id + ".label")));
            s.base = yml.getItemStack(id + ".base");
            s.finishes = yml.getLong(id + ".finishes");
            sites.put(s.owner, s);
        }

        NamespacedKey recipeKey = new NamespacedKey(plugin, "the_forge");
        ShapedRecipe recipe = new ShapedRecipe(recipeKey, forgeItem());
        recipe.shape("IDI", "DSD", "III");
        recipe.setIngredient('I', Material.IRON_BLOCK);
        recipe.setIngredient('D', Material.DIAMOND);
        recipe.setIngredient('S', Material.SMITHING_TABLE);
        Bukkit.addRecipe(recipe);

        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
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
        for (Site s : sites.values()) {
            String id = s.owner.toString();
            yml.set(id + ".faction", s.faction.name());
            yml.set(id + ".world", s.world.toString());
            yml.set(id + ".x", s.x);
            yml.set(id + ".y", s.y);
            yml.set(id + ".z", s.z);
            yml.set(id + ".label", s.label.toString());
            yml.set(id + ".base", s.base);
            yml.set(id + ".finishes", s.finishes);
        }
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save forges: " + ex.getMessage());
        }
    }

    private Site siteAt(Block b) {
        for (Site s : sites.values()) if (s.at(b)) return s;
        return null;
    }

    // Maces that exist plus maces still being forged
    private int macesTaken() {
        int forging = 0;
        for (Site s : sites.values()) if (s.base != null) forging++;
        return legendary.issuedCount() + forging;
    }

    private void tick() {
        for (Site s : sites.values()) {
            World world = Bukkit.getWorld(s.world);
            if (world == null || !world.isChunkLoaded(s.x >> 4, s.z >> 4)) continue;
            world.spawnParticle(Particle.ENCHANT, s.x + 0.5, s.y + 1.5, s.z + 0.5, 20, 0.3, 0.3, 0.3, 0.5);
            if (s.base == null) continue;
            if (System.currentTimeMillis() < s.finishes) {
                world.spawnParticle(Particle.FLAME, s.x + 0.5, s.y + 1.1, s.z + 0.5, 10, 0.3, 0.1, 0.3, 0.02);
                continue;
            }
            Location top = new Location(world, s.x + 0.5, s.y + 1.2, s.z + 0.5);
            Item drop = world.dropItem(top, legendary.create(s.base));
            drop.setVelocity(new Vector());
            drop.setOwner(s.owner); // only the forger can grab it for 5 minutes
            Bukkit.getScheduler().runTaskLater(plugin, () -> drop.setOwner(null), 20L * 300);
            s.base = null;
            save();
            Bukkit.broadcast(Component.text("A Meteor Mace has been forged!", NamedTextColor.GOLD));
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        ItemStack item = e.getItemInHand();
        if (!item.hasItemMeta() || !item.getItemMeta().getPersistentDataContainer().has(itemKey)) return;
        Player p = e.getPlayer();
        Faction faction = plugin.factionOf(p);
        if (faction == null || sites.containsKey(p.getUniqueId())) {
            e.setCancelled(true);
            p.sendMessage(Component.text("You already have a Forge.", NamedTextColor.RED));
            return;
        }
        Block b = e.getBlockPlaced();
        TextDisplay label = b.getWorld().spawn(b.getLocation().add(0.5, 1.8, 0.5), TextDisplay.class, d -> {
            d.text(Component.text("The Forge\n" + p.getName() + " (" + faction.title + ")", NamedTextColor.GOLD));
            d.setBillboard(Display.Billboard.CENTER);
        });
        sites.put(p.getUniqueId(), new Site(p.getUniqueId(), faction, b.getWorld().getUID(),
                b.getX(), b.getY(), b.getZ(), label.getUniqueId()));
        save();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        Site s = siteAt(b);
        if (s == null) return;
        Entity label = Bukkit.getEntity(s.label);
        if (label != null) label.remove();
        sites.remove(s.owner);
        save();
        e.setDropItems(false);
        Location at = b.getLocation().add(0.5, 0.5, 0.5);
        b.getWorld().dropItemNaturally(at, forgeItem());
        if (s.base != null) {
            // Half the shards and the mace come back
            b.getWorld().dropItemNaturally(at, s.base);
            b.getWorld().dropItemNaturally(at, shards.create(Shards.Type.STEEL, STEEL / 2));
            b.getWorld().dropItemNaturally(at, shards.create(Shards.Type.WAR, WAR / 2));
            b.getWorld().dropItemNaturally(at, shards.create(Shards.Type.ARCANE, ARCANE / 2));
            Bukkit.broadcast(Component.text("A forge was broken mid-craft!", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Site s = siteAt(e.getClickedBlock());
        if (s == null) return;
        Player p = e.getPlayer();
        if (p.isSneaking() && e.getItem() != null) return;
        e.setCancelled(true);
        boolean mine = p.getUniqueId().equals(s.owner) || teams.areTeammates(p.getUniqueId(), s.owner);
        if (!mine || plugin.factionOf(p) != s.faction) {
            p.sendMessage(Component.text("Only the owner and their " + s.faction.title
                    + " teammates can use this Forge.", NamedTextColor.RED));
            return;
        }
        open(p, s);
    }

    private static ItemStack icon(Material material, Component name, String... lines) {
        ItemStack icon = new ItemStack(material);
        ItemMeta meta = icon.getItemMeta();
        meta.displayName(name);
        meta.lore(Arrays.stream(lines).map(l -> Component.text(l, NamedTextColor.GRAY)).toList());
        icon.setItemMeta(meta);
        return icon;
    }

    private void open(Player p, Site s) {
        Menu menu = new Menu(s);
        menu.inventory = Bukkit.createInventory(menu, 27, Component.text("The Forge"));
        if (s.faction == Faction.WEAPONSMITH) {
            String status = s.base == null ? "Click to forge"
                    : "Forging: " + Math.max(1, (s.finishes - System.currentTimeMillis()) / 60_000 + 1) + " min left";
            menu.inventory.setItem(MACE_SLOT, icon(Material.MACE, Component.text("Meteor Mace", NamedTextColor.GOLD),
                    "Left: " + Math.max(0, Legendary.LIMIT - macesTaken()) + "/" + Legendary.LIMIT,
                    "Needs 1 mace, " + STEEL + " Steel, " + WAR + " War, " + ARCANE + " Arcane", status));
        } else {
            menu.inventory.setItem(MACE_SLOT, icon(Material.BARRIER,
                    Component.text("Your faction's items are coming soon", NamedTextColor.GRAY)));
        }
        int slot = 20;
        for (Shards.Type type : Shards.Type.values()) {
            menu.inventory.setItem(slot, icon(type.material,
                    Component.text("You have " + shards.count(p, type) + " " + type.title + "(s)", type.color)));
            slot += 2;
        }
        p.openInventory(menu.inventory);
    }

    private void start(Player p, Site s) {
        long last = p.getPersistentDataContainer().getOrDefault(lastForgeKey, PersistentDataType.LONG, 0L);
        String problem = null;
        int maceSlot = -1;
        ItemStack[] items = p.getInventory().getStorageContents();
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null && items[i].getType() == Material.MACE && !legendary.isLegendary(items[i])) {
                maceSlot = i;
                break;
            }
        }
        if (sites.get(s.owner) != s || plugin.factionOf(p) != Faction.WEAPONSMITH) problem = "You can't forge here.";
        else if (s.base != null) problem = "This Forge is busy.";
        else if (System.currentTimeMillis() - last < DAY_MS) problem = "You already forged today.";
        else if (macesTaken() >= Legendary.LIMIT) problem = "All Meteor Maces are taken.";
        else if (maceSlot < 0) problem = "You need a normal mace.";
        else if (shards.count(p, Shards.Type.STEEL) < STEEL || shards.count(p, Shards.Type.WAR) < WAR
                || shards.count(p, Shards.Type.ARCANE) < ARCANE) problem = "Not enough shards.";
        if (problem != null) {
            p.sendMessage(Component.text(problem, NamedTextColor.RED));
            return;
        }
        s.base = items[maceSlot].clone();
        p.getInventory().setItem(maceSlot, null);
        shards.take(p, Shards.Type.STEEL, STEEL);
        shards.take(p, Shards.Type.WAR, WAR);
        shards.take(p, Shards.Type.ARCANE, ARCANE);
        int minutes = Math.max(1, plugin.getConfig().getInt("forge-minutes", 20));
        s.finishes = System.currentTimeMillis() + minutes * 60_000L;
        p.getPersistentDataContainer().set(lastForgeKey, PersistentDataType.LONG, System.currentTimeMillis());
        save();
        World world = Bukkit.getWorld(s.world);
        if (world != null) world.playSound(new Location(world, s.x, s.y, s.z), Sound.BLOCK_ANVIL_USE, 1f, 1f);
        Bukkit.broadcast(Component.text(p.getName() + " is forging a Meteor Mace! " + minutes + " minutes to stop it.",
                NamedTextColor.GOLD));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (e.getRawSlot() != MACE_SLOT || !(e.getWhoClicked() instanceof Player p)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder() != menu) return;
            p.closeInventory();
            if (menu.site.faction == Faction.WEAPONSMITH) start(p, menu.site);
        });
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Menu) e.setCancelled(true);
    }

    // Keep the Forge safe from explosions, pistons and fire
    @EventHandler
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> siteAt(b) != null);
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> siteAt(b) != null);
    }

    @EventHandler
    public void onPush(BlockPistonExtendEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> siteAt(b) != null)) e.setCancelled(true);
    }

    @EventHandler
    public void onPull(BlockPistonRetractEvent e) {
        if (e.getBlocks().stream().anyMatch(b -> siteAt(b) != null)) e.setCancelled(true);
    }

    @EventHandler
    public void onBurn(BlockBurnEvent e) {
        if (siteAt(e.getBlock()) != null) e.setCancelled(true);
    }
}
