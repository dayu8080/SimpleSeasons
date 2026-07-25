package com.customseasons;

import org.bukkit.plugin.java.JavaPlugin;

public class SimpleSeasonsPlugin extends JavaPlugin {

    private SeasonManager seasonManager;
    private GrowthListener growthListener;
    private VisualTask visualTask;
    private GroundEffectsTask groundEffectsTask;
    private LeafSeasonTask leafSeasonTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();

        seasonManager = new SeasonManager(this);
        seasonManager.loadConfigValues();
        seasonManager.loadData();
        seasonManager.startDayCounter();

        growthListener = new GrowthListener(this, seasonManager);
        getServer().getPluginManager().registerEvents(growthListener, this);

        visualTask = new VisualTask(this, seasonManager);
        visualTask.start();

        groundEffectsTask = new GroundEffectsTask(this, seasonManager);
        seasonManager.addListener(groundEffectsTask);
        groundEffectsTask.start();

        leafSeasonTask = new LeafSeasonTask(this, seasonManager);
        seasonManager.addListener(leafSeasonTask);
        leafSeasonTask.start();

        SeasonCommand commandHandler = new SeasonCommand(this, seasonManager);
        getCommand("season").setExecutor(commandHandler);
        getCommand("season").setTabCompleter(commandHandler);

        getLogger().info("SimpleSeasons включён. Тики сервера не затрагиваются, влияние только на визуал и рост растений.");
    }

    @Override
    public void onDisable() {
        if (seasonManager != null) {
            seasonManager.stopDayCounter();
            seasonManager.saveData();
        }
        if (visualTask != null) {
            visualTask.stop();
        }
        if (groundEffectsTask != null) {
            groundEffectsTask.stop();
        }
        if (leafSeasonTask != null) {
            leafSeasonTask.stop();
        }
        getLogger().info("SimpleSeasons выключен, данные сезонов сохранены.");
    }

    /**
     * Полная перезагрузка настроек без перезапуска сервера (/season reload).
     */
    public void reloadAll() {
        seasonManager.loadConfigValues();
        seasonManager.startDayCounter();
        growthListener.loadConfigValues();
        visualTask.loadConfigValues();
        visualTask.start();
        groundEffectsTask.loadConfigValues();
        groundEffectsTask.start();
        leafSeasonTask.loadConfigValues();
        leafSeasonTask.start();
    }

    public SeasonManager getSeasonManager() {
        return seasonManager;
    }
}
