package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.lang.reflect.Method;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Serviço para integração com CoinsEngine API via reflexão
 */
public class CoinsEngineService {

    private final MagnataPlugin plugin;
    private final String primaryCurrency;
    private Object currency;
    private Class<?> coinsEngineAPI;
    private boolean available = false;

    public CoinsEngineService(MagnataPlugin plugin) {
        this.plugin = plugin;
        this.primaryCurrency = plugin.getConfig().getString("coinsengine.primary-currency", "coins");

        // Inicializar após o CoinsEngine estar carregado
        Bukkit.getScheduler().runTaskLater(plugin, this::initializeCurrency, 20L);
    }

    private void initializeCurrency() {
        try {
            // Verificar se o CoinsEngine está presente
            if (Bukkit.getPluginManager().getPlugin("CoinsEngine") == null) {
                plugin.getLogger().info("CoinsEngine não encontrado, usando apenas Vault");
                return;
            }

            // Carregar classes via reflexão
            coinsEngineAPI = Class.forName("su.nightexpress.coinsengine.api.CoinsEngineAPI");

            // Obter moeda via reflexão
            Method getCurrencyMethod = coinsEngineAPI.getMethod("getCurrency", String.class);
            this.currency = getCurrencyMethod.invoke(null, primaryCurrency);

            if (currency == null) {
                plugin.getLogger().warning("Moeda '" + primaryCurrency + "' não encontrada no CoinsEngine!");

                // Tentar obter primeira moeda disponível
                Method getCurrenciesMethod = coinsEngineAPI.getMethod("getCurrencies");
                Set<?> currencies = (Set<?>) getCurrenciesMethod.invoke(null);

                if (!currencies.isEmpty()) {
                    this.currency = currencies.iterator().next();
                    Method getIdMethod = currency.getClass().getMethod("getId");
                    String currencyId = (String) getIdMethod.invoke(currency);
                    plugin.getLogger().info("Usando moeda padrão: " + currencyId);
                }
            } else {
                Method getIdMethod = currency.getClass().getMethod("getId");
                String currencyId = (String) getIdMethod.invoke(currency);
                plugin.getLogger().info("Integração CoinsEngine inicializada com moeda: " + currencyId);
            }

            available = (currency != null);

        } catch (Exception e) {
            plugin.getLogger().info("CoinsEngine não disponível, usando apenas Vault: " + e.getMessage());
            available = false;
        }
    }

    /**
     * Verifica se o CoinsEngine está disponível e configurado
     */
    public boolean isAvailable() {
        return available && currency != null;
    }

    /**
     * Obtém o saldo de um jogador na moeda principal usando PlaceholderAPI
     */
    public double getPlayerBalance(OfflinePlayer player) {
        if (!isAvailable()) return 0.0;

        try {
            // Usar PlaceholderAPI do CoinsEngine - muito mais eficiente e confiável!
            String placeholder = "%coinsengine_balance_raw_" + primaryCurrency + "%";

            // Verificar se PlaceholderAPI está disponível
            if (plugin.getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
                try {
                    String balanceStr = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(player, placeholder);

                    if (balanceStr != null && !balanceStr.equals(placeholder) && !balanceStr.isEmpty()) {
                        // Limpar formatação se houver
                        balanceStr = balanceStr.replaceAll("[^0-9.,]", "");
                        if (!balanceStr.isEmpty()) {
                            return Double.parseDouble(balanceStr.replace(",", "."));
                        }
                    }
                } catch (Exception e) {
                    plugin.getLogger().warning("Erro ao usar PlaceholderAPI para " + player.getName() + ": " + e.getMessage());
                }
            }

            // Fallback: tentar método direto se PlaceholderAPI falhar
            return getBalanceDirectly(player);

        } catch (Exception e) {
            plugin.getLogger().warning("Erro ao obter saldo de " + player.getName() + ": " + e.getMessage());
            return 0.0;
        }
    }

    /**
     * Método fallback para obter saldo diretamente (caso PlaceholderAPI falhe)
     */
    private double getBalanceDirectly(OfflinePlayer player) {
        try {
            // Tentar diferentes assinaturas de método
            Method[] methods = coinsEngineAPI.getMethods();

            for (Method method : methods) {
                if (method.getName().equals("getBalance") && method.getParameterCount() == 2) {
                    Class<?>[] params = method.getParameterTypes();

                    // Tentar OfflinePlayer como primeiro parâmetro
                    if (params[0] == OfflinePlayer.class) {
                        try {
                            Object result = method.invoke(null, player, currency);
                            return ((Number) result).doubleValue();
                        } catch (Exception e) {
                            // Continuar tentando outros métodos
                        }
                    }
                }
            }

            return 0.0;

        } catch (Exception e) {
            return 0.0;
        }
    }

