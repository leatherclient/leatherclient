package com.leatherclient.mod.dcp;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.leatherclient.mod.network.LeatherNetworkClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

// Links this Minecraft client to a DogeGage Chat account (DCP). Flow, matching DCP's /linkmc:
//   1. make a PKCE verifier/challenge + state, listen on a random 127.0.0.1 port
//   2. open https://chat.dogegage.com/linkmc?c=..&port=..&s=..&label=.. in the user's browser
//   3. the browser (signed in to DCP) redirects to http://127.0.0.1:<port>/?code=..&state=..
//   4. POST code + verifier to /api/linkmc/exchange -> scoped `dcpl_` token, stored locally.
// Nothing here talks to chats yet; this only establishes (and verifies) the link.
public class DcpLink {

    public enum State { NOT_LINKED, WAITING, EXCHANGING, LINKED, FAILED }

    private static final String WEB = "https://chat.dogegage.com";
    private static final String API = "https://api.dogegage.com/v1/chat";
    private static final int LISTEN_TIMEOUT_MS = 180_000;
    private static final Gson GSON = new Gson();
    private static final SecureRandom RANDOM = new SecureRandom();

    private static volatile State state = State.NOT_LINKED;
    private static volatile String message = "";
    private static volatile String accountName = null;
    private static volatile String token = null;
    private static volatile ServerSocket listener = null;
    private static volatile boolean loaded = false;
    private static volatile boolean verifying = false;

    public static State state() { ensureLoaded(); return state; }
    public static String message() { return message; }
    public static String accountName() { return accountName; }
    static String token() { ensureLoaded(); return token; }

    // The server rejected our link token (revoked/expired): drop it so the UI offers to link again.
    static void tokenRejected() {
        unlink();
        state = State.FAILED;
        message = "This link was revoked or expired. Link again to continue.";
    }

    // public actions

    public static synchronized void start() {
        ensureLoaded();
        if (state == State.WAITING || state == State.EXCHANGING) return;
        state = State.WAITING;
        message = "Waiting for you to approve in your browser…";
        Thread t = new Thread(DcpLink::runFlow, "Leather-DCP-Link");
        t.setDaemon(true);
        t.start();
    }

    public static synchronized void cancel() {
        if (state != State.WAITING) return;
        state = State.NOT_LINKED; // before closing, so the flow thread sees a cancel, not a failure
        message = "";
        closeListener();
    }

    // Local unlink only: link tokens can't call the revoke endpoint, so revoking the device on
    // DCP's side is done from chat.dogegage.com/linkmc.
    public static synchronized void unlink() {
        token = null;
        accountName = null;
        try { Files.deleteIfExists(file().toPath()); } catch (Throwable ignored) {}
        state = State.NOT_LINKED;
        message = "";
    }

    // Confirms a stored token still works (and fetches the account name). Safe to call repeatedly.
    public static void verifyAsync() {
        ensureLoaded();
        if (state != State.LINKED || token == null || accountName != null || verifying) return;
        verifying = true;
        Thread t = new Thread(() -> {
            try { verifyNow(); } finally { verifying = false; }
        }, "Leather-DCP-Verify");
        t.setDaemon(true);
        t.start();
    }

    // flow

    private static void runFlow() {
        try {
            String verifier = randomUrlSafe(32);
            String challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
            String stateParam = randomUrlSafe(24);

            ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            server.setSoTimeout(LISTEN_TIMEOUT_MS);
            listener = server;

            String who = LeatherNetworkClient.getLocalPlayerUsername();
            String label = (who != null && !who.isEmpty() ? who + " (Minecraft)" : "Minecraft");
            String url = WEB + "/linkmc?c=" + challenge + "&port=" + server.getLocalPort() + "&s=" + stateParam
                    + "&label=" + java.net.URLEncoder.encode(label, "UTF-8");
            if (!openBrowser(url)) {
                fail("Couldn't open your browser. Open this link manually: " + url);
                closeListener();
                return;
            }

            Map<String, String> params = awaitCallback(server);
            if (state != State.WAITING) return; // cancelled while waiting
            if (!stateParam.equals(params.get("state"))) { fail("The link response didn't match this request. Try again."); return; }
            if (params.get("error") != null) { fail("Link cancelled."); return; }
            String code = params.get("code");
            if (code == null || code.isEmpty()) { fail("No link code was returned."); return; }

            state = State.EXCHANGING;
            message = "Finishing up…";
            JsonObject body = new JsonObject();
            body.addProperty("code", code);
            body.addProperty("verifier", verifier);
            JsonObject res = postJson(API + "/api/linkmc/exchange", body);
            String newToken = res.has("token") ? res.get("token").getAsString() : null;
            if (newToken == null || !newToken.startsWith("dcpl_")) { fail("DogeGage Chat returned an unexpected response."); return; }

            token = newToken;
            save();
            state = State.LINKED;
            message = "";
            verifyNow();
        } catch (java.net.SocketTimeoutException e) {
            if (state == State.WAITING) fail("Timed out waiting for the browser. Try again.");
        } catch (Throwable t) {
            if (state == State.WAITING || state == State.EXCHANGING) fail("Link failed: " + t.getMessage());
        } finally {
            closeListener();
        }
    }

