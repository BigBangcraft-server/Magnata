package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

public class LocaleService {

    private final MagnataPlugin plugin;
    private FileConfiguration localeConfig;
    private String currentLocale;

    public LocaleService(MagnataPlugin plugin) {
        this.plugin = plugin;
        this.currentLocale = plugin.getConfig().getString("locale", "pt-BR");
        loadLocale();
    }

    private void loadLocale() {
        File localeFolder = new File(plugin.getDataFolder(), "locale");
        if (!localeFolder.exists()) {
            localeFolder.mkdirs();
        }

        // Copiar arquivos de locale padrão se não existirem
        copyDefaultLocaleFiles(localeFolder);

        // Carregar arquivo de locale atual
        File localeFile = new File(localeFolder, currentLocale + ".yml");
        if (!localeFile.exists()) {
            plugin.getLogger().warning("Arquivo de locale " + currentLocale + ".yml não encontrado! Usando pt-BR como padrão.");
            localeFile = new File(localeFolder, "pt-BR.yml");
            currentLocale = "pt-BR";
        }

        localeConfig = YamlConfiguration.loadConfiguration(localeFile);
        plugin.getLogger().info("Locale carregado: " + currentLocale);
    }

    private void copyDefaultLocaleFiles(File localeFolder) {
        String[] localeFiles = {"pt-BR.yml", "en-US.yml"};

        for (String fileName : localeFiles) {
            File file = new File(localeFolder, fileName);
            if (!file.exists()) {
                try (InputStream inputStream = plugin.getResource("locale/" + fileName)) {
                    if (inputStream != null) {
                        Files.copy(inputStream, file.toPath());
                        plugin.getLogger().info("Arquivo de locale copiado: " + fileName);
                    }
                } catch (IOException e) {
                    plugin.getLogger().severe("Erro ao copiar arquivo de locale " + fileName + ": " + e.getMessage());
                }
            }
        }
    }

    public String getMessage(String key) {
        return getMessage(key, new HashMap<>());
    }

    public String getMessage(String key, Map<String, String> placeholders) {
        String message = localeConfig.getString(key, "&cMensagem não encontrada: " + key);

        // Substituir placeholders
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            message = message.replace("{" + entry.getKey() + "}", entry.getValue());
        }

        // Converter códigos de cor
        return message.replace("&", "§");
    }

    public String getFormattedMessage(String key, Object... args) {
        Map<String, String> placeholders = new HashMap<>();

        // Converter argumentos para placeholders numerados
        for (int i = 0; i < args.length; i++) {
            placeholders.put(String.valueOf(i), String.valueOf(args[i]));
        }

        return getMessage(key, placeholders);
    }

    public void reloadLocale() {
        this.currentLocale = plugin.getConfig().getString("locale", "pt-BR");
        loadLocale();
    }

    public String getCurrentLocale() {
        return currentLocale;
    }

    // Métodos de conveniência para mensagens comuns
    public String getPluginMessage(String subKey) {
        return getMessage("plugin." + subKey);
    }

    public String getDependencyMessage(String subKey) {
        return getMessage("dependencies." + subKey);
    }

    public String getCommandMessage(String subKey) {
        return getMessage("commands." + subKey);
    }

    public String getCommandMessage(String subKey, Map<String, String> placeholders) {
        return getMessage("commands." + subKey, placeholders);
    }

    public String getMagnataMessage(String subKey) {
        return getMessage("magnata." + subKey);
    }

    public String getMagnataMessage(String subKey, Map<String, String> placeholders) {
        return getMessage("magnata." + subKey, placeholders);
    }

    public String getTitleMessage(String subKey) {
        return getMessage("titles." + subKey);
    }

    public String getTitleMessage(String subKey, Map<String, String> placeholders) {
        return getMessage("titles." + subKey, placeholders);
    }

    public String getSchedulerMessage(String subKey) {
        return getMessage("scheduler." + subKey);
    }

    public String getSchedulerMessage(String subKey, Map<String, String> placeholders) {
        return getMessage("scheduler." + subKey, placeholders);
    }

    public String getStorageMessage(String subKey) {
        return getMessage("storage." + subKey);
    }

    public String getStorageMessage(String subKey, Map<String, String> placeholders) {
        return getMessage("storage." + subKey, placeholders);
    }
}
