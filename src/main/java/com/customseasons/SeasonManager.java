package com.customseasons;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Хранит и продвигает сезон для каждого мира.
 *
 * ВАЖНО: этот класс НИКАК не меняет скорость серверных тиков
 * (никаких Bukkit.getServer() настроек tick rate, никаких sleep'ов
 * в основном потоке и т.п.). Единственное, что он делает —
 * считает собственный тиковый таймер через стандартный
 * BukkitScheduler#runTaskTimer, что абсолютно эквивалентно
 * любому другому плагину, использующему периодические задачи,
 * и никак не влияет на глобальную частоту тиков сервера.
 */
public class SeasonManager {

    private final SimpleSeasonsPlugin plugin;
    private final Map<String, WorldSeasonData> data = new HashMap<>();
    private final Set<String> managedWorlds = new HashSet<>();
    private File dataFile;
    private YamlConfiguration storage;
    private BukkitTask dayTask;

    private int seasonLengthDays;
    private long ticksPerDay;
    private Season defaultSeason;
    private boolean broadcastOnChange;

    private final java.util.List<SeasonChangeListener> listeners = new java.util.ArrayList<>();

    public SeasonManager(SimpleSeasonsPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Слушатель смены сезона в конкретном мире. Используется, например,
     * чтобы растопить снег/лёд, когда зима заканчивается.
     */
    public interface SeasonChangeListener {
        void onSeasonChange(World world, Season oldSeason, Season newSeason);
    }

    public void addListener(SeasonChangeListener listener) {
        listeners.add(listener);
    }

    private void notifyListeners(World world, Season oldSeason, Season newSeason) {
        for (SeasonChangeListener l : listeners) {
            l.onSeasonChange(world, oldSeason, newSeason);
        }
    }

    public void loadConfigValues() {
        FileConfiguration cfg = plugin.getConfig();

        managedWorlds.clear();
        for (String w : cfg.getStringList("worlds")) {
            managedWorlds.add(w.trim());
        }

        seasonLengthDays = Math.max(1, cfg.getInt("season-length-days", 8));
        ticksPerDay = Math.max(1, cfg.getLong("ticks-per-day", 24000L));
        broadcastOnChange = cfg.getBoolean("broadcast-season-change", true);

        String def = cfg.getString("default-season", "SPRING");
        Season parsed;
        try {
            parsed = Season.valueOf(def.trim().toUpperCase());
        } catch (Exception ex) {
            parsed = Season.SPRING;
        }
        defaultSeason = parsed;
    }

    public boolean isWorldManaged(World world) {
        if (world == null) return false;
        return managedWorlds.contains("all") || managedWorlds.contains(world.getName());
    }

    public void loadData() {
        dataFile = new File(plugin.getDataFolder(), "seasons.yml");
        if (!dataFile.exists()) {
            try {
                dataFile.getParentFile().mkdirs();
                dataFile.createNewFile();
            } catch (IOException e) {
                plugin.getLogger().warning("Не удалось создать seasons.yml: " + e.getMessage());
            }
        }
        storage = YamlConfiguration.loadConfiguration(dataFile);

        data.clear();
        for (World world : Bukkit.getWorlds()) {
            if (!isWorldManaged(world)) continue;
            String path = world.getName();
            Season season = defaultSeason;
            int dayInSeason = 0;
            if (storage.isConfigurationSection(path)) {
                String seasonStr = storage.getString(path + ".season", defaultSeason.name());
                try {
                    season = Season.valueOf(seasonStr.toUpperCase());
                } catch (Exception ignored) {
                }
                dayInSeason = storage.getInt(path + ".day", 0);
            }
            data.put(world.getName(), new WorldSeasonData(season, dayInSeason));
        }
    }

    public void saveData() {
        if (storage == null || dataFile == null) return;
        for (Map.Entry<String, WorldSeasonData> e : data.entrySet()) {
            storage.set(e.getKey() + ".season", e.getValue().season.name());
            storage.set(e.getKey() + ".day", e.getValue().dayInSeason);
        }
        try {
            storage.save(dataFile);
        } catch (IOException e) {
            plugin.getLogger().warning("Не удалось сохранить seasons.yml: " + e.getMessage());
        }
    }

    public Season getSeason(World world) {
        if (world == null) return defaultSeason;
        WorldSeasonData d = data.get(world.getName());
        return d != null ? d.season : defaultSeason;
    }

    public void setSeason(World world, Season season) {
        if (world == null) return;
        Season oldSeason = getSeason(world);
        data.put(world.getName(), new WorldSeasonData(season, 0));
        if (broadcastOnChange) {
            announce(world, season);
        }
        if (oldSeason != season) {
            notifyListeners(world, oldSeason, season);
        }
    }

    /**
     * Запускает периодическую задачу подсчёта "дня" сезона.
     * Задача выполняется раз в ticksPerDay тиков стандартного
     * планировщика Bukkit — это НЕ изменяет скорость самих тиков,
     * а лишь определяет, как часто сезонный счётчик увеличивается.
     */
    public void startDayCounter() {
        stopDayCounter();
        dayTask = Bukkit.getScheduler().runTaskTimer(plugin, this::advanceAllWorlds, ticksPerDay, ticksPerDay);
    }

    public void stopDayCounter() {
        if (dayTask != null) {
            dayTask.cancel();
            dayTask = null;
        }
    }

    private void advanceAllWorlds() {
        for (World world : Bukkit.getWorlds()) {
            if (!isWorldManaged(world)) continue;
            advanceWorld(world);
        }
    }

    private void advanceWorld(World world) {
        WorldSeasonData d = data.computeIfAbsent(world.getName(), k -> new WorldSeasonData(defaultSeason, 0));
        d.dayInSeason++;
        if (d.dayInSeason >= seasonLengthDays) {
            d.dayInSeason = 0;
            Season oldSeason = d.season;
            d.season = d.season.next();
            if (broadcastOnChange) {
                announce(world, d.season);
            }
            notifyListeners(world, oldSeason, d.season);
        }
    }

    private void announce(World world, Season season) {
        String msg = ChatColor.GOLD + "Наступил новый сезон: " + ChatColor.YELLOW + season.displayName();
        for (Player p : world.getPlayers()) {
            p.sendMessage(msg);
            p.sendTitle(ChatColor.YELLOW + season.displayName(), ChatColor.GRAY + "Сезон сменился", 10, 60, 10);
        }
    }

    public Set<String> getManagedWorldNames() {
        return managedWorlds;
    }

    public int getSeasonLengthDays() {
        return seasonLengthDays;
    }

    public int getDayInSeason(World world) {
        WorldSeasonData d = data.get(world.getName());
        return d != null ? d.dayInSeason : 0;
    }

    private static class WorldSeasonData {
        Season season;
        int dayInSeason;

        WorldSeasonData(Season season, int dayInSeason) {
            this.season = season;
            this.dayInSeason = dayInSeason;
        }
    }
}
