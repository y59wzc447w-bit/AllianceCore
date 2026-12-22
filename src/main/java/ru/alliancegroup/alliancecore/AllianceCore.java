package ru.alliancegroup.alliancecore;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.GameMode;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Projectile;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.EnderPearl;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.*;

public final class AllianceCore extends JavaPlugin implements Listener {
    // Private OWNER rank: bound to the server owner's Minecraft UUID from the supplied server log.
    private static final UUID OWNER_UUID = UUID.fromString("02148792-83e9-3989-9b89-4ff3fc26b241");
    private Economy economy;
    private TabManager tabManager;
    private final Map<UUID, UUID> teleportRequests = new HashMap<>();
    private final Set<UUID> openingCases = new HashSet<>();
    private static final int CASE_PRICE = 100;
    private static final int TITLE_CASE_PRICE = 50;
    private final Set<UUID> openingTitleCases = new HashSet<>();
    private final Set<UUID> mutedPlayers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final List<StanZone> activeStanZones = new ArrayList<>();
    private final Map<UUID, Long> activeEchoShields = new HashMap<>();
    private final Map<UUID, Long> echoCooldowns = new HashMap<>();
    private SphereManager sphereManager;

    @Override public void onEnable() {
        saveDefaultConfig();
        loadMutedPlayers();
        migrateLegacyTabConfig();
        registerStanRecipe();
        registerEchoRecipe();
        sphereManager = new SphereManager(this);
        sphereManager.register();
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            tickStanZones();
            tickEchoShields();
        }, 10L, 10L);
        getServer().getPluginManager().registerEvents(this, this);
        tabManager = new TabManager(this); tabManager.start();
        if (Bukkit.getPluginManager().getPlugin("Vault") != null) {
            RegisteredServiceProvider<Economy> provider = getServer().getServicesManager().getRegistration(Economy.class);
            if (provider != null) economy = provider.getProvider();
        }
        getLogger().info("AllianceCore v" + getPluginMeta().getVersion() + " enabled.");
        if (economy == null) getLogger().warning("Vault economy not found. Auction House transactions are disabled.");
        new AllianceCoreUpdater(this).checkForUpdates();
    }
    private void migrateLegacyTabConfig() {
        List<String> oldHeader = getConfig().getStringList("tab.header");
        if (oldHeader.stream().anyMatch(line -> line.contains("АльянсГрупп"))) {
            getConfig().set("tab.server-ip", "holyfake.falix.gg");
            getConfig().set("tab.player-name-format", "&8▌ &f%title%%rank%&f%player% &8▌");
            getConfig().set("tab.header", List.of(
                    "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━",
                    "&b&l✦ &f&lHOLY&d&lFAKE &b&l✦",
                    "&7Добро пожаловать, &f%player%&7!",
                    "&8На сервере &b&l%online%&7/&f%max% &8игроков",
                    "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"));
            getConfig().set("tab.footer", List.of(
                    "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━",
                    "&b✦ &fТОП УБИЙСТВ &8│ &6✦ &fТОП БОГАТЫХ &8│ &d✦ &fТОП ОНЛАЙНА &8│ &5✦ &fТОП ВИКТОРИН",
                    "&7Сервер: &bholyfake.falix.gg",
                    "&d✦ &fПриятной игры на &dHolyFake&f! &d✦",
                    "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"));
            saveConfig();
            getLogger().info("Migrated old AllianceGroup TAB config to HolyFake.");
        }
    }
    @Override public void onDisable() {
        activeStanZones.clear();
        activeEchoShields.clear();
        echoCooldowns.clear();
        saveConfig();
    }

    private void consumeOneMainHand(Player player) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand == null || hand.getType().isAir()) return;
        if (hand.getAmount() <= 1) {
            player.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
        } else {
            hand.setAmount(hand.getAmount() - 1);
            player.getInventory().setItemInMainHand(hand);
        }
    }

    private ItemStack createDynamitGItem() {
        ItemStack item = new ItemStack(Material.TNT, 1);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("§c§lДинамит Г");
        meta.setLore(List.of("§7Особый динамит AllianceCore", "§eПКМ — активировать"));
        meta.getPersistentDataContainer().set(new NamespacedKey(this, "dynamit_g"),
                PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack createCrystalStarItem() {
        ItemStack item = new ItemStack(Material.NETHER_STAR);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("§d§lКриссталльная звезда");
        meta.setLore(List.of("§7Редкий приз AllianceCore"));
        item.setItemMeta(meta);
        return item;
    }

    private NamespacedKey echoCrystalItemKey() {
        return new NamespacedKey(this, "echo_crystal");
    }

    private ItemStack createEchoCrystalItem() {
        ItemStack item = new ItemStack(Material.HEART_OF_THE_SEA);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("§d§lЭхо-кристалл");
        meta.setLore(List.of(
                "§7Щит на 5 секунд",
                "§7Следующий удар наносит на 50% меньше урона",
                "§7Атакующий отбрасывается и светится 3 секунды",
                "§7Перезарядка: §f60 секунд",
                "§eПКМ — активировать"
        ));
        meta.getPersistentDataContainer().set(echoCrystalItemKey(), PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isEchoCrystal(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        Byte marker = item.getItemMeta().getPersistentDataContainer()
                .get(echoCrystalItemKey(), PersistentDataType.BYTE);
        return marker != null && marker == (byte) 1;
    }

    private void registerEchoRecipe() {
        NamespacedKey key = new NamespacedKey(this, "echo_crystal_recipe");
        Bukkit.removeRecipe(key);
        ShapedRecipe recipe = new ShapedRecipe(key, createEchoCrystalItem());
        recipe.shape("AGA", "GHG", "AGA");
        recipe.setIngredient('A', Material.AMETHYST_SHARD);
        recipe.setIngredient('G', Material.GLOWSTONE_DUST);
        recipe.setIngredient('H', Material.HEART_OF_THE_SEA);
        Bukkit.addRecipe(recipe);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEchoCrystalUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack used = event.getItem();
        if (!isEchoCrystal(used)) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        long now = System.currentTimeMillis();
        long cooldownUntil = echoCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (cooldownUntil > now) {
            long seconds = Math.max(1L, (cooldownUntil - now + 999L) / 1000L);
            player.sendMessage("§cЭхо-кристалл перезаряжается: §f" + seconds + " сек.");
            return;
        }
        if (activeEchoShields.getOrDefault(player.getUniqueId(), 0L) > now) {
            player.sendMessage("§cЭхо-защита уже активна.");
            return;
        }

        activeEchoShields.put(player.getUniqueId(), now + 5_000L);
        echoCooldowns.put(player.getUniqueId(), now + 60_000L);
        if (player.getGameMode() != GameMode.CREATIVE) consumeOneMainHand(player);
        Location effectLocation = player.getLocation().add(0, 1, 0);
        player.getWorld().spawnParticle(Particle.END_ROD, effectLocation, 28, 0.55, 0.55, 0.55, 0.04);
        player.getWorld().playSound(player.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1.0f, 1.2f);
        player.sendMessage("§d§lЭхо-кристалл §fактивирован на 5 секунд!");
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEchoCrystalDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player defender)) return;
        long expiresAt = activeEchoShields.getOrDefault(defender.getUniqueId(), 0L);
        if (expiresAt <= System.currentTimeMillis()) {
            activeEchoShields.remove(defender.getUniqueId());
            return;
        }

        Entity attackerEntity = event.getDamager();
        if (attackerEntity instanceof Projectile projectile
                && projectile.getShooter() instanceof Player shooter) {
            attackerEntity = shooter;
        }
        if (!(attackerEntity instanceof Player attacker) || attacker.equals(defender)) return;

        event.setDamage(event.getDamage() * 0.5);
        activeEchoShields.remove(defender.getUniqueId());

        Vector direction = attacker.getLocation().toVector().subtract(defender.getLocation().toVector());
        if (direction.lengthSquared() < 0.0001) direction = new Vector(0, 0, 1);
        Vector knockback = direction.normalize().multiply(1.15);
        knockback.setY(0.35);
        attacker.setVelocity(attacker.getVelocity().add(knockback));
        attacker.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0, true, true, true));

        defender.getWorld().spawnParticle(Particle.PORTAL, defender.getLocation().add(0, 1, 0),
                32, 0.65, 0.7, 0.65, 0.12);
        defender.getWorld().playSound(defender.getLocation(), Sound.ITEM_TOTEM_USE, 0.8f, 1.5f);
        defender.sendMessage("§dЭхо сработало! §fУрон снижен на 50%.");
        attacker.sendMessage("§5Эхо-кристалл отразил часть удара! Ты подсвечен на 3 секунды.");
    }

    private void tickEchoShields() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, Long>> active = activeEchoShields.entrySet().iterator();
        while (active.hasNext()) {
            Map.Entry<UUID, Long> entry = active.next();
            if (entry.getValue() <= now) {
                Player player = Bukkit.getPlayer(entry.getKey());
                if (player != null) player.sendMessage("§7Защита Эхо-кристалла закончилась.");
                active.remove();
            }
        }
        echoCooldowns.entrySet().removeIf(entry -> entry.getValue() <= now);
    }

    private ItemStack createTrapkiCatalogItem() {
        org.bukkit.plugin.Plugin trapki = Bukkit.getPluginManager().getPlugin("Trapki");
        if (trapki == null || !trapki.isEnabled()) return null;
        try {
            Object result = trapki.getClass().getMethod("createCreativeCatalogItem").invoke(trapki);
            if (result instanceof ItemStack item) return item;
            getLogger().warning("Trapki creative catalogue API returned an unexpected value.");
        } catch (ReflectiveOperationException exception) {
            getLogger().warning("Could not request the Trapki item for creative catalogue: "
                    + exception.getClass().getSimpleName());
        }
        return null;
    }

    private void openCreativeItems(Player player) {
        CreativeItemsHolder holder = new CreativeItemsHolder();
        Inventory inventory = Bukkit.createInventory(holder, 27, "§8§lПредметы HolikFake");
        holder.inventory = inventory;

        addCreativeCatalogItem(holder, 10, createStanItem());
        addCreativeCatalogItem(holder, 11, createEchoCrystalItem());
        addCreativeCatalogItem(holder, 13, createDynamitGItem());
        addCreativeCatalogItem(holder, 14, createCrystalStarItem());
        if (sphereManager != null) {
            addCreativeCatalogItem(holder, 0, sphereManager.createSphere("health", "normal"));
            addCreativeCatalogItem(holder, 1, sphereManager.createSphere("damage", "normal"));
            addCreativeCatalogItem(holder, 2, sphereManager.createSphere("armor", "normal"));
            addCreativeCatalogItem(holder, 3, sphereManager.createSphere("speed", "normal"));
            addCreativeCatalogItem(holder, 5, sphereManager.createSphere("attack_speed", "normal"));
            addCreativeCatalogItem(holder, 6, sphereManager.createRune("health"));
            addCreativeCatalogItem(holder, 7, sphereManager.createRune("damage"));
            addCreativeCatalogItem(holder, 8, sphereManager.createRune("armor"));
            addCreativeCatalogItem(holder, 9, sphereManager.createRune("speed"));
            addCreativeCatalogItem(holder, 17, sphereManager.createRune("attack_speed"));
        }

        ItemStack trapkiItem = createTrapkiCatalogItem();
        if (trapkiItem != null) {
            addCreativeCatalogItem(holder, 12, trapkiItem);
        } else {
            ItemStack missing = new ItemStack(Material.BARRIER);
            ItemMeta meta = missing.getItemMeta();
            meta.setDisplayName("§c§lТрапка не загружена");
            meta.setLore(List.of("§7Проверь, что плагин Trapki включён."));
            missing.setItemMeta(meta);
            inventory.setItem(12, missing);
        }

        ItemStack info = new ItemStack(Material.BOOK);
        ItemMeta infoMeta = info.getItemMeta();
        infoMeta.setDisplayName("§b§lКаталог кастомных предметов");
        infoMeta.setLore(List.of(
                "§7Нажми на предмет, чтобы добавить его",
                "§7в инвентарь в творческом режиме.",
                "§eДоступно только в Creative."
        ));
        info.setItemMeta(infoMeta);
        inventory.setItem(4, info);
        player.openInventory(inventory);
    }

    private void addCreativeCatalogItem(CreativeItemsHolder holder, int slot, ItemStack item) {
        ItemStack clone = item.clone();
        holder.items.put(slot, clone);
        holder.inventory.setItem(slot, clone.clone());
    }

    private static final class CreativeItemsHolder implements InventoryHolder {
        private Inventory inventory;
        private final Map<Integer, ItemStack> items = new HashMap<>();
        @Override public Inventory getInventory() { return inventory; }
    }

    private NamespacedKey stanItemKey() {
        return new NamespacedKey(this, "holyfake_stan");
    }

    private ItemStack createStanItem() {
        ItemStack item = new ItemStack(Material.HEAVY_CORE);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName("§b§lСтан");
        meta.setLore(List.of(
                "§7Куб 30×30×30",
                "§7Длительность: §f15 секунд",
                "§7Блокирует жемчуг и хорусы",
                "§7Замедляет противников внутри",
                "§eПКМ — активировать"
        ));
        meta.getPersistentDataContainer().set(stanItemKey(), PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isStanItem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return false;
        Byte marker = item.getItemMeta().getPersistentDataContainer().get(stanItemKey(), PersistentDataType.BYTE);
        return marker != null && marker == (byte) 1;
    }

    private void registerStanRecipe() {
        NamespacedKey key = new NamespacedKey(this, "stan_recipe");
        Bukkit.removeRecipe(key);
        ShapedRecipe recipe = new ShapedRecipe(key, createStanItem());
        recipe.shape("SBS", "STS", "SBS");
        recipe.setIngredient('S', Material.SPIDER_EYE);
        recipe.setIngredient('B', Material.BLAZE_POWDER);
        recipe.setIngredient('T', Material.TNT);
        Bukkit.addRecipe(recipe);
    }

    private void activateStan(Player player) {
        Location center = player.getLocation();
        StanZone zone = new StanZone(
                center.getWorld(),
                center.getX(),
                center.getY() + 1.0,
                center.getZ(),
                player.getUniqueId(),
                System.currentTimeMillis() + 15_000L
        );
        activeStanZones.add(zone);
        player.getWorld().playSound(center, Sound.BLOCK_BEACON_ACTIVATE, 1.0f, 0.8f);
        player.sendMessage("§b§lСтан §fактивирован! §7Куб 30×30×30 на 15 секунд.");
        player.sendMessage("§7Внутри зоны нельзя использовать жемчуг и хорусы.");
    }

    @EventHandler(ignoreCancelled = true)
    public void onStanUse(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack held = event.getItem();
        if (!isStanItem(held)) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (player.getGameMode() != GameMode.CREATIVE) consumeOneMainHand(player);
        activateStan(player);
    }

    @EventHandler(ignoreCancelled = true)
    public void onStanProjectileLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof EnderPearl pearl)) return;
        if (!(pearl.getShooter() instanceof Player player)) return;
        if (isInsideActiveStan(player.getLocation())) {
            event.setCancelled(true);
            player.sendMessage("§cВнутри Стана нельзя использовать эндер-жемчуг!");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onStanConsume(PlayerItemConsumeEvent event) {
        if (event.getItem().getType() != Material.CHORUS_FRUIT) return;
        if (!isInsideActiveStan(event.getPlayer().getLocation())) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage("§cВнутри Стана нельзя использовать хорусы!");
    }

    @EventHandler(ignoreCancelled = true)
    public void onStanTeleport(PlayerTeleportEvent event) {
        PlayerTeleportEvent.TeleportCause cause = event.getCause();
        if (cause != PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                && cause != PlayerTeleportEvent.TeleportCause.CHORUS_FRUIT
                && cause != PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT) return;
        if (!isInsideActiveStan(event.getFrom())
                && (event.getTo() == null || !isInsideActiveStan(event.getTo()))) return;
        event.setCancelled(true);
        event.getPlayer().sendMessage("§cСтан блокирует телепортацию жемчугом и хорусом!");
    }

    private boolean isInsideActiveStan(Location location) {
        if (location == null || location.getWorld() == null) return false;
        long now = System.currentTimeMillis();
        for (StanZone zone : activeStanZones) {
            if (zone.expiresAtMillis > now && zone.contains(location)) return true;
        }
        return false;
    }

    private void tickStanZones() {
        long now = System.currentTimeMillis();
        Iterator<StanZone> iterator = activeStanZones.iterator();
        while (iterator.hasNext()) {
            StanZone zone = iterator.next();
            if (now >= zone.expiresAtMillis || zone.world == null) {
                Player owner = Bukkit.getPlayer(zone.owner);
                if (owner != null) owner.sendMessage("§7Стан рассеялся.");
                if (zone.world != null) zone.world.playSound(
                        new Location(zone.world, zone.centerX, zone.centerY, zone.centerZ),
                        Sound.BLOCK_BEACON_DEACTIVATE, 0.7f, 1.2f
                );
                iterator.remove();
                continue;
            }

            drawStanBoundary(zone);
            for (Player target : zone.world.getPlayers()) {
                if (!zone.contains(target.getLocation())) continue;
                if (!target.getUniqueId().equals(zone.owner)) {
                    target.addPotionEffect(new PotionEffect(
                            PotionEffectType.SLOWNESS, 25, 1, true, false, false
                    ), true);
                }
            }
        }
    }

    private void drawStanBoundary(StanZone zone) {
        double x1 = zone.centerX - 15.0;
        double x2 = zone.centerX + 15.0;
        double y1 = zone.centerY - 15.0;
        double y2 = zone.centerY + 15.0;
        double z1 = zone.centerZ - 15.0;
        double z2 = zone.centerZ + 15.0;

        drawStanLine(zone.world, x1, y1, z1, x2, y1, z1);
        drawStanLine(zone.world, x2, y1, z1, x2, y1, z2);
        drawStanLine(zone.world, x2, y1, z2, x1, y1, z2);
        drawStanLine(zone.world, x1, y1, z2, x1, y1, z1);

        drawStanLine(zone.world, x1, y2, z1, x2, y2, z1);
        drawStanLine(zone.world, x2, y2, z1, x2, y2, z2);
        drawStanLine(zone.world, x2, y2, z2, x1, y2, z2);
        drawStanLine(zone.world, x1, y2, z2, x1, y2, z1);

        drawStanLine(zone.world, x1, y1, z1, x1, y2, z1);
        drawStanLine(zone.world, x2, y1, z1, x2, y2, z1);
        drawStanLine(zone.world, x2, y1, z2, x2, y2, z2);
        drawStanLine(zone.world, x1, y1, z2, x1, y2, z2);
    }

    private void drawStanLine(World world, double x1, double y1, double z1,
                              double x2, double y2, double z2) {
        for (int step = 0; step <= 15; step++) {
            double progress = step / 15.0;
            world.spawnParticle(
                    Particle.SOUL_FIRE_FLAME,
                    x1 + (x2 - x1) * progress,
                    y1 + (y2 - y1) * progress,
                    z1 + (z2 - z1) * progress,
                    1, 0, 0, 0, 0
            );
        }
    }

    private static final class StanZone {
        private final World world;
        private final double centerX;
        private final double centerY;
        private final double centerZ;
        private final double minX;
        private final double maxX;
        private final double minY;
        private final double maxY;
        private final double minZ;
        private final double maxZ;
        private final UUID owner;
        private final long expiresAtMillis;

        private StanZone(World world, double centerX, double centerY, double centerZ,
                         UUID owner, long expiresAtMillis) {
            this.world = world;
            this.centerX = centerX;
            this.centerY = centerY;
            this.centerZ = centerZ;
            this.minX = centerX - 15.0;
            this.maxX = centerX + 15.0;
            this.minY = centerY - 15.0;
            this.maxY = centerY + 15.0;
            this.minZ = centerZ - 15.0;
            this.maxZ = centerZ + 15.0;
            this.owner = owner;
            this.expiresAtMillis = expiresAtMillis;
        }

        private boolean contains(Location location) {
            return location.getWorld() == world
                    && location.getX() >= minX && location.getX() <= maxX
                    && location.getY() >= minY && location.getY() <= maxY
                    && location.getZ() >= minZ && location.getZ() <= maxZ;
        }
    }


    private void sendResourcePack(Player player) {
        String url = getConfig().getString("resource-pack.url", "https://github.com/y59wzc447w-bit/AllianceCore/releases/latest/download/HolyFake-ResourcePack.zip").trim();
        if (url.isEmpty() || url.equalsIgnoreCase("off")) return;
        try {
            player.setResourcePack(url);
        } catch (IllegalArgumentException ex) {
            getLogger().warning("Invalid resource-pack URL configured: " + url);
        }
    }

    private Location getServerSpawn() {
        Location configured = loadLocation("spawn");
        if (configured != null) return configured;
        if (Bukkit.getWorlds().isEmpty()) return null;
        return Bukkit.getWorlds().get(0).getSpawnLocation();
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player joined = event.getPlayer();
        boolean firstJoin = !joined.hasPlayedBefore();
        sendResourcePack(joined);
        if (tabManager != null) tabManager.updateAll();
        applyRank(joined);
        deliverPendingStoreCrystals(joined);
        if (firstJoin) {
            Bukkit.getScheduler().runTask(this, () -> {
                if (!joined.isOnline()) return;
                Location spawn = getServerSpawn();
                if (spawn != null) {
                    joined.teleport(spawn);
                    joined.sendMessage("§a✦ Добро пожаловать на HolyFake! Ты появился на спавне.");
                } else {
                    joined.sendMessage("§eСпавн пока не настроен. Администратор может установить его командой /setspawn.");
                }
            });
        }
        if (mutedPlayers.contains(joined.getUniqueId())) {
            joined.sendMessage(muteStatusMessage(joined.getUniqueId()));
        }
        if (OWNER_UUID.equals(joined.getUniqueId())) {
            joined.sendTitle("§c§lOWNER", "§6Добро пожаловать, владелец HolyFake!", 10, 60, 10);
            Bukkit.broadcastMessage("§8[§c§lOWNER§8] §f" + joined.getName() + " §eзашёл на HolyFake!");
        }
        if (economy == null) return;
        String path = "auction.pending-payments." + joined.getUniqueId();
        double amount = getConfig().getDouble(path, 0);
        if (amount > 0) { economy.depositPlayer(joined, amount); getConfig().set(path, null); saveConfig(); joined.sendMessage("§aТебе начислено §e" + economy.format(amount) + " §aза продажи на аукционе."); }
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent event) {
        Location spawn = getServerSpawn();
        if (spawn != null) event.setRespawnLocation(spawn);
    }

    private long crystals(UUID id) { return getConfig().getLong("crystals.balances." + id, 0); }
    private void setCrystals(UUID id, long value) { getConfig().set("crystals.balances." + id, Math.max(0, value)); saveConfig(); }
    // Normal gameplay crystals stay separate: they can be transferred and spent on cases.
    private boolean takeCrystals(Player player, long amount) {
        long balance = crystals(player.getUniqueId());
        if (amount < 1 || balance < amount) return false;
        setCrystals(player.getUniqueId(), balance - amount);
        return true;
    }
    private long purchasedCrystals(UUID id) { return getConfig().getLong("crystals.purchased-balances." + id, 0L); }
    private long shopCrystals(UUID id) {
        long earned = crystals(id);
        long purchased = purchasedCrystals(id);
        return purchased > Long.MAX_VALUE - earned ? Long.MAX_VALUE : earned + purchased;
    }
    private boolean takeShopCrystals(Player player, long amount) {
        if (amount < 1 || shopCrystals(player.getUniqueId()) < amount) return false;
        UUID id = player.getUniqueId();
        long purchased = purchasedCrystals(id);
        long fromPurchased = Math.min(purchased, amount);
        getConfig().set("crystals.purchased-balances." + id, purchased - fromPurchased);
        long remaining = amount - fromPurchased;
        if (remaining > 0) getConfig().set("crystals.balances." + id, crystals(id) - remaining);
        saveConfig();
        return true;
    }
    private void addCrystals(UUID id, long amount) { if(amount>0)setCrystals(id,Math.min(Long.MAX_VALUE-amount,crystals(id))+amount); }
    private boolean grantPurchasedCrystals(String username, long amount, String transaction) {
        if (username == null || !username.matches("[A-Za-z0-9_]{3,16}") || amount <= 0
                || transaction == null || !transaction.matches("[A-Za-z0-9_-]{1,128}")) return false;
        List<String> completed = new ArrayList<>(getConfig().getStringList("crystals.store-transactions"));
        if (completed.contains(transaction)) return false;

        Player online = Bukkit.getPlayerExact(username);
        String usernameKey = username.toLowerCase(Locale.ROOT);
        if (online != null) {
            long balance = purchasedCrystals(online.getUniqueId());
            if (amount > Long.MAX_VALUE - balance) return false;
            completed.add(transaction);
            getConfig().set("crystals.store-transactions", completed);
            getConfig().set("crystals.purchased-balances." + online.getUniqueId(), balance + amount);
            saveConfig();
            online.sendMessage("§d✦ Покупка подтверждена! Начислено §b" + amount + " §dкупленных кристаллов.");
        } else {
            // Keep the delivery by username until the player joins. This avoids
            // guessing UUIDs on servers that may run in online-mode or AuthMe/offline-mode.
            completed.add(transaction);
            getConfig().set("crystals.store-transactions", completed);
            getConfig().set("crystals.pending-store-deliveries." + usernameKey + "." + transaction, amount);
            saveConfig();
        }
        return true;
    }

    private void deliverPendingStoreCrystals(Player player) {
        String usernameKey = player.getName().toLowerCase(Locale.ROOT);
        String path = "crystals.pending-store-deliveries." + usernameKey;
        ConfigurationSection pending = getConfig().getConfigurationSection(path);
        if (pending == null) return;

        long total = 0L;
        for (String transaction : pending.getKeys(false)) {
            long amount = pending.getLong(transaction, 0L);
            if (amount <= 0 || amount > Long.MAX_VALUE - total) {
                getLogger().severe("Invalid pending Tebex crystal delivery for " + player.getName()
                        + ". Keeping it for manual review.");
                return;
            }
            total += amount;
        }
        long balance = purchasedCrystals(player.getUniqueId());
        if (total <= 0 || total > Long.MAX_VALUE - balance) {
            getLogger().severe("Cannot apply pending Tebex crystal delivery to " + player.getName()
                    + " due to an invalid amount or balance overflow.");
            return;
        }

        getConfig().set("crystals.purchased-balances." + player.getUniqueId(), balance + total);
        getConfig().set(path, null);
        saveConfig();
        player.sendMessage("§d✦ На твой аккаунт зачислено §b" + total + " §dкупленных кристаллов за заказ Tebex.");
    }
    private void openCrystalCase(Player p) {
        CaseHolder holder=new CaseHolder(); Inventory inv=Bukkit.createInventory(holder,27,"§8✦ §dКрисстал-кейс §8✦"); holder.inventory=inv;
        ItemStack info=new ItemStack(Material.END_CRYSTAL); ItemMeta im=info.getItemMeta(); im.setDisplayName("§d§lКрисстал-кейс"); im.setLore(List.of("§7Цена открытия: §b"+CASE_PRICE+" Криссталлов","§7Твой баланс: §b"+crystals(p.getUniqueId()),"","§eНажми, чтобы открыть кейс!")); info.setItemMeta(im); inv.setItem(13,info);
        for(int s:new int[]{0,1,2,3,4,5,6,7,8,9,10,11,15,16,17,18,19,20,21,22,23,24,25,26}) inv.setItem(s,glass()); p.openInventory(inv);
    }
    private ItemStack glass(){ItemStack i=new ItemStack(Material.PURPLE_STAINED_GLASS_PANE);ItemMeta m=i.getItemMeta();m.setDisplayName("§5✦");i.setItemMeta(m);return i;}
    private void openCase(Player p) {
        if(!openingCases.add(p.getUniqueId()))return;
        if(!takeCrystals(p,CASE_PRICE)){p.sendMessage("§cНедостаточно Криссталлов! Нужно §b"+CASE_PRICE+"§c.");openingCases.remove(p.getUniqueId());return;}
        p.closeInventory(); p.sendMessage("§d✦ Открываешь Крисстал-кейс...");
        Bukkit.getScheduler().runTaskLater(this,()->{
            openingCases.remove(p.getUniqueId()); if(!p.isOnline())return;
            int roll=new Random().nextInt(100); String prize; String rarity; 
            if(roll<35){addCrystals(p.getUniqueId(),25);prize="25 Криссталлов";rarity="§aОБЫЧНЫЙ";}
            else if(roll<60){addCrystals(p.getUniqueId(),60);prize="60 Криссталлов";rarity="§9РЕДКИЙ";}
            else if(roll<80){p.getInventory().addItem(new ItemStack(Material.DIAMOND,5));prize="5 алмазов";rarity="§5ЭПИЧЕСКИЙ";}
            else if(roll<95){addCrystals(p.getUniqueId(),150);prize="150 Криссталлов";rarity="§6ЛЕГЕНДАРНЫЙ";}
            else {ItemStack star=new ItemStack(Material.NETHER_STAR);ItemMeta sm=star.getItemMeta();sm.setDisplayName("§d§lКриссталльная звезда");sm.setLore(List.of("§7Редкий приз AllianceCore"));star.setItemMeta(sm);p.getInventory().addItem(star);prize="Криссталльная звезда";rarity="§c§lМИФИЧЕСКИЙ";}
            String msg="§8[§d✦§8] §e"+p.getName()+" §fвыиграл " +rarity+" §fприз: §b"+prize+"§f!"; Bukkit.broadcastMessage(msg); p.sendMessage("§aБаланс Криссталлов: §b"+crystals(p.getUniqueId()));
        },40L);
    }
    private static final class CaseHolder implements InventoryHolder { Inventory inventory; @Override public Inventory getInventory(){return inventory;} }
    private static final class TitleCaseHolder implements InventoryHolder { Inventory inventory; @Override public Inventory getInventory(){return inventory;} }
    private void openTitleCase(Player p) {
        TitleCaseHolder h=new TitleCaseHolder(); Inventory inv=Bukkit.createInventory(h,27,"§8✦ §dКейс титулов §8✦"); h.inventory=inv;
        for(int s:new int[]{0,1,2,3,4,5,6,7,8,9,10,11,15,16,17,18,19,20,21,23,24,25,26}) inv.setItem(s,glass());
        ItemStack it=new ItemStack(Material.NETHER_STAR); ItemMeta m=it.getItemMeta(); m.setDisplayName("§d§lОткрыть кейс титулов");
        m.setLore(List.of("§7Цена: §b50 Криссталлов","§7Баланс: §b"+crystals(p.getUniqueId()),"","§eНажми, чтобы испытать удачу!")); it.setItemMeta(m); inv.setItem(13,it); p.openInventory(inv);
    }
    private void rollTitleCase(Player p) {
        if(!openingTitleCases.add(p.getUniqueId())) return;
        if(!takeCrystals(p,TITLE_CASE_PRICE)){p.sendMessage("§cНужно 50 Криссталлов!");openingTitleCases.remove(p.getUniqueId());return;}
        p.closeInventory(); p.sendMessage("§d✦ Кейс титулов открывается...");
        Bukkit.getScheduler().runTaskLater(this,()->{
            openingTitleCases.remove(p.getUniqueId()); if(!p.isOnline())return;
            String[] prizes={"Новичок","Воин","Меценат","Бог","Легенда","Босс Сервера"};
            int roll=new Random().nextInt(100); int ix=roll<35?0:roll<65?1:roll<85?2:roll<95?3:roll<99?4:5;
            String prize=prizes[ix]; setTitle(p,prize);
            Bukkit.broadcastMessage("§8[§d✦§8] §e"+p.getName()+" §fвыиграл титул "+titleGradient(prize)+" §fиз кейса!");
        },40L);
    }
    @EventHandler public void onTitleCaseClick(InventoryClickEvent e) {
        if(!(e.getView().getTopInventory().getHolder() instanceof TitleCaseHolder))return;
        e.setCancelled(true); if(e.getWhoClicked() instanceof Player p && e.getClickedInventory()==e.getView().getTopInventory() && e.getRawSlot()==13)rollTitleCase(p);
    }


    // Public ranks only. OWNER is private and is never listed or purchasable.
    private static final String[] RANKS={"Bronze","Silver","Gold","Diamond","Mystic","Alliance"};
    private static final int[] RANK_PRICES={250,750,1500,3000,6000,12000};
    private static final String[] RANK_COLORS={"§6","§f","§e","§b","§d","§6§l"};
    private int rankIndex(String rank) {
        if (rank != null && rank.equalsIgnoreCase("OWNER")) return RANKS.length;
        for (int i=0;i<RANKS.length;i++) if (RANKS[i].equalsIgnoreCase(rank)) return i;
        return -1;
    }
    private String playerRank(UUID id) {
        if (OWNER_UUID.equals(id)) return "OWNER";
        String configured = getConfig().getString("donate.ranks." + id, "None");
        return configured.equalsIgnoreCase("OWNER") ? "None" : configured;
    }
    private String gradientRank(int ix) {
        return switch(ix) {
            case 0 -> "§x§9§1§4§7§4§7B§x§9§A§4§6§4§6r§x§A§3§4§6§4§6o§x§A§D§4§5§4§5n§x§B§6§4§5§4§5z§x§B§F§4§4§4§4e";
            case 1 -> "§x§B§F§B§F§B§FS§x§C§B§C§B§C§Bi§x§D§7§D§7§D§7l§x§E§3§E§3§E§3v§x§E§F§E§F§E§Fr";
            case 2 -> "§x§8§F§6§0§0§0G§x§A§8§7§0§0§0o§x§C§1§8§0§0§0l§x§D§A§9§0§0§0d";
            case 3 -> "§x§2§7§8§D§F§FD§x§4§8§A§5§F§Fi§x§6§9§B§D§F§Fa§x§8§A§D§5§F§Fm§x§A§B§E§D§F§Fo§x§C§C§F§F§F§Fn§x§E§E§F§F§F§Fd";
            case 4 -> "§x§6§B§2§9§A§FM§x§8§6§3§C§B§Fy§x§A§1§4§F§C§Fs§x§B§C§6§2§D§Ft§x§D§7§7§5§E§Fi§x§F§2§8§8§F§Fc";
            case 5 -> "§x§F§F§D§7§0§0A§x§F§F§B§8§0§0l§x§F§F§9§9§0§0l§x§F§F§7§A§0§0i§x§F§F§5§B§0§0a§x§F§F§3§C§0§0n§x§F§F§1§D§0§0c§x§E§F§0§0§0§0e";
            default -> "§x§F§F§1§5§1§5O§x§F§F§3§5§1§5W§x§F§F§6§0§1§5N§x§F§F§9§0§1§5E§x§F§F§C§0§1§5R";
        };
    }
    private String titleGradient(String input) {
        String text = input == null ? "" : input;
        if (text.isEmpty()) return "";
        int[] start = {255, 0, 0}, end = {23, 0, 0};
        StringBuilder out = new StringBuilder();
        int count = text.codePointCount(0, text.length()), n = 0;
        for (int offset = 0; offset < text.length();) {
            int cp = text.codePointAt(offset); offset += Character.charCount(cp);
            double f = count <= 1 ? 0 : (double)n++ / (count - 1);
            int r=(int)Math.round(start[0]+(end[0]-start[0])*f);
            int g=(int)Math.round(start[1]+(end[1]-start[1])*f);
            int b=(int)Math.round(start[2]+(end[2]-start[2])*f);
            out.append(String.format("§x§%1X§%1X§%1X§%1X§%1X§%1X", r>>4,r&15,g>>4,g&15,b>>4,b&15));
            out.appendCodePoint(cp);
        }
        return out.toString();
    }
    public String playerTitle(Player p) {
        String raw=getConfig().getString("titles."+p.getUniqueId(),"");
        return raw.isBlank() ? "" : "§8[§r"+titleGradient(raw)+"§8] §r";
    }
    private String staffRank(UUID id) {
        if (OWNER_UUID.equals(id)) return "OWNER";
        String value = getConfig().getString("staff.ranks." + id, "");
        if ("MODER".equalsIgnoreCase(value)) return "MODER";
        if ("ST_MODER".equalsIgnoreCase(value)) return "ST_MODER";
        return "";
    }

    private String staffPrefix(Player p) {
        return switch (staffRank(p.getUniqueId())) {
            case "OWNER" -> "§8[§c§lOWNER§8] §r";
            case "ST_MODER" -> "§8[§6§lST.MODER§8] §r";
            case "MODER" -> "§8[§a§lMODER§8] §r";
            default -> "";
        };
    }
    private int moderationLevel(CommandSender sender) {
        if (!(sender instanceof Player player)) return 4; // Console
        if (player.hasPermission("alliancecore.moderation.admin")) return 3;
        return switch (staffRank(player.getUniqueId())) {
            case "OWNER" -> 3;
            case "ST_MODER" -> 2;
            case "MODER" -> 1;
            default -> 0;
        };
    }

    private int moderationLevel(UUID targetId, Player onlineTarget) {
        if (onlineTarget != null && onlineTarget.hasPermission("alliancecore.moderation.admin")) return 3;
        return switch (staffRank(targetId)) {
            case "OWNER" -> 3;
            case "ST_MODER" -> 2;
            case "MODER" -> 1;
            default -> 0;
        };
    }

    private boolean canPunish(CommandSender sender, UUID targetId, Player onlineTarget) {
        int actorLevel = moderationLevel(sender);
        if (actorLevel < 1) {
            sender.sendMessage("§cЭта команда доступна только MODER, ST.MODER и OWNER.");
            return false;
        }
        if (sender instanceof Player player && player.getUniqueId().equals(targetId)) {
            sender.sendMessage("§cНельзя применить наказание к самому себе.");
            return false;
        }
        int targetLevel = moderationLevel(targetId, onlineTarget);
        if (targetLevel >= actorLevel) {
            sender.sendMessage("§cНельзя наказать игрока с таким же или более высоким staff-статусом.");
            return false;
        }
        return true;
    }

    private void loadMutedPlayers() {
        mutedPlayers.clear();
        ConfigurationSection section = getConfig().getConfigurationSection("moderation.mutes");
        if (section == null) return;
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (String rawId : new ArrayList<>(section.getKeys(false))) {
            try {
                UUID id = UUID.fromString(rawId);
                long expiresAt = getConfig().getLong("moderation.mutes." + rawId + ".expires-at", 0L);
                if (expiresAt > 0 && expiresAt <= now) {
                    getConfig().set("moderation.mutes." + rawId, null);
                    changed = true;
                } else {
                    mutedPlayers.add(id);
                    if (expiresAt > 0) scheduleMuteExpiry(id, expiresAt);
                }
            } catch (IllegalArgumentException ex) {
                getConfig().set("moderation.mutes." + rawId, null);
                changed = true;
            }
        }
        if (changed) saveConfig();
    }

    private void scheduleMuteExpiry(UUID id, long expiresAt) {
        if (expiresAt <= 0L) return;
        long remaining = Math.max(1L, expiresAt - System.currentTimeMillis());
        long delayTicks = Math.max(1L, (remaining + 49L) / 50L);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            String path = "moderation.mutes." + id;
            long currentExpiry = getConfig().getLong(path + ".expires-at", -1L);
            if (currentExpiry != expiresAt) return;
            if (currentExpiry > 0L && currentExpiry <= System.currentTimeMillis()) {
                getConfig().set(path, null);
                saveConfig();
                mutedPlayers.remove(id);
                Player player = Bukkit.getPlayer(id);
                if (player != null) player.sendMessage("§aСрок мута истёк. Теперь ты можешь писать в чат.");
            } else if (currentExpiry > 0L) {
                scheduleMuteExpiry(id, currentExpiry);
            }
        }, delayTicks);
    }

    private long parseMuteDuration(String input) {
        if (input == null) return -1L;
        String value = input.toLowerCase(Locale.ROOT);
        if (value.equals("perm") || value.equals("permanent") || value.equals("навсегда")) return 0L;
        if (value.length() < 2) return -1L;
        char unit = value.charAt(value.length() - 1);
        long multiplier = switch (unit) {
            case 's' -> 1_000L;
            case 'm' -> 60_000L;
            case 'h' -> 3_600_000L;
            case 'd' -> 86_400_000L;
            case 'w' -> 604_800_000L;
            default -> -1L;
        };
        if (multiplier < 0) return -1L;
        try {
            long amount = Long.parseLong(value.substring(0, value.length() - 1));
            if (amount <= 0) return -1L;
            long millis = Math.multiplyExact(amount, multiplier);
            return millis <= 31_536_000_000L ? millis : -1L;
        } catch (NumberFormatException | ArithmeticException ex) {
            return -1L;
        }
    }

    private String formatMuteTime(long millis) {
        long seconds = Math.max(1L, (millis + 999L) / 1_000L);
        long days = seconds / 86_400L;
        long hours = (seconds % 86_400L) / 3_600L;
        long minutes = (seconds % 3_600L) / 60L;
        if (days > 0) return days + "д " + hours + "ч";
        if (hours > 0) return hours + "ч " + minutes + "м";
        if (minutes > 0) return minutes + "м";
        return seconds + "с";
    }

    private String muteStatusMessage(UUID id) {
        String path = "moderation.mutes." + id;
        String reason = getConfig().getString(path + ".reason", "Не указана");
        long expiresAt = getConfig().getLong(path + ".expires-at", 0L);
        String remaining = expiresAt == 0L ? "навсегда" : formatMuteTime(Math.max(0L, expiresAt - System.currentTimeMillis()));
        return "§c§lЧАТ ЗАБЛОКИРОВАН §8» §7Осталось: §e" + remaining + "§7. Причина: §f" + reason;
    }

    private UUID findMutedUuid(String playerName) {
        Player online = Bukkit.getPlayerExact(playerName);
        if (online != null) return online.getUniqueId();
        ConfigurationSection section = getConfig().getConfigurationSection("moderation.mutes");
        if (section == null) return null;
        for (String rawId : section.getKeys(false)) {
            if (playerName.equalsIgnoreCase(getConfig().getString("moderation.mutes." + rawId + ".name", ""))) {
                try { return UUID.fromString(rawId); } catch (IllegalArgumentException ignored) { return null; }
            }
        }
        return null;
    }

    @EventHandler
    public void onMutedChat(AsyncPlayerChatEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (!mutedPlayers.contains(id)) return;
        event.setCancelled(true);
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> {
            if (player.isOnline() && mutedPlayers.contains(id)) {
                player.sendMessage(muteStatusMessage(id));
            }
        });
    }

    public String rankPrefix(Player p) {
        String staff = staffPrefix(p);
        if (!staff.isEmpty()) return staff;
        int ix = rankIndex(playerRank(p.getUniqueId()));
        return ix < 0 ? "" : "§8[§r" + gradientRank(ix) + "§8] §r";
    }

    public int rankTabOrder(Player p) {
        String staff = staffRank(p.getUniqueId());
        if (staff.equals("OWNER")) return 1;
        if (staff.equals("ST_MODER")) return 2;
        if (staff.equals("MODER")) return 3;
        int ix = rankIndex(playerRank(p.getUniqueId()));
        return ix < 0 ? 20 : 10 + (RANKS.length - 1 - Math.min(ix, RANKS.length - 1));
    }

    private void applyRank(Player p) {
        String prefix = playerTitle(p) + rankPrefix(p);
        p.setDisplayName(prefix + p.getName());
        int ix = rankIndex(playerRank(p.getUniqueId()));
        if (ix >= 3) {
            p.setAllowFlight(true);
        } else if (p.getGameMode() != org.bukkit.GameMode.CREATIVE
                && p.getGameMode() != org.bukkit.GameMode.SPECTATOR) {
            if (p.isFlying()) p.setFlying(false);
            p.setAllowFlight(false);
        }
    }

    private boolean hasDonorAccess(Player p, int minimumRank) {
        return p.isOp() || rankIndex(playerRank(p.getUniqueId())) >= minimumRank;
    }

    private int maxHomes(Player p) {
        int ix = rankIndex(playerRank(p.getUniqueId()));
        int[] limits = {2, 3, 5, 7, 10, 15, 25};
        return ix < 0 ? 1 : limits[Math.min(ix, limits.length - 1)];
    }

    private boolean validHomeName(String name) {
        return name != null && name.length() <= 16 && name.matches("[A-Za-z0-9_-]+");
    }

    private String homePath(Player p, String name) {
        return "homes." + p.getUniqueId() + "." + name;
    }

    private int homeCount(Player p) {
        ConfigurationSection section = getConfig().getConfigurationSection("homes." + p.getUniqueId());
        return section == null ? 0 : (int) section.getKeys(false).stream()
                .filter(section::isConfigurationSection).count();
    }

    private void openDonateShop(Player p) {
        DonateHolder holder = new DonateHolder();
        Inventory inv = Bukkit.createInventory(holder, 27, "§8✦ §6Донат-магазин §8✦");
        holder.inventory = inv;
        int[] slots = {10, 11, 12, 13, 14, 15};

        for (int i = 0; i < RANKS.length; i++) {
            Material material = switch (i) {
                case 0 -> Material.COPPER_INGOT;
                case 1 -> Material.IRON_INGOT;
                case 2 -> Material.GOLD_INGOT;
                case 3 -> Material.DIAMOND;
                case 4 -> Material.AMETHYST_SHARD;
                default -> Material.NETHER_STAR;
            };
            ItemStack item = new ItemStack(material);
            ItemMeta meta = item.getItemMeta();
            meta.setDisplayName(RANK_COLORS[i] + "§l" + RANKS[i]);

            int currentIndex = rankIndex(playerRank(p.getUniqueId()));
            int safeCurrentIndex = Math.min(currentIndex, RANK_PRICES.length - 1);
            int upgradeCost = RANK_PRICES[i] - (currentIndex < 0 ? 0 : RANK_PRICES[safeCurrentIndex]);
            List<String> lore = new ArrayList<>(List.of(
                    "§7Цена улучшения: §b" + Math.max(0, upgradeCost) + " Кристаллов",
                    "§7Полная цена: §b" + RANK_PRICES[i] + " Кристаллов",
                    "§7Твой баланс: §b" + shopCrystals(p.getUniqueId()),
                    "§7Текущий ранг: §f" + (currentIndex < 0 ? "Без ранга" : playerRank(p.getUniqueId())),
                    ""
            ));
            switch (i) {
                case 0 -> lore.add("§a/feed §7и 2 дома");
                case 1 -> lore.add("§a/feed, /heal §7и 3 дома");
                case 2 -> lore.add("§a/feed, /heal, /ec §7и 5 домов");
                case 3 -> lore.add("§aВсе предыдущие, /fly §7и 7 домов");
                case 4 -> lore.add("§aВсе предыдущие, /repair §7и 10 домов");
                case 5 -> lore.add("§aВсе возможности и 15 домов");
            }
            lore.add("");
            lore.add(i <= currentIndex ? "§cУ тебя уже есть этот ранг или выше." : "§eНажми для покупки / улучшения");
            lore.add("§7Цветной префикс и позиция в TAB");
            meta.setLore(lore);
            item.setItemMeta(meta);
            inv.setItem(slots[i], item);
        }

        ItemStack balance = new ItemStack(Material.PRISMARINE_CRYSTALS);
        ItemMeta balanceMeta = balance.getItemMeta();
        balanceMeta.setDisplayName("§bКристаллы для рангов: §f" + shopCrystals(p.getUniqueId()));
        balanceMeta.setLore(List.of("§7Баланс: /crystals", "§7Кейс: /crystalcase"));
        balance.setItemMeta(balanceMeta);
        inv.setItem(22, balance);

        if (OWNER_UUID.equals(p.getUniqueId())) {
            ItemStack owner = new ItemStack(Material.BEACON);
            ItemMeta ownerMeta = owner.getItemMeta();
            ownerMeta.setDisplayName("§c§lOWNER");
            ownerMeta.setLore(List.of("§7Твой персональный ранг владельца", "§7Не продаётся и не передаётся"));
            owner.setItemMeta(ownerMeta);
            inv.setItem(4, owner);
        }
        p.openInventory(inv);
    }

    private void buyRank(Player p, int index) {
        if (index < 0 || index >= RANKS.length) return;
        String current = playerRank(p.getUniqueId());
        int old = rankIndex(current);
        if (index <= old) {
            p.sendMessage("§cУ тебя уже этот ранг или выше.");
            return;
        }
        int price = RANK_PRICES[index] - (old < 0 ? 0 : RANK_PRICES[old]);
        if (!takeShopCrystals(p, price)) {
            p.sendMessage("§cНе хватает Кристаллов. Нужно доплатить: §b" + price);
            return;
        }
        getConfig().set("donate.ranks." + p.getUniqueId(), RANKS[index]);
        saveConfig();
        applyRank(p);
        if (tabManager != null) tabManager.updateAll();
        p.sendMessage("§aТы приобрёл ранг " + gradientRank(index) + "§a!");
        Bukkit.broadcastMessage("§8[§6ДОНАТ§8] §e" + p.getName() + " §fприобрёл ранг " + gradientRank(index) + "§f!");
    }

    private static final class DonateHolder implements InventoryHolder{Inventory inventory;public Inventory getInventory(){return inventory;}}
    private static final class TitleHolder implements InventoryHolder { Inventory inventory; public Inventory getInventory(){return inventory;} }
    private void openTitleMenu(Player p) {
        TitleHolder holder=new TitleHolder();
        Inventory inv=Bukkit.createInventory(holder,27,"§8✦ §cТитулы §8✦"); holder.inventory=inv;
        String[] titles={"Босс Сервера","Легенда","Бог","Меценат","Воин","Новичок"};
        Material[] icons={Material.NETHER_STAR,Material.DRAGON_EGG,Material.TOTEM_OF_UNDYING,Material.GOLD_BLOCK,Material.DIAMOND_SWORD,Material.OAK_SIGN};
        int[] slots={10,11,12,13,14,15};
        for(int i=0;i<titles.length;i++){
            ItemStack it=new ItemStack(icons[i]); ItemMeta m=it.getItemMeta();
            m.setDisplayName(titleGradient(titles[i]));
            m.setLore(List.of("§7Титул: §f"+titles[i],"","§eНажми, чтобы установить"));
            it.setItemMeta(m); inv.setItem(slots[i],it);
        }
        ItemStack clear=new ItemStack(Material.BARRIER); ItemMeta cm=clear.getItemMeta();
        cm.setDisplayName("§cУбрать титул"); cm.setLore(List.of("§7Снять текущий титул")); clear.setItemMeta(cm); inv.setItem(22,clear);
        p.openInventory(inv);
    }
    private void setTitle(Player p,String title) {
        if(title==null||title.isBlank()) getConfig().set("titles."+p.getUniqueId(),null);
        else getConfig().set("titles."+p.getUniqueId(),title);
        saveConfig(); applyRank(p); if(tabManager!=null)tabManager.updateAll();
        p.sendMessage(title==null?"§aТитул снят.":"§aТитул установлен: "+titleGradient(title));
    }
    @EventHandler public void onTitleMenuClick(InventoryClickEvent e) {
        if(!(e.getView().getTopInventory().getHolder() instanceof TitleHolder))return;
        e.setCancelled(true);
        if(!(e.getWhoClicked() instanceof Player p)||e.getClickedInventory()!=e.getView().getTopInventory())return;
        switch(e.getRawSlot()){
            case 10 -> setTitle(p,"Босс Сервера");
            case 11 -> setTitle(p,"Легенда");
            case 12 -> setTitle(p,"Бог");
            case 13 -> setTitle(p,"Меценат");
            case 14 -> setTitle(p,"Воин");
            case 15 -> setTitle(p,"Новичок");
            case 22 -> setTitle(p,null);
        }
    }
    @EventHandler public void onCustomGuiClick(InventoryClickEvent e){if(e.getView().getTopInventory().getHolder() instanceof CaseHolder){e.setCancelled(true);if(e.getWhoClicked() instanceof Player p&&e.getRawSlot()==13)openCase(p);return;}if(e.getView().getTopInventory().getHolder() instanceof DonateHolder){e.setCancelled(true);if(!(e.getWhoClicked() instanceof Player p)||e.getClickedInventory()!=e.getView().getTopInventory())return;int slot=e.getRawSlot();int[] slots={10,11,12,13,14,15};for(int i=0;i<slots.length;i++)if(slot==slots[i]){p.closeInventory();buyRank(p,i);return;}}}

    @EventHandler
    public void onCreativeCatalogClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder() instanceof CreativeItemsHolder holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)
                || event.getClickedInventory() != event.getView().getTopInventory()) return;
        if (player.getGameMode() != GameMode.CREATIVE) {
            player.closeInventory();
            player.sendMessage("§cКаталог доступен только в творческом режиме.");
            return;
        }

        ItemStack selected = holder.items.get(event.getRawSlot());
        if (selected == null) return;
        Map<Integer, ItemStack> leftovers = player.getInventory().addItem(selected.clone());
        leftovers.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 1.4f);
        player.sendMessage("§aПредмет добавлен: §f" + selected.getItemMeta().getDisplayName());
    }


 
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name=command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("spheres")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Эту команду может выполнить только игрок.");
                return true;
            }
            sphereManager.openCatalog(player);
            return true;
        }
        if (name.equals("sphere")) {
            return sphereManager.handleSphereCommand(sender, args);
        }
        if (name.equals("rune")) {
            return sphereManager.handleRuneCommand(sender, args);
        }
        if (name.equals("items")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Эту команду может выполнить только игрок.");
                return true;
            }
            if (player.getGameMode() != GameMode.CREATIVE) {
                player.sendMessage("§cКаталог кастомных предметов доступен только в творческом режиме.");
                return true;
            }
            openCreativeItems(player);
            return true;
        }
        if (name.equals("echo")) {
            if (!sender.hasPermission("alliancecore.echo.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            if (args.length < 2 || !args[0].equalsIgnoreCase("give")) {
                sender.sendMessage("§e/echo give <игрок> [количество]");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage("§cИгрок должен быть онлайн.");
                return true;
            }
            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException ex) {
                    sender.sendMessage("§cКоличество должно быть числом от 1 до 64.");
                    return true;
                }
            }
            if (amount < 1 || amount > 64) {
                sender.sendMessage("§cКоличество должно быть от 1 до 64.");
                return true;
            }
            ItemStack item = createEchoCrystalItem();
            item.setAmount(amount);
            Map<Integer, ItemStack> leftovers = target.getInventory().addItem(item);
            leftovers.values().forEach(stack -> target.getWorld().dropItemNaturally(target.getLocation(), stack));
            sender.sendMessage("§aВыдано §d" + amount + " §aЭхо-кристалл(ов) игроку §f" + target.getName() + "§a.");
            target.sendMessage("§dТы получил §lЭхо-кристалл§d! ПКМ для активации.");
            return true;
        }
        if (name.equals("stan")) {
            if (!sender.hasPermission("alliancecore.stan.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            if (args.length < 2 || !args[0].equalsIgnoreCase("give")) {
                sender.sendMessage("§e/stan give <игрок> [количество]");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage("§cИгрок должен быть онлайн.");
                return true;
            }
            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException ex) {
                    sender.sendMessage("§cКоличество должно быть числом от 1 до 64.");
                    return true;
                }
            }
            if (amount < 1 || amount > 64) {
                sender.sendMessage("§cКоличество должно быть от 1 до 64.");
                return true;
            }
            ItemStack item = createStanItem();
            item.setAmount(amount);
            Map<Integer, ItemStack> leftovers = target.getInventory().addItem(item);
            leftovers.values().forEach(stack -> target.getWorld().dropItemNaturally(target.getLocation(), stack));
            sender.sendMessage("§aВыдано §b" + amount + " §aпредм. §bСтан §aигроку §f" + target.getName() + "§a.");
            target.sendMessage("§bТы получил предмет §lСтан§b! ПКМ для активации.");
            return true;
        }
        if(name.equals("rtp")) {
            if(!(sender instanceof Player p)){sender.sendMessage("Команда только для игрока.");return true;}
            World world=p.getWorld();
            java.util.concurrent.ThreadLocalRandom random=java.util.concurrent.ThreadLocalRandom.current();
            for(int attempt=0;attempt<60;attempt++){
                int x=p.getLocation().getBlockX()+random.nextInt(-1001,1001);
                int z=p.getLocation().getBlockZ()+random.nextInt(-1001,1001);
                if(!world.getWorldBorder().isInside(new Location(world,x,world.getMinHeight(),z)))continue;
                int y=world.getHighestBlockYAt(x,z);
                if(y<=world.getMinHeight()||y>=world.getMaxHeight()-2)continue;
                Location ground=new Location(world,x,y,z);
                Material floor=ground.getBlock().getType();
                if(!floor.isSolid()||floor==Material.MAGMA_BLOCK||floor==Material.CACTUS||floor==Material.CAMPFIRE||floor==Material.SOUL_CAMPFIRE)continue;
                Location destination=ground.add(0.5,1,0.5);
                if(!destination.getBlock().isPassable()||!destination.clone().add(0,1,0).getBlock().isPassable())continue;
                if(destination.distanceSquared(world.getSpawnLocation())<22500)continue;
                p.teleport(destination);
                p.sendMessage("§a✦ Ты телепортирован в случайное безопасное место!");
                return true;
            }
            p.sendMessage("§cНе удалось найти безопасное место. Попробуй /rtp ещё раз.");
            return true;
        }
        if(name.equals("mega")) {
            if(!sender.hasPermission("alliancecore.megavaip")) {
                sender.sendMessage("§cНедостаточно прав. Требуется alliancecore.megavaip.");
                return true;
            }
            if(args.length!=1 || !args[0].equalsIgnoreCase("vaip")) {
                sender.sendMessage("§c/mega vaip — полный вайп всех миров, регионов, домов и аукциона.");
                sender.sendMessage("§aТитулы, донат-ранги и Криссталлы сохраняются.");
                sender.sendMessage("§eТребуется оператор или консоль. Команда необратима!");
                return true;
            }
            if(sender instanceof Player player && !player.isOp()) {
                sender.sendMessage("§cЗапускать мега-вайп может только оператор или консоль.");
                return true;
            }
            List<World> worlds=new ArrayList<>();
            for(World world:Bukkit.getWorlds()) if(!world.getName().equalsIgnoreCase("spawn")) worlds.add(world);
            if(worlds.isEmpty()) { sender.sendMessage("§eВсе миры кроме spawn уже отсутствуют; игровой вайп данных выполнен."); }

            Bukkit.broadcastMessage("§4§l[МЕГА-ВАЙП] §cИгроки отключаются, все миры кроме spawn будут пересозданы!");
            for(Player online:new ArrayList<>(Bukkit.getOnlinePlayers())) online.kickPlayer("§cМега-вайп. Подключись после завершения.");
            Bukkit.getScheduler().runTaskLater(this,()->{
                for(World world:worlds) {
                    String worldName=world.getName();
                    World.Environment env=world.getEnvironment();
                    org.bukkit.WorldType type=world.getWorldType();
                    if(!Bukkit.unloadWorld(world,false)) {
                        getLogger().severe("Не удалось выгрузить мир "+worldName+"; вайп остановлен.");
                        sender.sendMessage("§cНе удалось выгрузить мир "+worldName+". Проверь консоль.");
                        return;
                    }
                    java.io.File folder=new java.io.File(Bukkit.getWorldContainer(),worldName);
                    try {
                        deleteRecursively(folder);
                    } catch(java.io.IOException ex) {
                        getLogger().severe("Ошибка удаления мира "+worldName+": "+ex.getMessage());
                        sender.sendMessage("§cОшибка удаления "+worldName+". См. консоль.");
                        return;
                    }
                    World recreated=new org.bukkit.WorldCreator(worldName).environment(env).type(type).createWorld();
                    if(recreated==null) {
                        getLogger().severe("Не удалось пересоздать мир "+worldName);
                        sender.sendMessage("§cМир "+worldName+" удалён, но не пересоздан! См. консоль.");
                        return;
                    }
                }
                ConfigurationSection regions=getConfig().getConfigurationSection("regions");
                if(regions!=null) for(String id:new ArrayList<>(regions.getKeys(false))) removeClaimDisplay(id);
                for(String key:List.of("homes","regions","auction.listings","auction.pending-payments","auction.next-id")) getConfig().set(key,null);
                saveConfig();
                Bukkit.broadcastMessage("§a§l[МЕГА-ВАЙП] §fМиры пересозданы, регионы/дома/аукцион очищены.");
                sender.sendMessage("§aВайп завершён. Мир spawn сохранён; титулы, донат-ранги и Криссталлы сохранены.");
            },20L);
            return true;
        }
        if(name.equals("vaip")) {
            if(!sender.hasPermission("alliancecore.vaip")) {
                sender.sendMessage("§cНедостаточно прав. Требуется alliancecore.vaip.");
                return true;
            }
            if(args.length!=1 || !args[0].equalsIgnoreCase("confirm")) {
                sender.sendMessage("§cВНИМАНИЕ: вайп удалит игровые данные игроков (дома, регионы, титулы, ранги, Криссталлы, аукцион).");
                sender.sendMessage("§eДля подтверждения: §f/vaip confirm");
                return true;
            }
            if(sender instanceof Player player && !player.isOp()) {
                sender.sendMessage("§cПодтверждать вайп может только консоль или оператор.");
                return true;
            }
            for(Player online : Bukkit.getOnlinePlayers()) {
                online.sendMessage("§c§l[ВАЙП] §eАдминистратор запустил вайп игровых данных!");
            }
            ConfigurationSection regions = getConfig().getConfigurationSection("regions");
            if(regions != null) {
                for(String id : new ArrayList<>(regions.getKeys(false))) removeClaimDisplay(id);
            }
            // Clear persisted player/economy/claim data, retaining unrelated server settings and spawn.
            for(String key : List.of("homes", "regions", "titles", "donate.ranks", "crystals.balances",
                    "auction.listings", "auction.pending-payments", "auction.next-id")) {
                getConfig().set(key, null);
            }
            saveConfig();
            Bukkit.broadcastMessage("§a§l[ВАЙП] §fИгровые данные очищены. Мир и спавн сохранены.");
            sender.sendMessage("§aВайп игровых данных завершён. Миры и спавн не удалялись.");
            return true;
        }
        if(name.equals("title")) {
            if(sender instanceof Player player && args.length==0){openTitleMenu(player);return true;}
            if(!sender.hasPermission("alliancecore.title.admin")) { sender.sendMessage("§cНедостаточно прав."); return true; }
            if(args.length<2) { sender.sendMessage("§e/title set <игрок> <титул> | /title clear <игрок>"); return true; }
            Player target=Bukkit.getPlayerExact(args[1]);
            if(target==null) { sender.sendMessage("§cИгрок должен быть онлайн."); return true; }
            if(args[0].equalsIgnoreCase("set")&&args.length>=3) {
                String value=String.join(" ",Arrays.copyOfRange(args,2,args.length)).trim();
                if(value.length()>32) { sender.sendMessage("§cТитул максимум 32 символа."); return true; }
                getConfig().set("titles."+target.getUniqueId(),value); saveConfig(); applyRank(target);
                if(tabManager!=null)tabManager.updateAll();
                sender.sendMessage("§aТитул установлен: §f"+value); return true;
            }
            if(args[0].equalsIgnoreCase("clear")) {
                getConfig().set("titles."+target.getUniqueId(),null); saveConfig(); applyRank(target);
                if(tabManager!=null)tabManager.updateAll();
                sender.sendMessage("§aТитул удалён."); return true;
            }
            sender.sendMessage("§e/title set <игрок> <титул> | /title clear <игрок>"); return true;
        }
        if(name.equals("crystals")){
            if(args.length==0){
                if(sender instanceof Player p){
                    sender.sendMessage("§d✦ Игровые кристаллы: §b"+crystals(p.getUniqueId()));
                    sender.sendMessage("§a✦ Купленные кристаллы: §b"+purchasedCrystals(p.getUniqueId()));
                    sender.sendMessage("§7Доступно для /donate: §f"+shopCrystals(p.getUniqueId()));
                } else sender.sendMessage("Команда только для игрока.");
                return true;
            }
            if(args[0].equalsIgnoreCase("top")){sender.sendMessage("§d§lТоп Кристаллов:");Bukkit.getOnlinePlayers().stream().sorted(Comparator.comparingLong((Player x)->shopCrystals(x.getUniqueId())).reversed()).limit(10).forEach(x->sender.sendMessage("§e"+x.getName()+" §7— §b"+shopCrystals(x.getUniqueId())));return true;}
            if(args[0].equalsIgnoreCase("pay")&&sender instanceof Player p&&args.length==3){Player t=Bukkit.getPlayerExact(args[1]);long n;try{n=Long.parseLong(args[2]);}catch(Exception ex){p.sendMessage("§cУкажи целое число.");return true;}if(t==null||t.equals(p)||n<=0||!takeCrystals(p,n)){p.sendMessage("§cПеревод доступен только из игровых кристаллов. Игрок недоступен или недостаточно средств.");return true;}addCrystals(t.getUniqueId(),n);p.sendMessage("§aПереведено §b"+n+" Кристаллов");t.sendMessage("§aПолучено §b"+n+" Кристаллов §aот §f"+p.getName());return true;}
            if(args[0].equalsIgnoreCase("give")&&sender.hasPermission("alliancecore.crystals.admin")&&args.length==3){Player t=Bukkit.getPlayerExact(args[1]);long n;try{n=Long.parseLong(args[2]);}catch(Exception ex){sender.sendMessage("Неверная сумма.");return true;}if(t==null||n<=0){sender.sendMessage("Игрок онлайн и сумма > 0 обязательны.");return true;}addCrystals(t.getUniqueId(),n);sender.sendMessage("Выдано.");t.sendMessage("§d✦ Администратор начислил тебе §b"+n+" Кристаллов!");return true;}
            if(args[0].equalsIgnoreCase("store-give")&&sender instanceof org.bukkit.command.ConsoleCommandSender&&args.length==5){
                String username=args[1];
                long amount;
                long quantity;
                try {
                    amount=Long.parseLong(args[2]);
                    quantity=Long.parseLong(args[3]);
                } catch (NumberFormatException ex) {
                    sender.sendMessage("[AllianceCore] Invalid Tebex crystal amount or quantity.");
                    return true;
                }
                String transaction=args[4];
                if(username.length()<3||username.length()>16||!username.matches("[A-Za-z0-9_]+")
                        ||amount<=0||amount>1000000000L||quantity<=0||quantity>1000
                        ||amount>1000000000L/quantity||!transaction.matches("[A-Za-z0-9_-]{1,128}")){
                    sender.sendMessage("[AllianceCore] Invalid Tebex crystal grant arguments.");
                    return true;
                }
                long total=amount*quantity;
                if(!grantPurchasedCrystals(username,total,transaction)){
                    sender.sendMessage("[AllianceCore] Tebex package delivery was already processed or grant data was invalid: "+transaction);
                    return true;
                }
                sender.sendMessage("[AllianceCore] Accepted Tebex order "+transaction+" for "+username
                        + ": "+total+" purchased crystals credited or queued for the next login.");
                return true;
            }
            sender.sendMessage("§e/crystals [top|pay игрок сумма|give игрок сумма]");
            sender.sendMessage("§7Tebex package command: /crystals store-give <ник> <кристаллы> <количество> <transaction-packageId>");
            return true;
        }
        if(name.equals("crystalcase")){if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}openCrystalCase(p);return true;}
        if(name.equals("titlecase")){if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}openTitleCase(p);return true;}
        if(name.equals("donate")) {
            if(args.length == 0 || args[0].equalsIgnoreCase("shop")) {
                if(!(sender instanceof Player p)) {
                    sender.sendMessage("Магазин доната доступен только игроку.");
                    return true;
                }
                openDonateShop(p);
                return true;
            }

            if(args[0].equalsIgnoreCase("info")) {
                Player target;
                if(args.length >= 2) target = Bukkit.getPlayerExact(args[1]);
                else target = sender instanceof Player p ? p : null;

                if(target == null) {
                    sender.sendMessage("§cИгрок не найден. Используй /donate info <игрок>.");
                    return true;
                }

                String rank = playerRank(target.getUniqueId());
                int ix = rankIndex(rank);
                String staff = staffRank(target.getUniqueId());
                String shown = !staff.isEmpty() ? staff : (ix < 0 ? "Без ранга" : rank);
                sender.sendMessage("§6§lСТАТУС §8» §f" + target.getName() + " §7— " + shown);
                return true;
            }

            if(args[0].equalsIgnoreCase("set") || args[0].equalsIgnoreCase("give")) {
                if(!sender.hasPermission("alliancecore.donate.admin")) {
                    sender.sendMessage("§cНедостаточно прав. Требуется alliancecore.donate.admin.");
                    return true;
                }
                if(args.length != 3) {
                    sender.sendMessage("§e/donate set <игрок> <Bronze|Silver|Gold|Diamond|Mystic|Alliance>");
                    return true;
                }

                Player target = Bukkit.getPlayerExact(args[1]);
                if(target == null) {
                    sender.sendMessage("§cИгрок должен быть онлайн.");
                    return true;
                }

                int ix = rankIndex(args[2]);
                if(ix < 0 || ix >= RANKS.length) {
                    sender.sendMessage("§cНеизвестный ранг. OWNER — только персональный ранг владельца.");
                    return true;
                }
                if (OWNER_UUID.equals(target.getUniqueId())) {
                    sender.sendMessage("§cПерсональный ранг OWNER нельзя заменить.");
                    return true;
                }

                getConfig().set("donate.ranks." + target.getUniqueId(), RANKS[ix]);
                saveConfig();
                applyRank(target);
                if(tabManager != null) tabManager.updateAll();

                sender.sendMessage("§aИгроку §f" + target.getName() + " §aвыдан ранг " + gradientRank(ix) + "§a.");
                target.sendMessage("§6§lДОНАТ §8» §aТебе выдан ранг " + gradientRank(ix) + "§a!");
                Bukkit.broadcastMessage("§8[§6ДОНАТ§8] §f" + target.getName() + " §aполучил ранг " + gradientRank(ix) + "§a!");
                return true;
            }

            if(args[0].equalsIgnoreCase("remove")) {
                if(!sender.hasPermission("alliancecore.donate.admin")) {
                    sender.sendMessage("§cНедостаточно прав. Требуется alliancecore.donate.admin.");
                    return true;
                }
                if(args.length != 2) {
                    sender.sendMessage("§e/donate remove <игрок>");
                    return true;
                }

                Player target = Bukkit.getPlayerExact(args[1]);
                if(target == null) {
                    sender.sendMessage("§cИгрок должен быть онлайн.");
                    return true;
                }

                if (OWNER_UUID.equals(target.getUniqueId())) {
                    sender.sendMessage("§cПерсональный ранг OWNER нельзя снять.");
                    return true;
                }
                getConfig().set("donate.ranks." + target.getUniqueId(), null);
                saveConfig();
                applyRank(target);
                if(tabManager != null) tabManager.updateAll();

                sender.sendMessage("§aДонат-ранг игрока §f" + target.getName() + " §aудалён.");
                target.sendMessage("§eТвой донат-ранг был снят.");
                return true;
            }

            sender.sendMessage("§e/donate — магазин | /donate info [игрок] | /donate set <игрок> <ранг> | /donate remove <игрок>");
            return true;
        }

        if (name.equals("feed") || name.equals("heal") || name.equals("ec") || name.equals("fly") || name.equals("repair")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Команда доступна только игроку.");
                return true;
            }
            int requiredRank = switch (name) {
                case "feed" -> 0;
                case "heal" -> 1;
                case "ec" -> 2;
                case "fly" -> 3;
                case "repair" -> 4;
                default -> 99;
            };
            if (!hasDonorAccess(p, requiredRank)) {
                p.sendMessage("§cЭта возможность доступна с ранга §e" + RANKS[requiredRank] + "§c. Магазин: §f/donate");
                return true;
            }
            switch (name) {
                case "feed" -> {
                    p.setFoodLevel(20);
                    p.setSaturation(20.0f);
                    p.sendMessage("§aТы восстановил сытость.");
                }
                case "heal" -> {
                    var maxHealth = p.getAttribute(Attribute.MAX_HEALTH);
                    p.setHealth(maxHealth == null ? 20.0 : maxHealth.getValue());
                    p.setFireTicks(0);
                    p.sendMessage("§aЗдоровье восстановлено.");
                }
                case "ec" -> p.openInventory(p.getEnderChest());
                case "fly" -> {
                    if (p.getGameMode() == org.bukkit.GameMode.CREATIVE
                            || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) {
                        p.sendMessage("§eВ этом режиме полёт уже доступен.");
                        return true;
                    }
                    p.setAllowFlight(true);
                    boolean enable = !p.isFlying();
                    p.setFlying(enable);
                    p.sendMessage(enable ? "§aПолёт включён." : "§eПолёт выключен.");
                }
                case "repair" -> {
                    ItemStack held = p.getInventory().getItemInMainHand();
                    if (held.getType() == Material.AIR) {
                        p.sendMessage("§cВозьми предмет в основную руку.");
                        return true;
                    }
                    ItemMeta meta = held.getItemMeta();
                    if (!(meta instanceof Damageable damageable) || damageable.getDamage() <= 0) {
                        p.sendMessage("§eПредмет уже починен или не имеет прочности.");
                        return true;
                    }
                    damageable.setDamage(0);
                    held.setItemMeta(meta);
                    p.sendMessage("§aПредмет в основной руке починен.");
                }
            }
            return true;
        }
        if (name.equals("kick")) {
            if (args.length < 1) {
                sender.sendMessage("§e/kick <игрок> [причина]");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage("§cИгрок должен быть онлайн.");
                return true;
            }
            if (!canPunish(sender, target.getUniqueId(), target)) return true;
            String reason = args.length >= 2 ? String.join(" ", Arrays.copyOfRange(args, 1, args.length)) : "Нарушение правил";
            String by = sender instanceof Player player ? player.getName() : "Консоль";
            target.kickPlayer("§c§lТЫ БЫЛ КИКНУТ С СЕРВЕРА\n§7Причина: §f" + reason + "\n§7Модератор: §f" + by);
            sender.sendMessage("§aИгрок §f" + target.getName() + " §aкикнут. Причина: §f" + reason);
            getLogger().info(by + " kicked " + target.getName() + ": " + reason);
            return true;
        }

        if (name.equals("mute")) {
            if (args.length < 2) {
                sender.sendMessage("§e/mute <игрок> <время|perm> [причина]");
                sender.sendMessage("§7Примеры: 10m, 2h, 1d, 7d, perm");
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[0]);
            if (target == null) {
                sender.sendMessage("§cИгрок должен быть онлайн.");
                return true;
            }
            if (!canPunish(sender, target.getUniqueId(), target)) return true;
            long duration = parseMuteDuration(args[1]);
            if (duration < 0L) {
                sender.sendMessage("§cНеверное время. Форматы: 10s, 15m, 2h, 1d, 1w или perm. Максимум — 365d.");
                return true;
            }
            String reason = args.length >= 3 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "Нарушение правил чата";
            String by = sender instanceof Player player ? player.getName() : "Консоль";
            long expiresAt = duration == 0L ? 0L : System.currentTimeMillis() + duration;
            String path = "moderation.mutes." + target.getUniqueId();
            getConfig().set(path + ".name", target.getName());
            getConfig().set(path + ".expires-at", expiresAt);
            getConfig().set(path + ".reason", reason);
            getConfig().set(path + ".by", by);
            getConfig().set(path + ".created-at", System.currentTimeMillis());
            saveConfig();
            mutedPlayers.add(target.getUniqueId());
            if (expiresAt > 0L) scheduleMuteExpiry(target.getUniqueId(), expiresAt);
            target.sendMessage(muteStatusMessage(target.getUniqueId()));
            sender.sendMessage("§aИгрок §f" + target.getName() + " §aполучил мут на §e" + (duration == 0L ? "навсегда" : formatMuteTime(duration)) + "§a. Причина: §f" + reason);
            getLogger().info(by + " muted " + target.getName() + " for " + (duration == 0L ? "permanent" : formatMuteTime(duration)) + ": " + reason);
            return true;
        }

        if (name.equals("unmute")) {
            if (args.length != 1) {
                sender.sendMessage("§e/unmute <игрок>");
                return true;
            }
            UUID targetId = findMutedUuid(args[0]);
            if (targetId == null || !getConfig().contains("moderation.mutes." + targetId)) {
                sender.sendMessage("§cДля этого игрока мут не найден.");
                return true;
            }
            Player target = Bukkit.getPlayer(targetId);
            if (!canPunish(sender, targetId, target)) return true;
            getConfig().set("moderation.mutes." + targetId, null);
            saveConfig();
            mutedPlayers.remove(targetId);
            sender.sendMessage("§aМут игрока §f" + args[0] + " §aснят.");
            if (target != null) target.sendMessage("§aТвой мут снят. Теперь ты можешь писать в чат.");
            getLogger().info((sender instanceof Player player ? player.getName() : "Console") + " unmuted " + args[0]);
            return true;
        }

        if (name.equals("staff")) {
            if (!(sender instanceof Player owner) || !OWNER_UUID.equals(owner.getUniqueId())) {
                sender.sendMessage("§cТолько владелец сервера может выдавать и снимать staff-ранги.");
                return true;
            }
            if (args.length == 0) {
                owner.sendMessage("§e/staff set <игрок> <moder|st.moder>");
                owner.sendMessage("§e/staff remove <игрок>");
                return true;
            }

            String action = args[0].toLowerCase(Locale.ROOT);
            if (action.equals("set") && args.length == 3) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    owner.sendMessage("§cИгрок должен быть онлайн.");
                    return true;
                }
                if (OWNER_UUID.equals(target.getUniqueId())) {
                    owner.sendMessage("§cOWNER нельзя заменить staff-рангом.");
                    return true;
                }

                String requested = args[2].toLowerCase(Locale.ROOT).replace(".", "").replace("_", "");
                String staffRank;
                if (requested.equals("moder") || requested.equals("moderator")) {
                    staffRank = "MODER";
                } else if (requested.equals("stmoder") || requested.equals("senior") || requested.equals("seniormoder")) {
                    staffRank = "ST_MODER";
                } else {
                    owner.sendMessage("§cДоступно: moder или st.moder.");
                    return true;
                }

                getConfig().set("staff.ranks." + target.getUniqueId(), staffRank);
                saveConfig();
                applyRank(target);
                if (tabManager != null) tabManager.updateAll();

                String display = staffRank.equals("ST_MODER") ? "§6§lST.MODER" : "§a§lMODER";
                owner.sendMessage("§aИгроку §f" + target.getName() + " §aвыдан статус " + display + "§a.");
                target.sendMessage("§6§lSTAFF §8» §aТебе выдан статус " + display + "§a.");
                Bukkit.broadcastMessage("§8[§bSTAFF§8] §f" + target.getName() + " §aполучил статус " + display + "§a!");
                return true;
            }

            if (action.equals("remove") && args.length == 2) {
                Player target = Bukkit.getPlayerExact(args[1]);
                if (target == null) {
                    owner.sendMessage("§cИгрок должен быть онлайн.");
                    return true;
                }
                if (OWNER_UUID.equals(target.getUniqueId())) {
                    owner.sendMessage("§cТвой персональный OWNER-статус нельзя снять.");
                    return true;
                }

                getConfig().set("staff.ranks." + target.getUniqueId(), null);
                saveConfig();
                applyRank(target);
                if (tabManager != null) tabManager.updateAll();

                owner.sendMessage("§aStaff-статус игрока §f" + target.getName() + " §aснят.");
                target.sendMessage("§eТвой staff-статус был снят.");
                Bukkit.broadcastMessage("§8[§bSTAFF§8] §fС игрока " + target.getName() + " §eснят staff-статус.");
                return true;
            }

            owner.sendMessage("§e/staff set <игрок> <moder|st.moder>");
            owner.sendMessage("§e/staff remove <игрок>");
            return true;
        }

        if(name.equals("dynamitg")){if(!(sender instanceof Player p)){sender.sendMessage("Эту команду может выполнить только игрок.");return true;}ItemStack item=createDynamitGItem();Map<Integer,ItemStack> leftovers=p.getInventory().addItem(item);leftovers.values().forEach(stack->p.getWorld().dropItemNaturally(p.getLocation(),stack));p.sendMessage("§aТы получил §c§lДинамит Г§a!");return true;}
        if(name.equals("setspawn")){if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}if(!p.hasPermission("alliancecore.setspawn")){p.sendMessage("§cНедостаточно прав.");return true;}saveLocation("spawn",p.getLocation());p.sendMessage("§aСпавн сервера установлен!");return true;}
        if(name.equals("spawn")){if(!(sender instanceof Player p)){sender.sendMessage("Только игрок.");return true;}Location loc=loadLocation("spawn");if(loc==null){p.sendMessage("§cСпавн не установлен.");return true;}p.teleport(loc);p.sendMessage("§aТы телепортирован на спавн.");return true;}
        if(!(sender instanceof Player p)){sender.sendMessage("Эту команду может выполнить только игрок.");return true;}
        switch(name){
            case "sethome" -> {
                if (args.length > 1) { p.sendMessage("§eИспользование: /sethome [название]"); return true; }
                String homeName = args.length == 0 ? "home" : args[0].toLowerCase(Locale.ROOT);
                if (!validHomeName(homeName)) { p.sendMessage("§cНазвание: до 16 символов, A-Z, 0-9, _ и -."); return true; }
                String path = homePath(p, homeName);
                if (!getConfig().isConfigurationSection(path) && homeCount(p) >= maxHomes(p)) {
                    p.sendMessage("§cЛимит домов твоего ранга: §e" + maxHomes(p) + "§c. Улучши ранг через /donate.");
                    return true;
                }
                saveLocation(path, p.getLocation());
                p.sendMessage("§aДом §f" + homeName + " §aсохранён. §7(" + homeCount(p) + "/" + maxHomes(p) + ")");
            }
            case "home" -> {
                if (args.length > 1) { p.sendMessage("§eИспользование: /home [название]"); return true; }
                ConfigurationSection homes = getConfig().getConfigurationSection("homes." + p.getUniqueId());
                String homeName;
                if (args.length == 1) homeName = args[0].toLowerCase(Locale.ROOT);
                else if (getConfig().isConfigurationSection(homePath(p, "home"))) homeName = "home";
                else if (homes != null && homeCount(p) == 1) homeName = homes.getKeys(false).stream()
                        .filter(homes::isConfigurationSection).findFirst().orElse("");
                else {
                    p.sendMessage("§eТвои дома: §f" + (homes == null ? "нет" : String.join(", ", homes.getKeys(false))));
                    p.sendMessage("§7Используй /home <название>.");
                    return true;
                }
                if (!validHomeName(homeName)) { p.sendMessage("§cНекорректное название дома."); return true; }
                Location loc = loadLocation(homePath(p, homeName));
                if (loc == null) { p.sendMessage("§cДом §f" + homeName + " §cне найден."); return true; }
                p.teleport(loc);
                p.sendMessage("§aТы телепортирован домой §f" + homeName + "§a.");
            }
            case "delhome" -> {
                if (args.length > 1) { p.sendMessage("§eИспользование: /delhome [название]"); return true; }
                String homeName = args.length == 0 ? "home" : args[0].toLowerCase(Locale.ROOT);
                if (!validHomeName(homeName)) { p.sendMessage("§cНекорректное название дома."); return true; }
                String path = homePath(p, homeName);
                if (!getConfig().isConfigurationSection(path)) { p.sendMessage("§cДом §f" + homeName + " §cне найден."); return true; }
                getConfig().set(path, null);
                saveConfig();
                p.sendMessage("§eДом §f" + homeName + " §eудалён.");
            }
            case "tpa"->{if(args.length!=1){p.sendMessage("§eИспользование: /tpa <игрок>");return true;}Player target=Bukkit.getPlayerExact(args[0]);if(target==null||target.equals(p)){p.sendMessage("§cИгрок не найден или запрос самому себе.");return true;}teleportRequests.put(target.getUniqueId(),p.getUniqueId());p.sendMessage("§aЗапрос отправлен.");target.sendMessage("§e"+p.getName()+" хочет телепортироваться к тебе. §a/tpaccept §7или §c/tpdeny");Bukkit.getScheduler().runTaskLater(this,()->{if(Objects.equals(teleportRequests.get(target.getUniqueId()),p.getUniqueId())){teleportRequests.remove(target.getUniqueId());if(p.isOnline())p.sendMessage("§cЗапрос истёк.");}},1200L);}
            case "tpaccept"->{UUID id=teleportRequests.remove(p.getUniqueId());Player requester=id==null?null:Bukkit.getPlayer(id);if(requester==null){p.sendMessage("§cНет активных запросов.");return true;}requester.teleport(p.getLocation());requester.sendMessage("§aЗапрос принят!");p.sendMessage("§aТелепортация выполнена.");}
            case "tpdeny"->{UUID id=teleportRequests.remove(p.getUniqueId());Player requester=id==null?null:Bukkit.getPlayer(id);if(requester==null){p.sendMessage("§cНет активных запросов.");return true;}requester.sendMessage("§cЗапрос отклонён.");p.sendMessage("§eЗапрос отклонён.");}
            case "region"->{if(args.length<2||!args[0].equalsIgnoreCase("name")){p.sendMessage("§e/region name <название>");return true;}String id=claimAt(p.getLocation());if(id==null){p.sendMessage("§cНаходись внутри своего региона.");return true;}String path="regions."+id;if(!p.getUniqueId().toString().equals(getConfig().getString(path+".owner"))){p.sendMessage("§cЭто не твой регион.");return true;}String title=String.join(" ",Arrays.copyOfRange(args,1,args.length)).trim();if(title.isEmpty()||title.length()>32){p.sendMessage("§cНазвание 1-32 символа.");return true;}getConfig().set(path+".name",title);saveConfig();updateClaimDisplay(id);p.sendMessage("§aНазвание изменено.");}
            case "ah"->{if(args.length==0){openAuction(p);return true;}if(!args[0].equalsIgnoreCase("sell")||args.length!=2){p.sendMessage("§e/ah [sell <цена>]");return true;}if(economy==null){p.sendMessage("§cНужны Vault и экономика.");return true;}double price;try{price=Double.parseDouble(args[1]);}catch(Exception ex){p.sendMessage("§cЦена должна быть числом.");return true;}ItemStack hand=p.getInventory().getItemInMainHand();if(!Double.isFinite(price)||price<=0||hand.getType()==Material.AIR){p.sendMessage("§cЦена неверна или рука пуста.");return true;}int id=getConfig().getInt("auction.next-id",1);String path="auction.listings."+id;getConfig().set(path+".owner",p.getUniqueId().toString());getConfig().set(path+".seller",p.getName());getConfig().set(path+".price",price);getConfig().set(path+".item",hand.clone());getConfig().set("auction.next-id",id+1);p.getInventory().setItemInMainHand(new ItemStack(Material.AIR));saveConfig();p.sendMessage("§aЛот выставлен №"+id);}
        }
        return true;
    }
    private void openAuction(Player p){AuctionHolder h=new AuctionHolder();Inventory inv=Bukkit.createInventory(h,54,"§8Аукцион");h.inventory=inv;ConfigurationSection sec=getConfig().getConfigurationSection("auction.listings");if(sec!=null){int slot=0;for(String id:sec.getKeys(false)){if(slot>=45)break;ItemStack it=sec.getItemStack(id+".item");if(it==null||it.getType()==Material.AIR)continue;ItemStack d=it.clone();ItemMeta m=d.getItemMeta();List<String> lore=m.hasLore()&&m.getLore()!=null?new ArrayList<>(m.getLore()):new ArrayList<>();lore.add("§7Продавец: §f"+sec.getString(id+".seller"));lore.add("§7Цена: §e"+sec.getDouble(id+".price"));m.setLore(lore);d.setItemMeta(m);inv.setItem(slot,d);h.listingBySlot.put(slot,id);slot++;}}p.openInventory(inv);}
    @EventHandler public void onAuctionClick(InventoryClickEvent e){if(!(e.getView().getTopInventory().getHolder() instanceof AuctionHolder h))return;e.setCancelled(true);if(!(e.getWhoClicked() instanceof Player buyer)||e.getClickedInventory()!=e.getView().getTopInventory())return;String id=h.listingBySlot.get(e.getSlot());if(id==null||economy==null)return;String path="auction.listings."+id;if(!getConfig().contains(path))return;UUID owner;try{owner=UUID.fromString(getConfig().getString(path+".owner",""));}catch(Exception ex){return;}double price=getConfig().getDouble(path+".price");if(owner.equals(buyer.getUniqueId())||economy.getBalance(buyer)<price)return;ItemStack item=getConfig().getItemStack(path+".item");if(item==null)return;var w=economy.withdrawPlayer(buyer,price);if(!w.transactionSuccess())return;Player seller=Bukkit.getPlayer(owner);if(seller!=null)economy.depositPlayer(seller,price);else getConfig().set("auction.pending-payments."+owner,getConfig().getDouble("auction.pending-payments."+owner,0)+price);getConfig().set(path,null);saveConfig();buyer.getInventory().addItem(item);buyer.sendMessage("§aПокупка совершена!");if(seller!=null)seller.sendMessage("§aЛот продан!");openAuction(buyer);}
    private static final class AuctionHolder implements InventoryHolder{Inventory inventory;final Map<Integer,String> listingBySlot=new HashMap<>();public Inventory getInventory(){return inventory;}}

    private static final int CLAIM_RADIUS=7;
    private ConfigurationSection claims(){return getConfig().getConfigurationSection("regions");}
    private boolean claimContains(Location l,String id){String p="regions."+id;return l.getWorld()!=null&&l.getWorld().getName().equals(getConfig().getString(p+".world"))&&Math.abs(l.getBlockX()-getConfig().getInt(p+".x"))<=CLAIM_RADIUS&&Math.abs(l.getBlockY()-getConfig().getInt(p+".y"))<=CLAIM_RADIUS&&Math.abs(l.getBlockZ()-getConfig().getInt(p+".z"))<=CLAIM_RADIUS;}
    private String claimAt(Location l){ConfigurationSection s=claims();if(s==null)return null;for(String id:s.getKeys(false))if(claimContains(l,id))return id;return null;}
    private String claimCoreAt(Location l){ConfigurationSection s=claims();if(s==null||l.getWorld()==null)return null;for(String id:s.getKeys(false)){String p="regions."+id;if(l.getWorld().getName().equals(getConfig().getString(p+".world"))&&l.getBlockX()==getConfig().getInt(p+".x")&&l.getBlockY()==getConfig().getInt(p+".y")&&l.getBlockZ()==getConfig().getInt(p+".z"))return id;}return null;}
    private boolean canBuildInClaim(Location l,UUID u){String id=claimAt(l);return id==null||u.toString().equals(getConfig().getString("regions."+id+".owner"));}
    private void updateClaimDisplay(String id){String p="regions."+id;World w=Bukkit.getWorld(getConfig().getString(p+".world",""));if(w==null)return;TextDisplay d=null;try{Entity e=Bukkit.getEntity(UUID.fromString(getConfig().getString(p+".display","")));if(e instanceof TextDisplay td)d=td;}catch(Exception ignored){}if(d==null||!d.isValid()){d=w.spawn(new Location(w,getConfig().getInt(p+".x")+.5,getConfig().getInt(p+".y")+1.7,getConfig().getInt(p+".z")+.5),TextDisplay.class);d.setBillboard(Display.Billboard.CENTER);d.setSeeThrough(true);d.setShadowed(true);getConfig().set(p+".display",d.getUniqueId().toString());}d.setText("§6§l"+getConfig().getString(p+".name","Регион")+"\n§cПрочность: §f"+getConfig().getInt(p+".durability",100)+"§7/§f"+getConfig().getInt(p+".maxDurability",100));saveConfig();}
    private void removeClaimDisplay(String id){try{Entity e=Bukkit.getEntity(UUID.fromString(getConfig().getString("regions."+id+".display","")));if(e!=null)e.remove();}catch(Exception ignored){}}
    @EventHandler public void onDynamitGPlace(BlockPlaceEvent e){ItemStack h=e.getItemInHand();ItemMeta m=h.getItemMeta();if(m==null||!m.getPersistentDataContainer().has(new NamespacedKey(this,"dynamit_g"),PersistentDataType.BYTE))return;e.setCancelled(true);Location at=e.getBlockPlaced().getLocation().add(.5,0,.5);TNTPrimed t=at.getWorld().spawn(at,TNTPrimed.class);t.setFuseTicks(80);t.setCustomName("§c§lДинамит Г");t.setCustomNameVisible(true);t.setSource(e.getPlayer());if(e.getPlayer().getGameMode()!=GameMode.CREATIVE)consumeOneMainHand(e.getPlayer());e.getPlayer().sendMessage("§cДинамит Г активирован!");}
    @EventHandler public void onClaimPlace(BlockPlaceEvent e){ItemMeta m=e.getItemInHand().getItemMeta();if(m!=null&&m.getPersistentDataContainer().has(new NamespacedKey(this,"dynamit_g"),PersistentDataType.BYTE))return;if(e.isCancelled())return;Location l=e.getBlockPlaced().getLocation();Player p=e.getPlayer();if(!canBuildInClaim(l,p.getUniqueId())){e.setCancelled(true);p.sendMessage("§cЧужая территория!");return;}if(claimAt(l)!=null){e.setCancelled(true);return;}ConfigurationSection s=claims();if(s!=null)for(String id:s.getKeys(false)){String path="regions."+id;if(!l.getWorld().getName().equals(getConfig().getString(path+".world")))continue;if(Math.abs(l.getBlockX()-getConfig().getInt(path+".x"))<=14&&Math.abs(l.getBlockY()-getConfig().getInt(path+".y"))<=14&&Math.abs(l.getBlockZ()-getConfig().getInt(path+".z"))<=14){e.setCancelled(true);p.sendMessage("§cРегионы пересекаются!");return;}}String id=UUID.randomUUID().toString(),path="regions."+id;getConfig().set(path+".world",l.getWorld().getName());getConfig().set(path+".x",l.getBlockX());getConfig().set(path+".y",l.getBlockY());getConfig().set(path+".z",l.getBlockZ());getConfig().set(path+".owner",p.getUniqueId().toString());getConfig().set(path+".ownerName",p.getName());getConfig().set(path+".name","Регион "+p.getName());getConfig().set(path+".durability",100);getConfig().set(path+".maxDurability",100);saveConfig();updateClaimDisplay(id);p.sendMessage("§aСоздан регион 15×15×15!");}
    @EventHandler public void onClaimBreak(BlockBreakEvent e){Location l=e.getBlock().getLocation();Player p=e.getPlayer();String id=claimCoreAt(l);if(id!=null){String path="regions."+id;if(p.getUniqueId().toString().equals(getConfig().getString(path+".owner"))){removeClaimDisplay(id);getConfig().set(path,null);saveConfig();p.sendMessage("§eРегион удалён.");return;}int hp=getConfig().getInt(path+".durability",100)-1;getConfig().set(path+".durability",hp);if(hp>0){e.setCancelled(true);updateClaimDisplay(id);p.sendMessage("§cПрочность ядра: "+hp);return;}removeClaimDisplay(id);getConfig().set(path,null);saveConfig();p.sendMessage("§cРегион разрушен!");return;}if(!canBuildInClaim(l,p.getUniqueId())){e.setCancelled(true);p.sendMessage("§cЧужая территория!");}}
    @EventHandler public void onClaimInteract(PlayerInteractEvent e){if(e.getAction()!=Action.RIGHT_CLICK_BLOCK||e.getClickedBlock()==null)return;String id=claimCoreAt(e.getClickedBlock().getLocation());if(id!=null){String path="regions."+id;Player p=e.getPlayer();if(p.getUniqueId().toString().equals(getConfig().getString(path+".owner"))&&p.getInventory().getItemInMainHand().getType()==Material.DIAMOND){int max=getConfig().getInt(path+".maxDurability",100),hp=getConfig().getInt(path+".durability",100);if(max<1000){int inc=Math.min(10,1000-max);getConfig().set(path+".maxDurability",max+inc);getConfig().set(path+".durability",Math.min(max+inc,hp+inc));p.getInventory().getItemInMainHand().setAmount(p.getInventory().getItemInMainHand().getAmount()-1);saveConfig();updateClaimDisplay(id);p.sendMessage("§aПрочность улучшена!");}e.setCancelled(true);return;}}if(!canBuildInClaim(e.getClickedBlock().getLocation(),e.getPlayer().getUniqueId())){e.setCancelled(true);e.getPlayer().sendMessage("§cЧужая территория!");}}
    @EventHandler public void onClaimBlockExplosion(BlockExplodeEvent e){e.blockList().removeIf(b->claimAt(b.getLocation())!=null);}
    @EventHandler public void onClaimEntityExplosion(EntityExplodeEvent e){e.blockList().removeIf(b->claimAt(b.getLocation())!=null);}
    private void deleteRecursively(java.io.File file) throws java.io.IOException {
        if(!file.exists()) return;
        try(java.util.stream.Stream<java.nio.file.Path> paths=java.nio.file.Files.walk(file.toPath())) {
            for(java.nio.file.Path path:paths.sorted(java.util.Comparator.reverseOrder()).toList()) {
                java.nio.file.Files.delete(path);
            }
        }
    }
    private void saveLocation(String path,Location l){getConfig().set(path+".world",l.getWorld().getName());getConfig().set(path+".x",l.getX());getConfig().set(path+".y",l.getY());getConfig().set(path+".z",l.getZ());getConfig().set(path+".yaw",l.getYaw());getConfig().set(path+".pitch",l.getPitch());saveConfig();}
    private Location loadLocation(String path){ConfigurationSection s=getConfig().getConfigurationSection(path);if(s==null)return null;World w=Bukkit.getWorld(s.getString("world",""));if(w==null)return null;return new Location(w,s.getDouble("x"),s.getDouble("y"),s.getDouble("z"),(float)s.getDouble("yaw"),(float)s.getDouble("pitch"));}
}