    /**
     * Obtém o saldo de um jogador por nome
     */
    public double getPlayerBalance(String playerName) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(playerName);
        return getPlayerBalance(player);
    }

    /**
     * Encontra o jogador mais rico localmente usando placeholders (muito mais eficiente!)
     */
    public RichestPlayer findLocalRichestPlayer() {
        if (!isAvailable()) return null;

        try {
            // Usar PlaceholderAPI do CoinsEngine para obter o top 1 - muito mais eficiente!
            if (plugin.getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {

                // Obter nome do jogador mais rico
                String playerPlaceholder = "%coinsengine_top_player_1_" + primaryCurrency + "%";
                String playerName = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(null, playerPlaceholder);

                // Obter saldo formatado do jogador #1 da leaderboard (usa o formato configurado)
                String balancePlaceholder = "%coinsengine_top_balance_1_" + primaryCurrency + "%";
                String balanceStr = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(null, balancePlaceholder);

                plugin.getLogger().info("CoinsEngine leaderboard check - Player: '" + playerName + "', Balance: '" + balanceStr + "'");

                if (playerName != null && !playerName.equals(playerPlaceholder) && !playerName.isEmpty() &&
                    balanceStr != null && !balanceStr.equals(balancePlaceholder) && !balanceStr.isEmpty()) {

                    try {
                        // Limpar formatação do saldo (remover símbolos, cores, etc)
                        String cleanBalance = balanceStr.replaceAll("§[0-9a-fk-or]", "") // Remover códigos de cor
                                                       .replaceAll("[^0-9.,]", "")        // Manter apenas números e separadores
                                                       .replace(",", ".");               // Padronizar separador decimal

                        if (!cleanBalance.isEmpty()) {
                            double balance = Double.parseDouble(cleanBalance);
                            OfflinePlayer player = Bukkit.getOfflinePlayer(playerName);

                            plugin.getLogger().info("CoinsEngine leaderboard top #1: " + playerName + " ($" + balance + ")");

                            return new RichestPlayer(
                                playerName,
                                player.getUniqueId(),
                                balance
                            );
                        }

                    } catch (NumberFormatException e) {
                        plugin.getLogger().warning("Erro ao converter saldo da leaderboard: '" + balanceStr + "' -> '" +
                            balanceStr.replaceAll("§[0-9a-fk-or]", "").replaceAll("[^0-9.,]", "") + "'");
                    }
                } else {
                    plugin.getLogger().warning("Leaderboard CoinsEngine vazia ou inválida - Player: '" + playerName + "', Balance: '" + balanceStr + "'");
                }
            }

            // Fallback: tentar método direto se PlaceholderAPI falhar
            plugin.getLogger().info("PlaceholderAPI falhou, tentando método direto...");
            return findRichestDirectly();

        } catch (Exception e) {
            plugin.getLogger().warning("Erro ao buscar jogador mais rico: " + e.getMessage());
            return findRichestDirectly();
        }
    }

    /**
     * Método fallback para encontrar o mais rico diretamente
     */
    private RichestPlayer findRichestDirectly() {
        try {
            // Tentar diferentes assinaturas do método getTopBalances
            Method[] methods = coinsEngineAPI.getMethods();

            for (Method method : methods) {
                if (method.getName().equals("getTopBalances") && method.getParameterCount() == 2) {
                    try {
                        Map<UUID, Double> topBalances = (Map<UUID, Double>) method.invoke(null, currency, 1);

                        if (topBalances != null && !topBalances.isEmpty()) {
                            Map.Entry<UUID, Double> richest = topBalances.entrySet().iterator().next();
                            OfflinePlayer player = Bukkit.getOfflinePlayer(richest.getKey());

                            return new RichestPlayer(
                                player.getName(),
                                richest.getKey(),
                                richest.getValue()
                            );
                        }
                    } catch (Exception e) {
                        // Continuar tentando outros métodos
                    }
                }
            }

            // Último fallback: verificação manual
            return findRichestPlayerManually();

        } catch (Exception e) {
            return findRichestPlayerManually();
        }
    }



    /**
     * Obtém o top N jogadores mais ricos usando leaderboard (método correto!)
     */
    public List<RichestPlayer> getTopPlayers(int limit) {
        if (!isAvailable()) return new ArrayList<>();

        try {
            // Usar PlaceholderAPI do CoinsEngine para obter leaderboard - muito mais eficiente!
            if (plugin.getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
                List<RichestPlayer> topPlayers = new ArrayList<>();

                for (int pos = 1; pos <= limit; pos++) {
                    // Obter nome do jogador na posição
                    String playerPlaceholder = "%coinsengine_top_player_" + pos + "_" + primaryCurrency + "%";
                    String playerName = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(null, playerPlaceholder);

                    // Obter saldo do jogador na posição
                    String balancePlaceholder = "%coinsengine_top_balance_" + pos + "_" + primaryCurrency + "%";
                    String balanceStr = me.clip.placeholderapi.PlaceholderAPI.setPlaceholders(null, balancePlaceholder);

                    if (playerName != null && !playerName.equals(playerPlaceholder) && !playerName.isEmpty() &&
                        balanceStr != null && !balanceStr.equals(balancePlaceholder) && !balanceStr.isEmpty()) {

                        try {
                            // Limpar formatação do saldo
                            String cleanBalance = balanceStr.replaceAll("§[0-9a-fk-or]", "") // Remover códigos de cor
                                                           .replaceAll("[^0-9.,]", "")        // Manter apenas números e separadores
                                                           .replace(",", ".");               // Padronizar separador decimal

                            if (!cleanBalance.isEmpty()) {
                                double balance = Double.parseDouble(cleanBalance);
                                OfflinePlayer player = Bukkit.getOfflinePlayer(playerName);

                                topPlayers.add(new RichestPlayer(
                                    playerName,
                                    player.getUniqueId(),
                                    balance
                                ));
                            }
                        } catch (NumberFormatException e) {
                            plugin.getLogger().warning("Erro ao converter saldo na posição " + pos + ": " + balanceStr);
                        }
                    } else {
                        // Se não encontrou jogador nesta posição, parar (leaderboard acabou)
                        break;
                    }
                }

                plugin.getLogger().info("CoinsEngine leaderboard top " + topPlayers.size() + " obtido via PlaceholderAPI");
                return topPlayers;
            }

            // Fallback: tentar método direto se PlaceholderAPI falhar
            return getTopPlayersDirectly(limit);

        } catch (Exception e) {
            plugin.getLogger().severe("Erro ao buscar top jogadores: " + e.getMessage());
            return getTopPlayersDirectly(limit);
        }
    }

    /**
     * Método fallback para obter top players diretamente
     */
    private List<RichestPlayer> getTopPlayersDirectly(int limit) {
        try {
            Method getTopBalancesMethod = coinsEngineAPI.getMethod("getTopBalances", currency.getClass(), int.class);
            Map<UUID, Double> topBalances = (Map<UUID, Double>) getTopBalancesMethod.invoke(null, currency, limit);

            return topBalances.entrySet().stream()
                    .map(entry -> {
                        OfflinePlayer player = Bukkit.getOfflinePlayer(entry.getKey());
                        return new RichestPlayer(
                            player.getName(),
                            entry.getKey(),
                            entry.getValue()
                        );
                    })
                    .collect(Collectors.toList());

        } catch (Exception e) {
            plugin.getLogger().severe("Erro no método direto para top jogadores: " + e.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * Obtém estatísticas da economia local
     */
    public EconomyStats getLocalEconomyStats() {
        if (!isAvailable()) {
            return new EconomyStats(0, 0.0, 0.0, 0.0);
        }

        try {
            // Obter top 1000 para calcular estatísticas via reflexão
            Method getTopBalancesMethod = coinsEngineAPI.getMethod("getTopBalances", currency.getClass(), int.class);
            Map<UUID, Double> topBalances = (Map<UUID, Double>) getTopBalancesMethod.invoke(null, currency, 1000);

            if (topBalances.isEmpty()) {
                return new EconomyStats(0, 0.0, 0.0, 0.0);
            }

            double totalBalance = topBalances.values().stream().mapToDouble(Double::doubleValue).sum();
            double averageBalance = totalBalance / topBalances.size();
            double highestBalance = topBalances.values().stream().mapToDouble(Double::doubleValue).max().orElse(0.0);

            return new EconomyStats(
                topBalances.size(),
                totalBalance,
                averageBalance,
                highestBalance
            );

        } catch (Exception e) {
            plugin.getLogger().severe("Erro ao obter estatísticas: " + e.getMessage());
            return new EconomyStats(0, 0.0, 0.0, 0.0);
        }
    }

    /**
     * Obtém informações sobre a moeda sendo usada
     */
    public String getCurrencyInfo() {
        if (!isAvailable()) return "CoinsEngine não disponível";

        try {
            Method getNameMethod = currency.getClass().getMethod("getName");
            Method getIdMethod = currency.getClass().getMethod("getId");
            String name = (String) getNameMethod.invoke(currency);
            String id = (String) getIdMethod.invoke(currency);
            return String.format("Moeda: %s (%s)", name, id);
        } catch (Exception e) {
            return "Erro ao obter informações da moeda: " + e.getMessage();
        }
    }

    /**
     * Lista todas as moedas disponíveis
     */
    public List<String> getAvailableCurrencies() {
        if (!isAvailable()) {
            return Arrays.asList("CoinsEngine não disponível");
        }

        try {
            Method getCurrenciesMethod = coinsEngineAPI.getMethod("getCurrencies");
            Set<?> currencies = (Set<?>) getCurrenciesMethod.invoke(null);

            return currencies.stream()
                    .map(c -> {
                        try {
                            Method getIdMethod = c.getClass().getMethod("getId");
                            Method getNameMethod = c.getClass().getMethod("getName");
                            String id = (String) getIdMethod.invoke(c);
                            String name = (String) getNameMethod.invoke(c);
                            return id + " (" + name + ")";
                        } catch (Exception e) {
                            return "Erro: " + e.getMessage();
                        }
                    })
                    .collect(Collectors.toList());
        } catch (Exception e) {
            return Arrays.asList("Erro ao obter moedas: " + e.getMessage());
        }
    }

    public Object getCurrency() {
        return currency;
    }

    public String getPrimaryCurrency() {
        return primaryCurrency;
    }

    /**
     * Encontra o jogador mais rico manualmente (incluindo offline)
     * Usado como fallback quando a API do CoinsEngine falha
     */
    private RichestPlayer findRichestPlayerManually() {
        if (!isAvailable()) return null;

        String richestPlayer = null;
        double highestBalance = 0.0;
        UUID richestUUID = null;

        try {
            // Verificar jogadores online primeiro (mais rápido)
            for (OfflinePlayer player : Bukkit.getOnlinePlayers()) {
                if (player.getName() == null) continue;

                double balance = getPlayerBalance(player);
                if (balance > highestBalance) {
                    highestBalance = balance;
                    richestPlayer = player.getName();
                    richestUUID = player.getUniqueId();
                }
            }

            // Verificar jogadores offline (limitado para performance)
            OfflinePlayer[] offlinePlayers = Bukkit.getOfflinePlayers();

            // Limitar para evitar sobrecarga - apenas os jogadores mais recentes
            int maxOfflinePlayers = plugin.getConfig().getInt("coinsengine.max-offline-check", 1000);

            // Ordenar por último login (mais recentes primeiro)
            Arrays.sort(offlinePlayers, (a, b) -> Long.compare(b.getLastPlayed(), a.getLastPlayed()));

            for (int i = 0; i < Math.min(maxOfflinePlayers, offlinePlayers.length); i++) {
                OfflinePlayer player = offlinePlayers[i];

                if (player.getName() == null) continue;

                // Pular jogadores que já estão online (já verificados)
                if (player.isOnline()) continue;

                // Apenas verificar jogadores que jogaram nos últimos 30 dias
                long thirtyDaysAgo = System.currentTimeMillis() - (30L * 24 * 60 * 60 * 1000);
                if (player.getLastPlayed() < thirtyDaysAgo) {
                    break; // Como está ordenado, os próximos serão ainda mais antigos
                }

                double balance = getPlayerBalance(player);
                if (balance > highestBalance) {
                    highestBalance = balance;
                    richestPlayer = player.getName();
                    richestUUID = player.getUniqueId();
                }
            }

            if (richestPlayer != null) {
                plugin.getLogger().info("Verificação manual encontrou: " + richestPlayer + " com $" + highestBalance);
                return new RichestPlayer(richestPlayer, richestUUID, highestBalance);
            }

        } catch (Exception e) {
            plugin.getLogger().severe("Erro durante verificação manual: " + e.getMessage());
        }

        return null;
    }

    /**
     * Classe para representar um jogador rico
     */
    public static class RichestPlayer {
        private final String name;
        private final UUID uuid;
        private final double balance;

        public RichestPlayer(String name, UUID uuid, double balance) {
            this.name = name;
            this.uuid = uuid;
            this.balance = balance;
        }

        public String getName() { return name; }
        public UUID getUuid() { return uuid; }
        public double getBalance() { return balance; }
    }

    /**
     * Classe para estatísticas da economia
     */
    public static class EconomyStats {
        private final int totalPlayers;
        private final double totalBalance;
        private final double averageBalance;
        private final double highestBalance;

        public EconomyStats(int totalPlayers, double totalBalance, double averageBalance, double highestBalance) {
            this.totalPlayers = totalPlayers;
            this.totalBalance = totalBalance;
            this.averageBalance = averageBalance;
            this.highestBalance = highestBalance;
        }

        public int getTotalPlayers() { return totalPlayers; }
        public double getTotalBalance() { return totalBalance; }
        public double getAverageBalance() { return averageBalance; }
        public double getHighestBalance() { return highestBalance; }
    }
}
