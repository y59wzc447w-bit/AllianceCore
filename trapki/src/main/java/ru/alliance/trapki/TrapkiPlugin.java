package ru.alliance.trapki;

import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.extent.clipboard.Clipboard;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormat;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardFormats;
import com.sk89q.worldedit.extent.clipboard.io.ClipboardReader;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.Region;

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
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TrapkiPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private final Map<UUID, Long> cooldowns = new HashMap<>();
    private final Set<Trap> activeTraps = new HashSet<>();
    private org.bukkit.NamespacedKey trapItemKey;
    private Clipboard trapClipboard;
    private final AtomicBoolean updateCheckRunning = new AtomicBoolean(false);

    private static final String RELEASES_API =
            "https://api.github.com/repos/y59wzc447w-bit/AllianceCore/releases?per_page=100";
    private static final String RELEASE_DOWNLOAD_PREFIX =
            "https://github.com/y59wzc447w-bit/AllianceCore/releases/download/";

    @Override
    public void onEnable() {
        saveDefaultConfig();
        trapItemKey = new org.bukkit.NamespacedKey(this, "trapki_item");

        if (!loadSchematic()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        Bukkit.getPluginManager().registerEvents(this, this);
        if (getCommand("trapki") != null) {
            getCommand("trapki").setExecutor(this);
            getCommand("trapki").setTabCompleter(this);
        }

        getLogger().info("Trapki enabled.");
        startAutoUpdater();
    }

    private void startAutoUpdater() {
        if (!getConfig().getBoolean("auto-update.enabled", true)) {
            getLogger().info("Automatic updates are disabled in config.yml.");
            return;
        }

        // Check shortly after startup, then repeat at the configured interval.
        Bukkit.getScheduler().runTaskLaterAsynchronously(this,
                () -> checkForUpdates(false, null), 200L);

        long hours = Math.max(1, Math.min(168,
                getConfig().getLong("auto-update.check-interval-hours", 6)));
        long intervalTicks = hours * 60L * 60L * 20L;
        Bukkit.getScheduler().runTaskTimerAsynchronously(this,
                () -> checkForUpdates(false, null), intervalTicks, intervalTicks);
    }

    private void checkForUpdates(boolean manual, CommandSender requester) {
        if (!updateCheckRunning.compareAndSet(false, true)) {
            if (manual) sendOnMainThread(requester, ChatColor.YELLOW + "Проверка обновлений уже выполняется.");
            return;
        }

        try {
            // Do not use /releases/latest: another AllianceCore component may publish
            // a newer release without a Trapki JAR. Search release history for the
            // newest valid Trapki asset instead.
            String releasesJson = readUrl(RELEASES_API, 10_000);
            String latestAssetName = null;
            String latestDownloadUrl = null;
            String latestVersion = null;

            for (String releaseJson : extractJsonObjects(releasesJson)) {
                String assetsJson = extractJsonArray(releaseJson, "assets");
                if (assetsJson == null) continue;

                for (String assetJson : extractJsonObjects(assetsJson)) {
                    String name = extractJsonString(assetJson, "name");
                    String downloadUrl = extractJsonString(assetJson, "browser_download_url");
                    if (name == null || downloadUrl == null
                            || !name.startsWith("Trapki-") || !name.endsWith(".jar")) {
                        continue;
                    }

                    String assetVersion = extractVersion(name);
                    if (assetVersion == null) continue;
                    if (latestVersion == null || compareVersions(assetVersion, latestVersion) > 0) {
                        latestAssetName = name;
                        latestDownloadUrl = downloadUrl;
                        latestVersion = assetVersion;
                    }
                }
            }

            if (latestAssetName == null || latestDownloadUrl == null || latestVersion == null) {
                throw new IOException("No valid Trapki JAR asset was found in the latest 100 GitHub releases.");
            }

            String currentVersion = getDescription().getVersion();
            if (compareVersions(latestVersion, currentVersion) <= 0) {
                if (manual) {
                    sendOnMainThread(requester, ChatColor.GREEN
                            + "У тебя уже установлена последняя версия Trapki (" + currentVersion + ").");
                }
                return;
            }

            if (!latestDownloadUrl.startsWith(RELEASE_DOWNLOAD_PREFIX)) {
                throw new IOException("The release asset URL is not from the AllianceCore GitHub releases.");
            }

            Path pluginFolder = getFile().toPath().toAbsolutePath().getParent();
            Path updateFolder = pluginFolder.resolve("update");
            Files.createDirectories(updateFolder);

            // Use the currently installed JAR filename so Paper replaces that exact file
            // from plugins/update on the next normal server startup.
            Path stagedJar = updateFolder.resolve(getFile().getName());
            Path tempJar = Files.createTempFile(updateFolder, "trapki-update-", ".tmp");

            try {
                downloadFile(latestDownloadUrl, tempJar);
                validateUpdateJar(tempJar, latestVersion);

                try {
                    Files.move(tempJar, stagedJar, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (IOException atomicMoveNotSupported) {
                    Files.move(tempJar, stagedJar, StandardCopyOption.REPLACE_EXISTING);
                }

                getLogger().info("Downloaded Trapki " + latestVersion
                        + ". Paper will install it on the next server restart.");
                notifyOnlineAdmins("§a[Trapki] Загружено обновление " + latestVersion
                        + ". Оно установится после перезапуска сервера.");

                if (manual) {
                    sendOnMainThread(requester, ChatColor.GREEN
                            + "Обновление " + latestVersion
                            + " загружено. Оно установится после перезапуска сервера.");
                }
            } finally {
                Files.deleteIfExists(tempJar);
            }
        } catch (Exception exception) {
            getLogger().warning("Automatic update check failed: " + exception.getMessage());
            if (manual) {
                sendOnMainThread(requester, ChatColor.RED
                        + "Не удалось проверить/скачать обновление: " + exception.getMessage());
            }
        } finally {
            updateCheckRunning.set(false);
        }
    }

    private String readUrl(String address, int timeoutMillis) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(timeoutMillis);
        connection.setReadTimeout(timeoutMillis);
        connection.setRequestProperty("User-Agent", "AllianceCore-Trapki-Updater");
        connection.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("GitHub API returned HTTP " + status);
            }
            try (InputStream input = connection.getInputStream()) {
                return new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private void downloadFile(String address, Path destination) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod("GET");
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "AllianceCore-Trapki-Updater");
        try {
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("GitHub asset download returned HTTP " + status);
            }
            long contentLength = connection.getContentLengthLong();
            if (contentLength > 20L * 1024L * 1024L) {
                throw new IOException("Update JAR is unexpectedly large.");
            }
            try (InputStream input = connection.getInputStream()) {
                Files.copy(input, destination, StandardCopyOption.REPLACE_EXISTING);
            }
            if (Files.size(destination) < 5_000) {
                throw new IOException("Downloaded JAR is too small to be a valid Trapki plugin.");
            }
        } finally {
            connection.disconnect();
        }
    }

    private void validateUpdateJar(Path jarPath, String expectedVersion) throws IOException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry pluginYml = jar.getJarEntry("plugin.yml");
            if (pluginYml == null) throw new IOException("The downloaded JAR has no plugin.yml.");

            String descriptor;
            try (InputStream input = jar.getInputStream(pluginYml)) {
                descriptor = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            }

            String pluginName = yamlValue(descriptor, "name");
            String mainClass = yamlValue(descriptor, "main");
            String jarVersion = extractVersion(yamlValue(descriptor, "version"));

            if (!"Trapki".equals(pluginName)
                    || !"ru.alliance.trapki.TrapkiPlugin".equals(mainClass)) {
                throw new IOException("The downloaded JAR is not the expected Alliance Trapki plugin.");
            }
            if (jarVersion == null || !jarVersion.equals(expectedVersion)) {
                throw new IOException("The downloaded JAR version does not match the GitHub release asset.");
            }
        }
    }

    private String yamlValue(String yaml, String key) {
        String prefix = key + ":";
        for (String line : yaml.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith(prefix)) continue;

            String value = trimmed.substring(prefix.length()).trim();
            if (value.length() >= 2) {
                char first = value.charAt(0);
                char last = value.charAt(value.length() - 1);
                if ((first == '\'' && last == '\'') || (first == '"' && last == '"')) {
                    value = value.substring(1, value.length() - 1);
                }
            }
            return value;
        }
        return null;
    }

    private String extractVersion(String value) {
        if (value == null) return null;
        Matcher matcher = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)").matcher(value);
        return matcher.find() ? matcher.group(1) + "." + matcher.group(2) + "." + matcher.group(3) : null;
    }

    private int compareVersions(String left, String right) {
        int[] a = parseVersion(left);
        int[] b = parseVersion(right);
        for (int i = 0; i < 3; i++) {
            int comparison = Integer.compare(a[i], b[i]);
            if (comparison != 0) return comparison;
        }
        return 0;
    }

    private int[] parseVersion(String value) {
        String version = extractVersion(value);
        if (version == null) return new int[]{0, 0, 0};
        String[] parts = version.split("\\.");
        return new int[]{
                Integer.parseInt(parts[0]),
                Integer.parseInt(parts[1]),
                Integer.parseInt(parts[2])
        };
    }

    private String extractJsonArray(String json, String key) {
        String keyToken = "\"" + key + "\"";
        int keyIndex = json.indexOf(keyToken);
        if (keyIndex < 0) return null;

        int start = json.indexOf('[', keyIndex + keyToken.length());
        if (start < 0) return null;

        int depth = 1;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start + 1; i < json.length(); i++) {
            char c = json.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == '[') depth++;
            else if (c == ']') {
                depth--;
                if (depth == 0) return json.substring(start + 1, i);
            }
        }
        return null;
    }

    private List<String> extractJsonObjects(String jsonArray) {
        List<String> objects = new ArrayList<>();
        int depth = 0;
        int start = -1;
        boolean inString = false;
        boolean escaped = false;

        for (int i = 0; i < jsonArray.length(); i++) {
            char c = jsonArray.charAt(i);
            if (inString) {
                if (escaped) escaped = false;
                else if (c == '\\') escaped = true;
                else if (c == '"') inString = false;
                continue;
            }
            if (c == '"') inString = true;
            else if (c == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    objects.add(jsonArray.substring(start, i + 1));
                    start = -1;
                }
            }
        }
        return objects;
    }

    private String extractJsonString(String jsonObject, String key) {
        String keyToken = "\"" + key + "\"";
        int keyIndex = jsonObject.indexOf(keyToken);
        if (keyIndex < 0) return null;

        int colon = jsonObject.indexOf(':', keyIndex + keyToken.length());
        if (colon < 0) return null;

        int start = colon + 1;
        while (start < jsonObject.length() && Character.isWhitespace(jsonObject.charAt(start))) start++;
        if (start >= jsonObject.length() || jsonObject.charAt(start) != '"') return null;

        StringBuilder value = new StringBuilder();
        boolean escaped = false;
        for (int i = start + 1; i < jsonObject.length(); i++) {
            char c = jsonObject.charAt(i);
            if (escaped) {
                switch (c) {
                    case '"': value.append('"'); break;
                    case '\\': value.append('\\'); break;
                    case '/': value.append('/'); break;
                    case 'b': value.append('\b'); break;
                    case 'f': value.append('\f'); break;
                    case 'n': value.append('\n'); break;
                    case 'r': value.append('\r'); break;
                    case 't': value.append('\t'); break;
                    case 'u':
                        if (i + 4 >= jsonObject.length()) return null;
                        try {
                            value.append((char) Integer.parseInt(jsonObject.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (NumberFormatException exception) {
                            return null;
                        }
                        break;
                    default: value.append(c);
                }
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                return value.toString();
            } else {
                value.append(c);
            }
        }
        return null;
    }

    private void sendOnMainThread(CommandSender sender, String message) {
        if (sender == null) return;
        Bukkit.getScheduler().runTask(this, () -> sender.sendMessage(message));
    }

    private void notifyOnlineAdmins(String message) {
        Bukkit.getScheduler().runTask(this, () -> {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.hasPermission("trapki.admin")) player.sendMessage(message);
            }
        });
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

    /**
     * Protect the temporary schematic while it is active.
     * The protection is removed automatically when the structure is restored.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrapBlockBreak(BlockBreakEvent event) {
        if (!getConfig().getBoolean("protect-house", true)) return;
        if (!isInsideActiveTrap(event.getBlock())) return;

        event.setCancelled(true);
        event.getPlayer().sendActionBar(Component.text(
                getConfig().getString("messages.house-protected", "Домик трапки защищён!"),
                NamedTextColor.RED
        ));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrapBlockBurn(BlockBurnEvent event) {
        if (getConfig().getBoolean("protect-house", true)
                && isInsideActiveTrap(event.getBlock())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrapEntityExplosion(EntityExplodeEvent event) {
        if (!getConfig().getBoolean("protect-house", true)) return;
        event.blockList().removeIf(this::isInsideActiveTrap);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrapBlockExplosion(BlockExplodeEvent event) {
        if (!getConfig().getBoolean("protect-house", true)) return;
        event.blockList().removeIf(this::isInsideActiveTrap);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrapPistonExtend(BlockPistonExtendEvent event) {
        if (!getConfig().getBoolean("protect-house", true)) return;
        if (event.getBlocks().stream().anyMatch(block ->
                isInsideActiveTrap(block) || isInsideActiveTrap(block.getRelative(event.getDirection())))) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrapPistonRetract(BlockPistonRetractEvent event) {
        if (!getConfig().getBoolean("protect-house", true)) return;
        if (event.getBlocks().stream().anyMatch(block ->
                isInsideActiveTrap(block) || isInsideActiveTrap(block.getRelative(event.getDirection())))) {
            event.setCancelled(true);
        }
    }

    private boolean isInsideActiveTrap(Block block) {
        for (Trap trap : activeTraps) {
            if (trap.world.getUID().equals(block.getWorld().getUID())
                    && block.getX() >= trap.minX && block.getX() <= trap.maxX
                    && block.getY() >= trap.minY && block.getY() <= trap.maxY
                    && block.getZ() >= trap.minZ && block.getZ() <= trap.maxZ) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onPlayerUseTrapki(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;

        Action action = event.getAction();
        boolean rightClickAir = action == Action.RIGHT_CLICK_AIR;
        boolean rightClickBlock = action == Action.RIGHT_CLICK_BLOCK;
        if (!rightClickAir && !rightClickBlock) return;

        // A cancelled air-click can be produced by other interaction listeners.
        // We still allow a marked Trapki item to activate in empty space, but do
        // not override already-cancelled block interactions from protection plugins.
        if (rightClickBlock && event.isCancelled()) return;
        if (rightClickAir && !getConfig().getBoolean("activate-in-air", true)) return;

        Player shooter = event.getPlayer();
        ItemStack usedItem = event.getItem();
        if (usedItem == null) {
            usedItem = shooter.getInventory().getItemInMainHand();
        }
        if (!isTrapki(usedItem)) return;

        event.setCancelled(true);
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);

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

    private boolean loadSchematic() {
        String schematicName = getConfig().getString("schematic-file", "trapki.schem");
        if (schematicName == null || schematicName.isBlank()
                || schematicName.contains("/") || schematicName.contains("\\")) {
            schematicName = "trapki.schem";
        }

        File schematicFile = new File(getDataFolder(), schematicName);
        if (!schematicFile.isFile()) {
            try {
                saveResource(schematicName, false);
            } catch (IllegalArgumentException exception) {
                getLogger().severe("Schematic resource '" + schematicName + "' is missing from the plugin JAR.");
                return false;
            }
        }

        ClipboardFormat format = ClipboardFormats.findByFile(schematicFile);
        if (format == null) {
            getLogger().severe("Unsupported or invalid schematic file: " + schematicFile.getAbsolutePath());
            return false;
        }

        try (ClipboardReader reader = format.getReader(new FileInputStream(schematicFile))) {
            Clipboard loaded = reader.read();
            Region region = loaded.getRegion();
            int width = region.getWidth();
            int height = region.getHeight();
            int length = region.getLength();

            if (width < 1 || height < 1 || length < 1
                    || width > 32 || height > 32 || length > 32) {
                getLogger().severe("Schematic dimensions are outside the allowed 1..32 range: "
                        + width + "x" + height + "x" + length);
                return false;
            }

            trapClipboard = loaded;
            getLogger().info("Loaded trapki.schem (" + width + "x" + height + "x" + length + ").");
            return true;
        } catch (IOException | RuntimeException exception) {
            getLogger().severe("Could not read trapki schematic: " + exception.getMessage());
            return false;
        }
    }

    private boolean createTrap(Player target) {
        Clipboard clipboard = trapClipboard;
        if (clipboard == null) return false;

        Location targetLocation = target.getLocation();
        World world = target.getWorld();

        Region region = clipboard.getRegion();
        BlockVector3 sourceMin = region.getMinimumPoint();
        int width = region.getWidth();
        int height = region.getHeight();
        int length = region.getLength();

        // Center the schematic horizontally on the player. In this file the
        // actual platform is at local Y=2; map it to the block under the player.
        int platformLayer = getConfig().getInt("schematic-platform-y-offset", 2);
        if (platformLayer < 0 || platformLayer >= height) return false;

        int baseX = targetLocation.getBlockX() - width / 2;
        int baseY = targetLocation.getBlockY() - platformLayer - 1;
        int baseZ = targetLocation.getBlockZ() - length / 2;
        int maxX = baseX + width - 1;
        int maxY = baseY + height - 1;
        int maxZ = baseZ + length - 1;

        if (baseY < world.getMinHeight() || maxY >= world.getMaxHeight()) return false;

        // Ignore the empty selection layers below the platform for overlap checks.
        Trap candidate = new Trap(world, baseX, baseY + platformLayer, baseZ, maxX, maxY, maxZ);
        for (Trap active : activeTraps) {
            if (candidate.overlaps(active)) return false;
        }

        boolean replaceExisting = getConfig().getBoolean("replace-existing-blocks", true);
        Set<Material> protectedMaterials = getProtectedMaterials();
        List<BlockChange> schematicBlocks = new ArrayList<>();

        // Preflight the complete schematic volume before changing anything.
        // This prevents a failed paste from partially damaging a build.
        for (int dy = 0; dy < height; dy++) {
            for (int dz = 0; dz < length; dz++) {
                for (int dx = 0; dx < width; dx++) {
                    // The uploaded schematic has two intentionally empty layers below
                    // its platform. Do not clear the terrain underneath the trap.
                    if (dy < platformLayer) continue;

                    BlockVector3 sourcePoint = sourceMin.add(dx, dy, dz);
                    BlockData replacement = BukkitAdapter.adapt(clipboard.getBlock(sourcePoint));
                    Block block = world.getBlockAt(baseX + dx, baseY + dy, baseZ + dz);
                    BlockState originalState = block.getState();

                    if (originalState instanceof TileState || protectedMaterials.contains(block.getType())) {
                        return false;
                    }

                    if (!replaceExisting && !replacement.getMaterial().isAir()
                            && !block.getType().isAir() && !block.isPassable()
                            && !block.getBlockData().getAsString().equals(replacement.getAsString())) {
                        return false;
                    }

                    if (!block.getBlockData().getAsString().equals(replacement.getAsString())) {
                        schematicBlocks.add(new BlockChange(block, originalState, replacement));
                    }
                }
            }
        }

        if (schematicBlocks.isEmpty()) return false;

        Trap trap = candidate;
        try {
            for (BlockChange change : schematicBlocks) {
                change.block.setBlockData(change.replacement, false);
                String placedBlockData = change.block.getBlockData().getAsString();
                trap.savedBlocks.add(new SavedBlock(change.originalState, placedBlockData));
            }
        } catch (RuntimeException exception) {
            restoreTrap(trap);
            getLogger().warning("Could not finish placing schematic trap: " + exception.getMessage());
            return false;
        }

        activeTraps.add(trap);
        long durationSeconds = Math.max(1, Math.min(120, getConfig().getLong("duration-seconds", 20)));
        Bukkit.getScheduler().runTaskLater(this, () -> restoreTrap(trap), durationSeconds * 20L);
        return true;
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
            if (block.getBlockData().getAsString().equals(saved.placedBlockData)) {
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

    /**
     * Public API for other HolyFake plugins to obtain the real marked Trapki item.
     * The returned stack keeps this plugin's PersistentDataContainer marker.
     */
    public ItemStack createCreativeCatalogItem() {
        return createTrapkiItem(1);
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

        if (args[0].equalsIgnoreCase("update")) {
            if (!sender.hasPermission("trapki.admin")) {
                send(sender, "messages.no-permission");
                return true;
            }
            sender.sendMessage(ChatColor.YELLOW + "Проверяю обновления Trapki...");
            Bukkit.getScheduler().runTaskAsynchronously(this, () -> checkForUpdates(true, sender));
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("trapki.admin")) {
                send(sender, "messages.no-permission");
                return true;
            }
            reloadConfig();
            if (!loadSchematic()) {
                sender.sendMessage(ChatColor.RED + "Не удалось загрузить trapki.schem. Подробности в консоли.");
                return true;
            }
            send(sender, "messages.reloaded");
            return true;
        }

        send(sender, "messages.help");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("give", "reload", "update").stream()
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
        private final BlockState originalState;
        private final BlockData replacement;

        private BlockChange(Block block, BlockState originalState, BlockData replacement) {
            this.block = block;
            this.originalState = originalState;
            this.replacement = replacement;
        }
    }

    private static final class SavedBlock {
        private final BlockState originalState;
        private final String placedBlockData;

        private SavedBlock(BlockState originalState, String placedBlockData) {
            this.originalState = originalState;
            this.placedBlockData = placedBlockData;
        }
    }
}
