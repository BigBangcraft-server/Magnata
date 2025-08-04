package com.pedrodalben.magnata.scheduler;

import com.pedrodalben.magnata.MagnataPlugin;
import com.pedrodalben.magnata.services.EconomyNetworkService;
import com.pedrodalben.magnata.services.NetworkService;
import com.pedrodalben.magnata.services.VaultService;
import com.pedrodalben.magnata.utils.MoneyFormatter;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.Map;

public class MagnataScheduler {

    private final MagnataPlugin plugin;
    private BukkitTask task;
    private BukkitTask networkTask;
    private final boolean networkEnabled;
    private final boolean isGlobalChecker;

    public MagnataScheduler(MagnataPlugin plugin) {
        this.plugin = plugin;
        this.networkEnabled = plugin.getConfig().getBoolean("network.enabled", false) && plugin.isNetworkEnabled();
        this.isGlobalChecker = !networkEnabled || plugin.getConfig().getBoolean("network.global-check-only", true);
    }

    public void start() {
        int intervalMinutes = plugin.getConfig().getInt("update_interval_minutes", 5);
        long intervalTicks = intervalMinutes * 60 * 20L; // Converter minutos para ticks

        // Iniciar verificação principal apenas se for o servidor responsável ou não estiver em rede
        if (isGlobalChecker) {
            task = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::checkMagnataUpdate,
                    20L, intervalTicks); // Primeiro check após 1 segundo, depois a cada intervalo
        }

