package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Serviço para sincronização de economia em rede de servidores
 * Funciona com QUALQUER plugin de economia que use Vault
 */
public class EconomyNetworkService {

    private final MagnataPlugin plugin;
    private final NetworkService networkService;
    private final Economy economy;

    public EconomyNetworkService(MagnataPlugin plugin, NetworkService networkService, Economy economy) {
        this.plugin = plugin;
        this.networkService = networkService;
        this.economy = economy;

        createEconomyTables();
    }

    private void createEconomyTables() {
        // Tabela para armazenar saldos de todos os servidores
        String balanceTable = """
            CREATE TABLE IF NOT EXISTS magnata_player_balances (
                id INT AUTO_INCREMENT PRIMARY KEY,
                server_name VARCHAR(100) NOT NULL,
                player_uuid VARCHAR(36) NOT NULL,
                player_name VARCHAR(16) NOT NULL,
                balance DECIMAL(15,2) NOT NULL,
                last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                UNIQUE KEY unique_server_player (server_name, player_uuid),
                INDEX idx_balance (balance DESC),
                INDEX idx_updated (last_updated)
            )
            """;

        // Tabela para controle de sincronização
        String syncTable = """
            CREATE TABLE IF NOT EXISTS magnata_sync_control (
                server_name VARCHAR(100) PRIMARY KEY,
                last_sync TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                total_players INT DEFAULT 0,
                richest_player VARCHAR(16),
                richest_balance DECIMAL(15,2) DEFAULT 0.00,
                economy_plugin VARCHAR(100),
                status ENUM('ONLINE', 'OFFLINE', 'SYNCING') DEFAULT 'ONLINE'
            )
            """;

        try (Connection conn = networkService.getDataSource().getConnection()) {
            conn.prepareStatement(balanceTable).executeUpdate();
            conn.prepareStatement(syncTable).executeUpdate();

            plugin.getLogger().info("Tabelas de economia de rede criadas com sucesso!");
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao criar tabelas de economia: " + e.getMessage());
        }
    }

    /**
     * Sincroniza os saldos locais com a rede
     */
    public void syncLocalBalancesToNetwork() {
        String serverName = networkService.getServerName();

        try {
            // Marcar como sincronizando
            updateSyncStatus(serverName, "SYNCING");

            // Coletar todos os saldos locais
            Map<UUID, PlayerBalanceData> localBalances = collectLocalBalances();

            // Atualizar no banco de dados
            updateNetworkBalances(serverName, localBalances);

            // Encontrar o mais rico local
            PlayerBalanceData richestLocal = findRichestPlayer(localBalances.values());

            // Atualizar status de sincronização
            updateSyncControl(serverName, localBalances.size(), richestLocal);

            plugin.getLogger().info("Sincronizados " + localBalances.size() + " saldos para a rede");

        } catch (Exception e) {
            plugin.getLogger().severe("Erro durante sincronização de saldos: " + e.getMessage());
            updateSyncStatus(networkService.getServerName(), "OFFLINE");
        }
    }

    /**
     * Coleta todos os saldos dos jogadores locais
     */
    private Map<UUID, PlayerBalanceData> collectLocalBalances() {
        Map<UUID, PlayerBalanceData> balances = new HashMap<>();

        // Coletar saldos de jogadores online
        for (OfflinePlayer player : Bukkit.getOnlinePlayers()) {
            if (player.getName() == null) continue;

            double balance = economy.getBalance(player);
            balances.put(player.getUniqueId(), new PlayerBalanceData(
                player.getUniqueId(),
                player.getName(),
                balance
            ));
        }

        // Coletar saldos de jogadores offline (limitado aos últimos que jogaram)
        OfflinePlayer[] offlinePlayers = Bukkit.getOfflinePlayers();

        // Limitar para evitar sobrecarga - apenas os 1000 jogadores mais recentes
        Arrays.sort(offlinePlayers, (a, b) -> Long.compare(b.getLastPlayed(), a.getLastPlayed()));

        int maxOfflinePlayers = plugin.getConfig().getInt("network.max-offline-players", 1000);
        for (int i = 0; i < Math.min(maxOfflinePlayers, offlinePlayers.length); i++) {
            OfflinePlayer player = offlinePlayers[i];

            if (player.getName() == null || balances.containsKey(player.getUniqueId())) {
                continue;
            }

            // Apenas incluir jogadores que jogaram nos últimos 30 dias
            long thirtyDaysAgo = System.currentTimeMillis() - (30L * 24 * 60 * 60 * 1000);
            if (player.getLastPlayed() < thirtyDaysAgo) {
                continue;
            }

            double balance = economy.getBalance(player);
            if (balance > 0) { // Apenas incluir jogadores com saldo positivo
                balances.put(player.getUniqueId(), new PlayerBalanceData(
                    player.getUniqueId(),
                    player.getName(),
                    balance
                ));
            }
        }

        return balances;
    }

