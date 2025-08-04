package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Serviço para gerenciar sincronização em rede de servidores
 */
public class NetworkService {

    private final MagnataPlugin plugin;
    private final HikariDataSource dataSource;
    private final String serverName;

    public NetworkService(MagnataPlugin plugin, HikariDataSource dataSource) {
        this.plugin = plugin;
        this.dataSource = dataSource;
        this.serverName = plugin.getConfig().getString("network.server-name", "server-" + System.currentTimeMillis());

        createNetworkTables();
    }

    private void createNetworkTables() {
        // Tabela para controle de locks distribuídos
        String lockTable = """
            CREATE TABLE IF NOT EXISTS magnata_locks (
                lock_name VARCHAR(50) PRIMARY KEY,
                server_name VARCHAR(100) NOT NULL,
                locked_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                expires_at TIMESTAMP NOT NULL,
                INDEX idx_expires (expires_at)
            )
            """;

        // Tabela para estado global do Magnata
        String stateTable = """
            CREATE TABLE IF NOT EXISTS magnata_global_state (
                id INT PRIMARY KEY DEFAULT 1,
                current_magnata_name VARCHAR(16),
                current_magnata_uuid VARCHAR(36),
                current_balance DECIMAL(15,2),
                last_updated TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                updated_by_server VARCHAR(100),
                CHECK (id = 1)
            )
            """;

        // Tabela para comunicação entre servidores
        String messagesTable = """
            CREATE TABLE IF NOT EXISTS magnata_network_messages (
                id INT AUTO_INCREMENT PRIMARY KEY,
                message_type VARCHAR(50) NOT NULL,
                from_server VARCHAR(100) NOT NULL,
                target_server VARCHAR(100), -- NULL para broadcast
                payload JSON,
                created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                processed BOOLEAN DEFAULT FALSE,
                INDEX idx_target_processed (target_server, processed),
                INDEX idx_created (created_at)
            )
            """;

        try (Connection conn = dataSource.getConnection()) {
            conn.prepareStatement(lockTable).executeUpdate();
            conn.prepareStatement(stateTable).executeUpdate();
            conn.prepareStatement(messagesTable).executeUpdate();

            // Inserir estado inicial se não existir
            String insertInitialState = """
                INSERT IGNORE INTO magnata_global_state (id, current_magnata_name, current_magnata_uuid, current_balance, updated_by_server)
                VALUES (1, NULL, NULL, 0.00, ?)
                """;
            try (PreparedStatement stmt = conn.prepareStatement(insertInitialState)) {
                stmt.setString(1, serverName);
                stmt.executeUpdate();
            }

            plugin.getLogger().info("Tabelas de rede criadas com sucesso!");
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao criar tabelas de rede: " + e.getMessage());
        }
    }

    /**
     * Adquire um lock distribuído para operações críticas
     */
    public boolean acquireLock(String lockName, int timeoutSeconds) {
        String sql = """
            INSERT INTO magnata_locks (lock_name, server_name, expires_at)
            VALUES (?, ?, DATE_ADD(NOW(), INTERVAL ? SECOND))
            ON DUPLICATE KEY UPDATE
                server_name = IF(expires_at < NOW(), VALUES(server_name), server_name),
                locked_at = IF(expires_at < NOW(), NOW(), locked_at),
                expires_at = IF(expires_at < NOW(), VALUES(expires_at), expires_at)
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, lockName);
            stmt.setString(2, serverName);
            stmt.setInt(3, timeoutSeconds);
            stmt.executeUpdate();

            // Verificar se conseguimos o lock
            String checkSql = "SELECT server_name FROM magnata_locks WHERE lock_name = ? AND expires_at > NOW()";
            try (PreparedStatement checkStmt = conn.prepareStatement(checkSql)) {
                checkStmt.setString(1, lockName);
                try (ResultSet rs = checkStmt.executeQuery()) {
                    if (rs.next()) {
                        return serverName.equals(rs.getString("server_name"));
                    }
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao adquirir lock: " + e.getMessage());
        }

        return false;
    }

    /**
     * Libera um lock distribuído
     */
    public void releaseLock(String lockName) {
        String sql = "DELETE FROM magnata_locks WHERE lock_name = ? AND server_name = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, lockName);
            stmt.setString(2, serverName);
            stmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao liberar lock: " + e.getMessage());
        }
    }

    /**
     * Atualiza o estado global do Magnata
     */
    public boolean updateGlobalMagnataState(String playerName, UUID playerUUID, double balance) {
        String sql = """
            UPDATE magnata_global_state
            SET current_magnata_name = ?,
                current_magnata_uuid = ?,
                current_balance = ?,
                updated_by_server = ?
            WHERE id = 1
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, playerName);
            stmt.setString(2, playerUUID.toString());
            stmt.setDouble(3, balance);
            stmt.setString(4, serverName);

