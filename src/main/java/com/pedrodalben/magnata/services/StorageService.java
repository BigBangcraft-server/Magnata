package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class StorageService {

    private final MagnataPlugin plugin;
    private final boolean useMySQL;
    private HikariDataSource dataSource;
    private final String historyFolder;

    public StorageService(MagnataPlugin plugin) {
        this.plugin = plugin;
        this.useMySQL = plugin.getConfig().getString("storage.type", "flatfile").equalsIgnoreCase("mysql");
        this.historyFolder = plugin.getConfig().getString("history.flatfile-folder", "plugins/Magnata/history");

        if (useMySQL) {
            setupMySQL();
        } else {
            setupFlatFile();
        }
    }

    private void setupMySQL() {
        try {
            HikariConfig config = new HikariConfig();
            config.setJdbcUrl("jdbc:mysql://" +
                plugin.getConfig().getString("storage.mysql.host") + ":" +
                plugin.getConfig().getInt("storage.mysql.port") + "/" +
                plugin.getConfig().getString("storage.mysql.database"));
            config.setUsername(plugin.getConfig().getString("storage.mysql.username"));
            config.setPassword(plugin.getConfig().getString("storage.mysql.password"));
            config.setMaximumPoolSize(10);
            config.setMinimumIdle(2);
            config.setConnectionTimeout(30000);
            config.setIdleTimeout(600000);
            config.setMaxLifetime(1800000);

            dataSource = new HikariDataSource(config);

            // Criar tabela se não existir
            createTable();

            plugin.getLogger().info(plugin.getLocaleService().getStorageMessage("mysql_connected"));
        } catch (Exception e) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("error", e.getMessage());
            plugin.getLogger().severe(plugin.getLocaleService().getStorageMessage("mysql_error", placeholders));
            e.printStackTrace();
        }
    }

    private void setupFlatFile() {
        try {
            Path historyPath = Paths.get(historyFolder);
            if (!Files.exists(historyPath)) {
                Files.createDirectories(historyPath);
            }
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("folder", historyFolder);
            plugin.getLogger().info(plugin.getLocaleService().getStorageMessage("flatfile_setup", placeholders));
        } catch (IOException e) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("error", e.getMessage());
            plugin.getLogger().severe(plugin.getLocaleService().getStorageMessage("flatfile_error", placeholders));
        }
    }

    private void createTable() {
        if (!useMySQL) return;

        String sql = """
            CREATE TABLE IF NOT EXISTS magnata_history (
                id INT AUTO_INCREMENT PRIMARY KEY,
                player_uuid VARCHAR(36) NOT NULL,
                player_name VARCHAR(16) NOT NULL,
                balance DECIMAL(15,2) NOT NULL,
                start_date DATETIME NOT NULL,
                end_date DATETIME NULL,
                duration_minutes INT NULL,
                INDEX idx_player_uuid (player_uuid),
                INDEX idx_start_date (start_date)
            )
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.executeUpdate();
        } catch (SQLException e) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("error", e.getMessage());
            plugin.getLogger().severe(plugin.getLocaleService().getStorageMessage("table_error", placeholders));
        }
    }

    public void recordMagnataChange(String playerName, UUID playerUUID, double balance) {
        if (!plugin.getConfig().getBoolean("history.enabled", true)) {
            return;
        }

        // Finalizar registro anterior se existir
        finalizePreviousRecord();

        if (useMySQL) {
            recordMagnataChangeMySQL(playerName, playerUUID, balance);
        } else {
            recordMagnataChangeFlatFile(playerName, playerUUID, balance);
        }
    }

    private void finalizePreviousRecord() {
        if (useMySQL) {
            finalizePreviousRecordMySQL();
        }
        // Para flatfile, não precisamos finalizar registros anteriores
    }

    private void finalizePreviousRecordMySQL() {
        String sql = """
            UPDATE magnata_history
            SET end_date = NOW(),
                duration_minutes = TIMESTAMPDIFF(MINUTE, start_date, NOW())
            WHERE end_date IS NULL
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao finalizar registro anterior: " + e.getMessage());
        }
    }

    private void recordMagnataChangeMySQL(String playerName, UUID playerUUID, double balance) {
        String sql = "INSERT INTO magnata_history (player_uuid, player_name, balance, start_date) VALUES (?, ?, ?, NOW())";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, playerUUID.toString());
            stmt.setString(2, playerName);
            stmt.setDouble(3, balance);
            stmt.executeUpdate();
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao registrar mudança no MySQL: " + e.getMessage());
        }
    }

    private void recordMagnataChangeFlatFile(String playerName, UUID playerUUID, double balance) {
        try {
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            String filename = playerName + "_" + System.currentTimeMillis() + ".txt";
            File file = new File(historyFolder, filename);

            try (FileWriter writer = new FileWriter(file)) {
                writer.write("Player: " + playerName + "\n");
                writer.write("UUID: " + playerUUID.toString() + "\n");
                writer.write("Balance: " + balance + "\n");
                writer.write("Start Date: " + timestamp + "\n");
            }
        } catch (IOException e) {
            plugin.getLogger().severe("Erro ao salvar no arquivo: " + e.getMessage());
        }
    }

    public List<MagnataRecord> getPlayerHistory(String playerName, int limit) {
        if (useMySQL) {
            return getPlayerHistoryMySQL(playerName, limit);
        } else {
            return getPlayerHistoryFlatFile(playerName, limit);
        }
    }

    private List<MagnataRecord> getPlayerHistoryMySQL(String playerName, int limit) {
        List<MagnataRecord> records = new ArrayList<>();
        String sql = """
            SELECT player_name, player_uuid, balance, start_date, end_date, duration_minutes
            FROM magnata_history
            WHERE player_name = ?
            ORDER BY start_date DESC
            LIMIT ?
            """;

        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            stmt.setString(1, playerName);
            stmt.setInt(2, limit);

            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    records.add(new MagnataRecord(
                        rs.getString("player_name"),
                        UUID.fromString(rs.getString("player_uuid")),
                        rs.getDouble("balance"),
                        rs.getTimestamp("start_date").toLocalDateTime(),
                        rs.getTimestamp("end_date") != null ? rs.getTimestamp("end_date").toLocalDateTime() : null,
                        rs.getInt("duration_minutes")
                    ));
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().severe("Erro ao buscar histórico: " + e.getMessage());
        }

        return records;
    }

    private List<MagnataRecord> getPlayerHistoryFlatFile(String playerName, int limit) {
        List<MagnataRecord> records = new ArrayList<>();
        // Implementação básica para flatfile - em um cenário real, você poderia
        // usar um formato mais estruturado como JSON ou YAML
        return records;
    }

    public void close() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    /**
     * Retorna o DataSource para uso pelo NetworkService
     * @return HikariDataSource ou null se não estiver usando MySQL
     */
    public HikariDataSource getDataSource() {
        return dataSource;
    }

    public static class MagnataRecord {
        private final String playerName;
        private final UUID playerUUID;
        private final double balance;
        private final LocalDateTime startDate;
        private final LocalDateTime endDate;
        private final int durationMinutes;

        public MagnataRecord(String playerName, UUID playerUUID, double balance,
                           LocalDateTime startDate, LocalDateTime endDate, int durationMinutes) {
            this.playerName = playerName;
            this.playerUUID = playerUUID;
            this.balance = balance;
            this.startDate = startDate;
            this.endDate = endDate;
            this.durationMinutes = durationMinutes;
        }

        // Getters
        public String getPlayerName() { return playerName; }
        public UUID getPlayerUUID() { return playerUUID; }
        public double getBalance() { return balance; }
        public LocalDateTime getStartDate() { return startDate; }
        public LocalDateTime getEndDate() { return endDate; }
        public int getDurationMinutes() { return durationMinutes; }
    }
}
