package com.leatherclient.mod.network;

import com.leatherclient.mod.LeatherCompanionClient;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import net.minecraft.client.MinecraftClient;
import net.minecraft.text.MutableText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.lang.reflect.Type;
import java.io.InputStreamReader;
import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

// All ~1,200 lines of networking live right here. If it ain't broke, don't "clean it up" into 15 abstractions.
public class LeatherNetworkClient {

    private static final String LEATHER_NOTICE = "Licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt).";

    private static final Gson GSON = new Gson();
    private static LeatherNetworkClient instance;
    private String mcName;
    private volatile boolean connected = false;
    private volatile int sseGen = 0;
    private volatile java.net.HttpURLConnection sseConn;
    private volatile int heartbeatFails = 0;
    private int reconnectAttempts = 0;
    private final java.util.concurrent.atomic.AtomicBoolean reconnecting = new java.util.concurrent.atomic.AtomicBoolean(false);
    private Thread sseThread;
    private boolean partyChatMode = false;
    
    // Live data stores (thread-safe)
    private volatile CopyOnWriteArrayList<FriendData> friends = new CopyOnWriteArrayList<>();
    private volatile CopyOnWriteArrayList<LeatherUserData> leatherUsers = new CopyOnWriteArrayList<>();
    private volatile java.util.Map<String, LeatherUserData> leatherUsersMap = new java.util.concurrent.ConcurrentHashMap<>();
    // Public /user/<name> cache: badges/capes stay correct even if lobby presence is stale, missing,
    // or the two players joined the same server through different aliases/ports.
    private final java.util.Map<String, LeatherUserData> publicUsers = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, Long> publicFetchAt = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, Long> publicNegativeAt = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> publicFetchInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final java.util.Map<String, Integer> publicVariant = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ExecutorService publicExecutor = java.util.concurrent.Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "Leather-PublicGet");
        t.setDaemon(true);
        return t;
    });
    private static final long PUBLIC_NOT_FOUND_MS = 60_000L;
    private volatile java.util.Map<String, String> badgeColorMap;
    private volatile long badgeColorsRequestedAt;
    private final java.util.concurrent.atomic.AtomicLong syncSeq = new java.util.concurrent.atomic.AtomicLong();
    private volatile int serverPushGen;
    private volatile CopyOnWriteArrayList<MessageData> currentMessages = new CopyOnWriteArrayList<>();
    private final java.util.Map<String, InboxEntry> inbox = new java.util.concurrent.ConcurrentHashMap<>();
    private String currentDmTarget = null;
    private volatile ProfileData profile = null;
    private volatile PartyData party = null;

    // Cosmetic locker data (owned capes/badges + catalogues), fetched lazily by the Profile tab.
    private volatile List<String> ownedCapes = new CopyOnWriteArrayList<>();
    private volatile List<String> ownedBadges = new CopyOnWriteArrayList<>();
    private volatile List<BadgeData> badgeCatalog = new CopyOnWriteArrayList<>();
    private volatile java.util.Map<String, String> capeNames = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean cosmeticsLoaded = false;
    private volatile long cosmeticsFetchedAt = 0L;

    private String savedAuthToken = null;
    private static final String BASE_URL = System.getProperty("leather.api", "https://api.leatherclient.net") + "/api";

    // Data classes
    public static class JsonPacket {
        public String action;
        public JsonElement data;
        public String target;
    }

    public static class SyncData {
        public ProfileData profile;
        public List<FriendData> friends;
        public List<LeatherUserData> users;
        public PartyData party;
    }

    public static class PartyMemberData {
        public String mcName;
        public boolean online;
        public String serverId;
    }

    public static class PartyInviteData {
        public String partyId;
        public String from;
    }

    public static class PartyData {
        public String partyId;
        public boolean isLeader;
        public String leaderName;
        public List<PartyMemberData> members;
        public List<PartyInviteData> invites;
    }

    public static class FriendData {
        public String identityKey;
        public String name;
        public String accountType;
        public boolean online;
        public int status;
        public boolean incoming; // pending request sent TO us (status 0)
        public boolean outgoing; // pending request WE sent
        public String serverId;  // server they're currently on (empty if none/unknown)
        public boolean discordPublic;
        public String discordName;
        public String discordId;
        public String discordAvatar;
    }

    public static class LeatherUserData {
        public String identityKey;
        public String name;
        public String accountType;
        public boolean isFriend;
        public boolean discordPublic;
        public String discordName;
        public String discordId;
        public String discordAvatar;
        public String equippedBackPaper;
        public String badgeType;   // equipped badge id from the server (default, plus, dev, founder, ...)
        public String badgeColor;  // that badge's colour, "#RRGGBB"
    }

    public static class MessageData {
        public String sender;
        public String receiver;
        public String content;
        public long timestamp;
    }

    public static class AccountChoice {
        public String identityKey;
        public String name;
        public String accountType;
    }

    public static class InboxEntry {
        public String sender;
        public String identityKey;
        public String displayName;
        public String accountType;
        public String lastMessage;
        public long timestamp;
        public int unreadCount;
    }

    public static class ProfileData {
        public String name;
        public String accountType;
        public String discordUsername;
        public String discordId;
        public String discordAvatar;
        public String rank;
        public String role;
        public String equippedBackPaper;
        public String badgeType;
        public String badgeColor;
        public boolean discordPublic;
        public boolean friendsOnlyMessages;
    }

    public static class BadgeData {
        public String id;
        public String name;
        public String description;
        public String color;
        public String fillUrl;
        public String outlineUrl;
    }

    public static String getLocalPlayerUsername() {
        try {
            MinecraftClient client = MinecraftClient.getInstance();
            if (client != null && client.getSession() != null) {
                String username = client.getSession().getUsername();
                if (username != null && !username.isEmpty()) return username;
            }
        } catch (Throwable ignored) {
            // 1.8.9 falls through to its field-based compatibility path below.
        }
        try {
            Object mc = com.leatherclient.bridge.RenderCompat.getMinecraft();
            if (mc != null) {
                java.lang.reflect.Field fSession = com.leatherclient.bridge.EntityCompat.findField(mc.getClass(), "field_3808", "session", "field_71449_j");
                if (fSession != null) {
                    Object session = fSession.get(mc);
                    if (session != null) {
                        for (java.lang.reflect.Method m : session.getClass().getMethods()) {
                            if (m.getParameterTypes().length == 0 && (m.getName().equals("method_5583") || m.getName().equalsIgnoreCase("getUsername"))) {
                                Object u = m.invoke(session);
                                if (u != null && !u.toString().isEmpty()) return u.toString();
                            }
                        }
                        java.lang.reflect.Field fUser = com.leatherclient.bridge.EntityCompat.findField(session.getClass(), "field_1047", "username");
                        if (fUser != null) {
                            Object u = fUser.get(session);
                            if (u != null && !u.toString().isEmpty()) return u.toString();
                        }
                    }
                }
            }
        } catch (Throwable ignored) {}
        return "OfflinePlayer";
    }

    public LeatherNetworkClient() {
        this.mcName = getLocalPlayerUsername();
    }

    public static void init() {
        if (instance == null) {
            Thread authThread = new Thread(() -> {
                LeatherCompanionClient.LOGGER.info("Leather Network init triggered! Checking for token...");
                try {
                    // Create the client immediately so public profile lookups work even before the token arrives.
                    instance = new LeatherNetworkClient();
                    instance.requestBadgeColors();
                    String authToken = System.getProperty("leather.token");
                    
                    // Wait for the launcher's .leather_token (written async at launch). Poll quickly for the first
                    // 15s, then slower for up to ~5 minutes so a slow launcher no longer kills presence for the session.
                    int attempt = 0;
                    while (authToken == null || authToken.isEmpty() || authToken.equals("NONE")) {
                        java.util.List<java.io.File> tokenCandidates = new java.util.ArrayList<>();
                        tokenCandidates.add(new java.io.File(".leather_token"));
                        tokenCandidates.add(new java.io.File(System.getProperty("user.dir", "."), ".leather_token"));
                        
                        String root = System.getProperty("leather.root");
                        if (root != null && !root.isEmpty()) {
                            tokenCandidates.add(new java.io.File(root, ".leather_token"));
                        }
                        
                        try {
                            Object mc = com.leatherclient.bridge.RenderCompat.getMinecraft();
                            if (mc != null) {
                                java.lang.reflect.Field fDir = com.leatherclient.bridge.EntityCompat.findField(mc.getClass(), "field_3812", "runDirectory", "gameDir", "field_1720");
                                if (fDir != null) {
                                    Object dir = fDir.get(mc);
                                    if (dir instanceof java.io.File) {
                                        tokenCandidates.add(new java.io.File((java.io.File) dir, ".leather_token"));
                                    }
                                }
                            }
                        } catch (Throwable ignored) {}

                        for (java.io.File tf : tokenCandidates) {
                            if (tf != null && tf.exists() && tf.length() > 0) {
                                try {
                                    authToken = new String(java.nio.file.Files.readAllBytes(tf.toPath())).trim();
                                    if (!authToken.isEmpty() && !authToken.equals("NONE")) {
                                        LeatherCompanionClient.LOGGER.info("Found game auth token at " + tf.getAbsolutePath());
                                        try { java.nio.file.Files.deleteIfExists(tf.toPath()); } catch (Throwable ignored) {}
                                        break;
                                    }
                                } catch (Throwable ignored) {}
                            }
                        }

                        if (authToken != null && !authToken.isEmpty() && !authToken.equals("NONE")) break;
                        if (attempt == 15) {
                            LeatherCompanionClient.LOGGER.warn("No auth token yet - still waiting for the launcher...");
                        }
                        if (attempt++ >= 300) {
                            LeatherCompanionClient.LOGGER.warn("No auth token provided by launcher - not connecting to Leather Network.");
                            return;
                        }
                        try { Thread.sleep(attempt < 15 ? 1000 : 2000); } catch (InterruptedException ignored) { return; }
                    }

                    instance.savedAuthToken = authToken;
                    instance.mcName = getLocalPlayerUsername();
                    instance.connectSSE();
                    instance.startPartyHeartbeat();
                    instance.startAuthHeartbeat();
                } catch (Throwable t) {
                    LeatherCompanionClient.LOGGER.error("CRITICAL ERROR inside LeatherNetworkClient thread!", t);
                }
            }, "Leather-Auth-Thread");
            authThread.setDaemon(true);
            authThread.start();
        }
    }

    public static LeatherNetworkClient getInstance() {
        return instance;
    }

    private void startPartyHeartbeat() {
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(15_000);
                } catch (InterruptedException e) {
                    return;
                }
                if (party != null && party.partyId != null) {
                    postAsync("/party/heartbeat", null);
                }
            }
        }, "Leather-Party-Heartbeat-Thread");
        t.setDaemon(true);
        t.start();
    }

    private void startAuthHeartbeat() {
        Thread t = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(5_000);
                } catch (InterruptedException e) {
                    return;
                }
                if (!connected) { heartbeatFails = 0; continue; }
                JsonObject hb = new JsonObject();
                hb.addProperty("serverId", currentServerId);
                postAsync("/auth/heartbeat", hb, ok -> {
                    if (ok) { heartbeatFails = 0; return; }
                    // The stream can die silently (NAT/tunnel idle drop) with no read ever failing, so a run of
                    // failed heartbeats is the only sign. Cut the stream so the SSE thread reconnects.
                    if (++heartbeatFails >= 3 && connected) {
                        heartbeatFails = 0;
                        LeatherCompanionClient.LOGGER.warn("Leather Network heartbeats failing - dropping the stream to reconnect");
                        java.net.HttpURLConnection c = sseConn;
                        if (c != null) c.disconnect();
                    }
                });
            }
        }, "Leather-Auth-Heartbeat-Thread");
        t.setDaemon(true);
        t.start();
    }

    private void scheduleReconnect() {
        this.connected = false;
        if (!reconnecting.compareAndSet(false, true)) return; // one pending reconnect at a time
        final long delay = Math.min(30_000L, 2_000L << Math.min(reconnectAttempts++, 4));
        new Thread(() -> {
            try { Thread.sleep(delay); } catch (InterruptedException e) {}
            reconnecting.set(false);
            LeatherCompanionClient.LOGGER.info("Attempting to reconnect to Leather Network...");
            if (instance != null) {
                instance.connectSSE();
            }
        }, "Leather-Reconnect-Thread").start();
    }

    private void connectSSE() {
        final int gen = ++sseGen;
        if (sseThread != null) {
            sseThread.interrupt();
        }
        java.net.HttpURLConnection old = sseConn;
        if (old != null) old.disconnect();

        sseThread = new Thread(() -> {
            java.net.HttpURLConnection conn = null;
            try {
                java.net.URL url = new java.net.URL(BASE_URL + "/stream");
                conn = (java.net.HttpURLConnection) url.openConnection();
                sseConn = conn;
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "LeatherCompanion/2.4");
                conn.setRequestProperty("X-MC-Name", mcName);
                conn.setRequestProperty("X-Game-Token", savedAuthToken);
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(0);

                int status = conn.getResponseCode();
                if (status == 200) {
                    this.connected = true;
                    this.reconnectAttempts = 0;
                    this.heartbeatFails = 0;
                    LeatherCompanionClient.LOGGER.info("Connected to Leather Network! (SSE Protocol)");

                    if (pendingAuthServerId != null) {
                        String queued = pendingAuthServerId;
                        pendingAuthServerId = null;
                        doAuthJoin(queued);
                    }

                    requestAllData();
                    serverPushGen++;
                    pushServerPresence(serverPushGen, 0);

                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                        String line;
                        while ((line = reader.readLine()) != null && !Thread.currentThread().isInterrupted()) {
                            if (line.startsWith("data: ")) {
                                String jsonStr = line.substring(6);
                                handleMessage(jsonStr);
                            }
                        }
                    }
                } else {
                    LeatherCompanionClient.LOGGER.error("Failed to connect to SSE stream. HTTP " + status);
                }
            } catch (Exception e) {
                if (!(e instanceof InterruptedException) && gen == sseGen) {
                    LeatherCompanionClient.LOGGER.error("SSE Connection Error", e);
                }
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }

            // A newer connection replaced this one on purpose; its death must not flip the state or queue a
            // second reconnect on top of the live one.
            if (gen != sseGen) return;
            this.connected = false;
            LeatherCompanionClient.LOGGER.warn("Disconnected from Leather Network!");
            scheduleReconnect();

        }, "Leather-SSE-Thread");
        sseThread.setDaemon(true);
        sseThread.start();
    }

    private void handleMessage(String message) {
        try {
            JsonPacket packet = GSON.fromJson(message, JsonPacket.class);
            if (packet == null || packet.action == null) return;
            
            boolean needsRefresh = false;
            boolean needsFriendRefresh = false;

            switch (packet.action) {
                case "LOGIN_SUCCESS":
                    LeatherCompanionClient.LOGGER.info("Successfully authenticated with Leather Network.");
                    break;
                    
                case "USER_STATUS":
                    needsRefresh = true;
                    break;

                case "USER_EQUIP": {
                    com.google.gson.JsonObject eo = packet.data.getAsJsonObject();
                    String who = eo.has("mcName") && !eo.get("mcName").isJsonNull() ? eo.get("mcName").getAsString() : null;
                    if (who == null) break;
                    String cape = eo.has("equippedBackPaper") && !eo.get("equippedBackPaper").isJsonNull() ? eo.get("equippedBackPaper").getAsString() : null;
                    String badge = eo.has("badgeType") && !eo.get("badgeType").isJsonNull() ? eo.get("badgeType").getAsString() : null;
                    String color = eo.has("badgeColor") && !eo.get("badgeColor").isJsonNull() ? eo.get("badgeColor").getAsString() : null;
                    boolean hasCape = eo.has("equippedBackPaper");
                    applyEquipUpdate(who, hasCape, cape, badge, color);
                    break;
                }

                    
                case "USER_SKIN": {
                    com.google.gson.JsonObject so = packet.data.getAsJsonObject();
                    String who = so.has("mcName") && !so.get("mcName").isJsonNull() ? so.get("mcName").getAsString() : null;
                    String at = so.has("accountType") && !so.get("accountType").isJsonNull() ? so.get("accountType").getAsString() : null;
                    if (who != null) SkinManager.invalidate(who, at);
                    break;
                }

                case "MSG":
                    JsonObject msgObj = packet.data.getAsJsonObject();
                    MessageData m = new MessageData();
                    m.sender = msgObj.get("sender").getAsString();
                    m.content = msgObj.get("content").getAsString();
                    m.receiver = mcName;
                    m.timestamp = System.currentTimeMillis();
                    boolean viewingThisChat = m.sender.equals(currentDmTarget);
                    if (viewingThisChat) {
                        currentMessages.add(m);
                    }
                    InboxEntry entry = inbox.computeIfAbsent(m.sender, k -> new InboxEntry());
                    entry.sender = m.sender;
                    if (entry.displayName == null || entry.displayName.equalsIgnoreCase(m.sender)) entry.displayName = displayNameForKey(m.sender);
                    entry.lastMessage = m.content;
                    entry.timestamp = m.timestamp;
                    if (!viewingThisChat) entry.unreadCount++;
                    showMessageNotification(m.sender, m.content);
                    break;

                case "FRIEND_REQ_IN":
                    needsFriendRefresh = true;
                    break;

                case "PARTY_INVITE": {
                    needsRefresh = true;
                    JsonObject piObj = packet.data.getAsJsonObject();
                    showPartyInviteNotification(piObj.get("from").getAsString(), piObj.get("partyId").getAsString());
                    break;
                }

                case "PARTY_UPDATE":
                    needsRefresh = true;
                    break;

                case "PARTY_SERVER_CHANGE": {
                    JsonObject scObj = packet.data.getAsJsonObject();
                    String who = scObj.get("mcName").getAsString();
                    MinecraftClient client = MinecraftClient.getInstance();
                    if (client.player != null) {
                        com.leatherclient.bridge.TextCompat.chatLine("[Party] " + who + " joined a different server.");
                    }
                    needsRefresh = true;
                    break;
                }

                case "PARTY_CHAT": {
                    JsonObject pcObj = packet.data.getAsJsonObject();
                    String from = pcObj.get("from").getAsString();
                    String content = pcObj.get("content").getAsString();
                    MinecraftClient client = MinecraftClient.getInstance();
                    if (client.player != null) {
                        com.leatherclient.bridge.TextCompat.chatLine("[Party] " + from + ": " + content);
                    }
                    break;
                }

                case "ERROR":
                    LeatherCompanionClient.LOGGER.error("Leather Network Error: " + packet.data.getAsString());
                    break;
            }

            if (needsRefresh || needsFriendRefresh) {
                requestAllData();
                if (needsRefresh) requestAllDataSoon();
            }

        } catch (Exception e) {
            LeatherCompanionClient.LOGGER.error("Error parsing JSON network message: " + message, e);
        }
    }

    private void postAsync(String endpoint, JsonObject body) {
        postAsync(endpoint, body, null);
    }

    private void postAsync(String endpoint, JsonObject body, java.util.function.Consumer<Boolean> onDone) {
        if (!connected) {
            if (onDone != null) onDone.accept(false);
            return;
        }

        new Thread(() -> {
            boolean success = false;
            java.net.HttpURLConnection conn = null;
            try {
                java.net.URL url = new java.net.URL(BASE_URL + endpoint);
                conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("User-Agent", "LeatherCompanion/2.4");
                conn.setRequestProperty("X-MC-Name", mcName);
                conn.setRequestProperty("X-Game-Token", savedAuthToken);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);

                String payload = body != null ? body.toString() : "{}";
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    os.write(payload.getBytes("UTF-8"));
                }

                int code = conn.getResponseCode();
                success = code >= 200 && code < 300;
            } catch (Exception ex) {
                LeatherCompanionClient.LOGGER.error("Failed to post to " + endpoint, ex);
            } finally {
                if (conn != null) conn.disconnect();
            }

            if (onDone != null) {
                onDone.accept(success);
            }
        }, "Leather-PostAsync-Thread").start();
    }

    // Like postAsync, but on failure also passes the server's {"error": "..."} text (null if there wasn't one).
    private void postAsyncResult(String endpoint, JsonObject body, java.util.function.BiConsumer<Boolean, String> onDone) {
        if (!connected) {
            onDone.accept(false, "Not connected to Leather Network");
            return;
        }
        new Thread(() -> {
            boolean success = false;
            String error = null;
            java.net.HttpURLConnection conn = null;
            try {
                java.net.URL url = new java.net.URL(BASE_URL + endpoint);
                conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("User-Agent", "LeatherCompanion/2.4");
                conn.setRequestProperty("X-MC-Name", mcName);
                conn.setRequestProperty("X-Game-Token", savedAuthToken);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setDoOutput(true);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                try (java.io.OutputStream os = conn.getOutputStream()) {
                    os.write((body != null ? body.toString() : "{}").getBytes("UTF-8"));
                }
                int code = conn.getResponseCode();
                success = code >= 200 && code < 300;
                if (!success) {
                    try (java.io.InputStream es = conn.getErrorStream()) {
                        if (es != null) {
                            JsonObject o = GSON.fromJson(new String(es.readAllBytes(), "UTF-8"), JsonObject.class);
                            if (o != null && o.has("error")) error = o.get("error").getAsString();
                        }
                    } catch (Exception ignored) {}
                }
            } catch (Exception ex) {
                LeatherCompanionClient.LOGGER.error("Failed to post to " + endpoint, ex);
            } finally {
                if (conn != null) conn.disconnect();
            }
            onDone.accept(success, error);
        }, "Leather-PostAsync-Thread").start();
    }

    private void getAsync(String endpoint, java.util.function.Consumer<String> onBody) {
        if (!connected) return;
        new Thread(() -> {
            java.net.HttpURLConnection conn = null;
            try {
                java.net.URL url = new java.net.URL(BASE_URL + endpoint);
                conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "LeatherCompanion/2.4");
                conn.setRequestProperty("X-MC-Name", mcName);
                conn.setRequestProperty("X-Game-Token", savedAuthToken);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);

                if (conn.getResponseCode() == 200) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            sb.append(line);
                        }
                        if (onBody != null) {
                            onBody.accept(sb.toString());
                        }
                    }
                }
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed GET to " + endpoint, e);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }, "Leather-GetAsync-Thread").start();
    }

    private void getPublicAsync(String endpoint, java.util.function.Consumer<String> onBody) {
        getPublicAsync(endpoint, onBody, null);
    }

    private void getPublicAsync(String endpoint, java.util.function.Consumer<String> onBody, java.util.function.IntConsumer onFail) {
        publicExecutor.execute(() -> {
            java.net.HttpURLConnection conn = null;
            try {
                java.net.URL url = new java.net.URL(BASE_URL + endpoint);
                conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "LeatherCompanion/2.4");
                if (mcName != null) conn.setRequestProperty("X-MC-Name", mcName);
                if (savedAuthToken != null) conn.setRequestProperty("X-Game-Token", savedAuthToken);
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(8000);
                int code = conn.getResponseCode();
                if (code == 200) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"))) {
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) sb.append(line);
                        if (onBody != null) onBody.accept(sb.toString());
                    }
                } else {
                    if (code >= 500) LeatherCompanionClient.LOGGER.warn("Public GET " + endpoint + " failed: HTTP " + code);
                    if (onFail != null) onFail.accept(code);
                }
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.warn("Public GET " + endpoint + " failed: " + e);
                if (onFail != null) onFail.accept(0);
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private void requestBadgeColors() {
        long now = System.currentTimeMillis();
        if (now - badgeColorsRequestedAt < 10_000L) return;
        badgeColorsRequestedAt = now;
        getPublicAsync("/badges", body -> {
            try {
                JsonElement root = GSON.fromJson(body, JsonElement.class);
                if (root == null || !root.isJsonArray()) return;
                java.util.Map<String, String> map = new java.util.concurrent.ConcurrentHashMap<>();
                for (JsonElement e : root.getAsJsonArray()) {
                    if (!e.isJsonObject()) continue;
                    JsonObject o = e.getAsJsonObject();
                    if (o.has("id") && o.has("color") && !o.get("id").isJsonNull() && !o.get("color").isJsonNull()) {
                        map.put(o.get("id").getAsString().toLowerCase(java.util.Locale.ROOT), o.get("color").getAsString());
                    }
                }
                if (map.isEmpty()) return;
                badgeColorMap = map;
                for (LeatherUserData u : publicUsers.values()) {
                    if (u.badgeColor == null && u.badgeType != null) u.badgeColor = map.get(u.badgeType.toLowerCase(java.util.Locale.ROOT));
                }
                for (LeatherUserData u : leatherUsers) {
                    if (u.badgeColor == null && u.badgeType != null) u.badgeColor = map.get(u.badgeType.toLowerCase(java.util.Locale.ROOT));
                }
                ProfileData p = profile;
                if (p != null && p.badgeColor == null && p.badgeType != null) {
                    p.badgeColor = map.get(p.badgeType.toLowerCase(java.util.Locale.ROOT));
                }
                com.leatherclient.mod.util.NametagBadge.invalidateAll();
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse badge colours", e);
            }
        });
    }

    private String badgeColorFor(String badgeType) {
        if (badgeType == null || badgeType.isEmpty()) return null;
        java.util.Map<String, String> map = badgeColorMap;
        if (map == null) {
            requestBadgeColors();
            return null;
        }
        String color = map.get(badgeType.toLowerCase(java.util.Locale.ROOT));
        if (color == null) requestBadgeColors();
        return color;
    }

    private void requestPublicUser(String rawName, String key, long minIntervalMs) {
        long now = System.currentTimeMillis();
        Long at = publicFetchAt.get(key);
        if (at != null && now - at < minIntervalMs) return;
        Long neg = publicNegativeAt.get(key);
        if (neg != null && now - neg < PUBLIC_NOT_FOUND_MS) return;
        if (key == null || key.isEmpty()) return;
        if (!publicFetchInFlight.add(key)) return;
        publicFetchAt.put(key, now);
        int variant = publicVariant.getOrDefault(key, 0);
        String hintedType = null;
        LeatherUserData known = publicUsers.get(key);
        if (known != null && known.accountType != null) hintedType = known.accountType;
        if (hintedType == null) {
            LeatherUserData lobby = leatherUsersMap.get(key);
            if (lobby != null && lobby.accountType != null) hintedType = lobby.accountType;
        }
        String query = null;
        if (variant == 0 && hintedType != null) {
            query = hintedType.equalsIgnoreCase("msa") || hintedType.equalsIgnoreCase("microsoft") ? "msa" : "cracked";
        } else if (variant == 1) {
            query = "cracked";
        } else if (variant == 2) {
            query = "msa";
        }
        final String path;
        try {
            String encoded = java.net.URLEncoder.encode(rawName, "UTF-8");
            path = "/user/" + encoded + (query != null ? "?account_type=" + query : "");
        } catch (Exception e) {
            publicFetchInFlight.remove(key);
            return;
        }
        getPublicAsync(path, body -> {
            publicFetchInFlight.remove(key);
            try {
                JsonObject o = GSON.fromJson(body, JsonObject.class);
                if (o == null) {
                    failPublicUser(key, minIntervalMs, 0);
                    return;
                }
                String resolvedName = o.has("mcName") && !o.get("mcName").isJsonNull() ? o.get("mcName").getAsString() : rawName;
                String accountType = o.has("accountType") && !o.get("accountType").isJsonNull() ? o.get("accountType").getAsString() : null;
                String cape = o.has("equippedBackPaper") && !o.get("equippedBackPaper").isJsonNull() ? o.get("equippedBackPaper").getAsString() : null;
                String badge = o.has("equippedBadge") && !o.get("equippedBadge").isJsonNull() ? o.get("equippedBadge").getAsString() : null;
                LeatherUserData u = publicUsers.computeIfAbsent(key, k -> new LeatherUserData());
                u.name = resolvedName;
                if (accountType != null) u.accountType = accountType;
                if (o.has("equippedBackPaper")) u.equippedBackPaper = cape;
                if (badge != null) {
                    u.badgeType = badge;
                    String resolved = badgeColorFor(badge);
                    if (resolved != null) u.badgeColor = resolved;
                }
                if (u.badgeColor == null && u.badgeType != null) {
                    String resolved = badgeColorFor(u.badgeType);
                    if (resolved != null) u.badgeColor = resolved;
                }
                publicNegativeAt.remove(key);
                publicVariant.remove(key);
                com.leatherclient.mod.util.NametagBadge.invalidateAll();
                if (cape != null && !cape.isEmpty() && !"none".equalsIgnoreCase(cape)) {
                    com.leatherclient.mod.api.LeatherApi.getCapeTexture(cape);
                }
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse public user " + rawName, e);
                failPublicUser(key, minIntervalMs, 0);
            }
        }, code -> failPublicUser(key, minIntervalMs, code));
    }

    private void failPublicUser(String key, long minIntervalMs, int code) {
        publicFetchInFlight.remove(key);
        long now = System.currentTimeMillis();
        if (code == 0 || code >= 500 || code == 429) {
            // Transient failure: retry soon instead of poisoning the negative cache.
            publicFetchAt.put(key, now - minIntervalMs + 5_000L);
            return;
        }
        int next = publicVariant.getOrDefault(key, 0) + 1;
        if (next >= 3) {
            publicVariant.remove(key);
            publicNegativeAt.put(key, now);
        } else {
            publicVariant.put(key, next);
            publicFetchAt.put(key, now - minIntervalMs + 500L);
        }
    }

    private void notifyAction(String successMessage, String failureMessage, boolean success) {
        feedback(success ? successMessage : failureMessage, success);
    }

    // Confirmation/error for any user action. Always a popup (visible over the menu and in game); also a chat line
    // when you're in a world with no screen open, so it stays in the chat log.
    public static void feedback(String message, boolean ok) {
        com.leatherclient.mod.hud.Toasts.push("Leather", ok ? 0xFF22C55E : 0xFFEF4444, ok ? "Done" : "Failed", message, null, null, null);
        chatFeedback(message, ok);
    }

    // The same message in chat only, for actions that don't need a popup.
    public static void chatFeedback(String message, boolean ok) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null) return;
        client.execute(() -> {
            if (client.player == null || client.currentScreen != null) return;
            client.inGameHud.getChatHud().addMessage(
                com.leatherclient.bridge.TextCompat.literal("[Leather] ").setStyle(Style.EMPTY.withColor(Formatting.GOLD))
                    .append(com.leatherclient.bridge.TextCompat.literal(message).setStyle(Style.EMPTY.withColor(ok ? Formatting.GREEN : Formatting.RED)))
            );
        });
    }

    private volatile String currentServerId = "";
    public String getCurrentServerId() { return currentServerId; }

    public static String normalizeServerId(String address) {
        if (address == null) return "";
        String s = address.trim().toLowerCase(java.util.Locale.ROOT);
        if (s.startsWith("minecraft://")) s = s.substring("minecraft://".length());
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        if (s.endsWith(":25565")) s = s.substring(0, s.length() - 6);
        if (s.endsWith(".")) s = s.substring(0, s.length() - 1);
        return s;
    }

    public void setServerId(String address) {
        String normalized = normalizeServerId(address);
        boolean changed = !normalized.equals(currentServerId);
        this.currentServerId = normalized;
        if (changed) {
            this.leatherUsers = new CopyOnWriteArrayList<>();
            this.leatherUsersMap = new java.util.concurrent.ConcurrentHashMap<>();
        }
        serverPushGen++;
        pushServerPresence(serverPushGen, 0);
        requestAllData();
    }

    private void pushServerPresence(final int gen, final long delayMs) {
        if (!connected || gen != serverPushGen) return;
        Thread thread = new Thread(() -> {
            try {
                if (delayMs > 0) Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
                return;
            }
            if (!connected || gen != serverPushGen) return;
            JsonObject obj = new JsonObject();
            obj.addProperty("serverId", currentServerId);
            postAsync("/server", obj, ok -> {
                if (!ok && connected && gen == serverPushGen) {
                    long next = delayMs <= 0 ? 1000L : Math.min(30_000L, delayMs * 2);
                    pushServerPresence(gen, next);
                }
            });
        }, "Leather-Server-Presence");
        thread.setDaemon(true);
        thread.start();
    }

    public void sendMessage(String to, String message) {
        JsonObject obj = new JsonObject();
        obj.addProperty("to", to);
        obj.addProperty("content", message);
        // success shows as the message itself; only failures need telling (friends-only, blocked, rate limit...)
        postAsyncResult("/messages/send", obj, (ok, error) -> { if (!ok) feedback(error != null ? error : "Message to " + displayNameForKey(to) + " wasn't sent.", false); });
        // Show it locally right away; the server copy replaces the list on the next poll.
        if (to.equals(currentDmTarget)) {
            MessageData local = new MessageData();
            local.sender = getLocalPlayerUsername();
            local.receiver = to;
            local.content = message;
            local.timestamp = System.currentTimeMillis();
            currentMessages.add(local);
        }
        InboxEntry entry = inbox.computeIfAbsent(to, k -> new InboxEntry());
        entry.sender = to;
        entry.identityKey = to;
        if (entry.displayName == null) {
            entry.displayName = displayNameForKey(to);
            for (FriendData f : friends) {
                if (to.equals(f.identityKey) || to.equalsIgnoreCase(f.name)) { entry.displayName = f.name; break; }
            }
        }
        entry.lastMessage = message;
        entry.timestamp = System.currentTimeMillis();
    }

    public void sendPartyChat(String message) {
        JsonObject obj = new JsonObject();
        obj.addProperty("content", message);
        postAsync("/party/chat", obj);
    }
    
    private static volatile String pendingAuthServerId = null;

    public static void handleAuthRequest(String serverId) {
        if (instance != null && instance.savedAuthToken != null && !instance.savedAuthToken.isEmpty()) {
            doAuthJoin(serverId);
            return;
        }
        pendingAuthServerId = serverId;
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
            new com.leatherclient.mod.network.AuthPayloads.AuthResPayload("not_connected".getBytes(java.nio.charset.StandardCharsets.UTF_8))
        );
    }

    private static void doAuthJoin(String serverId) {
        JsonObject obj = new JsonObject();
        obj.addProperty("gameToken", instance.savedAuthToken);
        obj.addProperty("serverId", serverId);

        instance.postAsync("/auth/server_join", obj, success -> {
            if (success) {
                net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
                    new com.leatherclient.mod.network.AuthPayloads.AuthResPayload("ready".getBytes(java.nio.charset.StandardCharsets.UTF_8))
                );
            }
        });
    }

    public boolean isPartyChatMode() { return partyChatMode; }
    public void setPartyChatMode(boolean on) { this.partyChatMode = on; }

    public void setDiscordPublic(boolean pub) {
        JsonObject obj = new JsonObject();
        obj.addProperty("discordPublic", pub);
        postAsync("/profile/settings", obj, ok -> notifyAction(pub ? "Discord is now shown on your profile." : "Discord is now hidden from your profile.", "Couldn't change your Discord visibility.", ok));
    }

    public void setFriendsOnlyMessages(boolean friendsOnly) {
        JsonObject obj = new JsonObject();
        obj.addProperty("friendsOnlyMessages", friendsOnly);
        postAsync("/profile/settings", obj, ok -> notifyAction(friendsOnly ? "Only friends can message you now." : "Anyone can message you now.", "Couldn't change who can message you.", ok));
    }

    public void invitePartyMember(String target) {
        inviteToParty(target);
    }

    public void respondToPartyInvite(String partyId, boolean accept) {
        JsonObject obj = new JsonObject();
        obj.addProperty("partyId", partyId);
        obj.addProperty("accept", accept);
        postAsync("/party/respond", obj, success -> notifyAction(
            accept ? "Joined party." : "Declined party invite.",
            accept ? "Couldn't join party." : "Couldn't decline party invite.", success));
    }

    public void connectToServer(String serverAddress) {
        com.leatherclient.bridge.ConnectCompat.connect(
            MinecraftClient.getInstance().currentScreen,
            MinecraftClient.getInstance(),
            serverAddress,
            serverAddress
        );
    }

    public void requestFriends() { requestAllData(); }
    public void requestUsers() { requestAllData(); }
    public void requestProfile() { requestAllData(); }


    public List<String> getOwnedCapes() { return ownedCapes; }
    public List<String> getOwnedBadges() { return ownedBadges; }
    public List<BadgeData> getBadgeCatalog() { return badgeCatalog; }
    public boolean isCosmeticsLoaded() { return cosmeticsLoaded; }

    public String capeName(String id) {
        String name = capeNames.get(id);
        if (name != null) return name;
        if (id != null && id.matches("\\d+")) return "Back Paper #" + id;
        if (id == null) return "Cape";
        StringBuilder sb = new StringBuilder();
        for (String part : id.split("[_\\-]")) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
        }
        return sb.length() > 0 ? sb.toString() : id;
    }

    /** Catalogue + owned lists for the locker. Throttled; pass force after equipping or opening the tab. */
    public void requestCosmetics(boolean force) {
        if (!connected) return;
        long now = System.currentTimeMillis();
        if (!force && now - cosmeticsFetchedAt < 10_000L) return;
        cosmeticsFetchedAt = now;

        String who = profile != null && profile.name != null && !profile.name.isEmpty() ? profile.name : mcName;
        String type = profile != null && profile.accountType != null ? profile.accountType : null;
        final String userPath;
        try {
            userPath = "/user/" + java.net.URLEncoder.encode(who, "UTF-8")
                + (type != null ? "?account_type=" + java.net.URLEncoder.encode(type, "UTF-8") : "");
        } catch (Exception e) {
            return;
        }
        getAsync(userPath, body -> {
            try {
                JsonObject o = GSON.fromJson(body, JsonObject.class);
                if (o == null) return;
                List<String> capes = new ArrayList<>();
                if (o.has("inventory") && o.get("inventory").isJsonArray()) {
                    for (JsonElement e : o.getAsJsonArray("inventory")) capes.add(e.getAsString());
                }
                List<String> badges = new ArrayList<>();
                if (o.has("badges") && o.get("badges").isJsonArray()) {
                    for (JsonElement e : o.getAsJsonArray("badges")) badges.add(e.getAsString());
                }
                if (!badges.contains("default")) badges.add(0, "default");
                ownedCapes = new CopyOnWriteArrayList<>(capes);
                ownedBadges = new CopyOnWriteArrayList<>(badges);
                // The same response carries what the server has equipped - keep the profile in step.
                ProfileData p = profile;
                if (p != null) {
                    if (o.has("equippedBackPaper") && !o.get("equippedBackPaper").isJsonNull()) {
                        p.equippedBackPaper = o.get("equippedBackPaper").getAsString();
                    }
                    if (o.has("equippedBadge") && !o.get("equippedBadge").isJsonNull()) {
                        p.badgeType = o.get("equippedBadge").getAsString();
                    }
                }
                cosmeticsLoaded = true;
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse cosmetic inventory", e);
            }
        });

        getAsync("/badges", body -> {
            try {
                Type listType = new TypeToken<List<BadgeData>>(){}.getType();
                List<BadgeData> list = GSON.fromJson(body, listType);
                if (list != null) badgeCatalog = new CopyOnWriteArrayList<>(list);
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse badge catalogue", e);
            }
        });

        getAsync("/shop", body -> {
            try {
                JsonObject o = GSON.fromJson(body, JsonObject.class);
                if (o == null || !o.has("items") || !o.get("items").isJsonArray()) return;
                java.util.Map<String, String> names = new java.util.concurrent.ConcurrentHashMap<>();
                for (JsonElement e : o.getAsJsonArray("items")) {
                    if (!e.isJsonObject()) continue;
                    JsonObject item = e.getAsJsonObject();
                    String cat = item.has("category") ? item.get("category").getAsString() : "";
                    if (!"back-paper".equalsIgnoreCase(cat)) continue;
                    if (item.has("id") && item.has("name")) names.put(item.get("id").getAsString(), item.get("name").getAsString());
                }
                capeNames = names;
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse cape catalogue", e);
            }
        });
    }

    /** Equips a back paper, or clears it when {@code item} is null. Callback runs off the render thread. */
    // Last failed cosmetic equip from the server, drawn in the Profile tab.
    private volatile String cosmeticError;
    public String getCosmeticError() { return cosmeticError; }

    public void equipCape(String item, java.util.function.BiConsumer<Boolean, String> done) {
        com.leatherclient.mod.network.LeatherNetworkClient.ProfileData prof = profile;
        String equipped = prof != null ? prof.equippedBackPaper : null;
        boolean noneEquipped = equipped == null || equipped.isEmpty() || "none".equalsIgnoreCase(equipped);
        if (item == null ? noneEquipped : item.equals(equipped)) return;
        JsonObject o = new JsonObject();
        if (item == null) o.add("item", com.google.gson.JsonNull.INSTANCE);
        else o.addProperty("item", item);
        final ProfileData optimistic = profile;
        final String previous = optimistic != null ? optimistic.equippedBackPaper : null;
        // Optimistic: own screen updates immediately; rollback only if the server rejects it.
        if (optimistic != null) optimistic.equippedBackPaper = item;
        if (item != null && !item.isEmpty()) com.leatherclient.mod.api.LeatherApi.getCapeTexture(item);
        postAsyncResult("/user/equip", o, (ok, err) -> {
            if (ok) {
                ProfileData p = profile;
                if (p != null) p.equippedBackPaper = item;
                cosmeticError = null;
                if (done != null) done.accept(true, null);
            } else {
                ProfileData p = profile;
                if (p != null) p.equippedBackPaper = previous;
                cosmeticError = err != null ? err : "Could not equip that cape.";
                if (done != null) done.accept(false, cosmeticError);
            }
        });
    }

    /** Equips an owned badge by id ("default" clears it). Callback runs off the render thread. */
    public void equipBadge(String id, java.util.function.BiConsumer<Boolean, String> done) {
        com.leatherclient.mod.network.LeatherNetworkClient.ProfileData prof = profile;
        String current = prof != null && prof.badgeType != null ? prof.badgeType : "default";
        String target = id == null ? "default" : id;
        if (target.equals(current)) return;
        JsonObject o = new JsonObject();
        o.addProperty("badgeType", id);
        postAsyncResult("/user/equip", o, (ok, err) -> {
            if (ok) {
                ProfileData p = profile;
                if (p != null) {
                    p.badgeType = id;
                    for (BadgeData b : badgeCatalog) {
                        if (b.id != null && b.id.equals(id)) p.badgeColor = b.color;
                    }
                }
                cosmeticError = null;
                if (done != null) done.accept(true, null);
            } else {
                cosmeticError = err != null ? err : "Could not equip that badge.";
                if (done != null) done.accept(false, cosmeticError);
            }
        });
    }

    public void requestAllData() {
        if (!connected) return;
        final long seq = syncSeq.incrementAndGet();
        getAsync("/sync", body -> {
            if (seq != syncSeq.get()) return;
            try {
                SyncData data = GSON.fromJson(body, SyncData.class);
                if (data != null) {
                    if (data.profile != null) {
                        this.profile = data.profile;
                        if (data.profile.badgeColor == null && data.profile.badgeType != null) {
                            String resolved = badgeColorFor(data.profile.badgeType);
                            if (resolved != null) data.profile.badgeColor = resolved;
                        }
                    }
                    if (data.party != null) this.party = data.party;
                    if (data.friends != null) this.friends = new CopyOnWriteArrayList<>(data.friends);
                    if (data.users != null) {
                        java.util.List<LeatherUserData> mergedList = new java.util.ArrayList<>();
                        java.util.Map<String, LeatherUserData> newMap = new java.util.concurrent.ConcurrentHashMap<>();
                        long now = System.currentTimeMillis();
                        for (LeatherUserData u : data.users) {
                            if (u == null || u.name == null) continue;
                            String key = u.name.toLowerCase(java.util.Locale.ROOT);
                            if (u.badgeColor == null && u.badgeType != null) {
                                String resolved = badgeColorFor(u.badgeType);
                                if (resolved != null) u.badgeColor = resolved;
                            }
                            LeatherUserData shared = publicUsers.computeIfAbsent(key, k -> new LeatherUserData());
                            shared.name = u.name;
                            if (u.identityKey != null) shared.identityKey = u.identityKey;
                            if (u.accountType != null) shared.accountType = u.accountType;
                            shared.equippedBackPaper = u.equippedBackPaper;
                            if (u.badgeType != null) shared.badgeType = u.badgeType;
                            if (u.badgeColor != null) shared.badgeColor = u.badgeColor;
                            if (shared.badgeColor == null && shared.badgeType != null) {
                                String resolved = badgeColorFor(shared.badgeType);
                                if (resolved != null) shared.badgeColor = resolved;
                            }
                            newMap.put(key, shared);
                            mergedList.add(shared);
                            publicNegativeAt.remove(key);
                            publicFetchAt.put(key, now);
                        }
                        this.leatherUsers = new CopyOnWriteArrayList<>(mergedList);
                        this.leatherUsersMap = newMap;
                        com.leatherclient.mod.util.NametagBadge.invalidateAll();
                    }
                }
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse sync data", e);
            }
        });
    }

    // Presence arrives as a USER_STATUS broadcast and then a /sync fetch, but the backend can
    // write the presence row a moment after it broadcasts, so a single immediate fetch sometimes
    // misses the player entirely (that was the 50/50 badge). Schedule one follow-up fetch too.
    private volatile boolean followUpScheduled;
    private volatile long lastPresenceRefresh;

    public void requestAllDataSoon() {
        if (!connected || followUpScheduled) return;
        followUpScheduled = true;
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(1500);
            } catch (InterruptedException ignored) {
            }
            followUpScheduled = false;
            requestAllData();
        }, "Leather-Sync-FollowUp");
        thread.setDaemon(true);
        thread.start();
    }

    // Called from the client tick: a slow heartbeat re-sync keeps the user list fresh even when a
    // broadcast gets lost, and makes cape/badge changes on the website show up without a restart.
    public void tickPresence() {
        if (!connected) return;
        long now = System.currentTimeMillis();
        if (now - lastPresenceRefresh < 20_000) return;
        lastPresenceRefresh = now;
        requestAllData();
    }

    // A player showed up that we have no data for - pull a fresh list, throttled so a busy server
    // can't turn every nametag lookup into an HTTP request.
    public void maybeRefreshPresence() {
        if (!connected) return;
        long now = System.currentTimeMillis();
        if (now - lastPresenceRefresh < 8_000) return;
        lastPresenceRefresh = now;
        requestAllData();
    }

    public void requestMessages(String target) {
        this.currentDmTarget = target;
        this.currentMessages = new CopyOnWriteArrayList<>();
        getAsync("/messages/" + target, body -> {
            try {
                Type type = new TypeToken<List<MessageData>>(){}.getType();
                List<MessageData> list = GSON.fromJson(body, type);
                if (list != null && target.equals(this.currentDmTarget)) {
                    this.currentMessages = new CopyOnWriteArrayList<>(list);
                }
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse messages data", e);
            }
        });
    }

    // Refresh the open conversation in place (keeps the current list on screen until the reply lands).
    public void requestMessagesQuiet(String target) {
        if (target == null || !target.equals(this.currentDmTarget)) return;
        getAsync("/messages/" + target, body -> {
            try {
                Type type = new TypeToken<List<MessageData>>(){}.getType();
                List<MessageData> list = GSON.fromJson(body, type);
                if (list != null && target.equals(this.currentDmTarget)) {
                    this.currentMessages = new CopyOnWriteArrayList<>(list);
                }
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse messages data", e);
            }
        });
    }

    public void closeMessages() {
        this.currentDmTarget = null;
        this.currentMessages = new CopyOnWriteArrayList<>();
    }

    public void requestInbox() {
        getAsync("/messages", body -> {
            try {
                Type type = new TypeToken<List<InboxEntry>>(){}.getType();
                List<InboxEntry> entries = GSON.fromJson(body, type);
                if (entries == null) return;
                for (InboxEntry incoming : entries) {
                    String key = incoming.identityKey != null ? incoming.identityKey : incoming.sender;
                    InboxEntry existing = inbox.get(key);
                    incoming.sender = key;
                    inbox.put(key, incoming);
                }
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse message inbox", e);
            }
        });
    }

    public void sendFriendRequest(String name) {
        JsonObject obj = new JsonObject();
        obj.addProperty("target", name);
        postAsyncResult("/friends/add", obj, (success, error) -> notifyAction("Sent friend request to " + name + ".", error != null ? error : "Couldn't send friend request to " + name + ".", success));
    }

    public void resolveFriendTargets(String name, java.util.function.Consumer<List<AccountChoice>> onDone) {
        try {
            String encoded = java.net.URLEncoder.encode(name, "UTF-8");
            getAsync("/friends/resolve?name=" + encoded, body -> {
                Type type = new TypeToken<List<AccountChoice>>(){}.getType();
                List<AccountChoice> choices = GSON.fromJson(body, type);
                MinecraftClient.getInstance().execute(() -> onDone.accept(choices == null ? java.util.Collections.emptyList() : choices));
            });
        } catch (Exception e) {
            onDone.accept(java.util.Collections.emptyList());
        }
    }

    public void sendFriendRequest(AccountChoice choice) {
        sendFriendRequest(choice.identityKey, choice.name);
    }

    public void sendFriendRequest(String identityKey, String displayName) {
        JsonObject obj = new JsonObject();
        obj.addProperty("targetIdentity", identityKey);
        postAsyncResult("/friends/add", obj, (success, error) -> notifyAction("Sent friend request to " + displayName + ".", error != null ? error : "Couldn't send friend request to " + displayName + ".", success));
    }

    public void removeFriend(String name) {
        JsonObject obj = new JsonObject();
        obj.addProperty("target", name);
        postAsync("/friends/remove", obj, success -> notifyAction("Removed " + name + " from friends.", "Couldn't remove " + name + " from friends.", success));
    }

    public void acceptFriendRequest(String name) {
        JsonObject obj = new JsonObject();
        obj.addProperty("target", name);
        postAsync("/friends/accept", obj, success -> notifyAction("Accepted friend request from " + name + ".", "Couldn't accept friend request from " + name + ".", success));
    }

    public void declineFriendRequest(String name) {
        JsonObject obj = new JsonObject();
        obj.addProperty("target", name);
        postAsync("/friends/decline", obj, success -> notifyAction("Declined friend request from " + name + ".", "Couldn't decline friend request from " + name + ".", success));
    }

    public void inviteToParty(String target) {
        JsonObject obj = new JsonObject();
        obj.addProperty("targetMcName", target);
        postAsync("/party/invite", obj, success -> notifyAction("Invited " + target + " to party.", "Couldn't invite " + target + " to party.", success));
    }

    public void acceptPartyInvite(String partyId) {
        respondToPartyInvite(partyId, true);
    }

    public void leaveParty() {
        postAsync("/party/leave", null, success -> notifyAction("Left party.", "Couldn't leave party.", success));
    }

    public void kickPartyMember(String target) {
        JsonObject obj = new JsonObject();
        obj.addProperty("target", target);
        postAsync("/party/kick", obj, success -> notifyAction("Kicked " + target + " from party.", "Couldn't kick " + target + " from party.", success));
    }

    private volatile List<AccountChoice> blocked = new CopyOnWriteArrayList<>();
    public List<AccountChoice> getBlocked() { return blocked; }

    public void requestBlocks() {
        getAsync("/blocks", body -> {
            try {
                Type type = new TypeToken<List<AccountChoice>>(){}.getType();
                List<AccountChoice> list = GSON.fromJson(body, type);
                if (list != null) this.blocked = new CopyOnWriteArrayList<>(list);
            } catch (Exception e) {
                LeatherCompanionClient.LOGGER.error("Failed to parse blocks", e);
            }
        });
    }

    public void unblockUser(String target, String displayName) {
        JsonObject obj = new JsonObject();
        obj.addProperty("target", target);
        postAsync("/unblock", obj, success -> { notifyAction("Unblocked " + displayName + ".", "Couldn't unblock " + displayName + ".", success); requestBlocks(); });
    }

    public void reportUser(String target, String displayName, String reason) {
        JsonObject obj = new JsonObject();
        obj.addProperty("target", target);
        obj.addProperty("reason", reason);
        postAsync("/report", obj, success -> notifyAction("Reported " + displayName + ".", "Couldn't report " + displayName + ".", success));
    }

    public void blockUser(String target) {
        JsonObject obj = new JsonObject();
        obj.addProperty("target", target);
        postAsync("/block", obj, success -> notifyAction("Blocked " + target + ".", "Couldn't block " + target + ".", success));
    }

    private boolean isSocialDashboardOpen() {
        net.minecraft.client.gui.screen.Screen screen = MinecraftClient.getInstance().currentScreen;
        if (screen instanceof com.leatherclient.mod.gui.LeatherMenuScreen) {
            com.leatherclient.mod.gui.LeatherMenuScreen menu = (com.leatherclient.mod.gui.LeatherMenuScreen) screen;
            return menu.isSocialsTabActive();
        }
        return false;
    }

    private void showPartyInviteNotification(String fromName, String partyId) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || isSocialDashboardOpen()) return;

        com.leatherclient.bridge.TextCompat.notification("Party Invite", "");
    }

    // Every account has an identity key (what the server stores/sends as the sender) and a display name. For official
    // accounts they're the same string. Cracked accounts are namespaced: key = "cracked:" + lowercase(name) (see
    // localserver accountKey). Anything comparing or showing a sender must go through these, never the raw key.

    // This player's own key, or null until the profile (which says whether the account is cracked) has loaded.
    public String ownKey() {
        String me = getLocalPlayerUsername();
        ProfileData p = profile;
        if (me == null || me.isEmpty() || p == null || p.accountType == null) return null;
        return "cracked".equalsIgnoreCase(p.accountType) ? "cracked:" + me.toLowerCase() : me;
    }

    // True if a message sender is this player. Optimistic local messages carry the plain name, server ones the key.
    public boolean isOwnKey(String sender) {
        if (sender == null) return false;
        String me = getLocalPlayerUsername();
        if (me != null && sender.equalsIgnoreCase(me)) return true;
        String own = ownKey();
        return own != null && sender.equalsIgnoreCase(own);
    }

    // A readable name for an identity key: the friend's/inbox name when known (keeps the original capitalisation),
    // otherwise the key with the "cracked:" namespace removed.
    public String displayNameForKey(String key) {
        if (key == null) return "";
        for (FriendData f : friends) {
            if (f.name != null && !f.name.isEmpty() && key.equalsIgnoreCase(f.identityKey)) return f.name;
        }
        InboxEntry known = inbox.get(key);
        if (known != null && known.displayName != null && !known.displayName.isEmpty() && !known.displayName.equalsIgnoreCase(key)) return known.displayName;
        return key.regionMatches(true, 0, "cracked:", 0, 8) ? key.substring(8) : key;
    }

    private void showMessageNotification(String fromSender, String content) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null || isSocialDashboardOpen()) return;

        // fromSender is the sender's identity key. Cracked accounts ("cracked:name") show their plain name with an [O]
        // (offline) marker, matching the rest of the UI, instead of leaking the internal prefix.
        final boolean offline = fromSender != null && fromSender.regionMatches(true, 0, "cracked:", 0, 8);
        final String name = displayNameForKey(fromSender);
        com.leatherclient.mod.util.MessageAlerts.incoming("Leather", com.leatherclient.mod.util.MessageAlerts.LEATHER_COLOR, name, offline, content, null, null, name,
                () -> com.leatherclient.bridge.TextCompat.notification((offline ? "[O] " : "") + name + ": ", content));
    }

    public List<FriendData> getFriends() { return friends; }
    public List<LeatherUserData> getLeatherUsers() { return leatherUsers; }
    
    // Applies a USER_EQUIP patch to the lobby map, the public-profile cache, and (if it is us) our own profile.
    // Missing fields leave existing values alone; badge colour is derived from the catalog when the event
    // doesn't include one, so a cape-only event can never blank out someone's badge.
    private void applyEquipUpdate(String who, boolean hasCape, String cape, String badge, String color) {
        String key = who.toLowerCase(java.util.Locale.ROOT);
        LeatherUserData user = leatherUsersMap.get(key);
        applyEquipFields(user, hasCape, cape, badge, color);
        publicNegativeAt.remove(key);
        LeatherUserData pub = publicUsers.computeIfAbsent(key, k -> new LeatherUserData());
        pub.name = who;
        applyEquipFields(pub, hasCape, cape, badge, color);
        if (pub.badgeColor == null && pub.badgeType != null) {
            String resolved = badgeColorFor(pub.badgeType);
            if (resolved != null) pub.badgeColor = resolved;
        }
        ProfileData p = profile;
        if (p != null && p.name != null && p.name.equalsIgnoreCase(who)) {
            if (hasCape) p.equippedBackPaper = cape;
            if (badge != null) {
                p.badgeType = badge;
                if (color != null) p.badgeColor = color;
                else {
                    String resolved = badgeColorFor(badge);
                    if (resolved != null) p.badgeColor = resolved;
                }
            } else if (color != null) {
                p.badgeColor = color;
            }
        }
        com.leatherclient.mod.util.NametagBadge.invalidateAll();
        if (hasCape && cape != null && !cape.isEmpty() && !"none".equalsIgnoreCase(cape)) {
            com.leatherclient.mod.api.LeatherApi.getCapeTexture(cape);
        }
    }

    private void applyEquipFields(LeatherUserData u, boolean hasCape, String cape, String badge, String color) {
        if (u == null) return;
        if (hasCape) u.equippedBackPaper = cape;
        if (badge != null) {
            u.badgeType = badge;
            if (color != null) u.badgeColor = color;
            else {
                String resolved = badgeColorFor(badge);
                if (resolved != null) u.badgeColor = resolved;
            }
        } else if (color != null) {
            u.badgeColor = color;
        }
    }

    public LeatherUserData getUserData(String name) {
        if (name == null || name.isEmpty()) return null;
        String key = name.toLowerCase(java.util.Locale.ROOT);
        LeatherUserData lobby = leatherUsersMap.get(key);
        if (lobby != null) return lobby;
        LeatherUserData cached = publicUsers.get(key);
        // Missing from lobby presence: resolve/cache via the public endpoint, keeping cached profiles warm.
        requestPublicUser(name, key, cached != null ? 30_000L : 5_000L);
        return cached;
    }

    public boolean isOfflineAccount(String playerName) {
        if (playerName == null) return false;
        if (playerName.equalsIgnoreCase(mcName)) return profile != null && "cracked".equals(profile.accountType);
        for (LeatherUserData user : leatherUsers) {
            if (playerName.equalsIgnoreCase(user.name) || playerName.equalsIgnoreCase(user.identityKey)) {
                return "cracked".equals(user.accountType);
            }
        }
        return false;
    }

    public List<MessageData> getCurrentMessages() { return currentMessages; }
    public ProfileData getProfile() { return profile; }
    public PartyData getParty() { return party; }
    public List<PartyInviteData> getPartyInvites() { return party != null && party.invites != null ? party.invites : java.util.Collections.emptyList(); }
    public String getMcName() { return mcName; }
    public boolean isConnected() { return connected; }

    public List<InboxEntry> getInbox() {
        List<InboxEntry> list = new java.util.ArrayList<>(inbox.values());
        list.sort((a, b) -> Long.compare(b.timestamp, a.timestamp));
        return list;
    }

    public int getTotalUnread() {
        int total = 0;
        for (InboxEntry e : inbox.values()) total += e.unreadCount;
        return total;
    }

    public void markRead(String sender) {
        InboxEntry e = inbox.get(sender);
        if (e != null) e.unreadCount = 0;
        JsonObject obj = new JsonObject();
        obj.addProperty("target", sender);
        postAsync("/messages/read", obj);
    }
}
