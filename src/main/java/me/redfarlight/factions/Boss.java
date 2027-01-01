package me.redfarlight.factions;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

// Weekly bosses: Saturday 6pm, taking turns. Loot goes by damage dealt
public class Boss implements Listener, CommandExecutor {
    private enum Kind {
        WARLORD("Farlight Warlord", WitherSkeleton.class, 3.0),
        FROST("Frost Queen", Stray.class, 2.5),
        EMBER("Ember Beast", Ravager.class, 1.8);

        final String title;
        final Class<? extends Mob> type;
        final double scale;

        Kind(String title, Class<? extends Mob> type, double scale) {
            this.title = title;
            this.type = type;
            this.scale = scale;
        }
    }

    private static final double HEALTH = 1000; // what the mob really has (the game caps max health)
    private static final double TOUGHNESS = 10; // damage is divided by this, so 5,000 hearts in total
    private static final double HIT_CAP = 100; // one hit does at most 50 hearts, so maces can't burst it
    private static final double MIN_DAMAGE = 20; // 10 hearts to qualify
    private static final int[] TOP_SHARDS = {25, 18, 14, 11, 9};
    private static final int[] TOP_DIAMONDS = {10, 7, 5, 3, 2};
    private static final int OTHER_SHARDS = 4;
    private static final long TIME_LIMIT = 60 * 60_000;

    private final FarlightFactions plugin;
    private final Shards shards;
    private final NamespacedKey bossKey, summonerKey;
    private final File file;
    private final YamlConfiguration yml;
    private final Map<UUID, Double> damage = new HashMap<>();
    private final List<Mob> minions = new ArrayList<>();
    private final Set<UUID> viewers = new HashSet<>();

    private Mob boss;
    private Kind kind;
    private BossBar bar;
    private Chunk held;
    private long started;
    private int seconds;
    private double turn;

