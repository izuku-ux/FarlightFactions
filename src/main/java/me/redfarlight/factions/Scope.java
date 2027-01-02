package me.redfarlight.factions;

import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

// The zoom was removed. This only turns leftover Farlight Scopes back into bows
public class Scope implements Listener {
    private final Legendary legendary;
    private final NamespacedKey key;

    public Scope(FarlightFactions plugin, Legendary legendary) {
        this.legendary = legendary;
        this.key = new NamespacedKey(plugin, "scoped_bow");
        // Any leftover scope becomes the bow again
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) restore(p);
        }, 10L, 10L);
    }

    private boolean isScope(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(key);
    }

    private ItemStack bow(ItemStack scope) {
        return ItemStack.deserializeBytes(scope.getItemMeta().getPersistentDataContainer()
                .get(key, PersistentDataType.BYTE_ARRAY));
    }

    private void restore(Player p) {
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (isScope(item)) inv.setItem(i, bow(item));
        }
    }

    // Sneak + left-click still switches the bow's power
    @EventHandler
    public void onClickAir(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !isScope(e.getItem())) return;
        if (e.getAction() == Action.LEFT_CLICK_AIR || e.getAction() == Action.LEFT_CLICK_BLOCK) {
            legendary.cycle(e.getPlayer(), Weapon.BOW);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isScope(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (isScope(e.getMainHandItem()) || isScope(e.getOffHandItem())) e.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        ItemStack hotbar = e.getHotbarButton() >= 0 ? p.getInventory().getItem(e.getHotbarButton()) : null;
        if (isScope(e.getCurrentItem()) || isScope(hotbar)) e.setCancelled(true);
    }

    @EventHandler
    public void onEntityUse(PlayerInteractEntityEvent e) {
        if (isScope(e.getPlayer().getInventory().getItemInMainHand())) e.setCancelled(true);
    }

    @EventHandler
    public void onHeld(PlayerItemHeldEvent e) {
        restore(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        restore(e.getPlayer());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        restore(e.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        e.getDrops().replaceAll(item -> isScope(item) ? bow(item) : item);
        if (e.getKeepInventory()) restore(e.getEntity());
    }
}
