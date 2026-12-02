package ru.alliancegroup.alliancecore;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class AllianceCore extends JavaPlugin {

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getLogger().info("AllianceCore v" + getPluginMeta().getVersion() + " enabled.");
    }

    @Override
    public void onDisable() {
        saveConfig();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String commandName = command.getName().toLowerCase();

        if (commandName.equals("setspawn")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Эту команду может выполнить только игрок.");
                return true;
            }
            if (!player.hasPermission("alliancecore.setspawn")) {
                player.sendMessage("§cНедостаточно прав.");
                return true;
            }

            saveLocation("spawn", player.getLocation());
            player.sendMessage("§aСпавн сервера установлен!");
            return true;
        }

        if (commandName.equals("spawn")) {
            if (!(sender instanceof Player player)) {
                sender.sendMessage("Эту команду может выполнить только игрок.");
                return true;
            }

            Location spawn = loadLocation("spawn");
            if (spawn == null) {
                player.sendMessage("§cСпавн не установлен. Попроси администратора выполнить /setspawn.");
                return true;
            }

            player.teleport(spawn);
            player.sendMessage("§aТы телепортирован на спавн.");
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage("Эту команду может выполнить только игрок.");
            return true;
        }

        String homePath = "homes." + player.getUniqueId() + ".home";

        switch (commandName) {
            case "sethome" -> {
                saveLocation(homePath, player.getLocation());
                player.sendMessage("§aТвой дом сохранён!");
            }
            case "home" -> {
                Location home = loadLocation(homePath);
                if (home == null) {
                    player.sendMessage("§cДом не установлен. Используй /sethome.");
                    return true;
                }
                player.teleport(home);
                player.sendMessage("§aТы телепортирован домой.");
            }
            case "delhome" -> {
                if (!getConfig().contains(homePath)) {
                    player.sendMessage("§cУ тебя нет установленного дома.");
                    return true;
                }
                getConfig().set(homePath, null);
                saveConfig();
                player.sendMessage("§eТвой дом удалён.");
            }
            default -> {
                return false;
            }
        }

        return true;
    }

    private void saveLocation(String path, Location location) {
        getConfig().set(path + ".world", location.getWorld().getName());
        getConfig().set(path + ".x", location.getX());
        getConfig().set(path + ".y", location.getY());
        getConfig().set(path + ".z", location.getZ());
        getConfig().set(path + ".yaw", location.getYaw());
        getConfig().set(path + ".pitch", location.getPitch());
        saveConfig();
    }

    private Location loadLocation(String path) {
        ConfigurationSection section = getConfig().getConfigurationSection(path);
        if (section == null) {
            return null;
        }

        String worldName = section.getString("world");
        World world = worldName == null ? null : Bukkit.getWorld(worldName);
        if (world == null) {
            return null;
        }

        return new Location(
                world,
                section.getDouble("x"),
                section.getDouble("y"),
                section.getDouble("z"),
                (float) section.getDouble("yaw"),
                (float) section.getDouble("pitch")
        );
    }
}
