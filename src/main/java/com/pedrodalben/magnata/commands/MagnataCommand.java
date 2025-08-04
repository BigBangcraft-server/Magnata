package com.pedrodalben.magnata.commands;

import com.pedrodalben.magnata.MagnataPlugin;
import com.pedrodalben.magnata.services.LocaleService;
import com.pedrodalben.magnata.services.StorageService;
import com.pedrodalben.magnata.utils.MoneyFormatter;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

public class MagnataCommand implements CommandExecutor, TabCompleter {

    private final MagnataPlugin plugin;

    public MagnataCommand(MagnataPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                           @NotNull String label, @NotNull String[] args) {
        LocaleService locale = plugin.getLocaleService();

        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "help":
                sendHelp(sender);
                return true;

            case "reload":
                if (!sender.hasPermission("magnata.admin")) {
                    sender.sendMessage(Component.text(locale.getCommandMessage("no_permission"))
                            .color(NamedTextColor.RED));
                    return true;
                }

                plugin.reloadConfiguration();
                sender.sendMessage(Component.text(locale.getPluginMessage("reloaded"))
                        .color(NamedTextColor.GREEN));
                return true;

            case "current":
                showCurrentMagnata(sender);
                return true;

            case "history":
                if (args.length < 2) {
                    sender.sendMessage(Component.text(locale.getCommandMessage("history.usage"))
                            .color(NamedTextColor.RED));
                    return true;
                }

                showPlayerHistory(sender, args[1]);
                return true;

            case "force":
                if (!sender.hasPermission("magnata.admin")) {
                    sender.sendMessage(Component.text(locale.getCommandMessage("no_permission"))
                            .color(NamedTextColor.RED));
                    return true;
                }

                forceCheck(sender);
                return true;

            case "network":
                if (!sender.hasPermission("magnata.admin")) {
                    sender.sendMessage(Component.text(locale.getCommandMessage("no_permission"))
                            .color(NamedTextColor.RED));
                    return true;
                }

                handleNetworkCommand(sender, args);
                return true;

            default:
                sender.sendMessage(Component.text(locale.getCommandMessage("invalid_usage"))
                        .color(NamedTextColor.RED));
                return true;
        }
    }

    private void sendHelp(CommandSender sender) {
        LocaleService locale = plugin.getLocaleService();

        sender.sendMessage(Component.text(locale.getCommandMessage("help.header")).color(NamedTextColor.GOLD));
        sender.sendMessage(Component.text(locale.getCommandMessage("help.current")).color(NamedTextColor.YELLOW));
        sender.sendMessage(Component.text(locale.getCommandMessage("help.history")).color(NamedTextColor.YELLOW));
        sender.sendMessage(Component.text(locale.getCommandMessage("help.help")).color(NamedTextColor.YELLOW));

        if (sender.hasPermission("magnata.admin")) {
            sender.sendMessage(Component.text(locale.getCommandMessage("help.reload")).color(NamedTextColor.YELLOW));
            sender.sendMessage(Component.text(locale.getCommandMessage("help.force")).color(NamedTextColor.YELLOW));
        }
    }

    private void showCurrentMagnata(CommandSender sender) {
        LocaleService locale = plugin.getLocaleService();
        String currentMagnata = plugin.getCurrentMagnata();

        if (currentMagnata != null && plugin.isVaultEnabled()) {
            double balance = plugin.getVaultService().getPlayerBalance(currentMagnata);
            String formattedBalance = MoneyFormatter.format(balance, locale.getCurrentLocale());

            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("player", currentMagnata);
            placeholders.put("balance", formattedBalance);

            sender.sendMessage(Component.text(locale.getCommandMessage("current.magnata_info", placeholders))
                    .color(NamedTextColor.YELLOW));
        } else {
            sender.sendMessage(Component.text(locale.getCommandMessage("current.no_magnata"))
                    .color(NamedTextColor.GRAY));
        }
    }

    private void showPlayerHistory(CommandSender sender, String playerName) {
        LocaleService locale = plugin.getLocaleService();
        List<StorageService.MagnataRecord> history = plugin.getStorageService().getPlayerHistory(playerName, 10);

        if (history.isEmpty()) {
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("player", playerName);
            sender.sendMessage(Component.text(locale.getCommandMessage("history.no_history", placeholders))
                    .color(NamedTextColor.GRAY));
            return;
        }

        Map<String, String> headerPlaceholders = new HashMap<>();
        headerPlaceholders.put("player", playerName);
        sender.sendMessage(Component.text(locale.getCommandMessage("history.header", headerPlaceholders))
                .color(NamedTextColor.GOLD));

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

        for (StorageService.MagnataRecord record : history) {
            String startDate = record.getStartDate().format(formatter);
            String endDate = record.getEndDate() != null ? record.getEndDate().format(formatter) : "Atual";
            String duration = record.getDurationMinutes() > 0 ? record.getDurationMinutes() + " min" : "Em andamento";

            String formattedBalance = MoneyFormatter.format(record.getBalance(), locale.getCurrentLocale());

            Map<String, String> entryPlaceholders = new HashMap<>();
            entryPlaceholders.put("balance", formattedBalance);
            entryPlaceholders.put("start_date", startDate);
            entryPlaceholders.put("end_date", endDate);
            entryPlaceholders.put("duration", duration);

            sender.sendMessage(Component.text(locale.getCommandMessage("history.entry", entryPlaceholders))
                    .color(NamedTextColor.YELLOW));
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
                                              @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> completions = new ArrayList<>();
            completions.add("current");
            completions.add("history");
            completions.add("help");

            if (sender.hasPermission("magnata.admin")) {
                completions.add("reload");
                completions.add("force");
                if (plugin.getNetworkService() != null) {
                    completions.add("network");
                }
            }

            // Filtrar baseado no que o jogador já digitou
            String input = args[0].toLowerCase();
            return completions.stream()
                    .filter(completion -> completion.toLowerCase().startsWith(input))
                    .collect(Collectors.toList());
        }

        if (args.length == 2) {
            if (args[0].equalsIgnoreCase("history")) {
                // Auto-completar nomes de jogadores para o comando history
                String input = args[1].toLowerCase();
                return Bukkit.getOnlinePlayers().stream()
                        .map(Player::getName)
                        .filter(name -> name.toLowerCase().startsWith(input))
                        .collect(Collectors.toList());
            } else if (args[0].equalsIgnoreCase("network") && sender.hasPermission("magnata.admin")) {
                // Auto-completar comandos de rede
                List<String> networkCommands = Arrays.asList("sync", "status", "economy", "top");
                String input = args[1].toLowerCase();
                return networkCommands.stream()
                        .filter(cmd -> cmd.toLowerCase().startsWith(input))
                        .collect(Collectors.toList());
            }
        }

        if (args.length == 3 && args[0].equalsIgnoreCase("network") && args[1].equalsIgnoreCase("top")) {
            // Auto-completar números para o comando top
            return Arrays.asList("5", "10", "15", "20", "25", "50");
        }

        return new ArrayList<>();
    }

    private void handleNetworkCommand(CommandSender sender, String[] args) {
        if (plugin.getNetworkService() == null) {
            sender.sendMessage(Component.text("§cModo rede não está habilitado!")
                    .color(NamedTextColor.RED));
            return;
        }

        if (args.length < 2) {
            sender.sendMessage(Component.text("§eComandos de rede disponíveis:")
                    .color(NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("§7/magnata network sync - Força sincronização")
                    .color(NamedTextColor.GRAY));
            sender.sendMessage(Component.text("§7/magnata network status - Mostra status da rede")
                    .color(NamedTextColor.GRAY));
            sender.sendMessage(Component.text("§7/magnata network economy - Estatísticas de economia")
                    .color(NamedTextColor.GRAY));
            sender.sendMessage(Component.text("§7/magnata network top [limite] - Top jogadores globais")
                    .color(NamedTextColor.GRAY));
            return;
        }

        switch (args[1].toLowerCase()) {
            case "sync":
                sender.sendMessage(Component.text("§eForçando sincronização de rede...")
                        .color(NamedTextColor.YELLOW));

                // Enviar mensagem para forçar sincronização em todos os servidores
                plugin.getNetworkService().broadcastMessage("FORCE_SYNC", Map.of(
                    "requested_by", sender.getName(),
                    "server", plugin.getNetworkService().getServerName()
                ));

                // Forçar verificação local também
                if (plugin.getScheduler() != null) {
                    plugin.getScheduler().forceCheck();
                }

                sender.sendMessage(Component.text("§aSincronização solicitada para toda a rede!")
                        .color(NamedTextColor.GREEN));
                break;

            case "status":
                var networkService = plugin.getNetworkService();
                var globalState = networkService.getGlobalMagnataState();

                sender.sendMessage(Component.text("§6=== Status da Rede Magnata ===")
                        .color(NamedTextColor.GOLD));
                sender.sendMessage(Component.text("§eServidor atual: §a" + networkService.getServerName())
                        .color(NamedTextColor.YELLOW));

                if (globalState != null) {
                    String locale = plugin.getLocaleService().getCurrentLocale();
                    String formattedBalance = MoneyFormatter.format(globalState.getBalance(), locale);

                    sender.sendMessage(Component.text("§eMagnata global: §a" +
                        (globalState.getPlayerName() != null ? globalState.getPlayerName() : "Nenhum"))
                            .color(NamedTextColor.YELLOW));
                    sender.sendMessage(Component.text("§eSaldo: §2$" + formattedBalance)
                            .color(NamedTextColor.YELLOW));
                    sender.sendMessage(Component.text("§eÚltima atualização: §7" + globalState.getLastUpdated())
                            .color(NamedTextColor.YELLOW));
                    sender.sendMessage(Component.text("§eAtualizado por: §7" + globalState.getUpdatedByServer())
                            .color(NamedTextColor.YELLOW));
                } else {
                    sender.sendMessage(Component.text("§cNão foi possível obter estado global!")
                            .color(NamedTextColor.RED));
                }
                break;

            case "economy":
                showEconomyStats(sender);
                break;

            case "top":
                int limit = 10;
                if (args.length > 2) {
                    try {
                        limit = Integer.parseInt(args[2]);
                        limit = Math.max(1, Math.min(50, limit)); // Entre 1 e 50
                    } catch (NumberFormatException e) {
                        sender.sendMessage(Component.text("§cNúmero inválido! Usando padrão: 10")
                                .color(NamedTextColor.RED));
                    }
                }
                showGlobalTop(sender, limit);
                break;

            default:
                sender.sendMessage(Component.text("§cComando de rede inválido!")
                        .color(NamedTextColor.RED));
                break;
        }
    }

    private void showEconomyStats(CommandSender sender) {
        var economyService = plugin.getEconomyNetworkService();
        if (economyService == null) {
            sender.sendMessage(Component.text("§cServiço de economia de rede não disponível!")
                    .color(NamedTextColor.RED));
            return;
        }

        try {
            var stats = economyService.getNetworkStats();
            String locale = plugin.getLocaleService().getCurrentLocale();

            sender.sendMessage(Component.text("§6=== Estatísticas de Economia da Rede ===")
                    .color(NamedTextColor.GOLD));
            sender.sendMessage(Component.text("§eServidores ativos: §a" + stats.getActiveServers())
                    .color(NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("§eTotal de jogadores: §a" + stats.getTotalPlayers())
                    .color(NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("§eEconomia total: §2$" + MoneyFormatter.format(stats.getTotalEconomy(), locale))
                    .color(NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("§eSaldo médio: §2$" + MoneyFormatter.format(stats.getAverageBalance(), locale))
                    .color(NamedTextColor.YELLOW));
            sender.sendMessage(Component.text("§eMaior saldo: §2$" + MoneyFormatter.format(stats.getHighestBalance(), locale))
                    .color(NamedTextColor.YELLOW));
        } catch (Exception e) {
            sender.sendMessage(Component.text("§cErro ao obter estatísticas: " + e.getMessage())
                    .color(NamedTextColor.RED));
        }
    }

    private void showGlobalTop(CommandSender sender, int limit) {
        var economyService = plugin.getEconomyNetworkService();
        if (economyService == null) {
            sender.sendMessage(Component.text("§cServiço de economia de rede não disponível!")
                    .color(NamedTextColor.RED));
            return;
        }

        try {
            var topPlayers = economyService.getGlobalTopPlayers(limit);

            if (topPlayers.isEmpty()) {
                sender.sendMessage(Component.text("§cNenhum jogador encontrado na rede!")
                        .color(NamedTextColor.RED));
                return;
            }

            sender.sendMessage(Component.text("§6=== Top " + limit + " Jogadores Mais Ricos da Rede ===")
                    .color(NamedTextColor.GOLD));

            String locale = plugin.getLocaleService().getCurrentLocale();
            int position = 1;
            for (var player : topPlayers) {
                String positionColor = position <= 3 ? "§6" : "§e"; // Ouro para top 3, amarelo para resto
                String serverInfo = "§7[" + player.getServerName() + "]";
                String formattedBalance = MoneyFormatter.format(player.getBalance(), locale);

                sender.sendMessage(Component.text(positionColor + position + "º §a" + player.getName() +
                    " §2$" + formattedBalance + " " + serverInfo)
                        .color(NamedTextColor.WHITE));
                position++;
            }
        } catch (Exception e) {
            sender.sendMessage(Component.text("§cErro ao obter top jogadores: " + e.getMessage())
                    .color(NamedTextColor.RED));
        }
    }

    private void forceCheck(CommandSender sender) {
        sender.sendMessage(Component.text("§eForçando verificação do Magnata...")
                .color(NamedTextColor.YELLOW));

        try {
            // Forçar verificação imediata
            if (plugin.getScheduler() != null) {
                plugin.getScheduler().forceCheck();
                sender.sendMessage(Component.text("§aVerificação forçada executada com sucesso!")
                        .color(NamedTextColor.GREEN));
            } else {
                sender.sendMessage(Component.text("§cScheduler não está disponível!")
                        .color(NamedTextColor.RED));
            }

            // Se estiver em modo rede Redis, também forçar sincronização
            if (plugin.getRedisNetworkService() != null && plugin.getRedisNetworkService().isAvailable()) {
                plugin.getRedisNetworkService().requestNetworkSync();
                sender.sendMessage(Component.text("§aSincronização de rede também solicitada!")
                        .color(NamedTextColor.GREEN));
            }

        } catch (Exception e) {
            sender.sendMessage(Component.text("§cErro ao forçar verificação: " + e.getMessage())
                    .color(NamedTextColor.RED));
        }
    }
}