        // Se modo rede estiver habilitado, iniciar tarefas de rede
        if (networkEnabled && plugin.getNetworkService() != null) {
            startNetworkTasks();
        }

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("minutes", String.valueOf(intervalMinutes));
        String mode = networkEnabled ? (isGlobalChecker ? " (Global Checker)" : " (Network Mode)") : "";
        plugin.getLogger().info(plugin.getLocaleService().getSchedulerMessage("started", placeholders) + mode);
    }

    public void stop() {
        if (task != null && !task.isCancelled()) {
            task.cancel();
        }

        if (networkTask != null && !networkTask.isCancelled()) {
            networkTask.cancel();
        }

        plugin.getLogger().info(plugin.getLocaleService().getSchedulerMessage("stopped"));
    }

    /**
     * Força uma verificação imediata (usado para sincronização de rede)
     */
    public void forceCheck() {
        if (isGlobalChecker) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, this::checkMagnataUpdate);
        }
    }

    /**
     * Inicia tarefas específicas para modo rede
     */
    private void startNetworkTasks() {
        int syncInterval = plugin.getConfig().getInt("network.sync-interval-seconds", 30);
        long syncTicks = syncInterval * 20L;

        // Task para processar mensagens de rede e sincronização
        networkTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            try {
                NetworkService networkService = plugin.getNetworkService();
                if (networkService != null) {
                    // Processar mensagens de rede
                    networkService.processNetworkMessages();

                    // Sincronizar estado global se necessário
                    syncGlobalState();

                    // Limpeza periódica (a cada 5 minutos)
                    if (System.currentTimeMillis() % (5 * 60 * 1000) < (syncInterval * 1000)) {
                        networkService.cleanup();
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().severe("Erro durante sincronização de rede: " + e.getMessage());
            }
        }, 20L, syncTicks);

        plugin.getLogger().info("Tarefas de rede iniciadas (sincronização a cada " + syncInterval + "s)");
    }

    /**
     * Sincroniza o estado local com o estado global da rede
     */
    private void syncGlobalState() {
        NetworkService networkService = plugin.getNetworkService();
        if (networkService == null) return;

        NetworkService.GlobalMagnataState globalState = networkService.getGlobalMagnataState();
        if (globalState == null) return;

        String currentLocal = plugin.getCurrentMagnata();
        String currentGlobal = globalState.getPlayerName();

        // Se o estado local está diferente do global, atualizar
        if (!java.util.Objects.equals(currentLocal, currentGlobal)) {
            plugin.setCurrentMagnata(currentGlobal);

            if (currentGlobal != null) {
                plugin.getLogger().info("Estado sincronizado com rede: Magnata atual é " + currentGlobal +
                    " (atualizado por " + globalState.getUpdatedByServer() + ")");
            }
        }
    }

    private void checkMagnataUpdate() {
        try {
            String richestPlayer;
            double richestBalance;

            if (networkEnabled) {
                // Modo rede: priorizar Redis, fallback para MySQL
                if (plugin.getRedisNetworkService() != null && plugin.getRedisNetworkService().isAvailable()) {
                    richestPlayer = checkNetworkRichestPlayer();
                } else if (plugin.getEconomyNetworkService() != null) {
                    richestPlayer = checkGlobalRichestPlayer();
                } else {
                    richestPlayer = findLocalRichestPlayer();
                }
                richestBalance = richestPlayer != null ? getPlayerBalance(richestPlayer) : 0.0;
            } else {
                // Modo local: usar verificação local
                richestPlayer = findLocalRichestPlayer();
                richestBalance = richestPlayer != null ? getPlayerBalance(richestPlayer) : 0.0;
            }

            String currentMagnata = plugin.getCurrentMagnata();

            if (richestPlayer == null) {
                plugin.getLogger().warning(plugin.getLocaleService().getSchedulerMessage("no_players"));
                return;
            }

            // Se não há mudança, não fazer nada (verificação mais robusta)
            if (richestPlayer.equals(currentMagnata)) {
                // Log apenas em debug para evitar spam
                if (plugin.getConfig().getBoolean("debug.log-no-changes", false)) {
                    plugin.getLogger().info("Verificação concluída: Magnata continua sendo " + richestPlayer);
                }
                return;
            }

            // Log da mudança detectada
            plugin.getLogger().info("Mudança de Magnata detectada: " +
                (currentMagnata != null ? currentMagnata : "Nenhum") + " -> " + richestPlayer);

            // Executar mudança no thread principal
            Bukkit.getScheduler().runTask(plugin, () -> {
                processMagnataChange(currentMagnata, richestPlayer);
            });

        } catch (Exception e) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("error", e.getMessage());
            plugin.getLogger().severe(plugin.getLocaleService().getSchedulerMessage("error", placeholders));
            e.printStackTrace();
        }
    }

    /**
     * Verifica o jogador mais rico globalmente na rede
     */
    private String checkGlobalRichestPlayer() {
        EconomyNetworkService economyService = plugin.getEconomyNetworkService();
        if (economyService == null) {
            return plugin.getVaultService().getRichestPlayer();
        }

        try {
            // Primeiro, sincronizar saldos locais com a rede
            economyService.syncLocalBalancesToNetwork();

            // Depois, buscar o mais rico globalmente
            EconomyNetworkService.GlobalRichestPlayer globalRichest = economyService.findGlobalRichestPlayer();

            if (globalRichest != null) {
                String formattedBalance = MoneyFormatter.format(globalRichest.getBalance(), plugin.getLocaleService().getCurrentLocale());
                plugin.getLogger().info("Jogador mais rico global: " + globalRichest.getName() +
                    " ($" + formattedBalance + ") do servidor " + globalRichest.getServerName());
                return globalRichest.getName();
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Erro na verificação global, usando verificação local: " + e.getMessage());
            return plugin.getVaultService().getRichestPlayer();
        }

        return null;
    }

    /**
     * Verifica o jogador mais rico na rede usando Redis
     */
    private String checkNetworkRichestPlayer() {
        // Primeiro, atualizar dados locais no Redis
        String localRichest = findLocalRichestPlayer();
        if (localRichest != null) {
            double balance = getPlayerBalance(localRichest);
            if (plugin.getRedisNetworkService() != null) {
                plugin.getRedisNetworkService().publishServerRichest(localRichest, balance);
            }
        }

        // Depois, buscar o mais rico globalmente
        if (plugin.getRedisNetworkService() != null) {
            var networkRichest = plugin.getRedisNetworkService().findNetworkRichest();
            if (networkRichest != null) {
                String formattedBalance = MoneyFormatter.format(networkRichest.getBalance(), plugin.getLocaleService().getCurrentLocale());
                plugin.getLogger().info("Jogador mais rico da rede: " + networkRichest.getPlayerName() +
                    " ($" + formattedBalance + ") do servidor " + networkRichest.getServerName());
                return networkRichest.getPlayerName();
            }
        }

        // Fallback para verificação local se Redis falhar
        return localRichest;
    }

    /**
     * Encontra o jogador mais rico localmente
     */
    private String findLocalRichestPlayer() {
        // Priorizar CoinsEngine se disponível
        if (plugin.isCoinsEngineEnabled()) {
            var richest = plugin.getCoinsEngineService().findLocalRichestPlayer();
            return richest != null ? richest.getName() : null;
        }

        // Fallback para Vault
        return plugin.getVaultService().getRichestPlayer();
    }

    /**
     * Obtém o saldo de um jogador
     */
    private double getPlayerBalance(String playerName) {
        // Priorizar CoinsEngine se disponível
        if (plugin.isCoinsEngineEnabled()) {
            return plugin.getCoinsEngineService().getPlayerBalance(playerName);
        }

        // Fallback para Vault
        return plugin.getVaultService().getPlayerBalance(playerName);
    }

    private void processMagnataChange(String oldMagnata, String newMagnata) {
        double newBalance = getPlayerBalance(newMagnata);
        OfflinePlayer player = Bukkit.getOfflinePlayer(newMagnata);

        // Em modo rede, tentar adquirir lock antes de fazer mudanças
        if (networkEnabled && plugin.getNetworkService() != null) {
            if (!plugin.getNetworkService().acquireLock("magnata_change", 30)) {
                plugin.getLogger().warning("Não foi possível adquirir lock para mudança de Magnata. Tentativa ignorada.");
                return;
            }
        }

        try {
            Map<String, String> changeLog = new HashMap<>();
            changeLog.put("old_player", oldMagnata != null ? oldMagnata : "Nenhum");
            changeLog.put("new_player", newMagnata);
            plugin.getLogger().info(plugin.getLocaleService().getMagnataMessage("change_detected", changeLog));

            // Incrementar contador para bStats
            plugin.incrementMagnataChanges();

            // Remover grupo do antigo Magnata
            if (oldMagnata != null && !oldMagnata.isEmpty() && plugin.isLuckPermsEnabled()) {
                plugin.getLuckPermsService().removePlayerFromMagnataGroup(oldMagnata);
                plugin.getLuckPermsService().executeLossRewards(oldMagnata);
                sendRemovalMessages(oldMagnata);
                sendRemovalTitle(oldMagnata);
            }

            // Adicionar grupo ao novo Magnata
            if (plugin.isLuckPermsEnabled()) {
                plugin.getLuckPermsService().addPlayerToMagnataGroup(newMagnata);
                plugin.getLuckPermsService().executeGainRewards(newMagnata);
            }

            // Atualizar estado local
            plugin.setCurrentMagnata(newMagnata);

            // Atualizar estado global se em modo rede
            if (networkEnabled && plugin.getNetworkService() != null) {
                plugin.getNetworkService().updateGlobalMagnataState(newMagnata, player.getUniqueId(), newBalance);
            }

            // Registrar no histórico
            plugin.getStorageService().recordMagnataChange(newMagnata, player.getUniqueId(), newBalance);

            // Enviar mensagens e títulos
            sendChangeMessages(newMagnata, newBalance);
            sendChangeTitle(newMagnata, newBalance);

        } finally {
            // Liberar lock se em modo rede
            if (networkEnabled && plugin.getNetworkService() != null) {
                plugin.getNetworkService().releaseLock("magnata_change");
            }
        }
    }

    private void sendChangeMessages(String playerName, double balance) {
        if (!plugin.getConfig().getBoolean("broadcast.enabled", true)) {
            return;
        }

        String formattedBalance = MoneyFormatter.format(balance, plugin.getLocaleService().getCurrentLocale());

        // Usar mensagem do locale se configurado, senão usar config
        if (plugin.getConfig().getStringList("broadcast.messages.on_change").isEmpty()) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("player", playerName);
            placeholders.put("balance", formattedBalance);
            String message = plugin.getLocaleService().getMagnataMessage("new_magnata", placeholders);
            Bukkit.broadcastMessage(message);
        } else {
            for (String message : plugin.getConfig().getStringList("broadcast.messages.on_change")) {
                String formattedMessage = message
                        .replace("%magnata_player%", playerName)
                        .replace("%magnata_balance%", formattedBalance)
                        .replace("&", "§");

                Bukkit.broadcastMessage(formattedMessage);
            }
        }
    }

    private void sendRemovalMessages(String playerName) {
        if (!plugin.getConfig().getBoolean("broadcast.enabled", true)) {
            return;
        }

        // Usar mensagem do locale se configurado, senão usar config
        if (plugin.getConfig().getStringList("broadcast.messages.on_remove").isEmpty()) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("player", playerName);
            String message = plugin.getLocaleService().getMagnataMessage("lost_title", placeholders);
            Bukkit.broadcastMessage(message);
        } else {
            for (String message : plugin.getConfig().getStringList("broadcast.messages.on_remove")) {
                String formattedMessage = message
                        .replace("%old_magnata%", playerName)
                        .replace("&", "§");

                Bukkit.broadcastMessage(formattedMessage);
            }
        }
    }

    private void sendChangeTitle(String playerName, double balance) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(playerName);
        if (!player.isOnline()) return;

        String formattedBalance = MoneyFormatter.format(balance, plugin.getLocaleService().getCurrentLocale());

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", playerName);
        placeholders.put("balance", formattedBalance);

        // Usar títulos do locale se não configurado no config, senão usar config
        String title = plugin.getConfig().getString("broadcast.titles.on_change.title", "");
        String subtitle = plugin.getConfig().getString("broadcast.titles.on_change.subtitle", "");

        if (title.isEmpty()) {
            title = plugin.getLocaleService().getTitleMessage("gained.title", placeholders);
        } else {
            title = title.replace("%magnata_player%", playerName)
                    .replace("%magnata_balance%", formattedBalance);
        }

        if (subtitle.isEmpty()) {
            subtitle = plugin.getLocaleService().getTitleMessage("gained.subtitle", placeholders);
        } else {
            subtitle = subtitle.replace("%magnata_player%", playerName)
                    .replace("%magnata_balance%", formattedBalance);
        }

        player.getPlayer().sendTitle(title, subtitle, 10, 70, 20);
    }

    private void sendRemovalTitle(String playerName) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(playerName);
        if (!player.isOnline()) return;

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("player", playerName);

        // Usar títulos do locale se não configurado no config, senão usar config
        String title = plugin.getConfig().getString("broadcast.titles.on_remove.title", "");
        String subtitle = plugin.getConfig().getString("broadcast.titles.on_remove.subtitle", "");

        if (title.isEmpty()) {
            title = plugin.getLocaleService().getTitleMessage("lost.title", placeholders);
        }

        if (subtitle.isEmpty()) {
            subtitle = plugin.getLocaleService().getTitleMessage("lost.subtitle", placeholders);
        }

        player.getPlayer().sendTitle(title, subtitle, 10, 70, 20);
    }
}
