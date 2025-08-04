package com.pedrodalben.magnata.placeholders;

import com.pedrodalben.magnata.MagnataPlugin;
import com.pedrodalben.magnata.utils.MoneyFormatter;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

public class MagnataPlaceholderExpansion extends PlaceholderExpansion {

    private final MagnataPlugin plugin;

    public MagnataPlaceholderExpansion(MagnataPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "magnata";
    }

    @Override
    public @NotNull String getAuthor() {
        return "pedrodalben";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getDescription().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        switch (params.toLowerCase()) {
            case "player":
                return plugin.getCurrentMagnata() != null ? plugin.getCurrentMagnata() : "Nenhum";

            case "balance":
                if (plugin.getCurrentMagnata() != null) {
                    double balance = plugin.getVaultService().getPlayerBalance(plugin.getCurrentMagnata());
                    return MoneyFormatter.format(balance, plugin.getLocaleService().getCurrentLocale());
                }
                return MoneyFormatter.format(0.0, plugin.getLocaleService().getCurrentLocale());

            case "tag":
                if (plugin.getCurrentMagnata() != null) {
                    return plugin.getConfig().getString("placeholders.tag", "<gold>[Magnata]</gold>");
                }
                return "";

            default:
                return null;
        }
    }
}
