package dev.roms.allinonebungee;

import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.config.ServerInfo;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.plugin.Command;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.LoginEvent;
import net.md_5.bungee.api.event.PostLoginEvent;
import net.md_5.bungee.api.event.ServerConnectEvent;
import net.md_5.bungee.api.event.PlayerDisconnectEvent;
import net.md_5.bungee.api.event.ServerConnectedEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;
import net.md_5.bungee.event.EventHandler;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;

public final class AllInOneBungee extends Plugin implements Listener {
    public static final String DEFAULT_CHANNEL = "allinone:sync";
    public static final String AUTH_CHANNEL = "allinone:auth";
    private PlayerDataStore dataStore;
    private String channel;
    private Set<String> allowedServers = Set.of();
    private final Set<UUID> authenticatedSessions = ConcurrentHashMap.newKeySet();
    private String lobbyServer = "lobby";
    private String eventServer = "event";
    private File eventFile;
    private Configuration eventData;
    private File babyFile;
    private Configuration babyData;
    private String babyServer = "baby";
    private File premiumAccountsFile;
    private Configuration premiumAccounts;
    private File nickFile;
    private Configuration nickData;
    private File stateFile;
    private Configuration stateData;
    private File sharedFile;
    private Configuration sharedData;
    private File friendsFile;
    private Configuration friendsData;
    private final ConcurrentHashMap<UUID, UUID> lastMessaged = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, TpaRequest> tpaRequests = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, PendingTeleport> pendingTeleports = new ConcurrentHashMap<>();
    private record TpaRequest(UUID requester, UUID target, String requesterName, boolean here, long expiresAt) {}
    private record PendingTeleport(UUID traveler, UUID destination, String destinationName) {}

