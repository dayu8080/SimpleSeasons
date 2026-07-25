package com.customseasons;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Подменяет блоки листвы (например OAK_LEAVES/BIRCH_LEAVES) на другой
 * вид листвы под осень/зиму, чтобы РЕСУРСПАК на клиенте мог показать
 * другую текстуру (оранжевую/голую). Сам по себе Minecraft 1.16.5 не
 * умеет красить листву "по сезону" без подмены типа блока — это
 * ограничение движка, а не плагина.
 *
 * Как и остальные задачи плагина, работает через обычный
 * BukkitScheduler#runTaskTimer с лимитом блоков за один запуск —
 * скорость тиков сервера не затрагивается.
 */
public class LeafSeasonTask implements Runnable, SeasonManager.SeasonChangeListener {

    private final SimpleSeasonsPlugin plugin;
    private final SeasonManager seasonManager;

    private boolean enabled;
    private long intervalTicks;
    private int radius;
    private int blocksPerRun;
    private Set<Material> leafSpecies = EnumSet.noneOf(Material.class);
    private Material autumnStandin;
    private Material winterStandin;

    // world -> "x,y,z" -> оригинальный тип листвы (до подмены)
    private final Map<String, Map<String, Material>> modified = new HashMap<>();
    private final Map<String, ArrayDeque<String>> revertQueues = new HashMap<>();

    private BukkitTask task;

    public LeafSeasonTask(SimpleSeasonsPlugin plugin, SeasonManager seasonManager) {
        this.plugin = plugin;
        this.seasonManager = seasonManager;
        loadConfigValues();
    }

    public void loadConfigValues() {
        enabled = plugin.getConfig().getBoolean("leaf-color.enabled", false);
        intervalTicks = Math.max(20, plugin.getConfig().getLong("leaf-color.interval-ticks", 100));
        radius = Math.max(2, plugin.getConfig().getInt("leaf-color.radius", 6));
        blocksPerRun = Math.max(10, plugin.getConfig().getInt("leaf-color.blocks-per-run", 120));

        leafSpecies = EnumSet.noneOf(Material.class);
        for (String s : plugin.getConfig().getStringList("leaf-color.leaf-species")) {
            try {
                leafSpecies.add(Material.valueOf(s.trim().toUpperCase()));
            } catch (IllegalArgumentException ignored) {
            }
        }

        autumnStandin = parseMaterial(plugin.getConfig().getString("leaf-color.autumn-standin", "JUNGLE_LEAVES"), Material.JUNGLE_LEAVES);
        winterStandin = parseMaterial(plugin.getConfig().getString("leaf-color.winter-standin", "DARK_OAK_LEAVES"), Material.DARK_OAK_LEAVES);
    }

    private Material parseMaterial(String name, Material fallback) {
        try {
            return Material.valueOf(name.trim().toUpperCase());
        } catch (Exception ex) {
            return fallback;
        }
    }

    public void start() {
        stop();
        if (!enabled) return;
        task = Bukkit.getScheduler().runTaskTimer(plugin, this, intervalTicks, intervalTicks);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
    }

    @Override
    public void run() {
        int budget = blocksPerRun;
        budget = processRevertQueues(budget);
        if (budget > 0) {
            budget = applySeasonalLeaves(budget);
        }
    }

    private int processRevertQueues(int budget) {
        for (Map.Entry<String, ArrayDeque<String>> entry : revertQueues.entrySet()) {
            if (budget <= 0) break;
            World world = Bukkit.getWorld(entry.getKey());
            ArrayDeque<String> queue = entry.getValue();
            Map<String, Material> worldModified = modified.get(entry.getKey());

            while (budget > 0 && !queue.isEmpty()) {
                String posKey = queue.poll();
                Material original = worldModified != null ? worldModified.remove(posKey) : null;
                if (world != null && original != null) {
                    revertBlock(world, posKey, original);
                }
                budget--;
            }
        }
        return budget;
    }

    private void revertBlock(World world, String posKey, Material originalType) {
        int[] xyz = parsePos(posKey);
        Block block = world.getBlockAt(xyz[0], xyz[1], xyz[2]);
        Material current = block.getType();
        // Возвращаем оригинальный вид листвы, только если блок всё ещё
        // один из наших "сезонных" заменителей (игрок его не менял вручную).
        if (current == autumnStandin || current == winterStandin) {
            block.setType(originalType);
        }
    }

    private int applySeasonalLeaves(int budget) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (budget <= 0) break;

            World world = player.getWorld();
            if (!seasonManager.isWorldManaged(world)) continue;

            Season season = seasonManager.getSeason(world);
            Material desiredStandin = (season == Season.AUTUMN) ? autumnStandin
                    : (season == Season.WINTER) ? winterStandin
                    : null;
            if (desiredStandin == null) continue; // весна/лето - листва обычная

            int px = player.getLocation().getBlockX();
            int py = player.getLocation().getBlockY();
            int pz = player.getLocation().getBlockZ();

            Map<String, Material> worldModified = modified.computeIfAbsent(world.getName(), k -> new HashMap<>());

            for (int dx = -radius; dx <= radius && budget > 0; dx++) {
                for (int dy = -radius; dy <= radius && budget > 0; dy++) {
                    for (int dz = -radius; dz <= radius && budget > 0; dz++) {
                        int x = px + dx;
                        int y = py + dy;
                        int z = pz + dz;
                        if (y < 0 || y > 255) continue;

                        Block block = world.getBlockAt(x, y, z);
                        Material type = block.getType();
                        String key = posKey(x, y, z);

                        if (leafSpecies.contains(type)) {
                            // ещё не тронутая "родная" листва - переключаем на сезонный вид
                            worldModified.put(key, type);
                            block.setType(desiredStandin);
                            budget--;
                        } else if ((type == autumnStandin || type == winterStandin) && type != desiredStandin
                                && worldModified.containsKey(key)) {
                            // сезон сменился (осень <-> зима) - обновляем вид, оригинал остаётся сохранён
                            block.setType(desiredStandin);
                            budget--;
                        }
                    }
                }
            }
        }
        return budget;
    }

    @Override
    public void onSeasonChange(World world, Season oldSeason, Season newSeason) {
        boolean wasLeafSeason = oldSeason == Season.AUTUMN || oldSeason == Season.WINTER;
        boolean stillLeafSeason = newSeason == Season.AUTUMN || newSeason == Season.WINTER;
        if (!wasLeafSeason || stillLeafSeason) return; // переход осень<->зима обрабатывается в run()

        Map<String, Material> worldModified = modified.get(world.getName());
        if (worldModified == null || worldModified.isEmpty()) return;

        ArrayDeque<String> queue = revertQueues.computeIfAbsent(world.getName(), k -> new ArrayDeque<>());
        queue.addAll(new HashSet<>(worldModified.keySet()));
    }

    private String posKey(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    private int[] parsePos(String key) {
        String[] parts = key.split(",");
        return new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
    }
}
