package me.redfarlight.factions;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.ItemDisplay;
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
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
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
        ItemStack base;   // the item being forged, null when idle
        Weapon weapon;
        UUID forger;
        long finishes;

        Site(UUID owner, Faction faction, UUID world, int x, int y, int z, UUID label) {
            this.owner = owner; this.faction = faction; this.world = world;
            this.x = x; this.y = y; this.z = z; this.label = label;
        }

        boolean at(Block b) {
            return b.getWorld().getUID().equals(world) && b.getX() == x && b.getY() == y && b.getZ() == z;
        }
    }

    private static final int[] WEAPON_SLOTS = {10, 12, 14, 16};
    private static final int[] RELIC_SLOTS = {11, 13, 15, 29, 31, 33, 40};

    private static final int[] ARMOUR_SLOTS = {10, 12, 14, 16};
    private static final Material[] ARMOUR_PIECES = {Material.DIAMOND_HELMET, Material.DIAMOND_CHESTPLATE,
            Material.DIAMOND_LEGGINGS, Material.DIAMOND_BOOTS};
    private static final int MAX_ARMOUR_PIECES = 8; // two full sets per player

    // "Farlight Helmet" and so on
    private static String pieceName(Material piece) {
        String part = piece.name().substring("DIAMOND_".length()).toLowerCase();
        return "Farlight " + Character.toUpperCase(part.charAt(0)) + part.substring(1);
    }

    private static int slotOf(Weapon w) {
        if (w.isRelic()) return RELIC_SLOTS[w.ordinal() - Weapon.DOOM.ordinal()];
        return WEAPON_SLOTS[w.ordinal()];
    }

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
            s.weapon = Weapon.named(yml.getString(id + ".weapon"));
            String forger = yml.getString(id + ".forger");
            s.forger = forger == null ? s.owner : UUID.fromString(forger);
            sites.put(s.owner, s);
        }

        NamespacedKey recipeKey = new NamespacedKey(plugin, "the_forge");
        ShapedRecipe recipe = new ShapedRecipe(recipeKey, forgeItem());
        recipe.shape("IDI", "DSD", "III");
        recipe.setIngredient('I', Material.IRON_BLOCK);
        recipe.setIngredient('D', Material.DIAMOND);
        recipe.setIngredient('S', Material.ANVIL);
        Bukkit.addRecipe(recipe);
        Bukkit.getOnlinePlayers().forEach(p -> p.discoverRecipe(recipeKey));

        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    private ItemStack forgeItem() {
        ItemStack item = new ItemStack(Material.ANVIL);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("The Forge", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.setEnchantmentGlintOverride(true);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        Models.apply(meta, "forge");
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
            yml.set(id + ".forger", s.forger == null ? null : s.forger.toString());
            yml.set(id + ".weapon", s.weapon == null ? null : s.weapon.name());
        }
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save forges: " + ex.getMessage());
        }
    }

    private List<Entity> skins(Block b) {
        return new ArrayList<>(b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 0.5, 0.5), 0.4, 0.4, 0.4,
                x -> x instanceof ItemDisplay && x.getPersistentDataContainer().has(itemKey)));
    }

    // The custom anvil model sits just over the real anvil block
    private void skin(Block b) {
        if (!(b.getBlockData() instanceof Directional data) || !skins(b).isEmpty()) return;
        float yaw = switch (data.getFacing()) {
            case WEST -> 90f;
            case NORTH -> 180f;
            case EAST -> -90f;
            default -> 0f;
        };
        Location at = b.getLocation().add(0.5, 0.5, 0.5);
        at.setYaw(yaw);
        b.getWorld().spawn(at, ItemDisplay.class, d -> {
            d.setItemStack(forgeItem());
            d.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        });
    }

    private Site siteAt(Block b) {
        for (Site s : sites.values()) if (s.at(b)) return s;
        return null;
    }

    // Items already made, plus ones being forged right now
    private int made(Weapon w) {
        int total = legendary.count(w);
        for (Site s : sites.values()) if (s.base != null && s.weapon == w) total += w.pieces();
        return total;
    }

    // No room left under the server limit (armour is limited per player instead)
    private boolean taken(Weapon w) {
        return !w.isArmour() && made(w) >= w.limit();
    }

    // Shows the Forge recipe in the recipe book
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        e.getPlayer().discoverRecipe(new NamespacedKey(plugin, "the_forge"));
    }

    // Anvils fall like sand; a placed Forge stays put
    @EventHandler
    public void onFall(EntityChangeBlockEvent e) {
        if (siteAt(e.getBlock()) != null) e.setCancelled(true);
    }

    private void tick() {
        for (Site s : sites.values()) {
            World world = Bukkit.getWorld(s.world);
            if (world == null || !world.isChunkLoaded(s.x >> 4, s.z >> 4)) continue;
            Block block = world.getBlockAt(s.x, s.y, s.z); // older Forges become anvils
            if (block.getType() == Material.SMITHING_TABLE) block.setType(Material.ANVIL, false);
            skin(block);
            world.spawnParticle(Particle.ENCHANT, s.x + 0.5, s.y + 1.5, s.z + 0.5, 20, 0.3, 0.3, 0.3, 0.5);
            if (s.base == null) continue;
            if (System.currentTimeMillis() < s.finishes) {
                world.spawnParticle(Particle.FLAME, s.x + 0.5, s.y + 1.1, s.z + 0.5, 10, 0.3, 0.1, 0.3, 0.02);
                continue;
            }
            if (s.weapon == null) { // was forging an item that no longer exists
                world.dropItemNaturally(new Location(world, s.x + 0.5, s.y + 1.2, s.z + 0.5), s.base);
                s.base = null;
                save();
                continue;
            }
            Location top = new Location(world, s.x + 0.5, s.y + 1.2, s.z + 0.5);
            for (ItemStack made : legendary.create(s.weapon, s.base)) {
                Item drop = world.dropItem(top, made);
                drop.setVelocity(new Vector());
                drop.setOwner(s.forger); // only the forger can grab it for 5 minutes
                Bukkit.getScheduler().runTaskLater(plugin, () -> drop.setOwner(null), 20L * 300);
            }
            s.base = null;
            save();
            Bukkit.broadcast(Component.text("The " + s.weapon.title + " has been forged!", NamedTextColor.GOLD));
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
        for (Entity skin : skins(b)) skin.remove();
        save();
        e.setDropItems(false);
        Location at = b.getLocation().add(0.5, 0.5, 0.5);
        b.getWorld().dropItemNaturally(at, forgeItem());
        if (s.base != null && s.weapon != null) {
            if (s.weapon.isArmour()) legendary.addArmourSets(s.forger, -1);
            // Half the shards and the mace come back
            b.getWorld().dropItemNaturally(at, s.base);
            int[] cost = s.weapon.cost();
            for (Shards.Type type : Shards.Type.values()) {
                b.getWorld().dropItemNaturally(at, shards.create(type, cost[type.ordinal()] / 2));
            }
            Bukkit.broadcast(Component.text("A forge was broken mid-craft!", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Site s = siteAt(e.getClickedBlock());
        if (s == null) return;
        Player p = e.getPlayer();
        if (p.isSneaking() && e.getItem() != null) {
            e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY); // never open the vanilla anvil
            return;
        }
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

    private static ItemStack modelled(ItemStack item, String model) {
        ItemMeta meta = item.getItemMeta();
        Models.apply(meta, model);
        item.setItemMeta(meta);
        return item;
    }

    private void open(Player p, Site s) {
        Menu menu = new Menu(s);
        menu.inventory = Bukkit.createInventory(menu, 54, Component.text("The Forge"));
        for (Weapon w : Weapon.values()) {
            if (w.faction() != s.faction || w.isArmour()) continue;
            int[] cost = w.cost();
            String status = taken(w) ? "Taken" : s.base == null ? "Click to forge" : "Forge is busy";
            if (s.base != null && s.weapon == w) {
                status = "Forging: " + Math.max(1, (s.finishes - System.currentTimeMillis()) / 60_000 + 1) + " min left";
            }
            menu.inventory.setItem(slotOf(w), modelled(icon(w.base,
                    Component.text(w.title, NamedTextColor.GOLD), w.ability,
                    "Needs 1 " + w.baseName() + ", " + cost[0] + " Steel, "
                            + cost[1] + " War, " + cost[2] + " Arcane",
                    made(w) + " of " + w.limit() + " made", status), Models.name(w)));
        }
        if (s.faction == Faction.ARMOURSMITH) {
            int[] cost = Weapon.ARMOUR.cost();
            for (int i = 0; i < ARMOUR_PIECES.length; i++) {
                Material piece = ARMOUR_PIECES[i];
                String input = piece.name().toLowerCase().replace('_', ' ');
                String status = s.base == null ? "Click to forge" : "Forge is busy";
                if (s.base != null && s.base.getType() == piece) {
                    status = "Forging: " + Math.max(1, (s.finishes - System.currentTimeMillis()) / 60_000 + 1) + " min left";
                }
                menu.inventory.setItem(ARMOUR_SLOTS[i], modelled(icon(piece,
                        Component.text(pieceName(piece), NamedTextColor.GOLD), Weapon.ARMOUR.ability,
                        "Needs 1 " + input + ", " + cost[0] + " Steel, " + cost[1] + " War, " + cost[2] + " Arcane",
                        "You have forged " + legendary.armourSets(p.getUniqueId()) + " of " + MAX_ARMOUR_PIECES + " pieces",
                        status), input.substring("diamond ".length())));
            }
        }
        int slot = 48;
        for (Shards.Type type : Shards.Type.values()) {
            menu.inventory.setItem(slot, modelled(icon(type.material,
                    Component.text("You have " + shards.count(p, type) + " " + type.title + "(s)", type.color)),
                    type.name().toLowerCase() + "_shard"));
            slot++;
        }
        p.openInventory(menu.inventory);
    }

    private void start(Player p, Site s, Weapon w, Material input) {
        int[] cost = w.cost();
        long last = p.getPersistentDataContainer().getOrDefault(lastForgeKey, PersistentDataType.LONG, 0L);
        String problem = null;
        int baseSlot = -1;
        ItemStack[] items = p.getInventory().getStorageContents();
        for (int i = 0; i < items.length; i++) {
            if (items[i] != null && items[i].getType() == input && !legendary.isLegendary(items[i])) {
                baseSlot = i;
                break;
            }
        }
        if (sites.get(s.owner) != s || plugin.factionOf(p) != w.faction() || s.faction != w.faction()) problem = "You can't forge here.";
        else if (s.base != null) problem = "This Forge is busy.";
        else if (System.currentTimeMillis() - last < DAY_MS) problem = "You already forged today.";
        else if (taken(w)) problem = "The " + w.title + " is already taken.";
        else if (w.isArmour() && legendary.armourSets(p.getUniqueId()) >= MAX_ARMOUR_PIECES) problem = "You already forged your 8 armour pieces.";
        else if (baseSlot < 0) problem = "You need a normal " + input.name().toLowerCase().replace('_', ' ') + ".";
        else if (shards.count(p, Shards.Type.STEEL) < cost[0] || shards.count(p, Shards.Type.WAR) < cost[1]
                || shards.count(p, Shards.Type.ARCANE) < cost[2]) problem = "Not enough shards.";
        if (problem != null) {
            p.sendMessage(Component.text(problem, NamedTextColor.RED));
            return;
        }
        s.base = items[baseSlot].clone();
        p.getInventory().setItem(baseSlot, null);
        for (Shards.Type type : Shards.Type.values()) shards.take(p, type, cost[type.ordinal()]);
        s.weapon = w;
        s.forger = p.getUniqueId();
        if (w.isArmour()) legendary.addArmourSets(p.getUniqueId(), 1);
        int minutes = Math.max(1, plugin.getConfig().getInt("forge-minutes", 20));
        s.finishes = System.currentTimeMillis() + minutes * 60_000L;
        p.getPersistentDataContainer().set(lastForgeKey, PersistentDataType.LONG, System.currentTimeMillis());
        save();
        World world = Bukkit.getWorld(s.world);
        if (world != null) world.playSound(new Location(world, s.x, s.y, s.z), Sound.BLOCK_ANVIL_USE, 1f, 1f);
        String where = world == null ? "" : switch (world.getEnvironment()) {
            case NETHER -> " (Nether)";
            case THE_END -> " (End)";
            default -> " (Overworld)";
        };
        Bukkit.broadcast(Component.text("Forge at X: " + s.x + ", Y: " + s.y + ", Z: " + s.z + where, NamedTextColor.YELLOW));
        Bukkit.broadcast(Component.text(p.getName() + " is forging the " + (w.isArmour() ? pieceName(input) : w.title) + "! " + minutes + " minutes to stop it.",
                NamedTextColor.GOLD));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu menu)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        for (Weapon w : Weapon.values()) {
            if (w.isArmour() || w.faction() != menu.site.faction || slotOf(w) != e.getRawSlot()) continue;
            choose(p, menu, w, w.input());
        }
        if (menu.site.faction != Faction.ARMOURSMITH) return;
        for (int i = 0; i < ARMOUR_PIECES.length; i++) {
            if (ARMOUR_SLOTS[i] == e.getRawSlot()) choose(p, menu, Weapon.ARMOUR, ARMOUR_PIECES[i]);
        }
    }

    private void choose(Player p, Menu menu, Weapon w, Material input) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.getOpenInventory().getTopInventory().getHolder() != menu) return;
            p.closeInventory();
            start(p, menu.site, w, input);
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
