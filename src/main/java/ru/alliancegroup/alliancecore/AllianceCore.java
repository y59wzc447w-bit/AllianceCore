package ru.alliancegroup.alliancecore;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;

public final class AllianceCore extends JavaPlugin implements Listener {
    private Economy economy;
    private TabManager tabManager;
    private final Map<UUID, UUID> teleportRequests = new HashMap<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        getServer().getPluginManager().registerEvents(this, this);
        tabManager = new TabManager(this);
        tabManager.start();
        if (Bukkit.getPluginManager().getPlugin("Vault") != null) {
            RegisteredServiceProvider<Economy> provider = getServer().getServicesManager().getRegistration(Economy.class);
            if (provider != null) economy = provider.getProvider();
        }
        getLogger().info("AllianceCore v" + getPluginMeta().getVersion() + " enabled.");
        if (economy == null) getLogger().warning("Vault economy not found. Auction House transactions are disabled.");
    }

    @Override public void onDisable() { saveConfig(); }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        if (tabManager != null) tabManager.updateAll();
        if (economy == null) return;
        String path = "auction.pending-payments." + event.getPlayer().getUniqueId();
        double amount = getConfig().getDouble(path, 0);
        if (amount > 0) {
            economy.depositPlayer(event.getPlayer(), amount);
            getConfig().set(path, null);
            saveConfig();
            event.getPlayer().sendMessage("§aТебе начислено §e" + economy.format(amount) + " §aза продажи на аукционе.");
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("dynamitg")) {
            if (!(sender instanceof Player p)) { sender.sendMessage("Эту команду может выполнить только игрок."); return true; }
            ItemStack item = new ItemStack(Material.TNT, 1);
            ItemMeta meta = item.getItemMeta();
            meta.setDisplayName("§c§lДинамит Г");
            meta.setLore(List.of("§7Особый динамит AllianceCore", "§eПоставь, чтобы активировать"));
            meta.getPersistentDataContainer().set(new NamespacedKey(this, "dynamit_g"), PersistentDataType.BYTE, (byte) 1);
            item.setItemMeta(meta);
            Map<Integer, ItemStack> leftovers = p.getInventory().addItem(item);
            leftovers.values().forEach(stack -> p.getWorld().dropItemNaturally(p.getLocation(), stack));
            p.sendMessage("§aТы получил §c§lДинамит Г§a!");
            return true;
        }
        if (name.equals("setspawn")) {
            if (!(sender instanceof Player p)) { sender.sendMessage("Эту команду может выполнить только игрок."); return true; }
            if (!p.hasPermission("alliancecore.setspawn")) { p.sendMessage("§cНедостаточно прав."); return true; }
            saveLocation("spawn", p.getLocation()); p.sendMessage("§aСпавн сервера установлен!"); return true;
        }
        if (name.equals("spawn")) {
            if (!(sender instanceof Player p)) { sender.sendMessage("Эту команду может выполнить только игрок."); return true; }
            Location loc = loadLocation("spawn");
            if (loc == null) { p.sendMessage("§cСпавн не установлен. Попроси администратора выполнить /setspawn."); return true; }
            p.teleport(loc); p.sendMessage("§aТы телепортирован на спавн."); return true;
        }
        if (!(sender instanceof Player p)) { sender.sendMessage("Эту команду может выполнить только игрок."); return true; }
        switch (name) {
            case "sethome" -> { saveLocation("homes." + p.getUniqueId() + ".home", p.getLocation()); p.sendMessage("§aТвой дом сохранён!"); }
            case "home" -> {
                Location loc = loadLocation("homes." + p.getUniqueId() + ".home");
                if (loc == null) { p.sendMessage("§cДом не установлен. Используй /sethome."); return true; }
                p.teleport(loc); p.sendMessage("§aТы телепортирован домой.");
            }
            case "delhome" -> {
                String path = "homes." + p.getUniqueId() + ".home";
                if (!getConfig().contains(path)) { p.sendMessage("§cУ тебя нет установленного дома."); return true; }
                getConfig().set(path, null); saveConfig(); p.sendMessage("§eТвой дом удалён.");
            }
            case "tpa" -> {
                if (args.length != 1) { p.sendMessage("§eИспользование: /tpa <игрок>"); return true; }
                Player target = Bukkit.getPlayerExact(args[0]);
                if (target == null) { p.sendMessage("§cИгрок не найден или не в сети."); return true; }
                if (target.equals(p)) { p.sendMessage("§cНельзя отправить запрос самому себе."); return true; }
                teleportRequests.put(target.getUniqueId(), p.getUniqueId());
                p.sendMessage("§aЗапрос отправлен игроку §f" + target.getName());
                target.sendMessage("§e" + p.getName() + " §fхочет телепортироваться к тебе. §a/tpaccept §7или §c/tpdeny");
                Bukkit.getScheduler().runTaskLater(this, () -> {
                    if (Objects.equals(teleportRequests.get(target.getUniqueId()), p.getUniqueId())) {
                        teleportRequests.remove(target.getUniqueId());
                        if (p.isOnline()) p.sendMessage("§cЗапрос на телепортацию истёк.");
                        if (target.isOnline()) target.sendMessage("§cЗапрос от " + p.getName() + " истёк.");
                    }
                }, 1200L);
            }
            case "tpaccept" -> {
                UUID id = teleportRequests.remove(p.getUniqueId());
                Player requester = id == null ? null : Bukkit.getPlayer(id);
                if (requester == null) { p.sendMessage("§cНет активных запросов."); return true; }
                requester.teleport(p.getLocation());
                requester.sendMessage("§aЗапрос принят! Ты телепортирован к §f" + p.getName());
                p.sendMessage("§aТы принял запрос от §f" + requester.getName());
            }
            case "tpdeny" -> {
                UUID id = teleportRequests.remove(p.getUniqueId());
                Player requester = id == null ? null : Bukkit.getPlayer(id);
                if (requester == null) { p.sendMessage("§cНет активных запросов."); return true; }
                requester.sendMessage("§cИгрок " + p.getName() + " отклонил запрос.");
                p.sendMessage("§eЗапрос отклонён.");
            }
            case "region" -> {
                if (args.length < 2 || !args[0].equalsIgnoreCase("name")) { p.sendMessage("§eИспользование: /region name <название>"); return true; }
                String id = claimAt(p.getLocation());
                if (id == null) { p.sendMessage("§cНаходись внутри своего региона."); return true; }
                String path = "regions." + id;
                if (!p.getUniqueId().toString().equals(getConfig().getString(path + ".owner"))) { p.sendMessage("§cЭто не твой регион."); return true; }
                String title = String.join(" ", Arrays.copyOfRange(args, 1, args.length)).trim();
                if (title.isEmpty() || title.length() > 32) { p.sendMessage("§cНазвание должно быть от 1 до 32 символов."); return true; }
                getConfig().set(path + ".name", title); saveConfig(); updateClaimDisplay(id);
                p.sendMessage("§aНазвание региона изменено: §f" + title);
            }
            case "ah" -> {
                if (args.length == 0) { openAuction(p); return true; }
                if (!args[0].equalsIgnoreCase("sell") || args.length != 2) {
                    p.sendMessage("§eИспользование: /ah или /ah sell <цена>"); return true;
                }
                if (economy == null) { p.sendMessage("§cУстанови Vault и плагин экономики для аукциона."); return true; }
                double price;
                try { price = Double.parseDouble(args[1]); }
                catch (NumberFormatException ex) { p.sendMessage("§cЦена должна быть числом."); return true; }
                if (!Double.isFinite(price) || price <= 0) { p.sendMessage("§cЦена должна быть больше 0."); return true; }
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.getType() == Material.AIR) { p.sendMessage("§cВозьми предмет в основную руку."); return true; }
                int id = getConfig().getInt("auction.next-id", 1);
                String path = "auction.listings." + id;
                getConfig().set(path + ".owner", p.getUniqueId().toString());
                getConfig().set(path + ".seller", p.getName());
                getConfig().set(path + ".price", price);
                getConfig().set(path + ".item", hand.clone());
                getConfig().set("auction.next-id", id + 1);
                p.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
                saveConfig();
                p.sendMessage("§aВыставлено за §e" + economy.format(price) + "§a. ID: §f" + id);
            }
        }
        return true;
    }

    private void openAuction(Player p) {
        AuctionHolder holder = new AuctionHolder();
        Inventory inv = Bukkit.createInventory(holder, 54, "§8Аукцион §7| §f/ah sell <цена>");
        holder.inventory = inv;
        ConfigurationSection section = getConfig().getConfigurationSection("auction.listings");
        if (section != null) {
            int slot = 0;
            for (String id : section.getKeys(false)) {
                if (slot >= 45) break;
                ItemStack item = section.getItemStack(id + ".item");
                if (item == null || item.getType() == Material.AIR) continue;
                ItemStack display = item.clone();
                ItemMeta meta = display.getItemMeta();
                if (meta != null) {
                    List<String> lore = meta.hasLore() && meta.getLore() != null ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                    lore.add("§7Продавец: §f" + section.getString(id + ".seller", "???"));
                    double price = section.getDouble(id + ".price");
                    lore.add("§7Цена: §e" + (economy == null ? price : economy.format(price)));
                    lore.add("§aНажми, чтобы купить");
                    meta.setLore(lore); display.setItemMeta(meta);
                }
                inv.setItem(slot, display); holder.listingBySlot.put(slot, id); slot++;
            }
        }
        p.openInventory(inv);
    }

    @EventHandler public void onAuctionClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof AuctionHolder holder)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player buyer) || e.getClickedInventory() != e.getView().getTopInventory()) return;
        String id = holder.listingBySlot.get(e.getSlot());
        if (id == null) return;
        if (economy == null) { buyer.sendMessage("§cЭкономика не подключена."); return; }
        String path = "auction.listings." + id;
        if (!getConfig().contains(path)) { buyer.sendMessage("§cЛот уже куплен или удалён."); openAuction(buyer); return; }
        UUID owner;
        try { owner = UUID.fromString(getConfig().getString(path + ".owner", "")); }
        catch (IllegalArgumentException ex) { buyer.sendMessage("§cОшибка владельца лота."); return; }
        if (owner.equals(buyer.getUniqueId())) { buyer.sendMessage("§cНельзя купить собственный лот."); return; }
        double price = getConfig().getDouble(path + ".price");
        if (economy.getBalance(buyer) < price) { buyer.sendMessage("§cНедостаточно денег. Нужно: " + economy.format(price)); return; }
        ItemStack item = getConfig().getItemStack(path + ".item");
        if (item == null || item.getType() == Material.AIR) { buyer.sendMessage("§cПредмет лота не найден."); return; }
        var result = economy.withdrawPlayer(buyer, price);
        if (!result.transactionSuccess()) { buyer.sendMessage("§cНе удалось списать деньги: " + result.errorMessage); return; }
        Player seller = Bukkit.getPlayer(owner);
        if (seller != null) economy.depositPlayer(seller, price);
        else getConfig().set("auction.pending-payments." + owner, getConfig().getDouble("auction.pending-payments." + owner, 0) + price);
        getConfig().set(path, null); saveConfig();
        Map<Integer, ItemStack> leftovers = buyer.getInventory().addItem(item);
        leftovers.values().forEach(stack -> buyer.getWorld().dropItemNaturally(buyer.getLocation(), stack));
        buyer.sendMessage("§aТы купил предмет за §e" + economy.format(price) + "§a!");
        if (seller != null) seller.sendMessage("§aТвой лот №" + id + " куплен за §e" + economy.format(price) + "§a.");
        openAuction(buyer);
    }

    private static final class AuctionHolder implements InventoryHolder {
        Inventory inventory;
        final Map<Integer, String> listingBySlot = new HashMap<>();
        @Override public Inventory getInventory() { return inventory; }
    }


    // Any placed block creates a protected 15x15x15 claim centered on it.
    private static final int CLAIM_RADIUS = 7;

    private ConfigurationSection claims() { return getConfig().getConfigurationSection("regions"); }

    private boolean claimContains(Location loc, String id) {
        String path = "regions." + id;
        if (loc.getWorld() == null || !loc.getWorld().getName().equals(getConfig().getString(path + ".world"))) return false;
        return Math.abs(loc.getBlockX() - getConfig().getInt(path + ".x")) <= CLAIM_RADIUS
            && Math.abs(loc.getBlockY() - getConfig().getInt(path + ".y")) <= CLAIM_RADIUS
            && Math.abs(loc.getBlockZ() - getConfig().getInt(path + ".z")) <= CLAIM_RADIUS;
    }

    private String claimAt(Location loc) {
        ConfigurationSection section = claims();
        if (section == null) return null;
        for (String id : section.getKeys(false)) if (claimContains(loc, id)) return id;
        return null;
    }

    private String claimCoreAt(Location loc) {
        ConfigurationSection section = claims();
        if (section == null || loc.getWorld() == null) return null;
        for (String id : section.getKeys(false)) {
            String path = "regions." + id;
            if (loc.getWorld().getName().equals(getConfig().getString(path + ".world"))
                && loc.getBlockX() == getConfig().getInt(path + ".x")
                && loc.getBlockY() == getConfig().getInt(path + ".y")
                && loc.getBlockZ() == getConfig().getInt(path + ".z")) return id;
        }
        return null;
    }

    private boolean canBuildInClaim(Location loc, UUID player) {
        String id = claimAt(loc);
        return id == null || player.toString().equals(getConfig().getString("regions." + id + ".owner"));
    }

    private void updateClaimDisplay(String id) {
        String path = "regions." + id;
        World world = Bukkit.getWorld(getConfig().getString(path + ".world", ""));
        if (world == null) return;
        UUID entityId = null;
        try { entityId = UUID.fromString(getConfig().getString(path + ".display", "")); } catch (IllegalArgumentException ignored) {}
        TextDisplay display = entityId == null ? null : (Bukkit.getEntity(entityId) instanceof TextDisplay td ? td : null);
        if (display == null || !display.isValid()) {
            Location at = new Location(world, getConfig().getInt(path + ".x") + 0.5, getConfig().getInt(path + ".y") + 1.7, getConfig().getInt(path + ".z") + 0.5);
            display = world.spawn(at, TextDisplay.class);
            display.setBillboard(Display.Billboard.CENTER); display.setSeeThrough(true); display.setShadowed(true);
            getConfig().set(path + ".display", display.getUniqueId().toString());
        }
        display.setText("§6§l" + getConfig().getString(path + ".name", "Регион") + "\n§cПрочность: §f" + getConfig().getInt(path + ".durability", 100) + "§7/§f" + getConfig().getInt(path + ".maxDurability", 100));
        saveConfig();
    }
    private void removeClaimDisplay(String id) {
        try { Entity e = Bukkit.getEntity(UUID.fromString(getConfig().getString("regions." + id + ".display", ""))); if (e != null) e.remove(); } catch (IllegalArgumentException ignored) {}
    }
    @EventHandler public void onDynamitGPlace(BlockPlaceEvent event) {
        ItemStack held = event.getItemInHand();
        ItemMeta meta = held.getItemMeta();
        if (meta == null || !meta.getPersistentDataContainer().has(new NamespacedKey(this, "dynamit_g"), PersistentDataType.BYTE)) return;
        event.setCancelled(true);
        Location at = event.getBlockPlaced().getLocation().add(0.5, 0.0, 0.5);
        TNTPrimed tnt = at.getWorld().spawn(at, TNTPrimed.class);
        tnt.setFuseTicks(80);
        tnt.setCustomName("§c§lДинамит Г");
        tnt.setCustomNameVisible(true);
        tnt.setSource(event.getPlayer());
        if (held.getAmount() <= 1) event.getPlayer().getInventory().setItemInMainHand(new ItemStack(Material.AIR));
        else held.setAmount(held.getAmount() - 1);
        event.getPlayer().sendMessage("§cДинамит Г активирован! §e80 тиков до взрыва.");
    }

    @EventHandler public void onClaimPlace(BlockPlaceEvent event) {
        ItemMeta placedMeta = event.getItemInHand().getItemMeta();
        if (placedMeta != null && placedMeta.getPersistentDataContainer().has(new NamespacedKey(this, "dynamit_g"), PersistentDataType.BYTE)) return;
        if (event.isCancelled()) return;
        Location loc = event.getBlockPlaced().getLocation();
        Player player = event.getPlayer();
        if (!canBuildInClaim(loc, player.getUniqueId())) {
            event.setCancelled(true);
            player.sendMessage("§cЭто территория другого игрока!");
            return;
        }
        if (claimAt(loc) != null) {
            event.setCancelled(true);
            player.sendMessage("§cНельзя разместить регион внутри другого региона.");
            return;
        }
        ConfigurationSection section = claims();
        if (section != null) {
            for (String id : section.getKeys(false)) {
                String path = "regions." + id;
                if (!loc.getWorld().getName().equals(getConfig().getString(path + ".world"))) continue;
                int dx = Math.abs(loc.getBlockX() - getConfig().getInt(path + ".x"));
                int dy = Math.abs(loc.getBlockY() - getConfig().getInt(path + ".y"));
                int dz = Math.abs(loc.getBlockZ() - getConfig().getInt(path + ".z"));
                if (dx <= CLAIM_RADIUS * 2 && dy <= CLAIM_RADIUS * 2 && dz <= CLAIM_RADIUS * 2) {
                    event.setCancelled(true);
                    player.sendMessage("§cРегионы не должны пересекаться!");
                    return;
                }
            }
        }
        String id = UUID.randomUUID().toString();
        String path = "regions." + id;
        getConfig().set(path + ".world", loc.getWorld().getName());
        getConfig().set(path + ".x", loc.getBlockX());
        getConfig().set(path + ".y", loc.getBlockY());
        getConfig().set(path + ".z", loc.getBlockZ());
        getConfig().set(path + ".owner", player.getUniqueId().toString());
        getConfig().set(path + ".ownerName", player.getName());
        getConfig().set(path + ".name", "Регион " + player.getName());
        getConfig().set(path + ".durability", 100); getConfig().set(path + ".maxDurability", 100);
        saveConfig(); updateClaimDisplay(id);
        player.sendMessage("§aСоздан регион §e15×15×15§a! Название и прочность отображаются над ядром: §e100/100");
        player.sendMessage("§7ПКМ по ядру с алмазом: +10 прочности. /region name <название>");
    }

    @EventHandler public void onClaimBreak(BlockBreakEvent event) {
        Location loc = event.getBlock().getLocation();
        Player player = event.getPlayer();
        String coreId = claimCoreAt(loc);
        if (coreId != null) {
            String path = "regions." + coreId;
            if (player.getUniqueId().toString().equals(getConfig().getString(path + ".owner"))) {
                removeClaimDisplay(coreId); getConfig().set(path, null); saveConfig();
                player.sendMessage("§eРегион удалён, защита снята."); return;
            }
            int hp = getConfig().getInt(path + ".durability", 100) - 1;
            getConfig().set(path + ".durability", hp);
            if (hp > 0) {
                event.setCancelled(true); updateClaimDisplay(coreId);
                player.sendMessage("§cПрочность ядра: §e" + hp + "§7/§e" + getConfig().getInt(path + ".maxDurability", 100)); return;
            }
            removeClaimDisplay(coreId); getConfig().set(path, null); saveConfig();
            player.sendMessage("§cЯдро разрушено! Регион больше не защищён."); return;
        }
        if (!canBuildInClaim(loc, player.getUniqueId())) {
            event.setCancelled(true);
            player.sendMessage("§cЭто территория другого игрока!");
        }
    }

    @EventHandler public void onClaimInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        String coreId = claimCoreAt(event.getClickedBlock().getLocation());
        if (coreId != null) {
            String path = "regions." + coreId; Player player = event.getPlayer();
            if (player.getUniqueId().toString().equals(getConfig().getString(path + ".owner"))) {
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand.getType() == Material.DIAMOND) {
                    int hp = getConfig().getInt(path + ".durability", 100), maxHp = getConfig().getInt(path + ".maxDurability", 100);
                    if (maxHp >= 1000) player.sendMessage("§eРегион достиг максимума: 1000 прочности.");
                    else {
                        int increase = Math.min(10, 1000 - maxHp), newMax = maxHp + increase, newHp = Math.min(newMax, hp + increase);
                        if (hand.getAmount() <= 1) player.getInventory().setItemInMainHand(new ItemStack(Material.AIR)); else hand.setAmount(hand.getAmount() - 1);
                        getConfig().set(path + ".durability", newHp); getConfig().set(path + ".maxDurability", newMax);
                        saveConfig(); updateClaimDisplay(coreId);
                        player.sendMessage("§aПрочность увеличена! §e" + newHp + "§7/§e" + newMax);
                    }
                    event.setCancelled(true); return;
                }
            }
        }
        if (!canBuildInClaim(event.getClickedBlock().getLocation(), event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage("§cЭто территория другого игрока!");
        }
    }

    @EventHandler public void onClaimBlockExplosion(BlockExplodeEvent event) {
        event.blockList().removeIf(block -> claimAt(block.getLocation()) != null);
    }

    @EventHandler public void onClaimEntityExplosion(EntityExplodeEvent event) {
        event.blockList().removeIf(block -> claimAt(block.getLocation()) != null);
    }

    private void saveLocation(String path, Location loc) {
        getConfig().set(path + ".world", loc.getWorld().getName());
        getConfig().set(path + ".x", loc.getX()); getConfig().set(path + ".y", loc.getY());
        getConfig().set(path + ".z", loc.getZ()); getConfig().set(path + ".yaw", loc.getYaw());
        getConfig().set(path + ".pitch", loc.getPitch()); saveConfig();
    }

    private Location loadLocation(String path) {
        ConfigurationSection section = getConfig().getConfigurationSection(path);
        if (section == null) return null;
        String worldName = section.getString("world");
        World world = worldName == null ? null : Bukkit.getWorld(worldName);
        if (world == null) return null;
        return new Location(world, section.getDouble("x"), section.getDouble("y"), section.getDouble("z"),
                (float) section.getDouble("yaw"), (float) section.getDouble("pitch"));
    }
}
