package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;

/**
 * Versão simplificada do NetworkService - MUITO mais eficiente
 */
public class SimpleNetworkService {

    private final MagnataPlugin plugin;
    private final HikariDataSource dataSource;
    private final String serverName;

    public SimpleNetworkService(MagnataPlugin plugin, HikariDataSource dataSource) {
        this.plugin = plugin;
        this.dataSource = dataSource;
        this.serverName = plugin.getConfig().getString("network.server-name", "server-" + System.currentTimeMillis());

        createSimpleTable();
    }

    private void createSimpleTable() {
        String sql = """
            CREATE TABLE IF NOT EXISTS magnata_network (
                server_name VARCHAR(50) PRIMARY KEY,
                richest_player VARCHAR(16),
                richest_balance DECIMAL(15,2) DEFAULT 0.00,
                last_update TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
            )
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.executeUpdate();
            plugin.getLogger().info("Tabela de rede simples criada!");
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao criar tabela de rede: " + e.getMessage());
        }
    }

    /**
     * Atualiza o jogador mais rico deste servidor
     */
    public void updateServerRichest(String playerName, double balance) {
        String sql = """
            INSERT INTO magnata_network (server_name, richest_player, richest_balance)
            VALUES (?, ?, ?)
            ON DUPLICATE KEY UPDATE
                richest_player = VALUES(richest_player),
                richest_balance = VALUES(richest_balance),
                last_update = CURRENT_TIMESTAMP
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, serverName);
            stmt.setString(2, playerName);
            stmt.setDouble(3, balance);
            stmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao atualizar servidor mais rico: " + e.getMessage());
        }
    }

    /**
     * Encontra o jogador mais rico de TODA a rede
     */
    public NetworkRichest findNetworkRichest() {
        String sql = """
            SELECT server_name, richest_player, richest_balance
            FROM magnata_network
            WHERE last_update > DATE_SUB(NOW(), INTERVAL 10 MINUTE)
            ORDER BY richest_balance DESC
            LIMIT 1
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            if (rs.next()) {
                return new NetworkRichest(
                    rs.getString("server_name"),
                    rs.getString("richest_player"),
                    rs.getDouble("richest_balance")
                );
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao buscar mais rico da rede: " + e.getMessage());
        }

        return null;
    }

    /**
     * Obtém estatísticas simples da rede
     */
    public Map<String, Object> getNetworkStats() {
        Map<String, Object> stats = new HashMap<>();

        String sql = """
            SELECT
                COUNT(*) as active_servers,
                SUM(richest_balance) as total_top_balances,
                AVG(richest_balance) as avg_top_balance,
                MAX(richest_balance) as highest_balance
            FROM magnata_network
            WHERE last_update > DATE_SUB(NOW(), INTERVAL 10 MINUTE)
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            if (rs.next()) {
                stats.put("activeServers", rs.getInt("active_servers"));
                stats.put("totalTopBalances", rs.getDouble("total_top_balances"));
                stats.put("avgTopBalance", rs.getDouble("avg_top_balance"));
                stats.put("highestBalance", rs.getDouble("highest_balance"));
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao obter estatísticas: " + e.getMessage());
        }

        return stats;
    }

    /**
     * Limpa servidores inativos (mais de 1 hora offline)
     */
    public void cleanup() {
        String sql = "DELETE FROM magnata_network WHERE last_update < DATE_SUB(NOW(), INTERVAL 1 HOUR)";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            int deleted = stmt.executeUpdate();
            if (deleted > 0) {
                plugin.getLogger().info("Removidos " + deleted + " servidores inativos da rede");
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro durante limpeza: " + e.getMessage());
        }
    }

    public String getServerName() {
        return serverName;
    }

    /**
     * Classe simples para representar o mais rico da rede
     */
    public static class NetworkRichest {
        private final String serverName;
        private final String playerName;
        private final double balance;

        public NetworkRichest(String serverName, String playerName, double balance) {
            this.serverName = serverName;
            this.playerName = playerName;
            this.balance = balance;
        }

        public String getServerName() { return serverName; }
        public String getPlayerName() { return playerName; }
        public double getBalance() { return balance; }
    }
}
