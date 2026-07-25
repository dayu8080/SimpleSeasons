package com.customseasons;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockGrowEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.world.StructureGrowEvent;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Реагирует на обычные ванильные события роста растений
 * (BlockGrowEvent / BlockSpreadEvent / StructureGrowEvent) и с
 * определённым шансом их отменяет, если сейчас "не сезон" для
 * данного растения.
 *
 * Это НЕ замедляет и НЕ ускоряет игровые тики: событие роста уже
 * было вызвано ванильным случайным тиком блока (random block tick),
 * плагин лишь решает, пропустить его или отменить. Частота попыток
 * роста остаётся полностью ванильной.
 */
public class GrowthListener implements Listener {

    private final SimpleSeasonsPlugin plugin;
    private final SeasonManager seasonManager;
    private final Random random = new Random();

    private final Map<Material, Set<Season>> cropSeasons = new HashMap<>();
    private double offSeasonChance = 0.15;
    private double treesOffSeasonChance = 0.25;

    public GrowthListener(SimpleSeasonsPlugin plugin, SeasonManager seasonManager) {
        this.plugin = plugin;
        this.seasonManager = seasonManager;
        loadConfigValues();
    }

    public void loadConfigValues() {
        cropSeasons.clear();
        ConfigurationSection cropsSection = plugin.getConfig().getConfigurationSection("growth.crops");
        if (cropsSection != null) {
            for (String key : cropsSection.getKeys(false)) {
                Material material;
                try {
                    material = Material.valueOf(key.trim().toUpperCase());
                } catch (IllegalArgumentException ex) {
                    plugin.getLogger().warning("Неизвестный материал в config.yml growth.crops: " + key);
                    continue;
                }
                Set<Season> seasons = EnumSet.noneOf(Season.class);
                for (String s : cropsSection.getStringList(key)) {
                    try {
                        seasons.add(Season.valueOf(s.trim().toUpperCase()));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
                cropSeasons.put(material, seasons);
            }
        }

        offSeasonChance = clamp(plugin.getConfig().getDouble("growth.off-season-chance", 0.15));
        treesOffSeasonChance = clamp(plugin.getConfig().getDouble("growth.trees-off-season-chance", 0.25));
    }

    private double clamp(double v) {
        if (v < 0.0) return 0.0;
        if (v > 1.0) return 1.0;
        return v;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockGrow(BlockGrowEvent event) {
        Block block = event.getBlock();
        World world = block.getWorld();
        if (!seasonManager.isWorldManaged(world)) return;

        Material type = block.getType();
        if (!cropSeasons.containsKey(type)) return;

        if (!isInSeason(world, type) && random.nextDouble() > offSeasonChance) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockSpread(BlockSpreadEvent event) {
        // Покрывает рост сахарного тростника, кактуса, бамбука, водорослей и т.п.,
        // которые в некоторых версиях распространяются через BlockSpreadEvent,
        // а не BlockGrowEvent.
        Block block = event.getBlock();
        World world = block.getWorld();
        if (!seasonManager.isWorldManaged(world)) return;

        Material type = event.getSource().getType();
        if (!cropSeasons.containsKey(type)) return;

        if (!isInSeason(world, type) && random.nextDouble() > offSeasonChance) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStructureGrow(StructureGrowEvent event) {
        World world = event.getWorld();
        if (!seasonManager.isWorldManaged(world)) return;

        // Деревья/грибы из саженцев: считаем "не сезоном" только зиму,
        // чтобы не плодить отдельную секцию конфига под каждый вид дерева.
        Season season = seasonManager.getSeason(world);
        if (season == Season.WINTER && random.nextDouble() > treesOffSeasonChance) {
            event.setCancelled(true);
        }
    }

    private boolean isInSeason(World world, Material type) {
        Set<Season> seasons = cropSeasons.get(type);
        if (seasons == null || seasons.isEmpty()) return true;
        Season current = seasonManager.getSeason(world);
        return seasons.contains(current);
    }
}
