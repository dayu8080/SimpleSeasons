package com.customseasons;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Кладёт слой снега на землю и превращает открытую воду в лёд рядом
 * с игроками во время зимы, а при смене сезона аккуратно растапливает
 * то, что положил сам плагин.
 *
 * Это обычные вызовы Block#setType в периодической задаче планировщика
 * (как у любого плагина со строительством/эффектами) — они не меняют
 * скорость серверных тиков. Чтобы не создавать лишнюю нагрузку за один
 * тик, все изменения ограничены лимитом блоков за один запуск задачи
 * (blocksPerRun) и обрабатываются очередями.
 */
public class GroundEffectsTask implements Runnable, SeasonManager.SeasonChangeListener {

    private enum Kind { SNOW, ICE }

    private final SimpleSeasonsPlugin plugin;
    private final SeasonManager seasonManager;

    private boolean enabled;
    private long intervalTicks;
    private int radius;
    private int blocksPerRun;
    private boolean freezeWater;
    private Set<Material> snowSurfaces = EnumSet.noneOf(Material.class);

    // world name -> "x,y,z" -> Kind изменённого плагином блока
    private final Map<String, Map<String, Kind>> modified = new HashMap<>();
    // очередь блоков на восстановление после окончания зимы
    private final Map<String, ArrayDeque<String>> revertQueues = new HashMap<>();

    private BukkitTask task;

    public GroundEffectsTask(SimpleSeasonsPlugin plugin, SeasonManager seasonManager) {
        this.plugin = plugin;
        this.seasonManager = seasonManager;
        loadConfigValues();
    }

    public void loadConfigValues() {
        enabled = plugin.getConfig().getBoolean("ground-effects.enabled", true);
        intervalTicks = Math.max(20, plugin.getConfig().getLong("ground-effects.interval-ticks", 100));
        radius = Math.max(2, plugin.getConfig().getInt("ground-effects.radius", 12));
        blocksPerRun = Math.max(10, plugin.getConfig().getInt("ground-effects.blocks-per-run", 150));
        freezeWater = plugin.getConfig().getBoolean("ground-effects.freeze-water", true);

        snowSurfaces = EnumSet.noneOf(Material.class);
        for (String s : plugin.getConfig().getStringList("ground-effects.snow-surfaces")) {
            try {
                snowSurfaces.add(Material.valueOf(s.trim().toUpperCase()));
            } catch (IllegalArgumentException ignored) {
            }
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

        // Сначала обрабатываем очередь оттаивания (приоритет), потом — новые эффекты.
        budget = processRevertQueues(budget);
        if (budget > 0) {
            budget = applyWinterEffects(budget);
        }
    }

    private int processRevertQueues(int budget) {
        for (Map.Entry<String, ArrayDeque<String>> entry : revertQueues.entrySet()) {
            if (budget <= 0) break;
            World world = Bukkit.getWorld(entry.getKey());
            ArrayDeque<String> queue = entry.getValue();
            Map<String, Kind> worldModified = modified.get(entry.getKey());

            while (budget > 0 && !queue.isEmpty()) {
                String posKey = queue.poll();
                Kind kind = worldModified != null ? worldModified.remove(posKey) : null;
                if (world != null && kind != null) {
                    revertBlock(world, posKey, kind);
                }
                budget--;
            }
        }
        return budget;
    }

    private int applyWinterEffects(int budget) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (budget <= 0) break;

            World world = player.getWorld();
            if (!seasonManager.isWorldManaged(world)) continue;
            if (seasonManager.getSeason(world) != Season.WINTER) continue;

            int px = player.getLocation().getBlockX();
            int pz = player.getLocation().getBlockZ();

            for (int dx = -radius; dx <= radius && budget > 0; dx++) {
                for (int dz = -radius; dz <= radius && budget > 0; dz++) {
                    if (dx * dx + dz * dz > radius * radius) continue;

                    int x = px + dx;
                    int z = pz + dz;
                    Map<String, Kind> worldModified = modified.computeIfAbsent(world.getName(), k -> new HashMap<>());

                    if (tryApplyColumn(world, x, z, worldModified)) {
                        budget--;
                    }
                }
            }
        }
        return budget;
    }

    /**
     * Пытается наложить снег/лёд на одну колонку (x,z). Возвращает true,
     * если было реально изменено что-то (и потрачен "бюджет" на этот тик).
     */
    private boolean tryApplyColumn(World world, int x, int z, Map<String, Kind> worldModified) {
        Block highest = world.getHighestBlockAt(x, z);
        Material type = highest.getType();

        if (freezeWater && type == Material.WATER) {
            String key = posKey(highest.getX(), highest.getY(), highest.getZ());
            if (worldModified.containsKey(key)) return false;
            highest.setType(Material.ICE);
            worldModified.put(key, Kind.ICE);
            return true;
        }

        if (snowSurfaces.contains(type)) {
            Block above = highest.getRelative(BlockFace.UP);
            if (above.getType() != Material.AIR) return false;
            String key = posKey(above.getX(), above.getY(), above.getZ());
            if (worldModified.containsKey(key)) return false;
            above.setType(Material.SNOW);
            worldModified.put(key, Kind.SNOW);
            return true;
        }

        return false;
    }

    private void revertBlock(World world, String posKey, Kind kind) {
        int[] xyz = parsePos(posKey);
        Block block = world.getBlockAt(xyz[0], xyz[1], xyz[2]);

        // Возвращаем блок обратно, только если его с тех пор не поменял игрок/другой источник.
        if (kind == Kind.SNOW && block.getType() == Material.SNOW) {
            block.setType(Material.AIR);
        } else if (kind == Kind.ICE && block.getType() == Material.ICE) {
            block.setType(Material.WATER);
        }
    }

    @Override
    public void onSeasonChange(World world, Season oldSeason, Season newSeason) {
        if (oldSeason != Season.WINTER || newSeason == Season.WINTER) return;

        Map<String, Kind> worldModified = modified.get(world.getName());
        if (worldModified == null || worldModified.isEmpty()) return;

        ArrayDeque<String> queue = revertQueues.computeIfAbsent(world.getName(), k -> new ArrayDeque<>());
        queue.addAll(new HashSet<>(worldModified.keySet()));
        // сам modified для этого мира будет постепенно опустошён в processRevertQueues
    }

    private String posKey(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    private int[] parsePos(String key) {
        String[] parts = key.split(",");
        return new int[]{Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
    }
}
