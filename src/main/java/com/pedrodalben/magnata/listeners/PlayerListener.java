package com.pedrodalben.magnata.listeners;

import com.pedrodalben.magnata.MagnataPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

public class PlayerListener implements Listener {

    private final MagnataPlugin plugin;

    public PlayerListener(MagnataPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        // Verificar se o jogador que entrou é o Magnata atual
        String currentMagnata = plugin.getCurrentMagnata();
        if (currentMagnata != null && currentMagnata.equals(event.getPlayer().getName())) {
            // Log quando o Magnata entra no servidor
            java.util.Map<String, String> placeholders = new java.util.HashMap<>();
            placeholders.put("player", currentMagnata);
            plugin.getLogger().info(plugin.getLocaleService().getMagnataMessage("joined_server", placeholders));
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        // Log quando o Magnata sai do servidor
        String currentMagnata = plugin.getCurrentMagnata();
        if (currentMagnata != null && currentMagnata.equals(event.getPlayer().getName())) {
            java.util.Map<String, String> placeholders = new java.util.HashMap<>();
            placeholders.put("player", currentMagnata);
            plugin.getLogger().info(plugin.getLocaleService().getMagnataMessage("left_server", placeholders));
        }
    }
}
