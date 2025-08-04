package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import net.luckperms.api.LuckPerms;
import net.luckperms.api.LuckPermsProvider;
import net.luckperms.api.model.user.User;
import net.luckperms.api.node.Node;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class LuckPermsService {

    private final MagnataPlugin plugin;
    private LuckPerms luckPerms;

    public LuckPermsService(MagnataPlugin plugin) {
        this.plugin = plugin;
        try {
            this.luckPerms = LuckPermsProvider.get();
        } catch (IllegalStateException e) {
            plugin.getLogger().warning("LuckPerms API não disponível, usando comandos alternativos");
        }
    }

    public void addPlayerToMagnataGroup(String playerName) {
        String group = plugin.getConfig().getString("luckperms.group", "magnata");

        if (luckPerms != null) {
            // Usar API direta do LuckPerms
            Player player = Bukkit.getPlayer(playerName);
            if (player != null) {
                addGroupViaAPI(player.getUniqueId(), group);
            }
        } else {
            // Fallback para comandos
            executeAddCommands(playerName, group);
        }
    }

    public void removePlayerFromMagnataGroup(String playerName) {
        String group = plugin.getConfig().getString("luckperms.group", "magnata");

        if (luckPerms != null) {
            // Usar API direta do LuckPerms
            Player player = Bukkit.getPlayer(playerName);
            if (player != null) {
                removeGroupViaAPI(player.getUniqueId(), group);
            } else {
                // Para jogadores offline, usar UUID
                removeGroupViaAPIOffline(playerName, group);
            }
        } else {
            // Fallback para comandos
            executeRemoveCommands(playerName, group);
        }
    }

    private void addGroupViaAPI(UUID playerUUID, String group) {
        CompletableFuture<User> userFuture = luckPerms.getUserManager().loadUser(playerUUID);

        userFuture.thenAcceptAsync(user -> {
            if (user != null) {
                Node groupNode = Node.builder("group." + group).build();
                user.data().add(groupNode);
                luckPerms.getUserManager().saveUser(user);
                plugin.getLogger().info("Grupo " + group + " adicionado via API para " + user.getUsername());
            }
        });
    }

    private void removeGroupViaAPI(UUID playerUUID, String group) {
        CompletableFuture<User> userFuture = luckPerms.getUserManager().loadUser(playerUUID);

        userFuture.thenAcceptAsync(user -> {
            if (user != null) {
                Node groupNode = Node.builder("group." + group).build();
                user.data().remove(groupNode);
                luckPerms.getUserManager().saveUser(user);
                plugin.getLogger().info("Grupo " + group + " removido via API para " + user.getUsername());
            }
        });
    }

    private void removeGroupViaAPIOffline(String playerName, String group) {
        // Para jogadores offline, precisamos buscar por nome
        luckPerms.getUserManager().lookupUniqueId(playerName).thenAcceptAsync(uuid -> {
            if (uuid != null) {
                removeGroupViaAPI(uuid, group);
            } else {
                plugin.getLogger().warning("UUID não encontrado para jogador offline: " + playerName);
                executeRemoveCommands(playerName, group);
            }
        });
    }

    private void executeAddCommands(String playerName, String group) {
        List<String> commands = plugin.getConfig().getStringList("luckperms.add_commands");

        for (String command : commands) {
            String finalCommand = command
                    .replace("{player}", playerName)
                    .replace("{group}", group);

            plugin.getLogger().info("Executando comando: " + finalCommand);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), finalCommand);
        }
    }

    private void executeRemoveCommands(String playerName, String group) {
        List<String> commands = plugin.getConfig().getStringList("luckperms.remove_commands");

        for (String command : commands) {
            String finalCommand = command
                    .replace("{player}", playerName)
                    .replace("{group}", group);

            plugin.getLogger().info("Executando comando: " + finalCommand);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), finalCommand);
        }
    }

    public void executeGainRewards(String playerName) {
        List<String> commands = plugin.getConfig().getStringList("rewards.on_gain_commands");

        for (String command : commands) {
            String finalCommand = command.replace("{player}", playerName);

            plugin.getLogger().info("Executando recompensa de ganho: " + finalCommand);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), finalCommand);
        }
    }

    public void executeLossRewards(String playerName) {
        List<String> commands = plugin.getConfig().getStringList("rewards.on_loss_commands");

        for (String command : commands) {
            String finalCommand = command.replace("{player}", playerName);

            plugin.getLogger().info("Executando recompensa de perda: " + finalCommand);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), finalCommand);
        }
    }

    public boolean isPlayerInMagnataGroup(String playerName) {
        if (luckPerms != null) {
            Player player = Bukkit.getPlayer(playerName);
            if (player != null) {
                User user = luckPerms.getUserManager().getUser(player.getUniqueId());
                if (user != null) {
                    String group = plugin.getConfig().getString("luckperms.group", "magnata");
                    return user.getInheritedGroups(user.getQueryOptions()).stream()
                            .anyMatch(g -> g.getName().equals(group));
                }
            }
        }

        // Fallback para verificação de permissão
        Player player = Bukkit.getPlayer(playerName);
        if (player == null) return false;

        String group = plugin.getConfig().getString("luckperms.group", "magnata");
        return player.hasPermission("group." + group);
    }
}
