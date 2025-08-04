package com.pedrodalben.magnata.services;

import com.pedrodalben.magnata.MagnataPlugin;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;
import redis.clients.jedis.JedisPubSub;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Serviço Redis para comunicação entre servidores
 */
public class RedisNetworkService {

    private final MagnataPlugin plugin;
    private final String serverName;
    private JedisPool jedisPool;
    private final Map<String, ServerData> networkServers = new ConcurrentHashMap<>();

    // Canais Redis
    private static final String CHANNEL_MAGNATA_UPDATE = "magnata:update";
    private static final String CHANNEL_MAGNATA_SYNC = "magnata:sync";
    private static final String KEY_PREFIX = "magnata:server:";

    public RedisNetworkService(MagnataPlugin plugin) {
        this.plugin = plugin;
        this.serverName = plugin.getConfig().getString("network.server-name", "server-" + System.currentTimeMillis());

        initializeRedis();
        startSubscriber();
        startHeartbeat();
    }

    private void initializeRedis() {
        try {
            String host = plugin.getConfig().getString("network.redis.host", "localhost");
            int port = plugin.getConfig().getInt("network.redis.port", 6379);
            String password = plugin.getConfig().getString("network.redis.password", "");
            int database = plugin.getConfig().getInt("network.redis.database", 0);

            JedisPoolConfig config = new JedisPoolConfig();
            config.setMaxTotal(10);
            config.setMaxIdle(5);
            config.setMinIdle(1);
            config.setTestOnBorrow(true);
            config.setTestOnReturn(true);
            config.setTestWhileIdle(true);
            config.setMinEvictableIdleTimeMillis(Duration.ofSeconds(60).toMillis());
            config.setTimeBetweenEvictionRunsMillis(Duration.ofSeconds(30).toMillis());

            if (password.isEmpty()) {
                jedisPool = new JedisPool(config, host, port, 2000, null, database);
            } else {
                jedisPool = new JedisPool(config, host, port, 2000, password, database);
            }

            // Testar conexão
            try (Jedis jedis = jedisPool.getResource()) {
                jedis.ping();
                plugin.getLogger().info("Conexão Redis estabelecida com sucesso!");
            }

        } catch (Exception e) {
            plugin.getLogger().severe("Erro ao conectar com Redis: " + e.getMessage());
            jedisPool = null;
        }
    }

    /**
     * Verifica se o Redis está disponível
     */
    public boolean isAvailable() {
        return jedisPool != null && !jedisPool.isClosed();
    }

    /**
     * Publica informações do servidor mais rico local
     */
    public void publishServerRichest(String playerName, double balance) {
        if (!isAvailable()) return;

        try (Jedis jedis = jedisPool.getResource()) {
            // Atualizar dados do servidor
            String serverKey = KEY_PREFIX + serverName;
            Map<String, String> serverData = new HashMap<>();
            serverData.put("richest_player", playerName);
            serverData.put("richest_balance", String.valueOf(balance));
            serverData.put("last_update", String.valueOf(System.currentTimeMillis()));

            jedis.hset(serverKey, serverData);
            jedis.expire(serverKey, 300); // Expira em 5 minutos

            // Publicar mudança para outros servidores
            String message = String.format("%s|%s|%.2f|%d",
                serverName, playerName, balance, System.currentTimeMillis());
            jedis.publish(CHANNEL_MAGNATA_UPDATE, message);

            plugin.getLogger().info("Publicado no Redis: " + playerName + " ($" + balance + ")");

        } catch (Exception e) {
            plugin.getLogger().severe("Erro ao publicar no Redis: " + e.getMessage());
        }
    }