    /**
     * Atualiza os saldos na rede
     */
    private void updateNetworkBalances(String serverName, Map<UUID, PlayerBalanceData> balances) {
        String deleteSql = "DELETE FROM magnata_player_balances WHERE server_name = ?";
        String insertSql = """
            INSERT INTO magnata_player_balances (server_name, player_uuid, player_name, balance)
            VALUES (?, ?, ?, ?)
            """;

        try (Connection conn = networkService.getDataSource().getConnection()) {
            // Remover saldos antigos deste servidor
            try (PreparedStatement deleteStmt = conn.prepareStatement(deleteSql)) {
                deleteStmt.setString(1, serverName);
                deleteStmt.executeUpdate();
            }

            // Inserir novos saldos
            try (PreparedStatement insertStmt = conn.prepareStatement(insertSql)) {
                for (PlayerBalanceData balance : balances.values()) {
                    insertStmt.setString(1, serverName);
                    insertStmt.setString(2, balance.getUuid().toString());
                    insertStmt.setString(3, balance.getName());
                    insertStmt.setDouble(4, balance.getBalance());
                    insertStmt.addBatch();
                }
                insertStmt.executeBatch();
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao atualizar saldos na rede: " + e.getMessage());
        }
    }

    /**
     * Encontra o jogador mais rico globalmente na rede
     */
    public GlobalRichestPlayer findGlobalRichestPlayer() {
        String sql = """
            SELECT pb.player_uuid, pb.player_name, pb.balance, pb.server_name, pb.last_updated
            FROM magnata_player_balances pb
            INNER JOIN magnata_sync_control sc ON pb.server_name = sc.server_name
            WHERE sc.status IN ('ONLINE', 'SYNCING')
              AND sc.last_sync > DATE_SUB(NOW(), INTERVAL 10 MINUTE)
            ORDER BY pb.balance DESC
            LIMIT 1
            """;

        try (Connection conn = networkService.getDataSource().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            if (rs.next()) {
                return new GlobalRichestPlayer(
                    UUID.fromString(rs.getString("player_uuid")),
                    rs.getString("player_name"),
                    rs.getDouble("balance"),
                    rs.getString("server_name"),
                    rs.getTimestamp("last_updated").toLocalDateTime()
                );
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao buscar jogador mais rico global: " + e.getMessage());
        }

        return null;
    }

    /**
     * Obtém o top de jogadores mais ricos da rede
     */
    public List<GlobalRichestPlayer> getGlobalTopPlayers(int limit) {
        List<GlobalRichestPlayer> topPlayers = new ArrayList<>();

        String sql = """
            SELECT pb.player_uuid, pb.player_name, pb.balance, pb.server_name, pb.last_updated
            FROM magnata_player_balances pb
            INNER JOIN magnata_sync_control sc ON pb.server_name = sc.server_name
            WHERE sc.status IN ('ONLINE', 'SYNCING')
              AND sc.last_sync > DATE_SUB(NOW(), INTERVAL 10 MINUTE)
            ORDER BY pb.balance DESC
            LIMIT ?
            """;

        try (Connection conn = networkService.getDataSource().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setInt(1, limit);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    topPlayers.add(new GlobalRichestPlayer(
                        UUID.fromString(rs.getString("player_uuid")),
                        rs.getString("player_name"),
                        rs.getDouble("balance"),
                        rs.getString("server_name"),
                        rs.getTimestamp("last_updated").toLocalDateTime()
                    ));
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao buscar top jogadores globais: " + e.getMessage());
        }

        return topPlayers;
    }

    /**
     * Obtém estatísticas da rede
     */
    public NetworkEconomyStats getNetworkStats() {
        String sql = """
            SELECT
                COUNT(DISTINCT sc.server_name) as active_servers,
                COUNT(DISTINCT pb.player_uuid) as total_players,
                SUM(pb.balance) as total_economy,
                AVG(pb.balance) as average_balance,
                MAX(pb.balance) as highest_balance
            FROM magnata_sync_control sc
            LEFT JOIN magnata_player_balances pb ON sc.server_name = pb.server_name
            WHERE sc.status IN ('ONLINE', 'SYNCING')
              AND sc.last_sync > DATE_SUB(NOW(), INTERVAL 10 MINUTE)
            """;

        try (Connection conn = networkService.getDataSource().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            if (rs.next()) {
                return new NetworkEconomyStats(
                    rs.getInt("active_servers"),
                    rs.getInt("total_players"),
                    rs.getDouble("total_economy"),
                    rs.getDouble("average_balance"),
                    rs.getDouble("highest_balance")
                );
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao obter estatísticas da rede: " + e.getMessage());
        }

        return new NetworkEconomyStats(0, 0, 0.0, 0.0, 0.0);
    }

    private void updateSyncControl(String serverName, int totalPlayers, PlayerBalanceData richest) {
        String sql = """
            INSERT INTO magnata_sync_control
            (server_name, total_players, richest_player, richest_balance, economy_plugin, status)
            VALUES (?, ?, ?, ?, ?, 'ONLINE')
            ON DUPLICATE KEY UPDATE
                total_players = VALUES(total_players),
                richest_player = VALUES(richest_player),
                richest_balance = VALUES(richest_balance),
                economy_plugin = VALUES(economy_plugin),
                status = VALUES(status),
                last_sync = CURRENT_TIMESTAMP
            """;

        try (Connection conn = networkService.getDataSource().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, serverName);
            stmt.setInt(2, totalPlayers);
            stmt.setString(3, richest != null ? richest.getName() : null);
            stmt.setDouble(4, richest != null ? richest.getBalance() : 0.0);
            stmt.setString(5, getEconomyPluginName());
            stmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao atualizar controle de sincronização: " + e.getMessage());
        }
    }

    private void updateSyncStatus(String serverName, String status) {
        String sql = """
            INSERT INTO magnata_sync_control (server_name, status)
            VALUES (?, ?)
            ON DUPLICATE KEY UPDATE status = VALUES(status), last_sync = CURRENT_TIMESTAMP
            """;

        try (Connection conn = networkService.getDataSource().getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, serverName);
            stmt.setString(2, status);
            stmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao atualizar status de sincronização: " + e.getMessage());
        }
    }

    private PlayerBalanceData findRichestPlayer(Collection<PlayerBalanceData> balances) {
        return balances.stream()
                .max(Comparator.comparing(PlayerBalanceData::getBalance))
                .orElse(null);
    }

    private String getEconomyPluginName() {
        // Tentar detectar o plugin de economia usado
        if (Bukkit.getPluginManager().getPlugin("CoinsEngine") != null) {
            return "CoinsEngine";
        } else if (Bukkit.getPluginManager().getPlugin("Essentials") != null) {
            return "EssentialsX";
        } else if (Bukkit.getPluginManager().getPlugin("CMI") != null) {
            return "CMI";
        } else if (Bukkit.getPluginManager().getPlugin("UltimateEconomy") != null) {
            return "UltimateEconomy";
        }

        return "Unknown (" + economy.getName() + ")";
    }

    // Classes de dados
    public static class PlayerBalanceData {
        private final UUID uuid;
        private final String name;
        private final double balance;

        public PlayerBalanceData(UUID uuid, String name, double balance) {
            this.uuid = uuid;
            this.name = name;
            this.balance = balance;
        }

        public UUID getUuid() { return uuid; }
        public String getName() { return name; }
        public double getBalance() { return balance; }
    }

    public static class GlobalRichestPlayer {
        private final UUID uuid;
        private final String name;
        private final double balance;
        private final String serverName;
        private final LocalDateTime lastUpdated;

        public GlobalRichestPlayer(UUID uuid, String name, double balance, String serverName, LocalDateTime lastUpdated) {
            this.uuid = uuid;
            this.name = name;
            this.balance = balance;
            this.serverName = serverName;
            this.lastUpdated = lastUpdated;
        }

        public UUID getUuid() { return uuid; }
        public String getName() { return name; }
        public double getBalance() { return balance; }
        public String getServerName() { return serverName; }
        public LocalDateTime getLastUpdated() { return lastUpdated; }
    }

    public static class NetworkEconomyStats {
        private final int activeServers;
        private final int totalPlayers;
        private final double totalEconomy;
        private final double averageBalance;
        private final double highestBalance;

        public NetworkEconomyStats(int activeServers, int totalPlayers, double totalEconomy,
                                 double averageBalance, double highestBalance) {
            this.activeServers = activeServers;
            this.totalPlayers = totalPlayers;
            this.totalEconomy = totalEconomy;
            this.averageBalance = averageBalance;
            this.highestBalance = highestBalance;
        }

        public int getActiveServers() { return activeServers; }
        public int getTotalPlayers() { return totalPlayers; }
        public double getTotalEconomy() { return totalEconomy; }
        public double getAverageBalance() { return averageBalance; }
        public double getHighestBalance() { return highestBalance; }
    }
}
