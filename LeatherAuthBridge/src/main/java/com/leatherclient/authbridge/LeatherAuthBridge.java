package com.leatherclient.authbridge;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.Sound;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.NotNull;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class LeatherAuthBridge extends JavaPlugin implements Listener, PluginMessageListener {

    private final Map<UUID, String> pendingAuth = new HashMap<>();
    private final Map<UUID, Boolean> authenticated = new HashMap<>();
    // Whoever was op before login gets it back after (on success, or on quit if they never
    // finished) - deopped for the whole unauthenticated window so a stolen/cracked name with
    // prior op can't do anything with it before proving who they are.
    private final Map<UUID, Boolean> wasOp = new HashMap<>();
    private final Map<UUID, Long> authDeadline = new HashMap<>();
    private final Map<UUID, BukkitTask> actionBarTasks = new HashMap<>();
    // Where to put someone back once they're authenticated - they spend the unauthenticated
    // window parked in the sky instead of wherever they actually joined.
    private final Map<UUID, Location> preAuthLocation = new HashMap<>();
    // Issued by the backend in the server_verify response body (see extractSessionToken) and
    // carried on every heartbeat/leave call after that, so the backend can tell a real verified
    // session from someone who just knows a username and this server's (public) instance id.
    private final Map<UUID, String> sessionTokens = new HashMap<>();

    private static final int BLINDNESS_DURATION_TICKS = 20 * 60 * 30;
    private static final String OP_RESTORE_FILE = "pending-op-restore.txt";
    private static final String AUTH_CHANNEL = "leather:auth_req";
    private static final long AUTH_TIMEOUT_TICKS = 20L * 5;
    // A single auth_req can just get lost (plugin-message delivery isn't guaranteed) - resend
    // and re-wait this many times before falling back to manual login.
    private static final int MAX_AUTO_AUTH_ATTEMPTS = 5;
    private static final long HEARTBEAT_INTERVAL_TICKS = 20L * 5;
    // Hardcoded from Minecraft's public protocol version table (1.21.6 = 771). Bump
    // this if a future release renumbers it; the try/catch around the dialog call below is the
    // safety net if this is ever wrong.
    private static final int PROTOCOL_1_21_6 = 771;

    private PasswordManager passwordManager;
    private DialogAuth dialogAuth;
    private String backendUrl;
    private String serverInstanceId;
    private boolean allowVanilla;
    private boolean allowJoinIfOnOtherServer;
    private int loginTimeoutSeconds;
    private HttpClient httpClient;
    private BukkitTask heartbeatTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        backendUrl = getConfig().getString("backend-url", "https://api.leatherclient.net");
        allowVanilla = getConfig().getBoolean("allow-vanilla", true);
        allowJoinIfOnOtherServer = getConfig().getBoolean("allow-join-if-on-other-server", true);
        // Floor of 10s - a misconfigured near-zero value would instant-kick everyone who joins.
        loginTimeoutSeconds = Math.max(10, getConfig().getInt("login-timeout-seconds", 60));
        serverInstanceId = loadOrCreateServerInstanceId();
        restoreOrphanedOps();
        httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        passwordManager = new PasswordManager(this);
        dialogAuth = new DialogAuth(this, passwordManager);

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getPluginManager().registerEvents(dialogAuth, this);

        getServer().getMessenger().registerOutgoingPluginChannel(this, "leather:auth_req");
        getServer().getMessenger().registerIncomingPluginChannel(this, "leather:auth_res", this);

        heartbeatTask = Bukkit.getScheduler().runTaskTimer(this, this::sendHeartbeats, HEARTBEAT_INTERVAL_TICKS, HEARTBEAT_INTERVAL_TICKS);

        getLogger().info("Licensed under the DogeGage Source Available License v1.0 (see LICENSE.txt).");
        getLogger().info("LeatherAuthBridge enabled. server-id=" + serverInstanceId + " backend-url=" + backendUrl
            + " allow-vanilla=" + allowVanilla + " allow-join-if-on-other-server=" + allowJoinIfOnOtherServer);
    }

    @Override
    public void onDisable() {
        if (heartbeatTask != null) heartbeatTask.cancel();
    }

    // Auto-generated once per install and persisted, instead of an admin-typed name - every
    // fresh install used to default to the literal string "server", so two servers behind the
    // same backend would silently collide and never trigger allow-join-if-on-other-server.
    private String loadOrCreateServerInstanceId() {
        java.io.File file = new java.io.File(getDataFolder(), "server-id.txt");
        try {
            if (file.exists()) {
                String existing = Files.readString(file.toPath()).trim();
                if (!existing.isEmpty()) return existing;
            }
            String fresh = UUID.randomUUID().toString();
            Files.writeString(file.toPath(), fresh);
            return fresh;
        } catch (IOException e) {
            getLogger().warning("Could not read/write server-id.txt, using a temporary id for this run: " + e);
            return UUID.randomUUID().toString();
        }
    }

    // wasOp (in-memory) is how a normal restore happens, but a crash/kill mid-login wipes that
    // map along with the process while the deop it recorded was already written to disk. Run on
    // every startup so those accounts get their op back instead of staying stripped forever.
    private void restoreOrphanedOps() {
        java.io.File file = new java.io.File(getDataFolder(), OP_RESTORE_FILE);
        if (!file.exists()) return;
        try {
            for (String line : Files.readAllLines(file.toPath())) {
                line = line.trim();
                if (line.isEmpty()) continue;
                try {
                    getServer().getOfflinePlayer(UUID.fromString(line)).setOp(true);
                    getLogger().info("Restored op for " + line + " left stripped by an unexpected shutdown mid-login.");
                } catch (IllegalArgumentException ignored) {}
            }
            Files.deleteIfExists(file.toPath());
        } catch (IOException e) {
            getLogger().warning("Could not read " + OP_RESTORE_FILE + ": " + e);
        }
    }

    // Single source of truth for wasOp's on-disk mirror - called after every add/remove so the
    // file always matches who's currently deopped-for-auth.
    private void persistOpRestoreFile() {
        try {
            StringBuilder sb = new StringBuilder();
            for (UUID uuid : wasOp.keySet()) sb.append(uuid).append('\n');
            Files.writeString(new java.io.File(getDataFolder(), OP_RESTORE_FILE).toPath(), sb.toString());
        } catch (IOException e) {
            getLogger().warning("Could not persist " + OP_RESTORE_FILE + ": " + e);
        }
    }

    private void deopForAuth(Player player) {
        wasOp.put(player.getUniqueId(), true);
        player.setOp(false);
        persistOpRestoreFile();
    }

    // Called from every path that ends the unauthenticated window (success or quit) - see
    // clearAuthLockdown and onPlayerQuit.
    private void restoreOpIfNeeded(Player player) {
        if (wasOp.remove(player.getUniqueId()) != null) {
            player.setOp(true);
            persistOpRestoreFile();
        }
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();

        authenticated.put(uuid, false);

        if (player.isOp()) {
            deopForAuth(player);
        }
        player.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, BLINDNESS_DURATION_TICKS, 1, false, false));
        player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, BLINDNESS_DURATION_TICKS, 1, false, false));

        // This is what all the big auth plugins do i swear
        // Parked out of reach in the sky (in addition to the damage-cancel below) so nobody can
        // melee, arrow, or even just stumble into someone still mid-login. onPlayerMove freezes
        // them here since it reverts any unauthenticated movement back to "from".
        preAuthLocation.put(uuid, player.getLocation());
        Location sky = player.getLocation().clone();
        sky.setY(player.getWorld().getMaxHeight() - 3);
        player.teleport(sky);

        long deadline = System.currentTimeMillis() + loginTimeoutSeconds * 1000L;
        authDeadline.put(uuid, deadline);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (player.isOnline() && !authenticated.getOrDefault(uuid, false)) {
                player.kick(Component.text("Timed out waiting for login. Reconnect and try again.", NamedTextColor.RED));
            }
        }, loginTimeoutSeconds * 20L);

        String serverId = UUID.randomUUID().toString();
        pendingAuth.put(uuid, serverId);

        // Start polling for plugin channel registration over a 3-second (60-tick) window
        pollClientChannelAndAuth(player, serverId, 0);
    }

    private void pollClientChannelAndAuth(Player player, String serverId, int pollCount) {
        UUID uuid = player.getUniqueId();
        if (!player.isOnline() || authenticated.getOrDefault(uuid, false)) return;

        if (player.getListeningPluginChannels().contains(AUTH_CHANNEL)) {
            beginAutoAuth(player, serverId);
            return;
        }

        // Poll every 5 ticks for up to 60 ticks (3 seconds) to account for proxy / network lag
        if (pollCount < 12) {
            Bukkit.getScheduler().runTaskLater(this, () -> pollClientChannelAndAuth(player, serverId, pollCount + 1), 5L);
        } else {
            if (!allowVanilla) {
                player.kick(Component.text("This server requires Leather Client to join.", NamedTextColor.RED));
            } else {
                showManualLogin(player);
            }
        }
    }

    private void beginAutoAuth(Player player, String serverId) {
        attemptAutoAuth(player, serverId, 1);
    }

    private void attemptAutoAuth(Player player, String serverId, int attempt) {
        UUID uuid = player.getUniqueId();
        player.sendPluginMessage(this, "leather:auth_req", serverId.getBytes(StandardCharsets.UTF_8));

        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!player.isOnline() || authenticated.getOrDefault(uuid, false)) return;

            if (attempt < MAX_AUTO_AUTH_ATTEMPTS) {
                attemptAutoAuth(player, serverId, attempt + 1);
            } else {
                getLogger().warning("[" + player.getName() + "] auto-auth timed out after " + MAX_AUTO_AUTH_ATTEMPTS + " attempts, falling back to manual login");
                showManualLogin(player);
            }
        }, AUTH_TIMEOUT_TICKS);
    }

    private void showManualLogin(Player player) {
        UUID uuid = player.getUniqueId();
        if (authenticated.getOrDefault(uuid, false)) return;
        boolean registered = passwordManager.isRegistered(player.getName().toLowerCase());

        player.sendTitle(
            ChatColor.GOLD + "" + ChatColor.BOLD + "LEATHER NETWORK",
            registered ? ChatColor.GRAY + "Login to continue" : ChatColor.GRAY + "Register to continue",
            10, 60, 20
        );
        player.playSound(player.getLocation(), Sound.UI_TOAST_IN, 1.0f, 1.0f);

        // Real Dialog UI only for clients natively on 1.21.6+ - ViaVersion can make an older
        // client LOOK compatible enough to join, but its translation of the Dialog packets is
        // known to render broken, so anything below the real threshold gets plain text only,
        // never a half-working dialog. try/catch is the backstop if the version check is ever
        // wrong for some client.
        if (player.getProtocolVersion() >= PROTOCOL_1_21_6) {
            try {
                if (registered) dialogAuth.showLogin(player); else dialogAuth.showRegister(player);
            } catch (Exception e) {
                getLogger().warning("Dialog UI failed for [" + player.getName() + "] (protocol " + player.getProtocolVersion() + "): " + e);
            }
        }

        long remainingS = Math.max(0, (authDeadline.getOrDefault(uuid, 0L) - System.currentTimeMillis()) / 1000);
        Component command = registered
            ? Component.text("/login <password>", NamedTextColor.YELLOW)
            : Component.text("/register <password> <password>", NamedTextColor.YELLOW);
        player.sendMessage(Component.text("Type ", NamedTextColor.GRAY)
            .append(command)
            .append(Component.text(" in chat. You have " + remainingS + "s.", NamedTextColor.GRAY)));

        startActionBarReminder(player, registered);
    }

    private void startActionBarReminder(Player player, boolean registered) {
        UUID uuid = player.getUniqueId();
        String command = registered ? "/login <password>" : "/register <password> <password>";

        stopActionBarReminder(uuid);
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (!player.isOnline() || authenticated.getOrDefault(uuid, false)) {
                stopActionBarReminder(uuid);
                return;
            }
            long remainingS = Math.max(0, (authDeadline.getOrDefault(uuid, 0L) - System.currentTimeMillis()) / 1000);
            player.sendActionBar(Component.text("Use ", NamedTextColor.GRAY)
                .append(Component.text(command, NamedTextColor.GOLD))
                .append(Component.text(" to continue (" + remainingS + "s)", NamedTextColor.GRAY)));
        }, 0L, 60L);
        actionBarTasks.put(uuid, task);
    }

    private void stopActionBarReminder(UUID uuid) {
        BukkitTask task = actionBarTasks.remove(uuid);
        if (task != null) task.cancel();
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        boolean wasVerified = authenticated.getOrDefault(uuid, false);
        String sessionToken = sessionTokens.remove(uuid);
        pendingAuth.remove(uuid);
        authenticated.remove(uuid);
        authDeadline.remove(uuid);
        preAuthLocation.remove(uuid);
        // Restore op even if they quit mid-login (connection drop, closed the client, etc.) -
        // discarding this flag instead of restoring it would permanently strip op from anyone
        // who had it and left before finishing auth.
        restoreOpIfNeeded(player);
        stopActionBarReminder(uuid);

        // Only meaningful if server_verify actually recorded them as active on this server. The
        // heartbeat loop is the safety net if this call never lands (crash, dropped request).
        if (wasVerified) notifyServerLeave(player.getName(), sessionToken);
    }

    private void notifyServerLeave(String playerName, String sessionToken) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                String body = "{\"username\":\"" + playerName + "\",\"serverInstanceId\":\"" + serverInstanceId + "\"}";
                HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(backendUrl + "/api/auth/server_leave"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json");
                if (sessionToken != null) builder.header("X-Session-Token", sessionToken);
                httpClient.send(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.discarding());
            } catch (Exception e) {
                getLogger().warning("[" + playerName + "] Failed to notify backend of server_leave: " + e);
            }
        });
    }

    // Lets the backend detect a dead/hung server (crash, lost network) within ~2 missed beats
    // instead of the old 30-minute fallback - fires for every currently-authenticated player.
    private void sendHeartbeats() {
        for (Map.Entry<UUID, Boolean> entry : authenticated.entrySet()) {
            if (!entry.getValue()) continue;
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || !player.isOnline()) continue;

            String body = "{\"username\":\"" + player.getName() + "\",\"serverInstanceId\":\"" + serverInstanceId + "\"}";
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(backendUrl + "/api/auth/server_heartbeat"))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json");
            String token = sessionTokens.get(entry.getKey());
            if (token != null) builder.header("X-Session-Token", token);
            httpClient.sendAsync(builder.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.discarding())
                .exceptionally(ex -> null);
        }
    }

    // Reverses the join-time lockdown: called from every path that actually marks someone
    // authenticated (auto-login, /login, /register), never automatically or on a timer.
    private void clearAuthLockdown(Player player) {
        stopActionBarReminder(player.getUniqueId());
        Location original = preAuthLocation.remove(player.getUniqueId());
        if (original != null) player.teleport(original);
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 1.0f, 1.0f);
        player.sendTitle(ChatColor.GREEN + "" + ChatColor.BOLD + "AUTHENTICATED", "", 5, 40, 10);
        player.removePotionEffect(PotionEffectType.BLINDNESS);
        player.removePotionEffect(PotionEffectType.INVISIBILITY);
        restoreOpIfNeeded(player);
    }

    @Override
    public void onPluginMessageReceived(String channel, @NotNull Player player, byte[] message) {
        if (!channel.equals("leather:auth_res")) return;

        UUID uuid = player.getUniqueId();
        String serverId = pendingAuth.get(uuid);
        String response = new String(message, StandardCharsets.UTF_8);

        if (serverId == null || authenticated.getOrDefault(uuid, false)) return;

        if (response.equals("ready")) {
            verifyWithBackend(player, serverId);
        } else if (response.equals("not_connected")) {
            // Client mod is present but hasn't reached the Leather Network (no token yet, or the
            // network's unreachable) - no point burning the remaining auto-auth retries, drop
            // straight to manual login (or kick, if this server requires the real network).
            if (!allowVanilla) {
                player.kick(Component.text("This server requires Leather Network to join.", NamedTextColor.RED));
            } else {
                showManualLogin(player);
            }
        }
    }

    private void verifyWithBackend(Player player, String serverId) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            String username = URLEncoder.encode(player.getName(), StandardCharsets.UTF_8);
            String encodedServerId = URLEncoder.encode(serverId, StandardCharsets.UTF_8);
            String encodedInstanceId = URLEncoder.encode(serverInstanceId, StandardCharsets.UTF_8);
            URI uri = URI.create(backendUrl + "/api/auth/server_verify?username=" + username + "&serverId=" + encodedServerId
                + "&serverInstanceId=" + encodedInstanceId + "&allowJoinIfOnOtherServer=" + allowJoinIfOnOtherServer);
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5)).GET().build();

            HttpResponse<String> response = null;
            Exception lastError = null;
            int[] backoffMs = { 250, 750, 1500 };
            for (int attempt = 0; attempt < 3 && response == null; attempt++) {
                try {
                    response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
                } catch (Exception e) {
                    lastError = e;
                    if (attempt < 2) {
                        try { Thread.sleep(backoffMs[attempt]); } catch (InterruptedException ignored) {}
                    }
                }
            }

            if (response != null) {
                int code = response.statusCode();

                if (code == 200) {
                    // Backend returns {"sessionToken":"..."} on a real verify - carried on this
                    // player's future heartbeat/leave calls so those can't be forged by anyone
                    // who just knows the username and this server's (public) instance id. An old
                    // backend that doesn't send one just means those calls go unsigned, same as
                    // before this existed.
                    String token = extractSessionToken(response.body());
                    Bukkit.getScheduler().runTask(this, () -> {
                        authenticated.put(player.getUniqueId(), true);
                        if (token != null) sessionTokens.put(player.getUniqueId(), token);
                        clearAuthLockdown(player);
                        player.sendMessage(Component.text("Signed in automatically via Leather Client.", NamedTextColor.GREEN));
                    });
                } else if (code == 409) {
                    Bukkit.getScheduler().runTask(this, () -> {
                        player.kick(Component.text("You're already online on another Leather Network server. Disconnect there first.", NamedTextColor.RED));
                    });
                } else {
                    getLogger().warning("[" + player.getName() + "] server_verify rejected: HTTP " + code + " - " + response.body());
                    Bukkit.getScheduler().runTask(this, () -> {
                        player.kick(Component.text("Leather Network authentication failed.", NamedTextColor.RED));
                    });
                }
            } else {
                getLogger().severe("[" + player.getName() + "] Failed to contact Leather Backend at " + uri + " (after retry): " + lastError);
                Bukkit.getScheduler().runTask(this, () -> {
                    player.kick(Component.text("Couldn't reach the auth server. Try again shortly.", NamedTextColor.RED));
                });
            }
        });
    }

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        if (!authenticated.getOrDefault(event.getPlayer().getUniqueId(), false)) {
            org.bukkit.Location from = event.getFrom();
            org.bukkit.Location to = event.getTo();
            if (to != null && (from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ())) {
                event.setTo(from);
            }
        }
    }

    @EventHandler
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (!authenticated.getOrDefault(event.getPlayer().getUniqueId(), false)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onAsyncChat(AsyncChatEvent event) {
        if (!authenticated.getOrDefault(event.getPlayer().getUniqueId(), false)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(err("Login or register first."));
        }
    }

    @EventHandler
    public void onEntityDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player
            && !authenticated.getOrDefault(player.getUniqueId(), false)) {
            event.setCancelled(true);
        }
    }

    // /login and /register are intercepted and handled here directly, never through normal
    // command dispatch - Paper logs every dispatched command's raw text to console/log files,
    // which would otherwise write plaintext passwords straight into server logs, readable by
    // anyone (or any malware) with file access.
    @EventHandler
    public void onCommandPreprocess(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        String message = event.getMessage();
        String lower = message.toLowerCase();

        if (lower.startsWith("/login") || lower.startsWith("/register")) {
            event.setCancelled(true);
            String[] tokens = message.trim().split("\\s+");
            String[] args = tokens.length > 1 ? Arrays.copyOfRange(tokens, 1, tokens.length) : new String[0];

            if (lower.startsWith("/login")) {
                if (args.length != 1) player.sendMessage(err("Usage: /login <password>"));
                else attemptLogin(player, args[0]);
            } else {
                if (args.length != 2) player.sendMessage(err("Usage: /register <password> <password>"));
                else attemptRegister(player, args[0], args[1]);
            }
            return;
        }

        if (!authenticated.getOrDefault(player.getUniqueId(), false)) {
            event.setCancelled(true);
            player.sendMessage(err("Login or register first."));
        }
    }

    // Fed from both /register and the Register dialog - one source of truth for the checks and
    // the messages instead of two copies drifting apart.
    void attemptRegister(Player player, String password1, String password2) {
        String name = player.getName().toLowerCase();

        if (passwordManager.isRegistered(name)) {
            player.sendMessage(err("Already registered - use /login <password> instead."));
            return;
        }
        if (password1 == null || password2 == null || password1.isEmpty()) {
            player.sendMessage(err("Password can't be empty."));
            return;
        }
        if (!password1.equals(password2)) {
            player.sendMessage(err("Passwords don't match."));
            return;
        }

        passwordManager.register(name, password1);
        authenticated.put(player.getUniqueId(), true);
        clearAuthLockdown(player);
        player.sendMessage(ok("Registered, you're in."));
    }

    // Fed from both /login and the Login dialog - see attemptRegister.
    void attemptLogin(Player player, String password) {
        UUID uuid = player.getUniqueId();
        String name = player.getName().toLowerCase();

        if (!passwordManager.isRegistered(name)) {
            player.sendMessage(err("Not registered - use /register <password> <password> instead."));
            return;
        }

        long lockedMs = passwordManager.getLockoutRemainingMillis(uuid);
        if (lockedMs > 0) {
            player.sendMessage(err("Too many failed attempts - try again in " + (lockedMs / 1000 + 1) + "s."));
            return;
        }
        if (password == null || password.isEmpty()) {
            player.sendMessage(err("Password can't be empty."));
            return;
        }

        if (passwordManager.checkPassword(name, password)) {
            passwordManager.recordSuccess(uuid);
            authenticated.put(uuid, true);
            clearAuthLockdown(player);
            player.sendMessage(ok("Logged in."));
        } else {
            passwordManager.recordFailedAttempt(uuid);
            player.sendMessage(err("Wrong password."));
        }
    }

    // No JSON library on the classpath worth pulling in for one flat field - the backend's
    // response contract is just {"sessionToken":"..."}, defined here since the backend has to
    // match it.
    private static String extractSessionToken(String body) {
        if (body == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"sessionToken\"\\s*:\\s*\"([^\"]+)\"").matcher(body);
        return m.find() ? m.group(1) : null;
    }

    private static Component ok(String text) {
        return Component.text(text, NamedTextColor.GREEN);
    }

    private static Component err(String text) {
        return Component.text(text, NamedTextColor.RED);
    }
}