    /**
     * Encontra o jogador mais rico de toda a rede
     */
    public NetworkRichest findNetworkRichest() {
        if (!isAvailable()) return null;

        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> serverKeys = jedis.keys(KEY_PREFIX + "*");

            String richestPlayer = null;
            double highestBalance = 0.0;
            String richestServer = null;

            for (String serverKey : serverKeys) {
                Map<String, String> serverData = jedis.hgetAll(serverKey);

                if (serverData.isEmpty()) continue;

                try {
                    double balance = Double.parseDouble(serverData.get("richest_balance"));
                    long lastUpdate = Long.parseLong(serverData.get("last_update"));

                    // Ignorar dados muito antigos (mais de 10 minutos)
                    if (System.currentTimeMillis() - lastUpdate > 600000) continue;

                    if (balance > highestBalance) {
                        highestBalance = balance;
                        richestPlayer = serverData.get("richest_player");
                        richestServer = serverKey.replace(KEY_PREFIX, "");
                    }
                } catch (NumberFormatException e) {
                    // Ignorar dados corrompidos
                }
            }

            if (richestPlayer != null) {
                return new NetworkRichest(richestServer, richestPlayer, highestBalance);
            }

        } catch (Exception e) {
            plugin.getLogger().severe("Erro ao buscar mais rico da rede: " + e.getMessage());
        }

