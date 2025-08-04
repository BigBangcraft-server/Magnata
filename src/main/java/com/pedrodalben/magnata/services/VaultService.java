package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class VaultService {

    private final MagnataPlugin plugin;
    private final Economy economy;

    public VaultService(MagnataPlugin plugin, Economy economy) {
        this.plugin = plugin;
        this.economy = economy;
    }

    public String getRichestPlayer() {
        String richestPlayer = null;
        double highestBalance = 0.0;

        // Verificar jogadores online primeiro (mais rápido)
        for (OfflinePlayer player : Bukkit.getOnlinePlayers()) {
            if (player.getName() == null) continue;

            double balance = economy.getBalance(player);
            if (balance > highestBalance) {
                highestBalance = balance;
                richestPlayer = player.getName();
            }
        }

        // Verificar jogadores offline (limitado para performance)
        OfflinePlayer[] offlinePlayers = Bukkit.getOfflinePlayers();

        // Limitar para evitar sobrecarga
        int maxOfflinePlayers = plugin.getConfig().getInt("coinsengine.max-offline-check", 1000);

        // Ordenar por último login (mais recentes primeiro)
        java.util.Arrays.sort(offlinePlayers, (a, b) -> Long.compare(b.getLastPlayed(), a.getLastPlayed()));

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

            double balance = economy.getBalance(player);
            if (balance > highestBalance) {
                highestBalance = balance;
                richestPlayer = player.getName();
            }
        }

        return richestPlayer;
    }

    public double getPlayerBalance(String playerName) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(playerName);
        return economy.getBalance(player);
    }

    public double getPlayerBalance(OfflinePlayer player) {
        return economy.getBalance(player);
    }

    public List<PlayerBalanceInfo> getTopPlayers(int limit) {
        List<PlayerBalanceInfo> topPlayers = new ArrayList<>();

        // Coletar todos os jogadores e seus saldos
        for (OfflinePlayer player : Bukkit.getOfflinePlayers()) {
            if (player.getName() == null) continue;

            double balance = economy.getBalance(player);
            topPlayers.add(new PlayerBalanceInfo(player.getName(), player.getUniqueId(), balance));
        }

        // Adicionar jogadores online
        for (OfflinePlayer player : Bukkit.getOnlinePlayers()) {
            double balance = economy.getBalance(player);
            topPlayers.add(new PlayerBalanceInfo(player.getName(), player.getUniqueId(), balance));
        }

        // Ordenar por saldo (maior para menor)
        topPlayers.sort((a, b) -> Double.compare(b.getBalance(), a.getBalance()));

        // Retornar apenas o limite solicitado
        return topPlayers.subList(0, Math.min(limit, topPlayers.size()));
    }

    public static class PlayerBalanceInfo {
        private final String name;
        private final UUID uuid;
        private final double balance;

        public PlayerBalanceInfo(String name, UUID uuid, double balance) {
            this.name = name;
            this.uuid = uuid;
            this.balance = balance;
        }

        public String getName() {
            return name;
        }

        public UUID getUuid() {
            return uuid;
        }

        public double getBalance() {
            return balance;
        }
    }
}
