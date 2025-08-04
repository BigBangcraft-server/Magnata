package com.pedrodalben.magnata;

import com.pedrodalben.magnata.commands.MagnataCommand;
import com.pedrodalben.magnata.listeners.PlayerListener;
import com.pedrodalben.magnata.placeholders.MagnataPlaceholderExpansion;
import com.pedrodalben.magnata.scheduler.MagnataScheduler;
import com.pedrodalben.magnata.services.CoinsEngineService;
import com.pedrodalben.magnata.services.EconomyNetworkService;
import com.pedrodalben.magnata.services.LocaleService;
import com.pedrodalben.magnata.services.LuckPermsService;
import com.pedrodalben.magnata.services.NetworkService;
import com.pedrodalben.magnata.services.RedisNetworkService;
import com.pedrodalben.magnata.services.StorageService;
import com.pedrodalben.magnata.services.VaultService;
import net.milkbowl.vault.economy.Economy;
import org.bstats.bukkit.Metrics;
import org.bstats.charts.SimplePie;
import org.bstats.charts.SingleLineChart;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

public class MagnataPlugin extends JavaPlugin {

    private static MagnataPlugin instance;
    private Economy economy;
    private LocaleService localeService;
    private LuckPermsService luckPermsService;
    private StorageService storageService;
    private VaultService vaultService;
    private CoinsEngineService coinsEngineService;
    private NetworkService networkService;
    private RedisNetworkService redisNetworkService;
    private EconomyNetworkService economyNetworkService;
    private MagnataScheduler scheduler;
    private Metrics metrics;
    private String currentMagnata;
    private int magnataChanges = 0;

    // Flags de dependências
    private boolean vaultEnabled = false;
    private boolean luckPermsEnabled = false;
    private boolean placeholderAPIEnabled = false;

    @Override
    public void onEnable() {
        instance = this;

        // Salvar config padrão
        saveDefaultConfig();

        // Inicializar serviço de localização
        this.localeService = new LocaleService(this);

        // Verificar dependências com detecção melhorada
        setupDependencies();

        // Verificar se dependências críticas estão disponíveis
        if (!vaultEnabled) {
            getLogger().severe(localeService.getDependencyMessage("vault_not_found"));
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // Inicializar serviços
        this.storageService = new StorageService(this);
        this.vaultService = new VaultService(this, economy);

        // Inicializar CoinsEngine se habilitado
        if (getConfig().getBoolean("coinsengine.enabled", true) &&
            getServer().getPluginManager().getPlugin("CoinsEngine") != null) {
            this.coinsEngineService = new CoinsEngineService(this);
            getLogger().info("Integração CoinsEngine habilitada!");
        }

        if (luckPermsEnabled) {
            this.luckPermsService = new LuckPermsService(this);
        }

        // Inicializar NetworkService se modo rede estiver habilitado
        if (getConfig().getBoolean("network.enabled", false)) {
            // SEMPRE usar MySQL para histórico e dados persistentes
            if (getConfig().getString("storage.type", "flatfile").equalsIgnoreCase("mysql")) {
                this.networkService = new NetworkService(this, storageService.getDataSource());
                this.economyNetworkService = new EconomyNetworkService(this, networkService, economy);
                getLogger().info("MySQL habilitado para histórico e dados persistentes");
            } else {
                getLogger().severe("Modo rede requer storage MySQL para histórico! Configure storage.type: mysql");
            }

            // SEMPRE tentar usar Redis para comunicação em tempo real
            this.redisNetworkService = new RedisNetworkService(this);
            if (redisNetworkService.isAvailable()) {
                getLogger().info("Redis habilitado para comunicação em tempo real - Servidor: " + redisNetworkService.getServerName());
            } else {
                getLogger().warning("Redis não disponível - usando apenas MySQL para comunicação (mais lento)");
            }

            // Verificar se pelo menos um método de rede está disponível
            if (networkService == null && (redisNetworkService == null || !redisNetworkService.isAvailable())) {
                getLogger().severe("Nenhum método de rede disponível! Desabilitando modo rede.");
            }
        }

        // Registrar comandos
        MagnataCommand commandExecutor = new MagnataCommand(this);
        getCommand("magnata").setExecutor(commandExecutor);
        getCommand("magnata").setTabCompleter(commandExecutor);

        // Registrar listeners
        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);

        // Inicializar scheduler apenas se Vault estiver disponível
        if (vaultEnabled) {
            this.scheduler = new MagnataScheduler(this);
            scheduler.start();
        }

        // Inicializar bStats
        setupMetrics();

        getLogger().info(localeService.getPluginMessage("enabled"));
    }