        return null;
    }

    /**
     * Obtém estatísticas da rede
     */
    public NetworkStats getNetworkStats() {
        if (!isAvailable()) {
            return new NetworkStats(0, 0.0, 0.0, 0.0);
        }

        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> serverKeys = jedis.keys(KEY_PREFIX + "*");

            int activeServers = 0;
            double totalTopBalances = 0.0;
            double highestBalance = 0.0;

            for (String serverKey : serverKeys) {
                Map<String, String> serverData = jedis.hgetAll(serverKey);

                if (serverData.isEmpty()) continue;

                try {
                    double balance = Double.parseDouble(serverData.get("richest_balance"));
                    long lastUpdate = Long.parseLong(serverData.get("last_update"));

                    // Apenas servidores ativos (últimos 10 minutos)
                    if (System.currentTimeMillis() - lastUpdate <= 600000) {
                        activeServers++;
                        totalTopBalances += balance;
                        highestBalance = Math.max(highestBalance, balance);
                    }
                } catch (NumberFormatException e) {
                    // Ignorar dados corrompidos
                }
            }

            double avgTopBalance = activeServers > 0 ? totalTopBalances / activeServers : 0.0;

            return new NetworkStats(activeServers, totalTopBalances, avgTopBalance, highestBalance);

        } catch (Exception e) {
            plugin.getLogger().severe("Erro ao obter estatísticas da rede: " + e.getMessage());
            return new NetworkStats(0, 0.0, 0.0, 0.0);
        }
    }

    /**
     * Força sincronização em toda a rede
     */
    public void requestNetworkSync() {
        if (!isAvailable()) return;

        try (Jedis jedis = jedisPool.getResource()) {
            String message = serverName + "|SYNC_REQUEST|" + System.currentTimeMillis();
            jedis.publish(CHANNEL_MAGNATA_SYNC, message);
            plugin.getLogger().info("Sincronização solicitada para toda a rede");
        } catch (Exception e) {
            plugin.getLogger().severe("Erro ao solicitar sincronização: " + e.getMessage());
        }
    }

    /**
     * Inicia o subscriber Redis para receber mensagens
     */
    private void startSubscriber() {
        if (!isAvailable()) return;

        plugin.getServer().getScheduler().runTaskAsynchronously(plugin, () -> {
            try (Jedis jedis = jedisPool.getResource()) {
                jedis.subscribe(new JedisPubSub() {
                    @Override
                    public void onMessage(String channel, String message) {
                        handleRedisMessage(channel, message);
                    }
                }, CHANNEL_MAGNATA_UPDATE, CHANNEL_MAGNATA_SYNC);
            } catch (Exception e) {
                plugin.getLogger().severe("Erro no subscriber Redis: " + e.getMessage());
            }
        });
    }

    /**
     * Processa mensagens recebidas do Redis
     */
    private void handleRedisMessage(String channel, String message) {
        try {
            String[] parts = message.split("\\|");

            if (channel.equals(CHANNEL_MAGNATA_UPDATE) && parts.length >= 4) {
                String fromServer = parts[0];
                String playerName = parts[1];
                double balance = Double.parseDouble(parts[2]);
                long timestamp = Long.parseLong(parts[3]);

                // Não processar nossas próprias mensagens
                if (fromServer.equals(serverName)) return;

                // Atualizar cache local
                networkServers.put(fromServer, new ServerData(playerName, balance, timestamp));

                plugin.getLogger().info("Recebido do Redis [" + fromServer + "]: " +
                    playerName + " ($" + balance + ")");

            } else if (channel.equals(CHANNEL_MAGNATA_SYNC) && parts.length >= 3) {
                String fromServer = parts[0];
                String action = parts[1];

                // Não processar nossas próprias mensagens
                if (fromServer.equals(serverName)) return;

                if ("SYNC_REQUEST".equals(action)) {
                    plugin.getLogger().info("Sincronização solicitada por " + fromServer);
                    // Forçar verificação local
                    plugin.getServer().getScheduler().runTask(plugin, () -> {
                        if (plugin.getScheduler() != null) {
                            plugin.getScheduler().forceCheck();
                        }
                    });
                }
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Erro ao processar mensagem Redis: " + e.getMessage());
        }
    }

    /**
     * Inicia heartbeat para manter dados atualizados
     */
    private void startHeartbeat() {
        if (!isAvailable()) return;

        int heartbeatInterval = plugin.getConfig().getInt("network.heartbeat-seconds", 60);

        plugin.getServer().getScheduler().runTaskTimerAsynchronously(plugin, () -> {
            try {
                cleanup();
            } catch (Exception e) {
                plugin.getLogger().warning("Erro durante heartbeat: " + e.getMessage());
            }
        }, 20L * heartbeatInterval, 20L * heartbeatInterval);
    }

    /**
     * Limpa dados antigos
     */
    private void cleanup() {
        if (!isAvailable()) return;

        try (Jedis jedis = jedisPool.getResource()) {
            Set<String> serverKeys = jedis.keys(KEY_PREFIX + "*");
            int cleaned = 0;

            for (String serverKey : serverKeys) {
                Map<String, String> serverData = jedis.hgetAll(serverKey);

                if (serverData.isEmpty()) continue;

                try {
                    long lastUpdate = Long.parseLong(serverData.get("last_update"));

                    // Remover dados mais antigos que 1 hora
                    if (System.currentTimeMillis() - lastUpdate > 3600000) {
                        jedis.del(serverKey);
                        cleaned++;
                    }
                } catch (NumberFormatException e) {
                    // Remover dados corrompidos
                    jedis.del(serverKey);
                    cleaned++;
                }
            }

            if (cleaned > 0) {
                plugin.getLogger().info("Limpeza Redis: removidos " + cleaned + " registros antigos");
            }
        } catch (Exception e) {
            plugin.getLogger().severe("Erro durante limpeza Redis: " + e.getMessage());
        }
    }

    /**
     * Fecha conexões Redis
     */
    public void close() {
        if (jedisPool != null && !jedisPool.isClosed()) {
            jedisPool.close();
            plugin.getLogger().info("Conexões Redis fechadas");
        }
    }

    public String getServerName() {
        return serverName;
    }

    // Classes de dados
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

    public static class NetworkStats {
        private final int activeServers;
        private final double totalTopBalances;
        private final double avgTopBalance;
        private final double highestBalance;

        public NetworkStats(int activeServers, double totalTopBalances, double avgTopBalance, double highestBalance) {
            this.activeServers = activeServers;
            this.totalTopBalances = totalTopBalances;
            this.avgTopBalance = avgTopBalance;
            this.highestBalance = highestBalance;
        }

        public int getActiveServers() { return activeServers; }
        public double getTotalTopBalances() { return totalTopBalances; }
        public double getAvgTopBalance() { return avgTopBalance; }
        public double getHighestBalance() { return highestBalance; }
    }

    private static class ServerData {
        private final String richestPlayer;
        private final double richestBalance;
        private final long lastUpdate;

        public ServerData(String richestPlayer, double richestBalance, long lastUpdate) {
            this.richestPlayer = richestPlayer;
            this.richestBalance = richestBalance;
            this.lastUpdate = lastUpdate;
        }

        public String getRichestPlayer() { return richestPlayer; }
        public double getRichestBalance() { return richestBalance; }
        public long getLastUpdate() { return lastUpdate; }
    }
}