            int updated = stmt.executeUpdate();

            if (updated > 0) {
                // Enviar mensagem para outros servidores
                broadcastMessage("MAGNATA_CHANGED", Map.of(
                    "player", playerName,
                    "uuid", playerUUID.toString(),
                    "balance", String.valueOf(balance),
                    "server", serverName
                ));
                return true;
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao atualizar estado global: " + e.getMessage());
        }

        return false;
    }

    /**
     * Obtém o estado global atual do Magnata
     */
    public GlobalMagnataState getGlobalMagnataState() {
        String sql = """
            SELECT current_magnata_name, current_magnata_uuid, current_balance,
                   last_updated, updated_by_server
            FROM magnata_global_state
            WHERE id = 1
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql);
             ResultSet rs = stmt.executeQuery()) {

            if (rs.next()) {
                return new GlobalMagnataState(
                    rs.getString("current_magnata_name"),
                    rs.getString("current_magnata_uuid") != null ?
                        UUID.fromString(rs.getString("current_magnata_uuid")) : null,
                    rs.getDouble("current_balance"),
                    rs.getTimestamp("last_updated").toLocalDateTime(),
                    rs.getString("updated_by_server")
                );
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao obter estado global: " + e.getMessage());
        }

        return null;
    }

    /**
     * Envia mensagem para outros servidores da rede
     */
    public void broadcastMessage(String messageType, Map<String, String> payload) {
        sendMessage(messageType, null, payload); // null = broadcast
    }

    /**
     * Envia mensagem para servidor específico
     */
    public void sendMessage(String messageType, String targetServer, Map<String, String> payload) {
        String sql = """
            INSERT INTO magnata_network_messages (message_type, from_server, target_server, payload)
            VALUES (?, ?, ?, ?)
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, messageType);
            stmt.setString(2, serverName);
            stmt.setString(3, targetServer);
            stmt.setString(4, payloadToJson(payload));
            stmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao enviar mensagem de rede: " + e.getMessage());
        }
    }

    /**
     * Processa mensagens pendentes para este servidor
     */
    public void processNetworkMessages() {
        String sql = """
            SELECT id, message_type, from_server, payload
            FROM magnata_network_messages
            WHERE (target_server = ? OR target_server IS NULL)
              AND from_server != ?
              AND processed = FALSE
              AND created_at > DATE_SUB(NOW(), INTERVAL 5 MINUTE)
            ORDER BY created_at ASC
            LIMIT 50
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, serverName);
            stmt.setString(2, serverName); // Não processar nossas próprias mensagens

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    long messageId = rs.getLong("id");
                    String messageType = rs.getString("message_type");
                    String fromServer = rs.getString("from_server");
                    String payloadJson = rs.getString("payload");

                    try {
                        Map<String, String> payload = jsonToPayload(payloadJson);
                        handleNetworkMessage(messageType, fromServer, payload);

                        // Marcar como processada
                        markMessageProcessed(messageId);
                    } catch (Exception e) {
                        plugin.getLogger().warning("Erro ao processar mensagem de rede: " + e.getMessage());
                        markMessageProcessed(messageId); // Marcar como processada para evitar loop
                    }
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao processar mensagens de rede: " + e.getMessage());
        }
    }

    private void handleNetworkMessage(String messageType, String fromServer, Map<String, String> payload) {
        switch (messageType) {
            case "MAGNATA_CHANGED":
                String playerName = payload.get("player");
                String balance = payload.get("balance");

                plugin.getLogger().info("Magnata alterado em " + fromServer + ": " + playerName + " ($" + balance + ")");

                // Atualizar estado local
                plugin.setCurrentMagnata(playerName);

                // Enviar broadcasts locais se necessário
                if (plugin.getConfig().getBoolean("network.relay-broadcasts", true)) {
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("player", playerName);
                    placeholders.put("balance", balance);
                    String message = plugin.getLocaleService().getMagnataMessage("new_magnata", placeholders);
                    plugin.getServer().broadcastMessage("§7[" + fromServer + "] " + message);
                }
                break;

            case "FORCE_SYNC":
                plugin.getLogger().info("Sincronização forçada solicitada por " + fromServer);
                // Agendar verificação imediata
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    if (plugin.getScheduler() != null) {
                        plugin.getScheduler().forceCheck();
                    }
                }, 20L); // 1 segundo de delay
                break;
        }
    }

    private void markMessageProcessed(long messageId) {
        String sql = "UPDATE magnata_network_messages SET processed = TRUE WHERE id = ?";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setLong(1, messageId);
            stmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao marcar mensagem como processada: " + e.getMessage());
        }
    }

    /**
     * Limpa mensagens antigas e locks expirados
     */
    public void cleanup() {
        try (Connection conn = dataSource.getConnection()) {
            // Limpar mensagens antigas (mais de 1 hora)
            conn.prepareStatement("DELETE FROM magnata_network_messages WHERE created_at < DATE_SUB(NOW(), INTERVAL 1 HOUR)")
                .executeUpdate();

            // Limpar locks expirados
            conn.prepareStatement("DELETE FROM magnata_locks WHERE expires_at < NOW()")
                .executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro durante limpeza: " + e.getMessage());
        }
    }

    private String payloadToJson(Map<String, String> payload) {
        if (payload == null || payload.isEmpty()) {
            return "{}";
        }

        StringBuilder json = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : payload.entrySet()) {
            if (!first) json.append(",");
            json.append("\"").append(entry.getKey()).append("\":\"").append(entry.getValue()).append("\"");
            first = false;
        }
        json.append("}");
        return json.toString();
    }

    private Map<String, String> jsonToPayload(String json) {
        Map<String, String> payload = new HashMap<>();
        if (json == null || json.trim().equals("{}")) {
            return payload;
        }

        // Parser JSON simples (para casos básicos)
        json = json.trim().substring(1, json.length() - 1); // Remove { }
        String[] pairs = json.split(",");

        for (String pair : pairs) {
            String[] keyValue = pair.split(":");
            if (keyValue.length == 2) {
                String key = keyValue[0].trim().replaceAll("\"", "");
                String value = keyValue[1].trim().replaceAll("\"", "");
                payload.put(key, value);
            }
        }

        return payload;
    }

    public String getServerName() {
        return serverName;
    }

    public HikariDataSource getDataSource() {
        return dataSource;
    }

    /**
     * Classe para representar o estado global do Magnata
     */
    public static class GlobalMagnataState {
        private final String playerName;
        private final UUID playerUUID;
        private final double balance;
        private final LocalDateTime lastUpdated;
        private final String updatedByServer;

        public GlobalMagnataState(String playerName, UUID playerUUID, double balance,
                                LocalDateTime lastUpdated, String updatedByServer) {
            this.playerName = playerName;
            this.playerUUID = playerUUID;
            this.balance = balance;
            this.lastUpdated = lastUpdated;
            this.updatedByServer = updatedByServer;
        }

        // Getters
        public String getPlayerName() { return playerName; }
        public UUID getPlayerUUID() { return playerUUID; }
        public double getBalance() { return balance; }
        public LocalDateTime getLastUpdated() { return lastUpdated; }
        public String getUpdatedByServer() { return updatedByServer; }
    }
}