    @Override public void onEnable() {
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) { getLogger().severe("Could not create plugin data folder."); return; }
        File configFile = new File(getDataFolder(), "config.yml");
        try {
            if (!configFile.exists()) {
                Configuration defaults = new Configuration();
                defaults.set("channel", DEFAULT_CHANNEL); defaults.set("storage-file", "players.yml");
                defaults.set("allowed-servers", java.util.List.of("lobby", "survival"));
                defaults.set("lobby-server", "lobby"); defaults.set("event-server", "event");
                ConfigurationProvider.getProvider(YamlConfiguration.class).save(defaults, configFile);
            }
            Configuration config = ConfigurationProvider.getProvider(YamlConfiguration.class).load(configFile);
            channel = config.getString("channel", DEFAULT_CHANNEL);
            Set<String> servers = new HashSet<>();
            for (String server : config.getStringList("allowed-servers")) servers.add(server.toLowerCase(Locale.ROOT));
            allowedServers = Set.copyOf(servers);
            lobbyServer = config.getString("lobby-server", "lobby").toLowerCase(Locale.ROOT);
            eventServer = config.getString("event-server", "event").toLowerCase(Locale.ROOT);
            babyServer = config.getString("baby-server", "baby").toLowerCase(Locale.ROOT);
            servers.add(eventServer);
            servers.add(babyServer);
            allowedServers = Set.copyOf(servers);
            eventFile = new File(getDataFolder(), "event-state.yml");
            if (!eventFile.exists()) {
                Configuration initialEvent = new Configuration();
                initialEvent.set("running", false);
                ConfigurationProvider.getProvider(YamlConfiguration.class).save(initialEvent, eventFile);
            }
            eventData = ConfigurationProvider.getProvider(YamlConfiguration.class).load(eventFile);
            babyFile = new File(getDataFolder(), "baby-room.yml");
            if (!babyFile.exists()) {
                Configuration initialBaby = new Configuration();
                initialBaby.set("room.active", false);
                initialBaby.set("room.members", new java.util.ArrayList<String>());
                initialBaby.set("room.invites", new java.util.ArrayList<String>());
                ConfigurationProvider.getProvider(YamlConfiguration.class).save(initialBaby, babyFile);
            }
            babyData = ConfigurationProvider.getProvider(YamlConfiguration.class).load(babyFile);
            dataStore = new PlayerDataStore(new File(getDataFolder(), config.getString("storage-file", "players.yml")));
            premiumAccountsFile = new File(getDataFolder(), "premium-accounts.yml");
            if (!premiumAccountsFile.exists()) {
                Configuration emptyPremiumAccounts = new Configuration();
                emptyPremiumAccounts.set("names", new java.util.LinkedHashMap<String, Object>());
                ConfigurationProvider.getProvider(YamlConfiguration.class).save(emptyPremiumAccounts, premiumAccountsFile);
            }
            premiumAccounts = ConfigurationProvider.getProvider(YamlConfiguration.class).load(premiumAccountsFile);
            getLogger().info("Premium account file loaded from: " + premiumAccountsFile.getAbsolutePath()
                    + " | configured names: " + premiumAccounts.getSection("names").getKeys());
            nickFile = new File(getDataFolder(), "nicks.yml");
            if (!nickFile.exists()) {
                Configuration emptyNicks = new Configuration();
                emptyNicks.set("players", new java.util.LinkedHashMap<String, Object>());
                ConfigurationProvider.getProvider(YamlConfiguration.class).save(emptyNicks, nickFile);
            }
            nickData = ConfigurationProvider.getProvider(YamlConfiguration.class).load(nickFile);
            stateFile = new File(getDataFolder(), "player-state.yml");
            if (!stateFile.exists()) {
                Configuration emptyState = new Configuration();
                emptyState.set("players", new java.util.LinkedHashMap<String, Object>());
                ConfigurationProvider.getProvider(YamlConfiguration.class).save(emptyState, stateFile);
            }
            stateData = ConfigurationProvider.getProvider(YamlConfiguration.class).load(stateFile);
            sharedFile = new File(getDataFolder(), "shared-data.yml");
            if (!sharedFile.exists()) {
                Configuration emptyShared = new Configuration();
                emptyShared.set("data", new java.util.LinkedHashMap<String, Object>());
                ConfigurationProvider.getProvider(YamlConfiguration.class).save(emptyShared, sharedFile);
            }
            sharedData = ConfigurationProvider.getProvider(YamlConfiguration.class).load(sharedFile);
            friendsFile = new File(getDataFolder(), "friends.yml");
            if (!friendsFile.exists()) {
                Configuration emptyFriends = new Configuration();
                emptyFriends.set("friends", new java.util.LinkedHashMap<String, Object>());
                emptyFriends.set("requests", new java.util.LinkedHashMap<String, Object>());
                ConfigurationProvider.getProvider(YamlConfiguration.class).save(emptyFriends, friendsFile);
            }
            friendsData = ConfigurationProvider.getProvider(YamlConfiguration.class).load(friendsFile);
            getProxy().registerChannel(channel);
            getProxy().registerChannel(AUTH_CHANNEL);
            getProxy().getPluginManager().registerListener(this, this);
            getProxy().getPluginManager().registerCommand(this, new SyncCommand());
            getProxy().getPluginManager().registerCommand(this, new EventCommand());
            getProxy().getPluginManager().registerCommand(this, new BabyCommand());
            getProxy().getPluginManager().registerCommand(this, new FriendCommand());
            getProxy().getPluginManager().registerCommand(this, new NetworkChatCommand("msg"));
            getProxy().getPluginManager().registerCommand(this, new NetworkChatCommand("r"));
            getProxy().getPluginManager().registerCommand(this, new NetworkTpaCommand("tpa"));
            getProxy().getPluginManager().registerCommand(this, new NetworkTpaCommand("tpahere"));
            getProxy().getPluginManager().registerCommand(this, new NetworkTpaCommand("tpaccept"));
            getProxy().getPluginManager().registerCommand(this, new NetworkTpaCommand("tpdeny"));
            getLogger().info("Rank, balance, bounty and playtime synchronization is ACTIVE on " + channel + ". Lobby auth gate: " + lobbyServer + ". Approved backend servers: " + allowedServers);
        } catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not initialize AllInOneBungee.", ex); }
    }
    @Override public void onDisable() {
        if (dataStore != null) try { dataStore.save(); } catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not save player data.", ex); }
        if (nickData != null && nickFile != null) try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(nickData, nickFile); } catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not save nick data.", ex); }
        if (stateData != null && stateFile != null) try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(stateData, stateFile); } catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not save player state.", ex); }
        if (sharedData != null && sharedFile != null) try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(sharedData, sharedFile); } catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not save shared data.", ex); }
        saveEventState();
        saveBabyState();
        saveFriends();
        if (channel != null) getProxy().unregisterChannel(channel);
        getProxy().unregisterChannel(AUTH_CHANNEL);
    }

    @EventHandler public void onPluginMessage(PluginMessageEvent event) {
        if (AUTH_CHANNEL.equals(event.getTag())) {
            handleAuthMessage(event);
            return;
        }
        if (channel == null || !channel.equals(event.getTag())) return;
        event.setCancelled(true);
        if (!(event.getSender() instanceof Server source) || !(event.getReceiver() instanceof ProxiedPlayer carrier)) return;
        String sourceName = source.getInfo().getName().toLowerCase(Locale.ROOT);
        if (!allowedServers.contains(sourceName) || event.getData() == null || event.getData().length > 32767) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(event.getData()))) {
            String operation = in.readUTF();

            if ("GLOBAL_CHAT".equals(operation)) {
                UUID senderId = UUID.fromString(in.readUTF());
                String senderName = in.readUTF();
                String message = in.readUTF();
                if (in.available() != 0 || !senderId.equals(carrier.getUniqueId())
                        || message.isBlank() || message.length() > 2000 || senderName.length() > 32) return;
                String formatted = "§8[§bAll§fIn§aOne§8] §f" + senderName + " §8» §f" + message;
                for (ProxiedPlayer online : getProxy().getPlayers()) online.sendMessage(new TextComponent(formatted));
                return;
            }

            if ("CHANNEL_CHAT".equals(operation)) {
                UUID senderId = UUID.fromString(in.readUTF());
                String channelName = in.readUTF();
                String message = in.readUTF();
                if (in.available() != 0 || !senderId.equals(carrier.getUniqueId())
                        || channelName.length() > 64
                        || message.isBlank() || message.length() > 2000) return;
                String formatted = (channelName.isBlank() ? "" : "§8[§b" + channelName + "§8] ") + "§f" + carrier.getName() + " §8» §f" + message;
                TextComponent component = new TextComponent(formatted);
                for (ProxiedPlayer online : getProxy().getPlayers()) online.sendMessage(component);
                return;
            }

            if ("TPA_TELEPORT".equals(operation)) {
                UUID traveler = UUID.fromString(in.readUTF());
                UUID destination = UUID.fromString(in.readUTF());
                if (in.available() != 0 || !traveler.equals(carrier.getUniqueId())) return;
                ProxiedPlayer target = getProxy().getPlayer(destination);
                if (target != null && target.getServer() != null) {
                    // Backend handles the actual location teleport once both players are on this server.
                    pendingTeleports.remove(traveler);
                }
                return;
            }

            if ("BABY_RUNNING".equals(operation) || "BABY_FINISHED".equals(operation)) {
                String roomId = in.readUTF();
                if (in.available() != 0 || !sourceName.equalsIgnoreCase(babyServer)
                        || !babyRoomActive() || !roomId.equals(babyData.getString("room.id", ""))) return;
                babyData.set("room.running", "BABY_RUNNING".equals(operation));
                saveBabyState();
                return;
            }

            if ("MONEY_SET".equals(operation)) {
                UUID targetId = UUID.fromString(in.readUTF());
                BigDecimal balance = new BigDecimal(in.readUTF());
                if (balance.signum() < 0 || balance.scale() > 2 || balance.precision() > 18 || in.available() != 0) return;
                PlayerRecord old = dataStore.get(targetId);
                PlayerRecord updated = old == null
                        ? new PlayerRecord("member", balance.doubleValue())
                        : new PlayerRecord(old.rank(), balance.doubleValue(), old.playtimeSeconds(), old.bounty());
                dataStore.set(targetId, updated);
                broadcastPlayerField("money", targetId, balance.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
                return;
            }
            if ("RANK_SET".equals(operation)) {
                UUID targetId = UUID.fromString(in.readUTF());
                String rank = in.readUTF();
                if (!rank.matches("[a-zA-Z0-9_-]{1,32}") || in.available() != 0) return;
                PlayerRecord old = dataStore.get(targetId);
                PlayerRecord updated = old == null
                        ? new PlayerRecord(rank, 0.0D)
                        : new PlayerRecord(rank, old.balance(), old.playtimeSeconds(), old.bounty());
                dataStore.set(targetId, updated);
                broadcastPlayerField("rank", targetId, rank);
                return;
            }
            if ("MANUAL_SYNC".equals(operation)) {
                String type = in.readUTF();
                String requestedSource = in.readUTF();
                String targetName = in.readUTF();
                if (in.available() != 0 || !requestedSource.equalsIgnoreCase(sourceName)
                        || requestedSource.equalsIgnoreCase(targetName)
                        || !allowedServers.contains(targetName.toLowerCase(Locale.ROOT))
                        || !Set.of("rank", "ranksettings", "codes", "clan", "settings", "stats", "money", "bounty").contains(type)) return;
                ServerInfo target = getProxy().getServerInfo(targetName);
                if (target == null || target.getPlayers().isEmpty()) {
                    carrier.sendMessage(new TextComponent("§cZielserver nicht gefunden oder dort ist niemand online."));
                    return;
                }
                if (Set.of("rank", "money", "bounty").contains(type)) {
                    for (var entry : dataStore.all().entrySet()) {
                        PlayerRecord record = entry.getValue();
                        String value = switch (type) {
                            case "rank" -> record.rank();
                            case "money" -> BigDecimal.valueOf(record.balance()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
                            default -> Double.toString(record.bounty());
                        };
                        sendSyncField(target, type, entry.getKey(), value);
                    }
                    carrier.sendMessage(new TextComponent("§a" + type + " von " + source.getInfo().getName() + " nach " + target.getName() + " übertragen."));
                } else {
                    sendExportRequest(source, type, target.getName());
                    carrier.sendMessage(new TextComponent("§e" + type + "-Daten werden von " + source.getInfo().getName() + " exportiert und nach " + target.getName() + " übertragen."));
                }
                return;
            }
            if ("SYNC_EXPORT_DATA".equals(operation)) {
                String type = in.readUTF();
                String targetName = in.readUTF();
                String payload = in.readUTF();
                if (in.available() != 0 || !Set.of("ranksettings", "codes", "clan", "settings", "stats").contains(type)
                        || payload.length() > 30000 || !allowedServers.contains(targetName.toLowerCase(Locale.ROOT))) return;
                ServerInfo target = getProxy().getServerInfo(targetName);
                if (target == null || target.getPlayers().isEmpty()) {
                    carrier.sendMessage(new TextComponent("§cSync abgebrochen: Zielserver ist nicht erreichbar."));
                    return;
                }
                sharedData.set("data." + type, payload);
                saveSharedData();
                sendSharedImport(target, type, payload);
                carrier.sendMessage(new TextComponent("§a" + type + " erfolgreich an " + target.getName() + " übertragen."));
                return;
            }
            if ("SHARED_UPDATE".equals(operation)) {
                String type = in.readUTF();
                String payload = in.readUTF();
                if (in.available() != 0 || !Set.of("ranksettings", "codes", "clan", "settings", "stats").contains(type)
                        || payload.length() > 30000) return;
                sharedData.set("data." + type, payload);
                saveSharedData();
                for (String serverId : allowedServers) {
                    if (serverId.equals(sourceName)) continue;
                    ServerInfo target = getProxy().getServerInfo(serverId);
                    if (target != null && !target.getPlayers().isEmpty()) sendSharedImport(target, type, payload);
                }
                return;
            }
            if ("STATE_SET".equals(operation)) {
                UUID uuid = UUID.fromString(in.readUTF());
                String mode = in.readUTF();
                String payload = in.readUTF();
                if (!uuid.equals(carrier.getUniqueId()) || !mode.matches("lobby|survival|lifesteal|baby")
                        || payload.isBlank() || payload.length() > 30000 || in.available() != 0) return;
                stateData.set("players." + uuid + "." + mode, payload);
                savePlayerState();
                return;
            }
            if ("STATE_REQUEST".equals(operation)) {
                UUID uuid = UUID.fromString(in.readUTF());
                String mode = in.readUTF();
                if (!uuid.equals(carrier.getUniqueId()) || !mode.matches("lobby|survival|lifesteal") || in.available() != 0) return;
                String payload = stateData.getString("players." + uuid + "." + mode);
                if (payload != null && !payload.isBlank()) sendPlayerState(source, uuid, payload);
                return;
            }
            if ("REQUEST_ALL".equals(operation)) {
                if (in.available() == 0) getLogger().info("Accepted full-sync request from " + sourceName);
                return;
            }
            if ("PRANK_SET".equals(operation)) {
                UUID uuid = UUID.fromString(in.readUTF());
                boolean enabled = in.readBoolean();
                if (!uuid.equals(carrier.getUniqueId()) || in.available() != 0) return;
                nickData.set("players." + uuid + ".prank-enabled", enabled);
                saveNickData();
                return;
            }
            if ("NICK_SET".equals(operation)) {
                UUID uuid = UUID.fromString(in.readUTF());
                String nick = in.readUTF();
                String rankId = in.readUTF();
                String skinName = in.readUTF();
                if (!uuid.equals(carrier.getUniqueId()) || !nick.matches("[A-Za-z0-9_]{3,16}")
                        || !rankId.matches("[a-zA-Z0-9_-]{1,32}") || !skinName.matches("[A-Za-z0-9_]{1,16}")
                        || in.available() != 0) return;
                String base = "players." + uuid;
                nickData.set(base + ".nick", nick);
                nickData.set(base + ".rank", rankId);
                nickData.set(base + ".skin", skinName);
                saveNickData();
                return;
            }
            if ("NICK_CLEAR".equals(operation)) {
                UUID uuid = UUID.fromString(in.readUTF());
                if (!uuid.equals(carrier.getUniqueId()) || in.available() != 0) return;
                nickData.set("players." + uuid, null);
                saveNickData();
                return;
            }
            if ("BOUNTY_ADD".equals(operation)) {
                UUID targetId = UUID.fromString(in.readUTF()); double amount = in.readDouble();
                if (!Double.isFinite(amount) || amount <= 0 || amount > 1_000_000_000D || in.available() != 0) return;
                dataStore.addBounty(targetId, amount);
                syncOnlinePlayer(targetId);
                PlayerRecord bountyRecord = dataStore.get(targetId);
                if (bountyRecord != null) broadcastPlayerField("bounty", targetId, Double.toString(bountyRecord.bounty()));
                carrier.sendMessage(new TextComponent("§aKopfgeld erhöht: §e" + String.format(Locale.US, "%.2f", amount) + " Coins§a."));
                return;
            }
            if ("BOUNTY_CLAIM".equals(operation)) {
                UUID targetId = UUID.fromString(in.readUTF()); UUID hunterId = UUID.fromString(in.readUTF());
                if (!hunterId.equals(carrier.getUniqueId()) || in.available() != 0 || targetId.equals(hunterId)) return;
                double reward = dataStore.claimBounty(targetId);
                if (reward <= 0) return;
                syncOnlinePlayer(targetId);
                PlayerRecord clearedBounty = dataStore.get(targetId);
                if (clearedBounty != null) broadcastPlayerField("bounty", targetId, Double.toString(clearedBounty.bounty()));
                sendBountyReward(source, hunterId, reward);
                getLogger().info("Bounty " + reward + " claimed for " + hunterId + " from " + targetId);
                return;
            }

            UUID uuid = UUID.fromString(in.readUTF());
            String rank = in.readUTF();
            BigDecimal balance = new BigDecimal(in.readUTF());
            if (!uuid.equals(carrier.getUniqueId()) || !rank.matches("[a-zA-Z0-9_-]{1,32}")
                    || balance.signum() < 0 || balance.scale() > 2 || balance.precision() > 18 || in.available() != 0) return;
            PlayerRecord record;
            if ("HELLO".equals(operation)) {
                record = dataStore.get(uuid);
                if (record == null) { record = new PlayerRecord(rank, balance.doubleValue()); dataStore.set(uuid, record); }
            } else if ("UPDATE".equals(operation)) {
                PlayerRecord old = dataStore.get(uuid);
                record = new PlayerRecord(rank, balance.doubleValue(), old == null ? 0 : old.playtimeSeconds(), old == null ? 0 : old.bounty());
                dataStore.set(uuid, record);
            } else return;
            sendSync(source, uuid, record);
            if ("UPDATE".equals(operation)) {
                broadcastPlayerField("rank", uuid, record.rank());
                broadcastPlayerField("money", uuid, BigDecimal.valueOf(record.balance()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            }
        } catch (Exception ex) { getLogger().log(Level.WARNING, "Rejected malformed sync packet.", ex); }
    }



    @EventHandler public void onLogin(LoginEvent event) {
        String name = event.getConnection().getName();
        if (name == null) return;
        // Floodgate has already authenticated this as a Bedrock identity. Bedrock
        // players must not be blocked by Java premium-name reservations.
        if (isFloodgatePlayer(event.getConnection().getUniqueId())) return;
        String reservedUuid = premiumAccounts.getString("names." + name.toLowerCase(Locale.ROOT) + ".uuid");
        if (reservedUuid == null) return;

        // In hybrid mode the UUID available during LoginEvent may still be the
        // offline UUID. Only decide whether the connection is allowed to proceed
        // based on the proxy's Mojang-profile classification here. The actual
        // authenticated UUID is checked in onPostLogin after hasJoined succeeds.
        if (!event.getConnection().isOnlineMode()) {
            event.setCancelled(true);
            event.setReason(new TextComponent("§cDieser Name ist dauerhaft für den verifizierten Premium-Account reserviert."));
        }
    }

    @EventHandler public void onPostLogin(PostLoginEvent event) {
        ProxiedPlayer player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        announceFriendJoin(player);
        // Keep Floodgate identities separate from Java premium reservations.
        if (isFloodgatePlayer(uuid)) return;
        UUID offlineUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + player.getName()).getBytes(StandardCharsets.UTF_8));
        if (uuid.equals(offlineUuid)) return; // Offline/cracked identity: lobby password required.
        String key = "names." + player.getName().toLowerCase(Locale.ROOT);
        String existing = premiumAccounts.getString(key + ".uuid");
        // Treat empty YAML values as an uninitialized reservation, not as a UUID.
        if (existing != null && existing.isBlank()) existing = null;
        if (existing != null && !existing.equalsIgnoreCase(uuid.toString())) {
            getLogger().warning("Premium identity conflict for name '" + player.getName()
                    + "': stored UUID=" + existing + ", authenticated UUID=" + uuid
                    + ", data file=" + premiumAccountsFile.getAbsolutePath());
            player.disconnect(new TextComponent("§cDieser Premium-Name gehört bereits zu einem anderen verifizierten Account."));
            return;
        }
        premiumAccounts.set(key + ".uuid", uuid.toString());
        premiumAccounts.set(key + ".name", player.getName());
        try {
            ConfigurationProvider.getProvider(YamlConfiguration.class).save(premiumAccounts, premiumAccountsFile);
        } catch (IOException ex) {
            getLogger().log(Level.SEVERE, "Could not persist premium name reservation.", ex);
            player.disconnect(new TextComponent("§cDein Premium-Account konnte nicht sicher reserviert werden. Bitte versuche es später erneut."));
            return;
        }
        authenticatedSessions.add(uuid);
        getLogger().info("Verified premium identity reserved: " + player.getName() + " (" + uuid + ")");
    }

    /**
     * Uses Floodgate's own identity registry instead of guessing from a username
     * prefix or from online-mode state. This keeps the exception limited to
     * authenticated Bedrock players.
     */
    private boolean isFloodgatePlayer(UUID uuid) {
        if (uuid == null) return false;
        Plugin floodgate = getProxy().getPluginManager().getPlugin("floodgate");
        if (floodgate == null) return false;
        try {
            ClassLoader loader = floodgate.getClass().getClassLoader();
            Class<?> apiClass = loader.loadClass("org.geysermc.floodgate.api.FloodgateApi");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            Object result = apiClass.getMethod("isFloodgatePlayer", UUID.class).invoke(api, uuid);
            return Boolean.TRUE.equals(result);
        } catch (ReflectiveOperationException | LinkageError ex) {
            getLogger().log(Level.WARNING, "Could not verify Floodgate identity; premium-name protection remains enabled.", ex);
            return false;
        }
    }

    private void handleAuthMessage(PluginMessageEvent event) {
        event.setCancelled(true);
        if (!(event.getSender() instanceof Server source) || !(event.getReceiver() instanceof ProxiedPlayer carrier)) return;
        if (!source.getInfo().getName().equalsIgnoreCase(lobbyServer) || event.getData() == null || event.getData().length > 256) return;
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(event.getData()))) {
            String operation = in.readUTF();
            UUID uuid = UUID.fromString(in.readUTF());
            if (!uuid.equals(carrier.getUniqueId()) || in.available() != 0) return;
            if ("AUTHENTICATED".equals(operation)) {
                authenticatedSessions.add(uuid);
                carrier.sendMessage(new TextComponent("§aAllInOne Auth: Anmeldung bestätigt."));
            } else if ("LOGOUT".equals(operation)) {
                authenticatedSessions.remove(uuid);
            }
        } catch (Exception ex) {
            getLogger().log(Level.WARNING, "Rejected malformed auth packet.", ex);
        }
    }

    @EventHandler public void onServerConnect(ServerConnectEvent event) {
        ProxiedPlayer player = event.getPlayer();
        if (authenticatedSessions.contains(player.getUniqueId())) return;
        if (event.getTarget().getName().equalsIgnoreCase(lobbyServer)) return;
        event.setCancelled(true);
        ServerInfo lobby = getProxy().getServerInfo(lobbyServer);
        if (lobby == null) {
            player.disconnect(new TextComponent("§cDie Lobby ist nicht verfügbar. Bitte versuche es später erneut."));
            return;
        }
        if (player.getServer() == null || !player.getServer().getInfo().getName().equalsIgnoreCase(lobbyServer)) {
            player.connect(lobby);
        } else {
            player.sendMessage(new TextComponent("§cBitte melde dich zuerst in der Lobby mit /login an."));
        }
    }

    @EventHandler public void onPlayerDisconnect(PlayerDisconnectEvent event) {
        authenticatedSessions.remove(event.getPlayer().getUniqueId());
        removeBabyMember(event.getPlayer().getUniqueId());
    }

    private void syncOnlinePlayer(UUID uuid) {
        ProxiedPlayer target = getProxy().getPlayer(uuid);
        if (target != null && target.getServer() != null) sendSync(target.getServer(), uuid, dataStore.get(uuid));
    }
    @EventHandler public void onServerConnected(ServerConnectedEvent event) {
        PendingTeleport pending = pendingTeleports.get(event.getPlayer().getUniqueId());
        if (pending != null) {
            ProxiedPlayer destination = getProxy().getPlayer(pending.destination());
            if (destination != null && destination.getServer() != null
                    && destination.getServer().getInfo().equals(event.getServer().getInfo())) {
                sendCrossTeleport(event.getServer(), pending.traveler(), pending.destination());
                pendingTeleports.remove(pending.traveler());
                event.getPlayer().sendMessage(new TextComponent("§aDu wurdest zu §f" + pending.destinationName() + " §ateleportiert."));
            }
        }
        if (babyRoomActive() && event.getServer().getInfo().getName().equalsIgnoreCase(babyServer)
                && isBabyMember(event.getPlayer().getUniqueId())) {
            sendBabyJoin(event.getServer(), event.getPlayer().getUniqueId());
        }
        if (dataStore == null || channel == null) return;
        UUID uuid = event.getPlayer().getUniqueId();
        PlayerRecord record = dataStore.get(uuid);
        if (record != null) sendSync(event.getServer(), uuid, record);
        sendStoredSharedData(event.getServer());
        if (authenticatedSessions.contains(uuid)
                && event.getServer().getInfo().getName().equalsIgnoreCase(lobbyServer)) {
            sendAuthState(event.getServer(), uuid, "AUTHENTICATED");
        }
    }



    private void broadcastPlayerField(String type, UUID uuid, String value) {
        if (getProxy() == null) return;
        for (String serverId : allowedServers) {
            ServerInfo target = getProxy().getServerInfo(serverId);
            if (target != null && !target.getPlayers().isEmpty()) sendSyncField(target, type, uuid, value);
        }
    }

    private void sendSyncField(ServerInfo target, String type, UUID uuid, String value) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("SYNC_FIELD"); out.writeUTF(type); out.writeUTF(uuid.toString()); out.writeUTF(value); out.flush();
            target.sendData(channel, bytes.toByteArray(), false);
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send selected player data.", ex); }
    }

    private void sendExportRequest(Server source, String type, String target) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("SYNC_EXPORT_REQUEST"); out.writeUTF(type); out.writeUTF(target); out.flush();
            source.sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not request shared data export.", ex); }
    }

    private void sendSharedImport(ServerInfo target, String type, String payload) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("SYNC_IMPORT"); out.writeUTF(type); out.writeUTF(payload); out.flush();
            target.sendData(channel, bytes.toByteArray(), false);
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send shared data import.", ex); }
    }

    private void sendStoredSharedData(Server target) {
        if (sharedData == null) return;
        for (String type : Set.of("ranksettings", "codes", "clan", "settings", "stats")) {
            String payload = sharedData.getString("data." + type);
            if (payload == null || payload.isBlank()) continue;
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(bytes);
                out.writeUTF("SYNC_IMPORT"); out.writeUTF(type); out.writeUTF(payload); out.flush();
                target.sendData(channel, bytes.toByteArray());
            } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send stored shared data.", ex); }
        }
    }

    private void saveSharedData() {
        try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(sharedData, sharedFile); }
        catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not persist shared data.", ex); }
    }

    private void savePlayerState() {
        try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(stateData, stateFile); }
        catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not persist cross-server player state.", ex); }
    }

    private void sendPlayerState(Server targetServer, UUID uuid, String payload) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("STATE_DATA"); out.writeUTF(uuid.toString()); out.writeUTF(payload); out.flush();
            targetServer.sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send cross-server player state.", ex); }
    }

    private void saveNickData() {
        try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(nickData, nickFile); }
        catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not persist synchronized nick data.", ex); }
    }

    private void sendPrankState(Server targetServer, UUID uuid) {
        if (nickData == null) return;
        String path = "players." + uuid + ".prank-enabled";
        if (!nickData.contains(path)) return;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("PRANK_SYNC"); out.writeUTF(uuid.toString());
            out.writeBoolean(nickData.getBoolean(path, true)); out.flush();
            targetServer.sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send synchronized prank preference.", ex); }
    }
    private void sendNickState(Server targetServer, UUID uuid) {
        if (nickData == null) return;
        String base = "players." + uuid;
        String nick = nickData.getString(base + ".nick");
        if (nick == null || nick.isBlank()) return;
        String rankId = nickData.getString(base + ".rank", "member");
        String skinName = nickData.getString(base + ".skin", "Steve");
        if (!nick.matches("[A-Za-z0-9_]{3,16}") || !rankId.matches("[a-zA-Z0-9_-]{1,32}")
                || !skinName.matches("[A-Za-z0-9_]{1,16}")) return;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("NICK_SYNC"); out.writeUTF(uuid.toString()); out.writeUTF(nick);
            out.writeUTF(rankId); out.writeUTF(skinName); out.flush();
            targetServer.sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send synchronized nick state.", ex); }
    }
    private void sendAuthState(Server targetServer, UUID uuid, String operation) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(operation);
            out.writeUTF(uuid.toString());
            out.flush();
            targetServer.sendData(AUTH_CHANNEL, bytes.toByteArray());
        } catch (IOException ex) {
            getLogger().log(Level.WARNING, "Could not send auth session state to backend.", ex);
        }
    }
    private void sendSync(Server targetServer, UUID uuid, PlayerRecord record) {
        if (record == null) return;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("SYNC"); out.writeUTF(uuid.toString()); out.writeUTF(record.rank());
            out.writeUTF(BigDecimal.valueOf(record.balance()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            out.writeDouble(record.bounty()); out.flush();
            targetServer.sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send synchronized player data.", ex); }
    }
    private void sendBountyReward(Server targetServer, UUID hunterId, double amount) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("BOUNTY_REWARD"); out.writeUTF(hunterId.toString()); out.writeDouble(amount); out.flush();
            targetServer.sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send bounty reward.", ex); }
    }


    private void saveEventState() {
        if (eventData == null || eventFile == null) return;
        try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(eventData, eventFile); }
        catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not save event state.", ex); }
    }

    private void announceEvent(String message) {
        TextComponent component = new TextComponent("§6[EVENT] §f" + message);
        for (ProxiedPlayer player : getProxy().getPlayers()) player.sendMessage(component);
    }

    private final class EventCommand extends Command {
        private EventCommand() { super("event", "", "events"); }

        @Override public void execute(CommandSender sender, String[] args) {
            if (args.length == 0) {
                sender.sendMessage(new TextComponent("§e/event join §7- Event betreten"));
                sender.sendMessage(new TextComponent("§e/event join Admin §7- Als Admin beitreten"));
                sender.sendMessage(new TextComponent("§e/event start|stop §7- Event steuern"));
                sender.sendMessage(new TextComponent("§e/event announce <Mitteilung> §7- Nachricht senden"));
                return;
            }
            String action = args[0].toLowerCase(Locale.ROOT);
            boolean admin = !(sender instanceof ProxiedPlayer) || sender.hasPermission("allinoneproxy.event.admin") || sender.hasPermission("servertoolkit.admin");
            if ("join".equals(action)) {
                boolean adminJoin = args.length >= 2 && "admin".equalsIgnoreCase(args[1]);
                if (adminJoin && !admin) {
                    sender.sendMessage(new TextComponent("§cDafür hast du keine Event-Admin-Rechte."));
                    return;
                }
                if (!adminJoin && !eventData.getBoolean("running", false)) {
                    sender.sendMessage(new TextComponent("§cAktuell läuft kein Event."));
                    return;
                }
                if (!(sender instanceof ProxiedPlayer player)) {
                    sender.sendMessage(new TextComponent("§cNur Spieler können einem Event-Server beitreten."));
                    return;
                }
                ServerInfo target = getProxy().getServerInfo(eventServer);
                if (target == null) {
                    sender.sendMessage(new TextComponent("§cDer Event-Server '" + eventServer + "' ist nicht in der BungeeCord-Konfiguration eingetragen."));
                    return;
                }
                player.connect(target);
                return;
            }
            if (!admin) {
                sender.sendMessage(new TextComponent("§cDafür hast du keine Event-Admin-Rechte."));
                return;
            }
            if ("start".equals(action)) {
                if (eventData.getBoolean("running", false)) {
                    sender.sendMessage(new TextComponent("§eDas Event läuft bereits."));
                    return;
                }
                eventData.set("running", true);
                saveEventState();
                announceEvent("§aDas Event wurde gestartet! §e/event join §azum Beitreten.");
                sender.sendMessage(new TextComponent("§aEvent gestartet."));
                return;
            }
            if ("stop".equals(action)) {
                if (!eventData.getBoolean("running", false)) {
                    sender.sendMessage(new TextComponent("§eEs läuft aktuell kein Event."));
                    return;
                }
                eventData.set("running", false);
                saveEventState();
                announceEvent("§cDas Event wurde beendet.");
                sender.sendMessage(new TextComponent("§aEvent gestoppt."));
                return;
            }
            if ("announce".equals(action)) {
                if (args.length < 2) {
                    sender.sendMessage(new TextComponent("§eNutzung: /event announce <Mitteilung>"));
                    return;
                }
                String message = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                if (message.length() > 240) message = message.substring(0, 240);
                announceEvent(message);
                sender.sendMessage(new TextComponent("§aEvent-Mitteilung wurde gesendet."));
                return;
            }
            sender.sendMessage(new TextComponent("§eNutzung: /event join [Admin] | start | stop | announce <Mitteilung>"));
        }
    }


    private void saveBabyState() {
        if (babyData == null || babyFile == null) return;
        try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(babyData, babyFile); }
        catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not save BABY room state.", ex); }
    }
    private boolean babyRoomActive() { return babyData != null && babyData.getBoolean("room.active", false); }

    private void pruneBabyMembers() {
        if (!babyRoomActive()) return;
        java.util.List<String> members = new java.util.ArrayList<>(babyData.getStringList("room.members"));
        members.removeIf(value -> {
            try { return getProxy().getPlayer(UUID.fromString(value)) == null; }
            catch (IllegalArgumentException ex) { return true; }
        });
        babyData.set("room.members", members);
        UUID owner = babyOwner();
        if (members.isEmpty()) {
            babyData.set("room.active", false);
            babyData.set("room.owner", null);
            babyData.set("room.invites", new java.util.ArrayList<String>());
            babyData.set("room.running", false);
        } else if (owner == null || !members.contains(owner.toString())) {
            babyData.set("room.owner", members.get(0));
        }
        saveBabyState();
    }

    private UUID babyOwner() {
        try { return UUID.fromString(babyData.getString("room.owner", "")); }
        catch (Exception ex) { return null; }
    }
    private boolean isBabyMember(UUID id) { return babyData.getStringList("room.members").contains(id.toString()); }
    private void addBabyMember(UUID id) {
        java.util.List<String> members = new java.util.ArrayList<>(babyData.getStringList("room.members"));
        if (!members.contains(id.toString())) members.add(id.toString());
        babyData.set("room.members", members);
        saveBabyState();
    }
    private void removeBabyMember(UUID id) {
        if (!babyRoomActive() || !isBabyMember(id)) return;
        java.util.List<String> members = new java.util.ArrayList<>(babyData.getStringList("room.members"));
        members.remove(id.toString());
        babyData.set("room.members", members);
        if (members.isEmpty()) {
            babyData.set("room.active", false);
            babyData.set("room.owner", null);
            babyData.set("room.invites", new java.util.ArrayList<String>());
            babyData.set("room.running", false);
        } else if (id.equals(babyOwner())) babyData.set("room.owner", members.get(0));
        saveBabyState();
    }
    private void sendBabyJoin(Server target, UUID playerId) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("BABY_JOIN");
            out.writeUTF(playerId.toString());
            out.writeUTF(babyData.getString("room.id", "default"));
            out.writeUTF(babyData.getString("room.owner", ""));
            out.writeInt(Math.max(2, babyData.getInt("room.max", 8)));
            out.writeBoolean(babyData.getBoolean("room.running", false));
            out.flush();
            target.sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not send BABY room membership.", ex); }
    }


    private void sendBabyRoleMenu(ProxiedPlayer player) {
        if (player.getServer() == null || !player.getServer().getInfo().getName().equalsIgnoreCase(babyServer)) {
            connectBaby(player);
            return;
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("BABY_ROLE");
            out.writeUTF(player.getUniqueId().toString());
            out.flush();
            player.getServer().sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not reopen BABY role menu.", ex); }
    }

    private void sendBabyStart() {
        ServerInfo target = getProxy().getServerInfo(babyServer);
        if (target == null || target.getPlayers().isEmpty()) return;
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("BABY_START");
            out.writeUTF(babyData.getString("room.id", ""));
            out.flush();
            target.sendData(channel, bytes.toByteArray(), false);
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not start BABY round on backend.", ex); }
    }

    private void connectBaby(ProxiedPlayer player) {
        ServerInfo target = getProxy().getServerInfo(babyServer);
        if (target == null) {
            player.sendMessage(new TextComponent("§cDer BABY-Server '" + babyServer + "' ist nicht in der Proxy-Konfiguration eingetragen."));
            return;
        }
        player.connect(target);
    }


    private final class BabyCommand extends Command {
        private BabyCommand() { super("baby", "", "babymode"); }
        @Override public void execute(CommandSender sender, String[] args) {
            if (!(sender instanceof ProxiedPlayer player)) {
                sender.sendMessage(new TextComponent("§cDieser Befehl ist nur für Spieler."));
                return;
            }
            if (args.length == 0) {
                player.sendMessage(new TextComponent("§e/baby create <2-32> [private] §7- Runde erstellen"));
                player.sendMessage(new TextComponent("§e/baby join §7- Runde betreten"));
                player.sendMessage(new TextComponent("§e/baby invite <Spieler> §7- Spieler einladen"));
                player.sendMessage(new TextComponent("§e/baby role §7- Rolle erneut wählen"));
                player.sendMessage(new TextComponent("§e/baby start §7- Runde starten"));
                player.sendMessage(new TextComponent("§e/baby private|public §7- Sichtbarkeit ändern"));
                player.sendMessage(new TextComponent("§e/baby max <2-32> §7- Spielerzahl festlegen"));
                player.sendMessage(new TextComponent("§e/baby leave §7- Runde verlassen"));
                return;
            }
            pruneBabyMembers();
            String action = args[0].toLowerCase(Locale.ROOT);
            UUID id = player.getUniqueId();
            if ("create".equals(action)) {
                if (babyRoomActive()) { player.sendMessage(new TextComponent("§cEs existiert bereits eine BABY-Runde. Nutze /baby join.")); return; }
                int max;
                try { max = args.length >= 2 ? Integer.parseInt(args[1]) : 8; }
                catch (NumberFormatException ex) { player.sendMessage(new TextComponent("§cSpielerzahl muss eine Zahl sein.")); return; }
                if (max < 2 || max > 32) { player.sendMessage(new TextComponent("§cErlaubt sind 2 bis 32 Spieler.")); return; }
                boolean isPrivate = args.length >= 3 && args[2].equalsIgnoreCase("private");
                babyData.set("room.active", true);
                babyData.set("room.id", UUID.randomUUID().toString());
                babyData.set("room.owner", id.toString());
                babyData.set("room.max", max);
                babyData.set("room.private", isPrivate);
                babyData.set("room.running", false);
                babyData.set("room.members", new java.util.ArrayList<>(java.util.List.of(id.toString())));
                babyData.set("room.invites", new java.util.ArrayList<String>());
                saveBabyState();
                player.sendMessage(new TextComponent("§aBABY-Runde erstellt. Maximal " + max + " Spieler."));
                connectBaby(player);
                return;
            }
            if ("join".equals(action)) {
                if (!babyRoomActive()) { player.sendMessage(new TextComponent("§cAktuell gibt es keine BABY-Runde. Erstelle eine mit /baby create <Spielerzahl>.")); return; }
                if (isBabyMember(id)) { connectBaby(player); return; }
                boolean invited = babyData.getStringList("room.invites").contains(id.toString());
                if (babyData.getBoolean("room.private", false) && !invited && !player.hasPermission("allinoneproxy.baby.admin")) {
                    player.sendMessage(new TextComponent("§cDiese BABY-Runde ist privat. Du benötigst eine Einladung."));
                    return;
                }
                java.util.List<String> members = new java.util.ArrayList<>(babyData.getStringList("room.members"));
                if (!babyData.getBoolean("room.running", false) && members.size() >= babyData.getInt("room.max", 8)) {
                    player.sendMessage(new TextComponent("§cDie Runde ist voll."));
                    return;
                }
                addBabyMember(id);
                if (invited) {
                    java.util.List<String> invites = new java.util.ArrayList<>(babyData.getStringList("room.invites"));
                    invites.remove(id.toString()); babyData.set("room.invites", invites); saveBabyState();
                }
                connectBaby(player);
                return;
            }
            if ("role".equals(action)) {
                if (!babyRoomActive() || !isBabyMember(id)) {
                    player.sendMessage(new TextComponent("§cDu bist in keiner BABY-Runde."));
                    return;
                }
                if (babyData.getBoolean("room.running", false)) {
                    player.sendMessage(new TextComponent("§eDie Runde läuft bereits. Du kannst deine Rolle nicht mehr ändern."));
                    return;
                }
                sendBabyRoleMenu(player);
                return;
            }
            if ("start".equals(action)) {
                if (!babyRoomActive() || !id.equals(babyOwner())) {
                    player.sendMessage(new TextComponent("§cNur der Ersteller kann die Runde starten."));
                    return;
                }
                if (babyData.getBoolean("room.running", false)) {
                    player.sendMessage(new TextComponent("§eDie Runde läuft bereits."));
                    return;
                }
                sendBabyStart();
                player.sendMessage(new TextComponent("§aStartsignal an den BABY-Server gesendet."));
                return;
            }
            if ("invite".equals(action)) {
                if (!babyRoomActive() || !id.equals(babyOwner())) { player.sendMessage(new TextComponent("§cNur der Ersteller kann Spieler einladen.")); return; }
                if (args.length < 2) { player.sendMessage(new TextComponent("§eNutzung: /baby invite <Spieler>")); return; }
                ProxiedPlayer target = getProxy().getPlayer(args[1]);
                if (target == null) { player.sendMessage(new TextComponent("§cDieser Spieler ist nicht online.")); return; }
                if (isBabyMember(target.getUniqueId())) { player.sendMessage(new TextComponent("§eDieser Spieler ist bereits in der Runde.")); return; }
                java.util.List<String> invites = new java.util.ArrayList<>(babyData.getStringList("room.invites"));
                if (!invites.contains(target.getUniqueId().toString())) invites.add(target.getUniqueId().toString());
                babyData.set("room.invites", invites); saveBabyState();
                target.sendMessage(new TextComponent("§dDu wurdest zu einer BABY-Runde eingeladen. §e/baby join"));
                player.sendMessage(new TextComponent("§aEinladung an §f" + target.getName() + " §agesendet."));
                return;
            }
            if ("private".equals(action) || "public".equals(action)) {
                if (!babyRoomActive() || !id.equals(babyOwner())) { player.sendMessage(new TextComponent("§cNur der Ersteller kann die Sichtbarkeit ändern.")); return; }
                babyData.set("room.private", action.equals("private")); saveBabyState();
                player.sendMessage(new TextComponent(action.equals("private") ? "§aDie Runde ist jetzt privat." : "§aDie Runde ist jetzt öffentlich."));
                return;
            }
            if ("max".equals(action)) {
                if (!babyRoomActive() || !id.equals(babyOwner())) { player.sendMessage(new TextComponent("§cNur der Ersteller kann die Spielerzahl ändern.")); return; }
                int max;
                try { max = Integer.parseInt(args[1]); } catch (Exception ex) { player.sendMessage(new TextComponent("§eNutzung: /baby max <2-32>")); return; }
                if (max < babyData.getStringList("room.members").size() || max < 2 || max > 32) {
                    player.sendMessage(new TextComponent("§cDie Spielerzahl muss zwischen 2 und 32 liegen und darf nicht kleiner als die aktuelle Belegung sein.")); return;
                }
                babyData.set("room.max", max); saveBabyState();
                player.sendMessage(new TextComponent("§aMaximale Spielerzahl: §e" + max));
                return;
            }
            if ("leave".equals(action)) {
                if (!isBabyMember(id)) { player.sendMessage(new TextComponent("§cDu bist in keiner BABY-Runde.")); return; }
                removeBabyMember(id);
                ServerInfo lobby = getProxy().getServerInfo(lobbyServer);
                if (lobby != null) player.connect(lobby);
                return;
            }
            player.sendMessage(new TextComponent("§cUnbekannter BABY-Befehl. Nutze /baby."));
        }
    }


    private void sendCrossTeleport(Server server, UUID traveler, UUID destination) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF("TPA_TELEPORT"); out.writeUTF(traveler.toString()); out.writeUTF(destination.toString()); out.flush();
            server.sendData(channel, bytes.toByteArray());
        } catch (IOException ex) { getLogger().log(Level.WARNING, "Could not finish cross-server teleport.", ex); }
    }

    private void saveFriends() {
        if (friendsData == null || friendsFile == null) return;
        try { ConfigurationProvider.getProvider(YamlConfiguration.class).save(friendsData, friendsFile); }
        catch (IOException ex) { getLogger().log(Level.SEVERE, "Could not save friends data.", ex); }
    }

    private List<String> friendIds(UUID player) {
        return new ArrayList<>(friendsData.getStringList("friends." + player));
    }

    private String storedFriendName(UUID uuid) {
        ProxiedPlayer online = getProxy().getPlayer(uuid);
        if (online != null) return online.getName();
        return friendsData.getString("names." + uuid, uuid.toString().substring(0, 8));
    }

    private void announceFriendJoin(ProxiedPlayer player) {
        friendsData.set("names." + player.getUniqueId(), player.getName());
        saveFriends();
        List<String> ids = friendIds(player.getUniqueId());
        List<String> onlineNames = new ArrayList<>();
        for (String raw : ids) {
            try {
                ProxiedPlayer friend = getProxy().getPlayer(UUID.fromString(raw));
                if (friend != null) {
                    onlineNames.add(friend.getName());
                    friend.sendMessage(new TextComponent("§d(Friends) §f" + player.getName() + " ist jetzt online."));
                }
            } catch (IllegalArgumentException ignored) { }
        }
        player.sendMessage(new TextComponent("§d(Friends) §f" + onlineNames.size() + "/" + ids.size()
                + " Freunden online" + (onlineNames.isEmpty() ? "." : ": §a" + String.join("§7, §a", onlineNames))));
    }

    private final class FriendCommand extends Command {
        private FriendCommand() { super("friend", "", "friends", "freund", "freunde"); }

        @Override public void execute(CommandSender sender, String[] args) {
            if (!(sender instanceof ProxiedPlayer player)) {
                sender.sendMessage(new TextComponent("§cNur Spieler können das Freundschaftssystem verwenden."));
                return;
            }
            if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
                showFriends(player);
                return;
            }
            String action = args[0].toLowerCase(Locale.ROOT);
            if (args.length != 2) {
                player.sendMessage(new TextComponent("§e/friend add <Spieler> §7| §e/friend accept <Spieler> §7| §e/friend deny <Spieler>"));
                player.sendMessage(new TextComponent("§e/friend remove <Spieler> §7| §e/friend list"));
                return;
            }
            ProxiedPlayer target = getProxy().getPlayer(args[1]);
            if (action.equals("add")) {
                if (target == null || target.equals(player)) {
                    player.sendMessage(new TextComponent("§cSpieler nicht online oder ungültig."));
                    return;
                }
                List<String> mine = friendIds(player.getUniqueId());
                if (mine.contains(target.getUniqueId().toString())) {
                    player.sendMessage(new TextComponent("§eIhr seid bereits befreundet."));
                    return;
                }
                List<String> requests = new ArrayList<>(friendsData.getStringList("requests." + target.getUniqueId()));
                if (!requests.contains(player.getUniqueId().toString())) requests.add(player.getUniqueId().toString());
                friendsData.set("requests." + target.getUniqueId(), requests);
                friendsData.set("names." + player.getUniqueId(), player.getName());
                saveFriends();
                player.sendMessage(new TextComponent("§aFreundschaftsanfrage an §f" + target.getName() + " §agesendet."));
                target.sendMessage(new TextComponent("§d(Friends) §f" + player.getName()
                        + " §7möchte mit dir befreundet sein. §a/friend accept " + player.getName()
                        + " §7oder §c/friend deny " + player.getName()));
                return;
            }
            if (action.equals("accept") || action.equals("deny")) {
                String requesterId = findPendingRequest(player.getUniqueId(), args[1]);
                if (requesterId == null) {
                    player.sendMessage(new TextComponent("§cKeine passende Freundschaftsanfrage gefunden."));
                    return;
                }
                List<String> requests = new ArrayList<>(friendsData.getStringList("requests." + player.getUniqueId()));
                requests.remove(requesterId);
                friendsData.set("requests." + player.getUniqueId(), requests);
                if (action.equals("accept")) {
                    List<String> mine = friendIds(player.getUniqueId());
                    List<String> theirs = friendIds(UUID.fromString(requesterId));
                    if (!mine.contains(requesterId)) mine.add(requesterId);
                    if (!theirs.contains(player.getUniqueId().toString())) theirs.add(player.getUniqueId().toString());
                    friendsData.set("friends." + player.getUniqueId(), mine);
                    friendsData.set("friends." + requesterId, theirs);
                    player.sendMessage(new TextComponent("§aIhr seid jetzt Freunde."));
                    ProxiedPlayer requester = getProxy().getPlayer(UUID.fromString(requesterId));
                    if (requester != null) requester.sendMessage(new TextComponent("§d(Friends) §f" + player.getName() + " §ahat deine Anfrage angenommen."));
                } else player.sendMessage(new TextComponent("§eFreundschaftsanfrage abgelehnt."));
                saveFriends();
                return;
            }
            if (action.equals("remove")) {
                if (target == null) {
                    player.sendMessage(new TextComponent("§cZum Entfernen muss der Freund online sein."));
                    return;
                }
                List<String> mine = friendIds(player.getUniqueId());
                List<String> theirs = friendIds(target.getUniqueId());
                if (!mine.remove(target.getUniqueId().toString())) {
                    player.sendMessage(new TextComponent("§cDieser Spieler ist nicht dein Freund."));
                    return;
                }
                theirs.remove(player.getUniqueId().toString());
                friendsData.set("friends." + player.getUniqueId(), mine);
                friendsData.set("friends." + target.getUniqueId(), theirs);
                saveFriends();
                player.sendMessage(new TextComponent("§e" + target.getName() + " wurde aus deiner Freundesliste entfernt."));
                target.sendMessage(new TextComponent("§e" + player.getName() + " hat dich aus der Freundesliste entfernt."));
                return;
            }
            player.sendMessage(new TextComponent("§cUnbekannte Aktion. Nutze /friend."));
        }

        private String findPendingRequest(UUID receiver, String name) {
            for (String raw : friendsData.getStringList("requests." + receiver)) {
                try {
                    UUID id = UUID.fromString(raw);
                    if (storedFriendName(id).equalsIgnoreCase(name) || id.toString().equalsIgnoreCase(name)) return raw;
                } catch (IllegalArgumentException ignored) { }
            }
            return null;
        }

        private void showFriends(ProxiedPlayer player) {
            List<String> ids = friendIds(player.getUniqueId());
            List<String> online = new ArrayList<>();
            List<String> offline = new ArrayList<>();
            for (String raw : ids) {
                try {
                    UUID id = UUID.fromString(raw);
                    ProxiedPlayer friend = getProxy().getPlayer(id);
                    if (friend == null) offline.add(storedFriendName(id));
                    else online.add(friend.getName());
                } catch (IllegalArgumentException ignored) { }
            }
            player.sendMessage(new TextComponent("§d(Friends) §f" + online.size() + "/" + ids.size() + " Freunden online."));
            player.sendMessage(new TextComponent("§aOnline: §f" + (online.isEmpty() ? "Niemand" : String.join(", ", online))));
            player.sendMessage(new TextComponent("§7Offline: §f" + (offline.isEmpty() ? "Niemand" : String.join(", ", offline))));
            List<String> requests = friendsData.getStringList("requests." + player.getUniqueId());
            player.sendMessage(new TextComponent("§eOffene Anfragen: §f" + requests.size()));
        }
    }

    private final class NetworkChatCommand extends Command {
        private final String kind;
        private NetworkChatCommand(String name) { super(name); this.kind = name; }
        @Override public void execute(CommandSender sender, String[] args) {
            if (!(sender instanceof ProxiedPlayer player)) { sender.sendMessage(new TextComponent("§cNur Spieler können diesen Befehl verwenden.")); return; }
            if (kind.equals("msg")) {
                if (args.length < 2) { player.sendMessage(new TextComponent("§e/msg <Spieler> <Nachricht>")); return; }
                ProxiedPlayer target = getProxy().getPlayer(args[0]);
                if (target == null || target.equals(player)) { player.sendMessage(new TextComponent("§cSpieler nicht online oder ungültig.")); return; }
                String message = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
                if (message.length() > 2000) { player.sendMessage(new TextComponent("§cNachricht ist zu lang.")); return; }
                deliverPrivateMessage(player, target, message);
            } else {
                if (args.length == 0) { player.sendMessage(new TextComponent("§e/r <Nachricht>")); return; }
                UUID last = lastMessaged.get(player.getUniqueId());
                ProxiedPlayer target = last == null ? null : getProxy().getPlayer(last);
                if (target == null) { player.sendMessage(new TextComponent("§cNiemandem kannst du gerade antworten.")); return; }
                deliverPrivateMessage(player, target, String.join(" ", args));
            }
        }
    }

    private void deliverPrivateMessage(ProxiedPlayer sender, ProxiedPlayer target, String message) {
        sender.sendMessage(new TextComponent("§7Du §8-> §f" + target.getName() + "§8: §f" + message));
        target.sendMessage(new TextComponent("§7" + sender.getName() + " §8-> §fDu§8: §f" + message));
        lastMessaged.put(sender.getUniqueId(), target.getUniqueId());
        lastMessaged.put(target.getUniqueId(), sender.getUniqueId());
    }

    private final class NetworkTpaCommand extends Command {
        private final String kind;
        private NetworkTpaCommand(String name) { super(name); this.kind = name; }
        @Override public void execute(CommandSender sender, String[] args) {
            if (!(sender instanceof ProxiedPlayer player)) { sender.sendMessage(new TextComponent("§cNur Spieler können diesen Befehl verwenden.")); return; }
            if (kind.equals("tpa") || kind.equals("tpahere")) {
                if (args.length != 1) { player.sendMessage(new TextComponent("§e/" + kind + " <Spieler>")); return; }
                ProxiedPlayer target = getProxy().getPlayer(args[0]);
                if (target == null || target.equals(player)) { player.sendMessage(new TextComponent("§cSpieler nicht online oder ungültig.")); return; }
                TpaRequest request = new TpaRequest(player.getUniqueId(), target.getUniqueId(), player.getName(),
                        kind.equals("tpahere"), System.currentTimeMillis() + 60000L);
                tpaRequests.put(target.getUniqueId(), request);
                player.sendMessage(new TextComponent("§aTeleportanfrage an §f" + target.getName() + " §agesendet."));
                target.sendMessage(new TextComponent("§e" + player.getName() + (request.here()
                        ? " §7möchte, dass du zu ihm kommst." : " §7möchte sich zu dir teleportieren.")));
                target.sendMessage(new TextComponent("§a/tpaccept " + player.getName() + " §7oder §c/tpdeny " + player.getName() + " §8(60 Sekunden)"));
                return;
            }
            if (args.length > 1) { player.sendMessage(new TextComponent("§e/" + kind + " [Spieler]")); return; }
            TpaRequest request = tpaRequests.get(player.getUniqueId());
            if (request == null || request.expiresAt() < System.currentTimeMillis()
                    || (args.length == 1 && !request.requesterName().equalsIgnoreCase(args[0]))) {
                player.sendMessage(new TextComponent("§cKeine passende offene Teleportanfrage."));
                return;
            }
            tpaRequests.remove(player.getUniqueId(), request);
            ProxiedPlayer requester = getProxy().getPlayer(request.requester());
            if (requester == null) { player.sendMessage(new TextComponent("§cDer anfragende Spieler ist nicht mehr online.")); return; }
            if (kind.equals("tpdeny")) {
                player.sendMessage(new TextComponent("§7Anfrage von §f" + requester.getName() + " §7abgelehnt."));
                requester.sendMessage(new TextComponent("§c" + player.getName() + " hat deine Teleportanfrage abgelehnt."));
                return;
            }
            ProxiedPlayer traveler = request.here() ? player : requester;
            ProxiedPlayer destination = request.here() ? requester : player;
            if (destination.getServer() == null || traveler.getServer() == null) {
                player.sendMessage(new TextComponent("§cSerververbindung konnte nicht ermittelt werden.")); return;
            }
            pendingTeleports.put(traveler.getUniqueId(), new PendingTeleport(traveler.getUniqueId(),
                    destination.getUniqueId(), destination.getName()));
            player.sendMessage(new TextComponent("§aTeleportanfrage angenommen."));
            requester.sendMessage(new TextComponent("§a" + player.getName() + " hat deine Anfrage angenommen."));
            if (traveler.getServer().getInfo().equals(destination.getServer().getInfo())) {
                sendCrossTeleport(traveler.getServer(), traveler.getUniqueId(), destination.getUniqueId());
                pendingTeleports.remove(traveler.getUniqueId());
            } else {
                traveler.connect(destination.getServer().getInfo());
            }
        }
    }

    private final class SyncCommand extends Command {
        private SyncCommand() { super("allinoneproxy", "allinoneproxy.sync", "allinoneproy"); }
        @Override public void execute(CommandSender sender, String[] args) {
            if (!sender.hasPermission("allinoneproxy.sync")) { sender.sendMessage(new TextComponent("§cDafür hast du keine Rechte.")); return; }
            if (args.length != 4 || !(args[0].equalsIgnoreCase("sync") || args[0].equalsIgnoreCase("synch")) || !args[1].equalsIgnoreCase("all") || !args[2].equalsIgnoreCase("from")) {
                sender.sendMessage(new TextComponent("§eNutzung: /allinoneproxy sync all from <Server>")); return;
            }
            String serverName = args[3];
            if (!allowedServers.contains(serverName.toLowerCase(Locale.ROOT))) { sender.sendMessage(new TextComponent("§cDieser Server ist nicht in allowed-servers eingetragen.")); return; }
            ServerInfo target = getProxy().getServerInfo(serverName);
            if (target == null) { sender.sendMessage(new TextComponent("§cServer '" + serverName + "' wurde im Proxy nicht gefunden.")); return; }
            if (target.getPlayers().isEmpty()) { sender.sendMessage(new TextComponent("§cAuf " + target.getName() + " ist gerade niemand online.")); return; }
            try {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream(); DataOutputStream out = new DataOutputStream(bytes);
                out.writeUTF("REQUEST_ALL"); out.flush();
                if (!target.sendData(channel, bytes.toByteArray(), false)) { sender.sendMessage(new TextComponent("§cAnfrage konnte nicht gesendet werden.")); return; }
                sender.sendMessage(new TextComponent("§aVollständige Synchronisierung von " + target.getName() + " angefordert."));
            } catch (IOException ex) { sender.sendMessage(new TextComponent("§cSync-Anfrage konnte nicht erstellt werden.")); }
        }
    }
    public PlayerDataStore getDataStore() { return dataStore; }
}
