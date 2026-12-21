package ru.alliancegroup.alliancecore;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.List;

public final class TabManager {
    private final AllianceCore plugin;
    private BukkitTask task;

    public TabManager(AllianceCore plugin) {
        this.plugin = plugin;
    }

    public void start() {
        updateAll();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::updateAll, 40L, 40L);
    }

    public void stop() {
        if (task != null) task.cancel();
    }

    public void updateAll() {
        int online = Bukkit.getOnlinePlayers().size();
        int max = Bukkit.getMaxPlayers();
        String ip = plugin.getConfig().getString("tab.server-ip", "play.yourserver.ru");

        for (Player player : Bukkit.getOnlinePlayers()) {
            String header = formatLines(plugin.getConfig().getStringList("tab.header"), player, online, max, ip);
            String footer = formatLines(plugin.getConfig().getStringList("tab.footer"), player, online, max, ip);
            player.setPlayerListHeaderFooter(header, footer);

            String nameFormat = plugin.getConfig().getString("tab.player-name-format", "§7» §f%title%%rank%%player%");
            player.setPlayerListName(format(nameFormat, player, online, max, ip));
            player.setPlayerListOrder(plugin.rankTabOrder(player));
        }
    }

    private String formatLines(List<String> lines, Player player, int online, int max, String ip) {
        return String.join("\n", lines.stream()
                .map(line -> format(line, player, online, max, ip))
                .toList());
    }

    private String format(String text, Player player, int online, int max, String ip) {
        return text.replace("&", "§")
                .replace("%online%", String.valueOf(online))
                .replace("%max%", String.valueOf(max))
                .replace("%ip%", ip)
                .replace("%title%", plugin.playerTitle(player))
                .replace("%rank%", plugin.rankPrefix(player))
                .replace("%player%", player.getName());
    }
}