    @Override
    public void onDisable() {
        if (scheduler != null) {
            scheduler.stop();
        }

        if (storageService != null) {
            storageService.close();
        }

        if (redisNetworkService != null) {
            redisNetworkService.close();
        }

        getLogger().info(localeService != null ? localeService.getPluginMessage("disabled") : "Magnata Plugin desabilitado!");
    }

    private void setupDependencies() {
        // Verificar Vault
        vaultEnabled = setupEconomy();
        if (!vaultEnabled) {
            getLogger().warning(localeService.getDependencyMessage("vault_not_found"));
        }

        // Verificar LuckPerms
        luckPermsEnabled = setupLuckPerms();
        if (!luckPermsEnabled) {
            getLogger().warning(localeService.getDependencyMessage("luckperms_not_found"));
        }

        // Verificar PlaceholderAPI
        placeholderAPIEnabled = setupPlaceholderAPI();
        if (!placeholderAPIEnabled) {
            getLogger().warning(localeService.getDependencyMessage("placeholderapi_not_found"));
        }
    }

    private boolean setupEconomy() {
        if (getServer().getPluginManager().getPlugin("Vault") == null) {
            return false;
        }

        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        if (rsp == null) {
            return false;
        }

        economy = rsp.getProvider();
        return economy != null;
    }

    private boolean setupLuckPerms() {
        return getServer().getPluginManager().getPlugin("LuckPerms") != null;
    }

    private boolean setupPlaceholderAPI() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            new MagnataPlaceholderExpansion(this).register();
            return true;
        }
        return false;
    }

    private void setupMetrics() {
        metrics = new Metrics(this, 23456); // ID do plugin no bStats (você precisa registrar)

        // Gráfico de tipo de storage usado
        metrics.addCustomChart(new SimplePie("storage_type", () -> {
            return getConfig().getString("storage.type", "flatfile");
        }));

        // Gráfico de locale usado
        metrics.addCustomChart(new SimplePie("locale", () -> {
            return localeService.getCurrentLocale();
        }));

        // Gráfico de mudanças de Magnata por dia
        metrics.addCustomChart(new SingleLineChart("magnata_changes", () -> {
            int changes = magnataChanges;
            magnataChanges = 0; // Reset para próxima coleta
            return changes;
        }));

        // Gráfico de dependências habilitadas
        metrics.addCustomChart(new SimplePie("dependencies", () -> {
            StringBuilder deps = new StringBuilder();
            if (vaultEnabled) deps.append("Vault,");
            if (luckPermsEnabled) deps.append("LuckPerms,");
            if (placeholderAPIEnabled) deps.append("PlaceholderAPI,");

            String result = deps.toString();
            return result.isEmpty() ? "None" : result.substring(0, result.length() - 1);
        }));

        getLogger().info("bStats metrics initialized!");
    }

    public void reloadConfiguration() {
        reloadConfig();
        localeService.reloadLocale();
        if (scheduler != null) {
            scheduler.stop();
            scheduler.start();
        }
        getLogger().info(localeService.getPluginMessage("reloaded"));
    }

    public void incrementMagnataChanges() {
        magnataChanges++;
    }

    // Getters
    public static MagnataPlugin getInstance() {
        return instance;
    }

    public Economy getEconomy() {
        return economy;
    }

    public LuckPermsService getLuckPermsService() {
        return luckPermsService;
    }

    public StorageService getStorageService() {
        return storageService;
    }

    public VaultService getVaultService() {
        return vaultService;
    }

    public String getCurrentMagnata() {
        return currentMagnata;
    }

    public void setCurrentMagnata(String currentMagnata) {
        this.currentMagnata = currentMagnata;
    }

    public LocaleService getLocaleService() {
        return localeService;
    }

    public boolean isVaultEnabled() {
        return vaultEnabled;
    }

    public boolean isLuckPermsEnabled() {
        return luckPermsEnabled;
    }

    public boolean isPlaceholderAPIEnabled() {
        return placeholderAPIEnabled;
    }

    public NetworkService getNetworkService() {
        return networkService;
    }

    public MagnataScheduler getScheduler() {
        return scheduler;
    }

    public EconomyNetworkService getEconomyNetworkService() {
        return economyNetworkService;
    }

    public CoinsEngineService getCoinsEngineService() {
        return coinsEngineService;
    }

    public RedisNetworkService getRedisNetworkService() {
        return redisNetworkService;
    }

    public boolean isCoinsEngineEnabled() {
        return coinsEngineService != null && coinsEngineService.isAvailable();
    }

    public boolean isNetworkEnabled() {
        return (redisNetworkService != null && redisNetworkService.isAvailable()) ||
               (networkService != null);
    }
}
