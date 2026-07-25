package com.customseasons;

import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public class SeasonCommand implements CommandExecutor, TabCompleter {

    private final SimpleSeasonsPlugin plugin;
    private final SeasonManager seasonManager;

    public SeasonCommand(SimpleSeasonsPlugin plugin, SeasonManager seasonManager) {
        this.plugin = plugin;
        this.seasonManager = seasonManager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            return showInfo(sender);
        }

        switch (args[0].toLowerCase()) {
            case "info":
                return showInfo(sender);

            case "reload":
                if (!sender.hasPermission("seasons.admin")) {
                    sender.sendMessage(ChatColor.RED + "Недостаточно прав.");
                    return true;
                }
                plugin.reloadConfig();
                plugin.reloadAll();
                sender.sendMessage(ChatColor.GREEN + "SimpleSeasons: конфиг перезагружен.");
                return true;

            case "set":
                if (!sender.hasPermission("seasons.admin")) {
                    sender.sendMessage(ChatColor.RED + "Недостаточно прав.");
                    return true;
                }
                if (args.length < 3) {
                    sender.sendMessage(ChatColor.RED + "Использование: /season set <мир> <сезон>");
                    return true;
                }
                World world = plugin.getServer().getWorld(args[1]);
                if (world == null) {
                    sender.sendMessage(ChatColor.RED + "Мир не найден: " + args[1]);
                    return true;
                }
                Season season;
                try {
                    season = Season.valueOf(args[2].toUpperCase());
                } catch (IllegalArgumentException ex) {
                    sender.sendMessage(ChatColor.RED + "Неизвестный сезон. Варианты: SPRING, SUMMER, AUTUMN, WINTER");
                    return true;
                }
                seasonManager.setSeason(world, season);
                sender.sendMessage(ChatColor.GREEN + "Сезон в мире " + world.getName() + " установлен: " + season.displayName());
                return true;

            case "next":
                if (!sender.hasPermission("seasons.admin")) {
                    sender.sendMessage(ChatColor.RED + "Недостаточно прав.");
                    return true;
                }
                World w = args.length >= 2 ? plugin.getServer().getWorld(args[1])
                        : (sender instanceof Player ? ((Player) sender).getWorld() : null);
                if (w == null) {
                    sender.sendMessage(ChatColor.RED + "Укажите мир: /season next <мир>");
                    return true;
                }
                Season nextSeason = seasonManager.getSeason(w).next();
                seasonManager.setSeason(w, nextSeason);
                sender.sendMessage(ChatColor.GREEN + "Сезон в мире " + w.getName() + " переключён на: " + nextSeason.displayName());
                return true;

            default:
                sender.sendMessage(ChatColor.RED + "Использование: /season [info|set|next|reload]");
                return true;
        }
    }

    private boolean showInfo(CommandSender sender) {
        World world;
        if (sender instanceof Player) {
            world = ((Player) sender).getWorld();
        } else {
            world = plugin.getServer().getWorlds().get(0);
        }

        if (!seasonManager.isWorldManaged(world)) {
            sender.sendMessage(ChatColor.YELLOW + "В мире " + world.getName() + " сезоны не включены.");
            return true;
        }

        Season season = seasonManager.getSeason(world);
        int day = seasonManager.getDayInSeason(world);
        int length = seasonManager.getSeasonLengthDays();

        sender.sendMessage(ChatColor.GOLD + "=== Сезон в мире " + world.getName() + " ===");
        sender.sendMessage(ChatColor.YELLOW + "Текущий сезон: " + ChatColor.WHITE + season.displayName());
        sender.sendMessage(ChatColor.YELLOW + "День сезона: " + ChatColor.WHITE + day + "/" + length);
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(Arrays.asList("info", "set", "next", "reload"), args[0]);
        }
        if (args.length == 2 && (args[0].equalsIgnoreCase("set") || args[0].equalsIgnoreCase("next"))) {
            return filter(plugin.getServer().getWorlds().stream().map(World::getName).collect(Collectors.toList()), args[1]);
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("set")) {
            return filter(Arrays.asList("SPRING", "SUMMER", "AUTUMN", "WINTER"), args[2]);
        }
        return new ArrayList<>();
    }

    private List<String> filter(List<String> options, String prefix) {
        return options.stream()
                .filter(o -> o.toLowerCase().startsWith(prefix.toLowerCase()))
                .collect(Collectors.toList());
    }
}