    public Boss(FarlightFactions plugin, Shards shards) {
        this.plugin = plugin;
        this.shards = shards;
        this.bossKey = new NamespacedKey(plugin, "boss");
        this.summonerKey = new NamespacedKey(plugin, "summoner");
        this.file = new File(plugin.getDataFolder(), "boss.yml");
        this.yml = YamlConfiguration.loadConfiguration(file);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::swirl, 20L, 2L);
    }

    private void save() {
        try {
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save boss data: " + ex.getMessage());
        }
    }

    // /boss start [warlord|frost|ember], /boss end
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("start")) {
            if (boss != null) {
                sender.sendMessage("A boss is already alive. Use /boss end first.");
                return true;
            }
            Kind chosen = null;
            if (args.length > 1) {
                try {
                    chosen = Kind.valueOf(args[1].toUpperCase(Locale.ROOT));
                } catch (IllegalArgumentException ex) {
                    sender.sendMessage("Choose warlord, frost or ember.");
                    return true;
                }
            }
            // Ops can test wherever they stand; from the console it spawns at world spawn
            Location at = sender instanceof Player p ? p.getLocation() : spawnPoint();
            if (chosen == null) chosen = nextKind();
            if (!start(chosen, at)) sender.sendMessage("The boss couldn't spawn. Check the difficulty isn't Peaceful.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("end")) {
            if (boss == null) sender.sendMessage("There's no boss right now.");
            else {
                end();
                Bukkit.broadcast(Component.text("The boss fight was ended. No rewards.", NamedTextColor.RED));
            }
            return true;
        }
        sender.sendMessage("/boss start [warlord|frost|ember]  or  /boss end");
        return true;
    }

    private Location spawnPoint() {
        World world = Bukkit.getWorlds().get(0);
        Location spawn = world.getSpawnLocation();
        return world.getHighestBlockAt(spawn).getLocation().add(0.5, 1, 0.5);
    }

    private Kind nextKind() {
        int next = yml.getInt("next");
        yml.set("next", (next + 1) % Kind.values().length);
        save();
        return Kind.values()[next % Kind.values().length];
    }

    private void tag(Entity e) {
        e.getPersistentDataContainer().set(bossKey, PersistentDataType.BYTE, (byte) 1);
    }

    private boolean tagged(Entity e) {
        return e != null && e.getPersistentDataContainer().has(bossKey);
    }

    private boolean start(Kind chosen, Location at) {
        damage.clear();
        Mob mob = at.getWorld().spawn(at, chosen.type, m -> {
            tag(m);
            m.setPersistent(false);
            m.setRemoveWhenFarAway(false);
            m.setCanPickupItems(false);
            m.customName(Component.text(chosen.title, NamedTextColor.RED));
            m.setCustomNameVisible(true);
            attribute(m, Attribute.MAX_HEALTH, HEALTH);
            attribute(m, Attribute.SCALE, chosen.scale);
            attribute(m, Attribute.KNOCKBACK_RESISTANCE, 1);
            attribute(m, Attribute.FOLLOW_RANGE, 50);
            attribute(m, Attribute.ATTACK_DAMAGE, 16);
            m.setHealth(HEALTH);
            EntityEquipment gear = m.getEquipment();
            if (gear != null && chosen != Kind.EMBER) {
                gear.setItemInMainHand(new ItemStack(chosen == Kind.WARLORD ? Material.NETHERITE_SWORD : Material.BOW));
                gear.setItemInMainHandDropChance(0);
            }
        });
        if (!mob.isValid()) return false;
        boss = mob;
        kind = chosen;
        started = System.currentTimeMillis();
        seconds = 0;
        bar = BossBar.bossBar(Component.text(chosen.title, NamedTextColor.RED), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        holdChunk();
        Bukkit.broadcast(Component.text("\u2694 " + chosen.title + " has appeared at x " + at.getBlockX()
                + ", y " + at.getBlockY() + ", z " + at.getBlockZ() + "!", NamedTextColor.GOLD));
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.6f, 1f);
        return true;
    }

    private void attribute(Mob m, Attribute attribute, double value) {
        var instance = m.getAttribute(attribute);
        if (instance != null) instance.setBaseValue(value);
    }

    // Keeps the boss loaded if everyone runs away
    private void holdChunk() {
        Chunk now = boss.getLocation().getChunk();
        if (now.equals(held)) return;
        if (held != null) held.removePluginChunkTicket(plugin);
        now.addPluginChunkTicket(plugin);
        held = now;
    }

    public void end() {
        if (boss == null) return;
        boss.remove();
        minions.forEach(Entity::remove);
        minions.clear();
        for (UUID id : viewers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.hideBossBar(bar);
        }
        viewers.clear();
        if (held != null) held.removePluginChunkTicket(plugin);
        held = null;
        boss = null;
        damage.clear();
    }

    private void tick() {
        if (boss == null) {
            schedule();
            return;
        }
        if (boss.isDead()) return; // onDeath handles it
        if (!boss.isValid() || System.currentTimeMillis() - started > TIME_LIMIT) {
            end();
            Bukkit.broadcast(Component.text("The boss got away.", NamedTextColor.RED));
            return;
        }
        holdChunk();
        bar.progress((float) Math.max(0, Math.min(1, boss.getHealth() / HEALTH)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean near = p.getWorld().equals(boss.getWorld()) && p.getLocation().distanceSquared(boss.getLocation()) < 80 * 80;
            if (near && viewers.add(p.getUniqueId())) p.showBossBar(bar);
            else if (!near && viewers.remove(p.getUniqueId())) p.hideBossBar(bar);
        }
        minions.removeIf(m -> !m.isValid());
        List<Player> targets = targets(30);
        if (targets.isEmpty()) return;
        boss.setTarget(targets.get(0));
        if (++seconds % 4 == 0) attack(targets);
    }

    // Survival players near the boss, closest first
    private List<Player> targets(double range) {
        List<Player> found = new ArrayList<>();
        for (Player p : boss.getWorld().getPlayers()) {
            if (p.isDead() || (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE)) continue;
            if (Newbie.isProtected(p)) continue;
            if (p.getLocation().distanceSquared(boss.getLocation()) <= range * range) found.add(p);
        }
        found.sort(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(boss.getLocation())));
        return found;
    }

    private void hit(Player p, double amount) {
        p.damage(amount * 1.5, boss);
    }

    private void attack(List<Player> targets) {
        int move = ThreadLocalRandom.current().nextInt(3);
        World world = boss.getWorld();
        Location centre = boss.getLocation();
        switch (kind) {
            case WARLORD -> {
                if (move == 0) { // ground slam
                    world.spawnParticle(Particle.EXPLOSION, centre, 20, 4, 0.3, 4);
                    world.playSound(centre, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.7f);
                    for (Player p : targets(8)) {
                        hit(p, 10);
                        p.setVelocity(new Vector(0, 1, 0));
                    }
                } else if (move == 1) { // lightning and flying blocks
                    targets.stream().limit(3).forEach(p -> {
                        world.strikeLightningEffect(p.getLocation());
                        hit(p, 8);
                    });
                    // 10 boulders, shared out between the players
                    for (int i = 0; i < 10; i++) {
                        Player p = targets.get(i % targets.size());
                        Mob thrower = boss;
                        Bukkit.getScheduler().runTaskLater(plugin, () -> {
                            if (boss == thrower && p.isOnline() && !p.isDead()) throwBoulder(p);
                        }, i * 5L);
                    }
                } else {
                    summon();
                }
            }
            case FROST -> {
                if (move == 0) { // freeze
                    targets.forEach(p -> {
                        p.setFreezeTicks(p.getMaxFreezeTicks() + 100);
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 80, 3));
                        world.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 1f);
                    });
                } else if (move == 1) { // ice spikes
                    targets.stream().limit(4).forEach(p -> {
                        world.spawnParticle(Particle.SNOWFLAKE, p.getLocation(), 60, 0.2, 1, 0.2, 0.05);
                        hit(p, 9);
                        p.setVelocity(new Vector(0, 0.8, 0));
                    });
                } else { // snowstorm
                    world.spawnParticle(Particle.SNOWFLAKE, centre.clone().add(0, 3, 0), 600, 10, 3, 10, 0.1);
                    for (Player p : targets(20)) {
                        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 1));
                        hit(p, 4);
                    }
                }
            }
            case EMBER -> {
                if (move == 0) { // charge
                    Vector dash = targets.get(0).getLocation().toVector().subtract(centre.toVector()).setY(0);
                    if (dash.lengthSquared() > 0.01) boss.setVelocity(dash.normalize().multiply(1.8).setY(0.35));
                    world.playSound(centre, Sound.ENTITY_RAVAGER_ROAR, 2f, 1f);
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (boss != null) targets(4).forEach(p -> hit(p, 12));
                    }, 12L);
                } else if (move == 1) { // fire ring
                    for (int i = 0; i < 48; i++) {
                        double angle = i * Math.PI / 24;
                        world.spawnParticle(Particle.FLAME, centre.clone().add(6 * Math.cos(angle), 0.5, 6 * Math.sin(angle)), 8, 0.2, 0.5, 0.2, 0);
                    }
                    for (Player p : targets(7)) {
                        p.setFireTicks(100);
                        hit(p, 6);
                    }
                } else { // meteor rain
                    targets.stream().limit(4).forEach(p -> world.spawn(p.getLocation().add(0, 12, 0), SmallFireball.class, ball -> {
                        tag(ball);
                        ball.setShooter(boss);
                        ball.setIsIncendiary(false);
                        ball.setDirection(new Vector(0, -1, 0));
                    }));
                }
            }
        }
    }

    // A 2x2x2 boulder made of falling blocks, so Bedrock players see it too
    private void throwBoulder(Player target) {
        Location from = boss.getEyeLocation().add(0, 2, 0);
        if (!target.getWorld().equals(from.getWorld())) return;
        Vector velocity = target.getLocation().toVector().subtract(from.toVector()).multiply(0.07);
        velocity.setY(velocity.getY() + 0.4);
        List<FallingBlock> parts = new ArrayList<>();
        for (int x = 0; x < 2; x++) {
            for (int y = 0; y < 2; y++) {
                for (int z = 0; z < 2; z++) {
                    FallingBlock block = from.getWorld().spawnFallingBlock(
                            from.clone().add(x - 0.5, y, z - 0.5), Material.BLACKSTONE.createBlockData());
                    tag(block);
                    block.setDropItem(false);
                    block.setPersistent(false);
                    block.setVelocity(velocity);
                    parts.add(block);
                }
            }
        }
        new BukkitRunnable() {
            int ticks;

            @Override
            public void run() {
                boolean hitTarget = boss != null && parts.stream().anyMatch(part -> part.isValid()
                        && part.getWorld().equals(target.getWorld())
                        && part.getLocation().distanceSquared(target.getLocation()) < 3);
                if (hitTarget) hit(target, 7);
                if (hitTarget || parts.stream().noneMatch(Entity::isValid) || ++ticks > 60) {
                    parts.forEach(Entity::remove);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // Two strands of colour spinning up around the boss
    private void swirl() {
        if (boss == null || !boss.isValid()) return;
        turn += 0.25;
        Color colour = switch (kind) {
            case WARLORD -> Color.fromRGB(150, 40, 220);
            case FROST -> Color.fromRGB(110, 220, 255);
            case EMBER -> Color.fromRGB(255, 110, 20);
        };
        Particle.DustOptions dust = new Particle.DustOptions(colour, 2f);
        double radius = boss.getWidth() + 1;
        double height = boss.getHeight() + 0.5;
        for (int strand = 0; strand < 2; strand++) {
            for (int i = 0; i < 10; i++) {
                double angle = turn + strand * Math.PI + i * 0.5;
                boss.getWorld().spawnParticle(Particle.DUST, boss.getLocation().add(
                        radius * Math.cos(angle), height * i / 10, radius * Math.sin(angle)), 1, 0, 0, 0, 0, dust);
            }
        }
    }

    private void summon() {
        if (minions.size() >= 6) { // war cry: the army charges
            List<Player> prey = targets(30);
            for (int i = 0; i < minions.size() && !prey.isEmpty(); i++) {
                Mob m = minions.get(i);
                Player p = prey.get(i % prey.size());
                m.teleport(p.getLocation());
                m.setTarget(p);
                m.setHealth(m.getAttribute(Attribute.MAX_HEALTH).getValue());
                m.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, 160, 1));
                m.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 160, 1));
            }
            boss.getWorld().playSound(boss.getLocation(), Sound.ENTITY_WITHER_SPAWN, 1f, 1.4f);
            return;
        }
        for (int i = 0; i < 3 && minions.size() < 6; i++) {
            Location at = boss.getLocation().add(ThreadLocalRandom.current().nextDouble(-3, 3), 0,
                    ThreadLocalRandom.current().nextDouble(-3, 3));
            minions.add(boss.getWorld().spawn(at, WitherSkeleton.class, m -> {
                tag(m);
                m.setPersistent(false);
                EntityEquipment gear = m.getEquipment();
                gear.setArmorContents(new ItemStack[]{new ItemStack(Material.NETHERITE_BOOTS),
                        new ItemStack(Material.NETHERITE_LEGGINGS), new ItemStack(Material.NETHERITE_CHESTPLATE),
                        new ItemStack(Material.NETHERITE_HELMET)});
                gear.setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
                gear.setHelmetDropChance(0);
                gear.setChestplateDropChance(0);
                gear.setLeggingsDropChance(0);
                gear.setBootsDropChance(0);
                gear.setItemInMainHandDropChance(0);
            }));
        }
    }

    private void schedule() {
        ZoneId zone = ZoneId.of(plugin.getConfig().getString("boss.timezone", "Africa/Lagos"));
        ZonedDateTime now = ZonedDateTime.now(zone);
        if (now.getDayOfWeek() != DayOfWeek.SATURDAY || now.getHour() != 18 || now.getMinute() >= 5) return;
        String today = now.toLocalDate().toString();
        if (today.equals(yml.getString("last")) || Bukkit.getOnlinePlayers().isEmpty()) return;
        if (start(nextKind(), spawnPoint())) {
            yml.set("last", today);
            save();
        }
    }

    // Who gets the credit, including summons, TNT and pets
    private UUID credit(EntityDamageEvent e) {
        Entity cause = e.getDamageSource().getCausingEntity();
        for (Entity from : new Entity[]{cause, e.getDamageSource().getDirectEntity()}) {
            if (from == null) continue;
            String owner = from.getPersistentDataContainer().get(summonerKey, PersistentDataType.STRING);
            if (owner != null) return UUID.fromString(owner);
        }
        if (cause instanceof Player p) return p.getUniqueId();
        if (cause instanceof Tameable pet && pet.getOwnerUniqueId() != null) return pet.getOwnerUniqueId();
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    public void onMeteor(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof SmallFireball && tagged(e.getDamager())) e.setDamage(4); // 2 hearts
    }

    @EventHandler(ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (!tagged(e.getEntity())) return;
        // The boss and its minions can't hurt each other
        if (tagged(e.getDamageSource().getCausingEntity())) {
            e.setCancelled(true);
            return;
        }
        switch (e.getCause()) {
            case FALL, SUFFOCATION, DROWNING, FIRE, FIRE_TICK, LAVA -> e.setCancelled(true);
            default -> { }
        }
    }

    // Shrinks each hit instead of raising max health, after capping it
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTough(EntityDamageEvent e) {
        if (boss == null || !e.getEntity().equals(boss) || e.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        e.setDamage(Math.min(e.getDamage(), HIT_CAP) / TOUGHNESS);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamaged(EntityDamageEvent e) {
        if (boss == null || !e.getEntity().equals(boss)) return;
        UUID who = credit(e);
        if (who != null) damage.merge(who, Math.min(e.getFinalDamage(), boss.getHealth()) * TOUGHNESS, Double::sum);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (!tagged(e.getEntity())) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        if (boss == null || !e.getEntity().equals(boss)) return;
        List<Map.Entry<UUID, Double>> ranked = new ArrayList<>(damage.entrySet());
        ranked.removeIf(entry -> entry.getValue() < MIN_DAMAGE);
        ranked.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        Bukkit.broadcast(Component.text("\u2694 " + kind.title + " has been slain!", NamedTextColor.GOLD));
        for (int i = 0; i < ranked.size(); i++) {
            UUID id = ranked.get(i).getKey();
            boolean top = i < TOP_SHARDS.length;
            int amount = top ? TOP_SHARDS[i] : OTHER_SHARDS;
            int diamonds = top ? TOP_DIAMONDS[i] : 0;
            reward(id, amount, diamonds);
            if (top) {
                String name = Bukkit.getOfflinePlayer(id).getName();
                Bukkit.broadcast(Component.text((i + 1) + ". " + name + " - " + Math.round(ranked.get(i).getValue() / 2)
                        + " hearts: " + amount + " of each shard + " + diamonds + " diamonds", NamedTextColor.YELLOW));
            }
        }
        int others = ranked.size() - TOP_SHARDS.length;
        if (others > 0) {
            Bukkit.broadcast(Component.text("+" + others + " others got " + OTHER_SHARDS + " of each shard", NamedTextColor.GRAY));
        }
        end();
    }

    // Saved first, so rewards aren't lost if someone logged off mid-fight
    private void reward(UUID id, int amount, int diamonds) {
        String path = "pending." + id;
        yml.set(path + ".shards", yml.getInt(path + ".shards") + amount);
        yml.set(path + ".diamonds", yml.getInt(path + ".diamonds") + diamonds);
        save();
        Player p = Bukkit.getPlayer(id);
        if (p != null && !p.isDead()) claim(p);
    }

    private void claim(Player p) {
        String path = "pending." + p.getUniqueId();
        if (!yml.contains(path)) return;
        int amount = yml.getInt(path + ".shards");
        int diamonds = yml.getInt(path + ".diamonds");
        for (Shards.Type type : Shards.Type.values()) give(p, amount, type);
        for (int left = diamonds; left > 0; left -= 64) {
            drop(p, new ItemStack(Material.DIAMOND, Math.min(left, 64)));
        }
        yml.set(path, null);
        save();
    }

    private void give(Player p, int amount, Shards.Type type) {
        for (int left = amount; left > 0; left -= 64) drop(p, shards.create(type, Math.min(left, 64)));
    }

    private void drop(Player p, ItemStack item) {
        for (ItemStack rest : p.getInventory().addItem(item).values()) {
            p.getWorld().dropItemNaturally(p.getLocation(), rest);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        claim(e.getPlayer());
    }

    @EventHandler
    public void onBurn(EntityCombustEvent e) {
        if (tagged(e.getEntity())) e.setCancelled(true);
    }

    // No griefing: ravager trampling and thrown blocks change nothing
    @EventHandler
    public void onChange(EntityChangeBlockEvent e) {
        if (!tagged(e.getEntity())) return;
        e.setCancelled(true);
        if (e.getEntity() instanceof FallingBlock block) block.remove();
    }
}
