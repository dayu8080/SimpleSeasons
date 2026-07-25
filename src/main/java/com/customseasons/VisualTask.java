package com.customseasons;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.Random;

/**
 * Чисто визуальная задача: периодически показывает игрокам частицы,
 * соответствующие текущему сезону (снег зимой, листья осенью),
 * если они находятся под открытым небом.
 *
 * Никак не воздействует на самого игрока (нет эффектов зелий,
 * урона, изменения скорости и т.п.) и не трогает игровые тики —
 * это обычная периодическая задача планировщика, как у любого
 * плагина с ambient-эффектами.
 */
public class VisualTask extends BukkitRunnable {

    private final SimpleSeasonsPlugin plugin;
    private final SeasonManager seasonManager;
    private final Random random = new Random();

    private boolean enabled;
    private long intervalTicks;
    private double chance;
    private Material winterBlock;
    private Material autumnBlock;

    private BukkitTask task;

    public VisualTask(SimpleSeasonsPlugin plugin, SeasonManager seasonManager) {
        this.plugin = plugin;
        this.seasonManager = seasonManager;
        loadConfigValues();
    }

    public void loadConfigValues() {
        enabled = plugin.getConfig().getBoolean("visual.enabled", true);
        intervalTicks = Math.max(5, plugin.getConfig().getLong("visual.interval-ticks", 40));
        chance = plugin.getConfig().getDouble("visual.chance", 0.35);

        winterBlock = parseMaterial(plugin.getConfig().getString("visual.winter-particle-block", "SNOW"), Material.SNOW);
        autumnBlock = parseMaterial(plugin.getConfig().getString("visual.autumn-particle-block", "OAK_LEAVES"), Material.OAK_LEAVES);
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
        task = this.runTaskTimer(plugin, intervalTicks, intervalTicks);
    }

    public void stop() {
        try {
            if (task != null) {
                task.cancel();
                task = null;
            } else {
                // на случай, если задача была запущена через runTaskTimer(this,...)
                this.cancel();
            }
        } catch (IllegalStateException ignored) {
            // задача не была запущена - ничего страшного
        }
    }

    @Override
    public void run() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            World world = player.getWorld();
            if (!seasonManager.isWorldManaged(world)) continue;
            if (random.nextDouble() > chance) continue;

            Season season = seasonManager.getSeason(world);
            Material particleBlock;
            if (season == Season.WINTER) {
                particleBlock = winterBlock;
            } else if (season == Season.AUTUMN) {
                particleBlock = autumnBlock;
            } else {
                continue; // весной/летом без частиц
            }

            if (!isUnderOpenSky(player)) continue;

            spawnFallingParticles(player, particleBlock);
        }
    }

    private boolean isUnderOpenSky(Player player) {
        Location loc = player.getLocation();
        World world = player.getWorld();
        int highestY = world.getHighestBlockYAt(loc);
        return loc.getBlockY() >= highestY;
    }

    private void spawnFallingParticles(Player player, Material blockMaterial) {
        Location base = player.getLocation().add(0, 4, 0);
        World world = player.getWorld();
        try {
            world.spawnParticle(
                    Particle.FALLING_DUST,
                    base,
                    6,
                    1.2, 0.5, 1.2,
                    0.0,
                    blockMaterial.createBlockData()
            );
        } catch (IllegalArgumentException ex) {
            // если материал не поддерживает FALLING_DUST - тихо пропускаем
        }
    }
}
