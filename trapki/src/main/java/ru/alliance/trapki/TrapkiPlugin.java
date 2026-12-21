package ru.alliance.trapki;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.TileState;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class TrapkiPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Set<Trap> activeTraps = new HashSet<>();
    private org.bukkit.NamespacedKey trapItemKey;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        trapItemKey = new org.bukkit.NamespacedKey(this, "trapki_item");

        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("trapki") != null) {
            getCommand("trapki").setExecutor(this);
            getCommand("trapki").setTabCompleter(this);
        }

        getLogger().info("Trapki enabled.");
    }

    @Override
    public void onDisable() {
        // Restore all temporary blocks when the plugin/server is stopping.
        for (Trap trap : new ArrayList<>(activeTraps)) {
            restoreTrap(trap);
        }
        activeTraps.clear();
        cooldowns.clear();
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerUseTrapki(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;

        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        ItemStack usedItem = event.getItem();
        if (!isTrapki(usedItem)) return;

        event.setCancelled(true);
        Player shooter = event.getPlayer();

        if (!shooter.hasPermission("trapki.use")) {
            send(shooter, "messages.no-permission");
            return;
        }

        long now = System.currentTimeMillis();
        long cooldownMillis = Math.max(0, getConfig().getLong("cooldown-seconds", 50)) * 1000L;
        long readyAt = cooldowns.getOrDefault(shooter.getUniqueId(), 0L);
        if (now < readyAt) {
            long left = Math.max(1, (readyAt - now + 999) / 1000);
            send(shooter, "messages.cooldown", "{seconds}", String.valueOf(left));
            return;
        }

        // The trap is centered on the player who activates the item.
        Player target = shooter;

        if (target.getGameMode().name().equals("SPECTATOR")) {
            send(shooter, "messages.invalid-target");
            return;
        }

        List<String> blockedWorlds = getConfig().getStringList("blocked-worlds");
        if (blockedWorlds.contains(target.getWorld().getName())) {
            send(shooter, "messages.world-blocked");
            return;
        }

        if (!createTrap(target)) {
            send(shooter, "messages.cannot-place");
            return;
        }

        cooldowns.put(shooter.getUniqueId(), now + cooldownMillis);
        consumeOne(shooter);
        String activationMessage = getConfig().getString(
                "messages.self-activated",
                "&aДомик-ловушка появился вокруг тебя!"
        );
        shooter.sendMessage(ChatColor.translateAlternateColorCodes('&', activationMessage));
    }

    private boolean createTrap(Player target) {
        Location targetLocation = target.getLocation();
        World world = target.getWorld();
        int centerX = targetLocation.getBlockX();
        int centerY = targetLocation.getBlockY();
        int centerZ = targetLocation.getBlockZ();
        int radius = Math.max(2, Math.min(4, getConfig().getInt("size-radius", 2)));
        int bottomY = centerY - 1;
        int topY = centerY + 3;

        if (bottomY < world.getMinHeight() || topY >= world.getMaxHeight()) return false;

        Trap candidate = new Trap(world, centerX - radius, bottomY, centerZ - radius,
                centerX + radius, topY, centerZ + radius);

        for (Trap active : activeTraps) {
            if (candidate.overlaps(active)) return false;
        }

        Material floorMaterial = configuredBlock("floor-material", "SMOOTH_SANDSTONE");
        Material wallMaterial = configuredBlock("wall-material", "TERRACOTTA");
        Material pillarMaterial = configuredBlock("pillar-material", "BIRCH_PLANKS");
        Material trimMaterial = configuredBlock("trim-material", "SMOOTH_SANDSTONE");
        Material roofMaterial = configuredBlock("roof-material", "RED_TERRACOTTA");
        Material roofCenterMaterial = configuredBlock("roof-center-material", "BIRCH_PLANKS");

        boolean replaceExisting = getConfig().getBoolean("replace-existing-blocks", true);
        boolean clearInterior = getConfig().getBoolean("clear-interior", true);
        boolean escapeHoles = getConfig().getBoolean("escape-holes", true);
        Set<Material> protectedMaterials = getProtectedMaterials();
        List<BlockChange> houseBlocks = new ArrayList<>();

        // Construct a small house around the player:
        // sandstone foundation, terracotta walls, birch corner posts and a
        // red terracotta roof with a birch-plank center.
        for (int x = candidate.minX; x <= candidate.maxX; x++) {
            for (int y = candidate.minY; y <= candidate.maxY; y++) {
                for (int z = candidate.minZ; z <= candidate.maxZ; z++) {
                    boolean sideWall = x == candidate.minX || x == candidate.maxX
                            || z == candidate.minZ || z == candidate.maxZ;
                    boolean corner = (x == candidate.minX || x == candidate.maxX)
                            && (z == candidate.minZ || z == candidate.maxZ);

                    Material replacement = null;

                    if (y == candidate.minY) {
                        replacement = floorMaterial;
                    } else if (y == candidate.maxY) {
                        replacement = (x == candidate.minX || x == candidate.maxX
                                || z == candidate.minZ || z == candidate.maxZ)
                                ? roofMaterial : roofCenterMaterial;
                    } else if (sideWall) {
                        if (escapeHoles && isExitOpening(candidate, x, y, z)) {
                            continue;
                        }

                        if (corner) {
                            replacement = pillarMaterial;
                        } else if (y == candidate.minY + 1 || y == candidate.maxY - 1) {
                            replacement = trimMaterial;
                        } else {
                            replacement = wallMaterial;
                        }
                    } else if (clearInterior) {
                        replacement = Material.AIR;
                    }

                    if (replacement == null) continue;

                    Block block = world.getBlockAt(x, y, z);
                    BlockState oldState = block.getState();

                    // Never overwrite block entities or protected blocks.
                    if (oldState instanceof TileState || protectedMaterials.contains(block.getType())) {
                        continue;
                    }

                    if (!replaceExisting && !block.getType().isAir() && !block.isPassable()) {
                        continue;
                    }

                    if (block.getType() != replacement) {
                        houseBlocks.add(new BlockChange(block, replacement));
                    }
                }
            }
        }

        if (houseBlocks.isEmpty()) return false;

        Trap trap = candidate;
        try {
            for (BlockChange change : houseBlocks) {
                BlockState oldState = change.block.getState();
                trap.savedBlocks.add(new SavedBlock(oldState, change.replacement));
                change.block.setType(change.replacement, false);
            }
        } catch (RuntimeException exception) {
            restoreTrap(trap);
            getLogger().warning("Could not finish placing a trap house: " + exception.getMessage());
            return false;
        }

        activeTraps.add(trap);
        long durationSeconds = Math.max(1, Math.min(120, getConfig().getLong("duration-seconds", 20)));
        Bukkit.getScheduler().runTaskLater(this, () -> restoreTrap(trap), durationSeconds * 20L);
        return true;
    }

    private Material configuredBlock(String path, String fallback) {
        Material material = Material.matchMaterial(getConfig().getString(path, fallback));
        if (material == null || !material.isBlock() || !material.isSolid()) {
            material = Material.matchMaterial(fallback);
        }
        return material == null ? Material.STONE : material;
    }

    private boolean isExitOpening(Trap trap, int x, int y, int z) {
        int doorBottom = trap.minY + 1;
        int doorTop = trap.minY + 2;
        if (y != doorBottom && y != doorTop) return false;

        int centerX = (trap.minX + trap.maxX) / 2;
        int centerZ = (trap.minZ + trap.maxZ) / 2;

        boolean northOrSouthWall = (z == trap.minZ || z == trap.maxZ) && x == centerX;
        boolean eastOrWestWall = (x == trap.minX || x == trap.maxX) && z == centerZ;
        return northOrSouthWall || eastOrWestWall;
    }

    private Set<Material> getProtectedMaterials() {
        Set<Material> result = new HashSet<>();
        result.add(Material.BEDROCK);
        result.add(Material.BARRIER);
        result.add(Material.END_PORTAL);
        result.add(Material.END_PORTAL_FRAME);
        result.add(Material.END_GATEWAY);
        for (String name : getConfig().getStringList("protected-materials")) {
            Material material = Material.matchMaterial(name);
            if (material != null) result.add(material);
        }
        return result;
    }

    private void restoreTrap(Trap trap) {
        if (!activeTraps.remove(trap) && trap.savedBlocks.isEmpty()) return;

        for (int i = trap.savedBlocks.size() - 1; i >= 0; i--) {
            SavedBlock saved = trap.savedBlocks.get(i);
            Block block = saved.originalState.getBlock();
            // Do not overwrite a block that a player has changed since the trap appeared.
            if (block.getType() == saved.placedMaterial) {
                saved.originalState.update(true, false);
            }
        }
        trap.savedBlocks.clear();
    }

    private boolean isTrapki(ItemStack item) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) return false;
        Byte marker = item.getItemMeta().getPersistentDataContainer().get(trapItemKey, PersistentDataType.BYTE);
        return marker != null && marker == (byte) 1;
    }

    private ItemStack createTrapkiItem(int amount) {
        Material itemMaterial = Material.matchMaterial(getConfig().getString("item-material", "PRISMARINE_SHARD"));
        if (itemMaterial == null || itemMaterial.isAir() || !itemMaterial.isItem()) {
            itemMaterial = Material.PRISMARINE_SHARD;
        }

        ItemStack item = new ItemStack(itemMaterial, Math.max(1, Math.min(64, amount)));
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Трапка", NamedTextColor.AQUA)
                .decoration(TextDecoration.ITALIC, false)
                .decoration(TextDecoration.BOLD, true));
        meta.lore(List.of(
                Component.text("ПКМ для активации вокруг себя", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Создаёт временный домик-ловушку", NamedTextColor.DARK_GRAY)
                        .decoration(TextDecoration.ITALIC, false)
        ));
        meta.getPersistentDataContainer().set(trapItemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private void consumeOne(Player player) {
        if (player.getGameMode().name().equals("CREATIVE")) return;
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getAmount() <= 1) {
            player.getInventory().setItemInMainHand(null);
        } else {
            hand.setAmount(hand.getAmount() - 1);
            player.getInventory().setItemInMainHand(hand);
        }
    }

    private void send(CommandSender sender, String path, String... replacements) {
        String message = getConfig().getString(path, "");
        if (message == null || message.isBlank()) return;
        for (int i = 0; i + 1 < replacements.length; i += 2) {
            message = message.replace(replacements[i], replacements[i + 1]);
        }
        sender.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            send(sender, "messages.help");
            return true;
        }

        if (args[0].equalsIgnoreCase("give")) {
            if (!sender.hasPermission("trapki.admin")) {
                send(sender, "messages.no-permission");
                return true;
            }
            if (args.length < 2) {
                sender.sendMessage(ChatColor.RED + "Использование: /trapki give <игрок> [количество]");
                return true;
            }

            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                send(sender, "messages.player-not-found");
                return true;
            }

            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException exception) {
                    sender.sendMessage(ChatColor.RED + "Количество должно быть числом.");
                    return true;
                }
            }
            if (amount < 1 || amount > 64) {
                sender.sendMessage(ChatColor.RED + "Количество должно быть от 1 до 64.");
                return true;
            }

            Map<Integer, ItemStack> leftovers = target.getInventory().addItem(createTrapkiItem(amount));
            leftovers.values().forEach(item -> target.getWorld().dropItemNaturally(target.getLocation(), item));
            send(sender, "messages.given", "{player}", target.getName(), "{amount}", String.valueOf(amount));
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("trapki.admin")) {
                send(sender, "messages.no-permission");
                return true;
            }
            reloadConfig();
            send(sender, "messages.reloaded");
            return true;
        }

        send(sender, "messages.help");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("give", "reload").stream()
                    .filter(value -> value.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            String prefix = args[1].toLowerCase(Locale.ROOT);
            return Bukkit.getOnlinePlayers().stream()
                    .map(Player::getName)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .toList();
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            return List.of("1", "3", "5", "10", "16", "32", "64");
        }
        return List.of();
    }

    private static final class Trap {
        private final World world;
        private final int minX, minY, minZ, maxX, maxY, maxZ;
        private final List<SavedBlock> savedBlocks = new ArrayList<>();

        private Trap(World world, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            this.world = world;
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
        }

        private boolean overlaps(Trap other) {
            if (!world.getUID().equals(other.world.getUID())) return false;
            return minX <= other.maxX && maxX >= other.minX
                    && minY <= other.maxY && maxY >= other.minY
                    && minZ <= other.maxZ && maxZ >= other.minZ;
        }
    }

    private static final class BlockChange {
        private final Block block;
        private final Material replacement;

        private BlockChange(Block block, Material replacement) {
            this.block = block;
            this.replacement = replacement;
        }
    }

    private static final class SavedBlock {
        private final BlockState originalState;
        private final Material placedMaterial;

        private SavedBlock(BlockState originalState, Material placedMaterial) {
            this.originalState = originalState;
            this.placedMaterial = placedMaterial;
        }
    }
}