    // Serves exactly one request on the loopback socket and returns its query parameters.
    private static Map<String, String> awaitCallback(ServerSocket server) throws Exception {
        while (true) {
            try (Socket socket = server.accept()) {
                socket.setSoTimeout(5000);
                BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
                String line = in.readLine(); // GET /?code=..&state=.. HTTP/1.1
                String path = line != null && line.startsWith("GET ") ? line.split(" ")[1] : "";
                OutputStream out = socket.getOutputStream();
                if (!path.startsWith("/?")) {
                    // favicon etc. - answer and keep waiting for the real callback
                    out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    continue;
                }
                byte[] page = ("<!doctype html><meta charset=utf-8><title>Leather Client</title>"
                        + "<body style=\"font-family:sans-serif;background:#0b0b0d;color:#fff;display:flex;align-items:center;justify-content:center;height:100vh\">"
                        + "<div style=\"text-align:center\"><h2>You can close this tab</h2><p style=\"color:#9a9aa0\">Return to Minecraft.</p></div></body>")
                        .getBytes(StandardCharsets.UTF_8);
                out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: " + page.length
                        + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(page);
                out.flush();
                return parseQuery(path.substring(2));
            }
        }
    }

    private static void verifyNow() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(API + "/api/users/me").openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("Authorization", "Bearer " + token);
            int code = c.getResponseCode();
            if (code == 401) { // revoked or expired: drop the dead token
                unlink();
                message = "This link was revoked or expired. Link again to continue.";
                state = State.FAILED;
                return;
            }
            if (code / 100 != 2) return; // transient; try again later
            JsonObject json = GSON.fromJson(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8), JsonObject.class);
            JsonObject user = json != null && json.has("user") && json.get("user").isJsonObject() ? json.getAsJsonObject("user") : json;
            String name = null;
            if (user != null) {
                for (String key : new String[]{"display_name", "username", "nickname"}) {
                    if (user.has(key) && !user.get(key).isJsonNull() && !user.get(key).getAsString().isEmpty()) { name = user.get(key).getAsString(); break; }
                }
            }
            accountName = name != null ? name : "DogeGage account";
        } catch (Throwable ignored) {
            // offline etc. - stays linked, name just isn't shown yet
        }
    }

    // helpers

    private static void fail(String why) {
        message = why;
        state = State.FAILED;
    }

    private static void closeListener() {
        ServerSocket s = listener;
        listener = null;
        if (s != null) try { s.close(); } catch (Throwable ignored) {}
    }

    private static JsonObject postJson(String url, JsonObject body) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod("POST");
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        try (OutputStream out = c.getOutputStream()) { out.write(GSON.toJson(body).getBytes(StandardCharsets.UTF_8)); }
        int code = c.getResponseCode();
        InputStream is = code / 100 == 2 ? c.getInputStream() : c.getErrorStream();
        JsonObject json = is == null ? new JsonObject() : GSON.fromJson(new InputStreamReader(is, StandardCharsets.UTF_8), JsonObject.class);
        if (code / 100 != 2) {
            String err = json != null && json.has("error") ? json.get("error").getAsString() : "HTTP " + code;
            throw new IllegalStateException(err);
        }
        return json;
    }

    private static boolean openBrowser(String url) {
        try {
            String os = System.getProperty("os.name", "").toLowerCase();
            String[] cmd = os.contains("win") ? new String[]{"rundll32", "url.dll,FileProtocolHandler", url}
                    : os.contains("mac") ? new String[]{"open", url}
                    : new String[]{"xdg-open", url};
            new ProcessBuilder(cmd).redirectErrorStream(true).start();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static Map<String, String> parseQuery(String q) throws Exception {
        Map<String, String> out = new HashMap<>();
        for (String pair : q.split(" ")[0].split("&")) {
            int i = pair.indexOf('=');
            if (i > 0) out.put(URLDecoder.decode(pair.substring(0, i), "UTF-8"), URLDecoder.decode(pair.substring(i + 1), "UTF-8"));
        }
        return out;
    }

    private static String randomUrlSafe(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return base64Url(b);
    }

    private static String base64Url(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    // storage (owner-only file; never logged)

    private static File file() {
        String root = System.getProperty("leather.root");
        if (root != null && !root.isEmpty()) return new File(root, "dcp-link.json");
        return new File(FabricLoader.getInstance().getConfigDir().toFile(), "leathercompanion_dcp.json");
    }

    private static synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            File f = file();
            if (!f.exists()) return;
            JsonObject json = GSON.fromJson(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8), JsonObject.class);
            if (json != null && json.has("token") && json.get("token").getAsString().startsWith("dcpl_")) {
                token = json.get("token").getAsString();
                state = State.LINKED;
            }
        } catch (Throwable ignored) {}
    }

    private static void save() throws Exception {
        File f = file();
        if (f.getParentFile() != null) f.getParentFile().mkdirs();
        JsonObject json = new JsonObject();
        json.addProperty("token", token);
        json.addProperty("linkedAt", System.currentTimeMillis());
        Files.write(f.toPath(), GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
        try { Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString("rw-------")); } catch (Throwable ignored) {} // not on Windows
    }
}
