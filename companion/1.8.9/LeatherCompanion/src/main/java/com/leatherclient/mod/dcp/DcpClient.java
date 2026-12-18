package com.leatherclient.mod.dcp;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

// DogeGage Chat for the Leather menu, over the scoped link token from DcpLink: DMs and bundles
// (group chats), history, streaks, avatars/icons and presence. Everything is end-to-end encrypted
// client-side (DcpCrypto); keys never leave this process and nothing sensitive is logged. Text
// messages only - other kinds show as placeholders. Network work runs on one background thread;
// the UI just reads the volatile snapshots below and calls touch().
public final class DcpClient {
    private DcpClient() {}

    // A conversation: a friend (DM) or a bundle (group).
    public static final class Chat {
        public String id;            // friend user id, or bundle id
        public String name;
        public boolean group;
        public String custom;        // friends: custom status text
        public String status;        // friends: online / idle / dnd / offline ...
        public String activity;      // friends: e.g. "leatherclient" while they're playing (null if none / invisible)
        public String avatarUrl;     // friends: public avatar route (null if none)
        public String icon;          // bundles: "media:<id>", an emoji, or null
        public boolean viewOnly;     // announcement bundle
        public boolean canPost = true;
        public List<String> members = List.of();
        public int streak;
        public boolean streakAtRisk;
        public long lastAt;
    }

    // An encrypted attachment card (see DCP web/src/lib/attachments.ts): AES-GCM key/iv travel inside the E2EE message.
    public static final class Att {
        public String id, name, mime, key, iv, expiresAt;
        public boolean isImage() { return mime != null && mime.startsWith("image/"); }
    }

    public static final class Msg {
        public Att att;
        public String id, text, senderId, senderName;
        public boolean mine;
        public long ts;
        public String delivery; // null = normal, "sending", "failed"
    }

    private static final String API = "https://api.dogegage.com/v1/chat";
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Set<String> PLAIN_TYPES = Set.of("poll", "execute_streak_vote", "streak_executed", "streak_restored",
            "streak_invite", "clip", "call_event", "group_event");
    private static final int PAGE = 60;

    private static volatile boolean ready;
    private static volatile String error = "";
    private static volatile String myId, myPriv;
    private static volatile List<Chat> friends = List.of();
    private static volatile List<Chat> bundles = List.of();
    private static final Map<String, CopyOnWriteArrayList<Msg>> messages = new ConcurrentHashMap<>();
    private static final Map<String, Integer> unread = new ConcurrentHashMap<>();
    private static final Map<String, byte[]> secrets = new ConcurrentHashMap<>();   // peer id -> DM shared secret
    private static final Map<String, String> pubKeys = new ConcurrentHashMap<>();   // user id -> X25519 public key
    private static final Map<String, byte[]> secretsByPub = new ConcurrentHashMap<>(); // public key -> shared secret (groups)
    private static final Map<String, String> olderCursor = new ConcurrentHashMap<>();
    private static final Set<String> noMoreOlder = ConcurrentHashMap.newKeySet();
    private static volatile String openId;
    private static volatile long cursor = -1;
    private static volatile long lastTouch;
    private static volatile ScheduledExecutorService exec;
    private static int pollCount;
    private static volatile long startedAt;      // when this session's event cursor began; older messages never go to chat
    private static volatile String lastIncoming; // chat id of the latest incoming message (for /dogegage dcp reply)
    private static volatile String viewingId;
    private static volatile long viewingAt;
    private static boolean hinted;
    private static final SecureRandom RANDOM = new SecureRandom();

    // read-only snapshots for the UI

    public static boolean ready() { return ready; }
    public static String error() { return error; }
    public static List<Chat> friends() { return friends; }
    public static List<Chat> bundles() { return bundles; }
    public static List<Msg> messages(String id) { List<Msg> l = messages.get(id); return l == null ? List.of() : l; }
    public static int unread(String id) { return unread.getOrDefault(id, 0); }
    public static int totalUnread() { int n = 0; for (int v : unread.values()) n += v; return n; }
    public static String myId() { return myId; }
    public static boolean hasOlder(String id) { return !noMoreOlder.contains(id) && messages(id).size() >= PAGE; }

    public static Chat find(String id) {
        for (Chat c : friends) if (c.id.equals(id)) return c;
        for (Chat c : bundles) if (c.id.equals(id)) return c;
        return null;
    }

    // The UI reports which chat is on screen so its messages aren't repeated in the game chat.
    public static void viewing(String id) { viewingId = id; viewingAt = System.currentTimeMillis(); }
    public static String lastIncomingId() { return lastIncoming; }

    // Name (exact, case-insensitive, else unique prefix) -> chat id; null if none/ambiguous.
    public static String resolve(String name) {
        if (name == null) return null;
        String n = name.trim().toLowerCase();
        String prefix = null; int prefixHits = 0;
        List<Chat> all = new ArrayList<>(friends); all.addAll(bundles);
        for (Chat c : all) {
            String cn = c.name.toLowerCase();
            if (cn.equals(n)) return c.id;
            if (cn.startsWith(n)) { prefix = c.id; prefixHits++; }
        }
        return prefixHits == 1 ? prefix : null;
    }

    public static List<String> chatNames() {
        List<String> out = new ArrayList<>();
        for (Chat c : friends) out.add(c.name);
        for (Chat c : bundles) out.add(c.name);
        return out;
    }

    // Called by the UI on every render of the DCP tab; (re)starts background work and keeps it alive.
    public static void touch() {
        lastTouch = System.currentTimeMillis();
        start();
    }

    // Begins background polling (idempotent). Called at mod startup so messages reach the game chat even
    // when the DCP tab was never opened; the loop idles until the account is linked.
    public static void start() {
        if (exec == null) {
            synchronized (DcpClient.class) {
                if (exec == null) {
                    ScheduledExecutorService e = Executors.newSingleThreadScheduledExecutor(r -> {
                        Thread t = new Thread(r, "Leather-DCP");
                        t.setDaemon(true);
                        return t;
                    });
                    e.scheduleWithFixedDelay(DcpClient::loop, 0, 4, TimeUnit.SECONDS);
                    exec = e;
                    try { Runtime.getRuntime().addShutdownHook(new Thread(DcpClient::clearPlaying, "Leather-DCP-Quit")); } catch (Throwable ignored) {}
                }
            }
        }
    }

    public static void open(String id) {
        openId = id;
        unread.put(id, 0);
        run(() -> loadHistory(id));
    }

    public static void loadOlder(String id) {
        if (!hasOlder(id)) return;
        run(() -> loadOlderNow(id));
    }

    // Used by /dogegage dcp ...: returns an error message, or null when the message was queued.
    public static String sendText(String id, String text) {
        Chat chat = find(id);
        if (!ready) return "DogeGage Chat isn't connected yet.";
        if (chat == null) return "Unknown chat.";
        if (!chat.canPost) return "Only admins can post in " + chat.name + ".";
        if (text == null || text.trim().isEmpty()) return "Nothing to send.";
        send(id, text);
        return null;
    }

    public static void send(String id, String text) {
        String trimmed = text == null ? "" : text.trim();
        sendPlain(id, trimmed, trimmed);
    }

    // Sends an encrypted message whose plaintext is `plaintext` (text, or an attachment card), showing `display` locally.
    private static void sendPlain(String id, String plaintext, String display) {
        String trimmed = plaintext;
        Chat chat = find(id);
        if (trimmed.isEmpty() || !ready || chat == null || !chat.canPost) return;
        String clientId = UUID.randomUUID().toString();
        Msg pending = new Msg();
        pending.id = "pending-" + clientId;
        pending.text = displaySafe(display);
        pending.mine = true;
        pending.senderId = myId;
        pending.ts = System.currentTimeMillis();
        pending.delivery = "sending";
        list(id).add(pending); // shows instantly
        run(() -> {
            try {
                String chatId = chatId(chat);
                String encrypted = chat.group ? encryptForGroup(trimmed, chat) : DcpCrypto.encryptMessage(trimmed, secretFor(id));
                String type = chat.group ? "group" : "dm";
                DcpCrypto.Signed signed = DcpCrypto.signMessage(myPriv, chatId, encrypted, type, null, clientId);
                JsonObject body = new JsonObject();
                body.addProperty("chatId", chatId);
                body.addProperty("content", encrypted);
                body.addProperty("type", type);
                body.addProperty("clientMessageId", clientId);
                body.addProperty("signature", signed.signature);
                body.addProperty("signingPublicKey", signed.signingPublicKey);
                JsonObject res = request("POST", "/api/messages", body).getAsJsonObject();
                Msg confirmed = res.has("message") ? decode(res.getAsJsonObject("message"), chat) : null;
                CopyOnWriteArrayList<Msg> l = list(id);
                l.remove(pending);
                if (confirmed != null && l.stream().noneMatch(m -> m.id.equals(confirmed.id))) l.add(confirmed);
                l.sort(Comparator.comparingLong(m -> m.ts));
                bumpActivity(chat, System.currentTimeMillis());
            } catch (Throwable t) {
                pending.delivery = "failed";
                error = t.getMessage() == null ? "Couldn't send message" : t.getMessage();
            }
        });
    }

    public static void reset() {
        ready = false;
        error = "";
        myId = null;
        myPriv = null;
        friends = List.of();
        bundles = List.of();
        messages.clear();
        unread.clear();
        secrets.clear();
        secretsByPub.clear();
        pubKeys.clear();
        olderCursor.clear();
        noMoreOlder.clear();
        openId = null;
        cursor = -1;
    }

    // background loop

    private interface Task { void run() throws Exception; }

    private static void run(Task r) {
        ScheduledExecutorService e = exec;
        if (e != null) e.execute(() -> { try { r.run(); } catch (Throwable t) { error = String.valueOf(t.getMessage()); } });
    }

    private static void loop() {
        try {
            if (DcpLink.state() != DcpLink.State.LINKED || DcpLink.token() == null) {
                if (ready) reset();
                return;
            }
            if (!ready) init(); else poll();
        } catch (Throwable t) {
            error = t.getMessage() == null ? "Connection problem" : t.getMessage();
        }
    }

    private static void init() throws Exception {
        JsonObject me = request("GET", "/api/users/me", null).getAsJsonObject().getAsJsonObject("user");
        myId = me.get("id").getAsString();
        JsonObject keys = request("GET", "/api/keys/private", null).getAsJsonObject();
        myPriv = keys.get("privateKey").getAsString();
        if (keys.has("publicKey")) pubKeys.put(myId, keys.get("publicKey").getAsString());
        refreshChats();
        // Start the event cursor at "now": an out-of-range cursor makes the server answer with the current high-water mark.
        cursor = request("GET", "/api/sync?after=9007199254740991", null).getAsJsonObject().get("cursor").getAsLong();
        startedAt = System.currentTimeMillis();
        ready = true;
        error = "";
        reportPlaying();
    }

    private static void refreshChats() throws Exception {
        JsonObject boot = request("GET", "/api/chat/bootstrap", null).getAsJsonObject();
        JsonObject streaks = boot.has("streaks") && boot.get("streaks").isJsonObject() ? boot.getAsJsonObject("streaks") : new JsonObject();

        List<Chat> fl = new ArrayList<>();
        if (boot.has("friends")) for (JsonElement e : boot.getAsJsonArray("friends")) {
            JsonObject o = e.getAsJsonObject();
            Chat c = new Chat();
            c.id = str(o, "id");
            if (c.id == null) continue;
            c.name = firstNonEmpty(str(o, "display_name"), str(o, "username"), c.id);
            c.custom = str(o, "custom_status");
            c.status = str(o, "status");
            c.activity = str(o, "activity");
            c.lastAt = parseTime(str(o, "last_message_at"));
            if (str(o, "avatar_id") != null) c.avatarUrl = API + "/api/users/" + enc(c.id) + "/avatar";
            applyStreak(c, streaks, dmChatId(c.id));
            fl.add(c);
        }
        fl.sort(Comparator.comparingLong((Chat c) -> c.lastAt).reversed().thenComparing(c -> c.name.toLowerCase()));

        List<Chat> bl = new ArrayList<>();
        if (boot.has("groups")) for (JsonElement e : boot.getAsJsonArray("groups")) {
            JsonObject o = e.getAsJsonObject();
            Chat c = new Chat();
            c.id = str(o, "id");
            if (c.id == null) continue;
            c.group = true;
            c.name = firstNonEmpty(str(o, "name"), "Bundle");
            c.icon = str(o, "icon");
            c.viewOnly = o.has("view_only") && !o.get("view_only").isJsonNull() && o.get("view_only").getAsInt() == 1;
            c.members = stringList(str(o, "members"));
            c.lastAt = parseTime(str(o, "last_message_at"));
            if (c.viewOnly) { // announcement bundle: only the creator and admins post
                List<String> admins = stringList(str(o, "admins"));
                c.canPost = myId != null && (myId.equals(str(o, "created_by")) || admins.contains(myId));
            }
            c.streak = o.has("streak_count") && !o.get("streak_count").isJsonNull() ? o.get("streak_count").getAsInt() : 0;
            applyStreak(c, streaks, c.id);
            bl.add(c);
        }
        bl.sort(Comparator.comparingLong((Chat c) -> c.lastAt).reversed().thenComparing(c -> c.name.toLowerCase()));
        // local activity (new messages seen/sent since the last refresh) wins over the server's older timestamp
        for (Chat c : fl) { Chat old = find(c.id); if (old != null && old.lastAt > c.lastAt) c.lastAt = old.lastAt; }
        for (Chat c : bl) { Chat old = find(c.id); if (old != null && old.lastAt > c.lastAt) c.lastAt = old.lastAt; }
        friends = fl;
        bundles = bl;
        resort();
    }

    // Newest activity first. Lists are replaced, never mutated, so the UI can read them without locking.
    private static void resort() {
        Comparator<Chat> cmp = Comparator.comparingLong((Chat c) -> c.lastAt).reversed().thenComparing(c -> c.name.toLowerCase());
        List<Chat> f = new ArrayList<>(friends); f.sort(cmp); friends = f;
        List<Chat> b = new ArrayList<>(bundles); b.sort(cmp); bundles = b;
    }

    private static void bumpActivity(Chat chat, long ts) {
        if (ts > chat.lastAt) { chat.lastAt = ts; resort(); }
    }

    private static void applyStreak(Chat c, JsonObject streaks, String chatId) {
        if (!streaks.has(chatId) || !streaks.get(chatId).isJsonObject()) return;
        JsonObject s = streaks.getAsJsonObject(chatId);
        if (s.has("count") && !s.get("count").isJsonNull()) c.streak = s.get("count").getAsInt();
        c.streakAtRisk = s.has("atRisk") && !s.get("atRisk").isJsonNull() && s.get("atRisk").getAsBoolean();
    }

    private static void poll() throws Exception {
        if (++pollCount % 15 == 0) refreshChats();
        if (pollCount % 15 == 7) reportPlaying(); // about once a minute (the server forgets it after 3)
        boolean more = true;
        while (more) {
            JsonObject res = request("GET", "/api/sync?after=" + cursor, null).getAsJsonObject();
            more = res.has("more") && res.get("more").getAsBoolean();
            if (res.has("cursor")) cursor = res.get("cursor").getAsLong();
            Map<String, Integer> counts = new HashMap<>();
            boolean reset = res.has("reset") && res.get("reset").getAsBoolean();
            if (res.has("events")) for (JsonElement e : res.getAsJsonArray("events")) {
                String chatId = str(e.getAsJsonObject(), "chat_id");
                if (chatId != null) counts.merge(chatId, 1, Integer::sum);
            }
            if (reset) { refreshChats(); if (openId != null) loadHistory(openId); }
            for (Map.Entry<String, Integer> en : counts.entrySet()) {
                String id = en.getKey().contains("_") ? peerOf(en.getKey()) : en.getKey();
                if (id == null) continue;
                Chat chat = find(id);
                if (chat == null) { refreshChats(); chat = find(id); if (chat == null) continue; }
                List<Msg> prev = new ArrayList<>(messages(id));
                loadHistory(id);
                Set<String> had = new HashSet<>();
                for (Msg m : prev) had.add(m.id);
                // New = not seen before. Events only exist for messages after our cursor began, so if this chat was never
                // loaded, only its last N messages (N = events for it) are new - no clock comparison involved.
                List<Msg> now = messages(id), candidates = new ArrayList<>();
                for (Msg m : now) if (!had.contains(m.id)) candidates.add(m);
                if (prev.isEmpty() && candidates.size() > en.getValue()) candidates = candidates.subList(candidates.size() - en.getValue(), candidates.size());
                List<Msg> fresh = new ArrayList<>();
                for (Msg m : candidates) if (!m.mine) fresh.add(m);
                if (!fresh.isEmpty()) {
                    System.out.println("[Leather] DCP: " + fresh.size() + " new message(s) in " + (chat.group ? "a bundle" : "a DM")
                            + (id.equals(viewingId) && System.currentTimeMillis() - viewingAt < 3000 ? " (chat open, not echoed)" : ""));
                    lastIncoming = id;
                    boolean watching = id.equals(viewingId) && System.currentTimeMillis() - viewingAt < 3000;
                    if (!id.equals(openId)) unread.merge(id, fresh.size(), Integer::sum);
                    if (!watching) for (Msg m : fresh.subList(Math.max(0, fresh.size() - 3), fresh.size())) passthrough(chat, m);
                }
            }
        }
    }

    private static void loadHistory(String id) throws Exception {
        Chat chat = find(id);
        if (chat == null) return;
        JsonObject res = request("GET", "/api/messages/" + enc(chatId(chat)) + "?limit=" + PAGE, null).getAsJsonObject();
        JsonArray arr = res.getAsJsonArray("messages");
        if (arr != null) prepareKeys(chat, arr);
        List<Msg> fresh = new ArrayList<>();
        if (arr != null) for (JsonElement e : arr) {
            Msg m = decode(e.getAsJsonObject(), chat);
            if (m != null) fresh.add(m);
        }
        CopyOnWriteArrayList<Msg> l = list(id);
        // keep everything older than this page (loaded via loadOlder) and unconfirmed local sends
        long floor = fresh.isEmpty() ? Long.MAX_VALUE : fresh.get(0).ts;
        List<Msg> keep = new ArrayList<>();
        for (Msg m : l) {
            if (m.id.startsWith("pending-")) {
                if (fresh.stream().noneMatch(f -> f.text.equals(m.text) && f.mine && Math.abs(f.ts - m.ts) < 60_000)) keep.add(m);
            } else if (m.ts < floor) keep.add(m);
        }
        fresh.addAll(keep);
        fresh.sort(Comparator.comparingLong(m -> m.ts));
        l.clear();
        l.addAll(fresh);
        if (!fresh.isEmpty()) bumpActivity(chat, fresh.get(fresh.size() - 1).ts);
        if (res.has("olderCursor") && !res.get("olderCursor").isJsonNull() && !olderCursor.containsKey(id)) olderCursor.put(id, res.get("olderCursor").getAsString());
        if (arr != null && arr.size() < PAGE) noMoreOlder.add(id);
    }

    private static void loadOlderNow(String id) throws Exception {
        Chat chat = find(id);
        String cur = olderCursor.get(id);
        if (chat == null || cur == null) { noMoreOlder.add(id); return; }
        JsonObject res = request("GET", "/api/messages/" + enc(chatId(chat)) + "?limit=" + PAGE + "&before=" + enc(cur), null).getAsJsonObject();
        JsonArray arr = res.getAsJsonArray("messages");
        if (arr == null || arr.size() == 0) { noMoreOlder.add(id); return; }
        prepareKeys(chat, arr);
        CopyOnWriteArrayList<Msg> l = list(id);
        Set<String> have = new HashSet<>();
        for (Msg m : l) have.add(m.id);
        List<Msg> merged = new ArrayList<>(l);
        for (JsonElement e : arr) {
            Msg m = decode(e.getAsJsonObject(), chat);
            if (m != null && have.add(m.id)) merged.add(m);
        }
        merged.sort(Comparator.comparingLong(m -> m.ts));
        l.clear();
        l.addAll(merged);
        if (res.has("olderCursor") && !res.get("olderCursor").isJsonNull()) olderCursor.put(id, res.get("olderCursor").getAsString());
        if (arr.size() < PAGE) noMoreOlder.add(id);
    }

    // message decoding

    // Fetch every public key this page of messages needs (bundle senders + members) in one request.
    private static void prepareKeys(Chat chat, JsonArray arr) throws Exception {
        if (!chat.group) return;
        Set<String> ids = new HashSet<>(chat.members);
        for (JsonElement e : arr) { String u = str(e.getAsJsonObject(), "user_id"); if (u != null) ids.add(u); }
        ensureKeys(ids);
    }

    private static void ensureKeys(Collection<String> ids) throws Exception {
        List<String> missing = new ArrayList<>();
        for (String id : ids) if (id != null && !pubKeys.containsKey(id)) missing.add(id);
        for (int i = 0; i < missing.size(); i += 100) {
            JsonObject body = new JsonObject();
            JsonArray a = new JsonArray();
            for (String id : missing.subList(i, Math.min(missing.size(), i + 100))) a.add(id);
            body.add("userIds", a);
            JsonObject keys = request("POST", "/api/keys/bulk", body).getAsJsonObject().getAsJsonObject("keys");
            if (keys != null) for (Map.Entry<String, JsonElement> en : keys.entrySet()) pubKeys.put(en.getKey(), en.getValue().getAsString());
        }
    }

    private static Msg decode(JsonObject o, Chat chat) {
        Msg m = new Msg();
        m.id = str(o, "id");
        m.senderId = str(o, "user_id");
        m.senderName = firstNonEmpty(str(o, "display_name"), str(o, "username"), "");
        m.mine = myId != null && myId.equals(m.senderId);
        m.ts = parseTime(str(o, "timestamp"));
        String type = firstNonEmpty(str(o, "type"), chat.group ? "group" : "dm");
        String content = str(o, "content");
        if (content == null) return null;
        if (PLAIN_TYPES.contains(type)) { m.text = "[" + friendlyKind(type) + "]"; return m; }
        String text;
        try { text = chat.group ? decryptForGroup(content, m.senderId) : DcpCrypto.decryptMessage(content, secretFor(chat.id)); }
        catch (Exception e) { text = null; }
        if (text == null) { m.text = "[Couldn't decrypt]"; return m; }
        if (text.startsWith("{")) { // attachments, stamps etc. travel as small JSON cards
            try {
                JsonObject card = JsonParser.parseString(text).getAsJsonObject();
                if (card.has("kind")) {
                    String kind = card.get("kind").getAsString();
                    if ("attachment".equals(kind)) {
                        Att a = new Att();
                        a.id = str(card, "id"); a.name = firstNonEmpty(str(card, "name"), "file"); a.mime = firstNonEmpty(str(card, "mime"), "application/octet-stream");
                        a.key = str(card, "key"); a.iv = str(card, "iv"); a.expiresAt = str(card, "expiresAt");
                        if (a.id != null && a.key != null && a.iv != null) { m.att = a; m.text = "[Attachment] " + displaySafe(a.name); return m; }
                    }
                    m.text = "[" + friendlyKind(kind) + "]";
                    return m;
                }
            } catch (Exception ignored) {}
        }
        m.text = displaySafe(text);
        return m;
    }

    // Theme codes and other huge pastes (1.5k lines of base64) must never reach the renderer: a long
    // unbroken string means thousands of width measurements per frame. Collapse them to a label, and
    // cap everything else.
    static String displaySafe(String text) {
        if (text == null) return "";
        boolean noSpaces = text.indexOf(' ') < 0;
        int lines = 1;
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') lines++;
        if ((noSpaces && text.length() > 300) || lines > 40 || text.length() > 4000)
            return "[Long message · " + (text.length() >= 1000 ? (text.length() / 1000) + "k" : String.valueOf(text.length())) + " characters]";
        if (text.length() > 800) {
            int cut = 800;
            if (Character.isHighSurrogate(text.charAt(cut - 1))) cut--;
            return text.substring(0, cut) + "… (+" + (text.length() - cut) + ")";
        }
        return text;
    }

    private static String friendlyKind(String kind) {
        switch (kind) {
            case "attachment": return "Attachment";
            case "stamp": return "Stamp";
            case "poll": return "Poll";
            case "clip": return "Clip";
            case "call_event": return "Call";
            case "group_event": return "Bundle update";
            default: return "Unsupported message";
        }
    }

    // crypto plumbing

    private static byte[] secretFor(String peer) throws Exception {
        byte[] s = secrets.get(peer);
        if (s != null) return s;
        ensureKeys(List.of(peer));
        String pub = pubKeys.get(peer);
        if (pub == null) throw new IllegalStateException("No encryption key for this user");
        s = DcpCrypto.deriveSharedSecret(myPriv, pub);
        secrets.put(peer, s);
        return s;
    }

    private static byte[] secretForPub(String pub) throws Exception {
        byte[] s = secretsByPub.get(pub);
        if (s == null) { s = DcpCrypto.deriveSharedSecret(myPriv, pub); secretsByPub.put(pub, s); }
        return s;
    }

    // Bundles fan out: content = JSON { memberId: ciphertext }, one pairwise-encrypted copy per member (incl. me).
    private static String encryptForGroup(String plaintext, Chat chat) throws Exception {
        List<String> ids = new ArrayList<>(chat.members);
        if (!ids.contains(myId)) ids.add(myId);
        ensureKeys(ids);
        JsonObject map = new JsonObject();
        for (String id : ids) {
            String pub = pubKeys.get(id);
            if (pub == null) continue; // member without a key yet
            map.addProperty(id, DcpCrypto.encryptMessage(plaintext, secretForPub(pub)));
        }
        return GSON.toJson(map);
    }

    private static String decryptForGroup(String contentJson, String senderId) throws Exception {
        JsonObject map = JsonParser.parseString(contentJson).getAsJsonObject();
        if (!map.has(myId)) return null;
        String senderPub = pubKeys.get(senderId);
        if (senderPub == null) { ensureKeys(List.of(senderId)); senderPub = pubKeys.get(senderId); }
        if (senderPub == null) return null;
        return DcpCrypto.decryptMessage(map.get(myId).getAsString(), secretForPub(senderPub));
    }

    // attachments

    // Authenticated fetch + AES-GCM decrypt of an attachment (blocking; call from a worker thread).
    public static byte[] fetchAttachment(Att a) throws Exception {
        if (a.expiresAt != null) { try { if (Instant.parse(a.expiresAt).toEpochMilli() <= System.currentTimeMillis()) return null; } catch (Exception ignored) {} }
        String token = DcpLink.token();
        if (token == null) return null;
        HttpURLConnection c = (HttpURLConnection) new URL(API + "/api/media/" + enc(a.id)).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        if (c.getResponseCode() / 100 != 2) return null;
        byte[] encrypted;
        try (InputStream is = c.getInputStream()) { encrypted = is.readNBytes(8_000_000); }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(Base64.getDecoder().decode(a.key), "AES"), new GCMParameterSpec(128, Base64.getDecoder().decode(a.iv)));
        return cipher.doFinal(encrypted);
    }

    private static final long MAX_ATTACHMENT = 3_500_000; // keeps the base64 body under DCP's 5 MB limit

    // Encrypts a local image/video with a fresh AES-GCM key, uploads it, and sends the attachment card. Returns an error or null.
    public static String sendAttachment(String id, Path file) {
        Chat chat = find(id);
        if (!ready) return "DogeGage Chat isn't connected yet.";
        if (chat == null) return "Unknown chat.";
        if (!chat.canPost) return "Only admins can post in " + chat.name + ".";
        String name = file.getFileName().toString().toLowerCase();
        String mime = name.endsWith(".png") ? "image/png" : name.endsWith(".jpg") || name.endsWith(".jpeg") ? "image/jpeg"
                : name.endsWith(".gif") ? "image/gif" : name.endsWith(".webp") ? "image/webp" : name.endsWith(".mp4") ? "video/mp4" : name.endsWith(".webm") ? "video/webm" : null;
        if (mime == null) return "DogeGage Chat only accepts images (png, jpg, gif, webp) and short videos (mp4, webm).";
        long size;
        try { size = Files.size(file); } catch (Exception e) { return "Couldn't read that file."; }
        if (size > MAX_ATTACHMENT) return "That file is too large (max " + (MAX_ATTACHMENT / 1_000_000.0) + " MB).";
        String display = "[Attachment] " + file.getFileName();
        run(() -> {
            try {
                byte[] plain = Files.readAllBytes(file);
                byte[] keyBytes = new byte[32], iv = new byte[12];
                RANDOM.nextBytes(keyBytes); RANDOM.nextBytes(iv);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(keyBytes, "AES"), new GCMParameterSpec(128, iv));
                JsonObject body = new JsonObject();
                body.addProperty("kind", "attachment");
                body.addProperty("mime", "application/octet-stream");
                body.addProperty("data", Base64.getEncoder().encodeToString(cipher.doFinal(plain)));
                body.addProperty("chatId", chatId(chat));
                JsonObject up = request("POST", "/api/media", body).getAsJsonObject();
                JsonObject card = new JsonObject();
                card.addProperty("kind", "attachment");
                card.addProperty("id", up.get("id").getAsString());
                String fn = file.getFileName().toString();
                card.addProperty("name", fn.length() > 100 ? fn.substring(0, 100) : fn);
                card.addProperty("mime", mime);
                card.addProperty("expiresAt", up.has("expiresAt") && !up.get("expiresAt").isJsonNull() ? up.get("expiresAt").getAsString() : Instant.now().plusSeconds(43200).toString());
                card.addProperty("key", Base64.getEncoder().encodeToString(keyBytes));
                card.addProperty("iv", Base64.getEncoder().encodeToString(iv));
                sendPlain(id, GSON.toJson(card), display);
            } catch (Throwable t) {
                error = t.getMessage() == null ? "Couldn't upload the attachment" : t.getMessage();
            }
        });
        return null;
    }

    // game chat passthrough

    // Echo an incoming DCP message into the Minecraft chat as "[DCP] Name: text" (in-world only).
    private static void passthrough(Chat chat, Msg m) {
        try {
            if (net.minecraft.client.MinecraftClient.getInstance().player == null) return;
            String body = m.text == null ? "" : m.text.replace('\n', ' ');
            if (body.length() > 220) body = body.substring(0, 219) + "…";
            String sender = m.senderName.isEmpty() ? "?" : m.senderName;
            String who = chat.group ? chat.name + " §7· §f" + sender : chat.name;
            String popupName = chat.group ? chat.name + " · " + sender : chat.name;
            final String line = "§9[DCP] §f" + who + "§7: §f" + body;
            // same cache key as the DCP tab, so the picture is already loaded when the popup appears
            String pic = chat.group ? mediaUrl(chat.icon) : chat.avatarUrl;
            com.leatherclient.mod.util.MessageAlerts.incoming("DCP", com.leatherclient.mod.util.MessageAlerts.DCP_COLOR, popupName, body, "dcp:" + chat.id, pic, null, () -> {
                com.leatherclient.bridge.TextCompat.chatLine(line);
                if (!hinted) {
                    hinted = true;
                    com.leatherclient.bridge.TextCompat.chatLine("§7(reply with §f/dogegage dcp reply <message>§7)");
                }
            });
        } catch (Throwable ignored) {}
    }

    // helpers

    private static CopyOnWriteArrayList<Msg> list(String id) {
        return messages.computeIfAbsent(id, k -> new CopyOnWriteArrayList<>());
    }

    private static String dmChatId(String peer) {
        return myId.compareTo(peer) < 0 ? myId + "_" + peer : peer + "_" + myId;
    }

    private static String chatId(Chat chat) {
        return chat.group ? chat.id : dmChatId(chat.id);
    }

    private static String peerOf(String chatId) {
        for (String id : chatId.split("_")) if (!id.equals(myId)) return id;
        return null;
    }

    private static List<String> stringList(String json) {
        List<String> out = new ArrayList<>();
        if (json == null || json.isEmpty()) return out;
        try { for (JsonElement e : JsonParser.parseString(json).getAsJsonArray()) out.add(e.getAsString()); } catch (Exception ignored) {}
        return out;
    }

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : null;
    }

    private static String firstNonEmpty(String... v) {
        for (String s : v) if (s != null && !s.isEmpty()) return s;
        return "";
    }

    // DCP stores message times with SQLite's CURRENT_TIMESTAMP ("2026-10-30 03:44:04", UTC, no 'T' or 'Z'),
    // while other fields use full ISO strings - accept both.
    private static long parseTime(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            String t = s.trim();
            if (t.indexOf('T') < 0) t = t.replace(' ', 'T');
            if (!(t.endsWith("Z") || t.matches(".*[+-]\\d\\d:?\\d\\d$"))) t += "Z";
            return Instant.parse(t).toEpochMilli();
        } catch (Exception e) {
            return 0;
        }
    }

    // Public (no auth) media for bundle icons: icon = "media:<id>".
    public static String mediaUrl(String icon) {
        return icon != null && icon.startsWith("media:") ? API + "/api/media/" + enc(icon.substring(6)) + "?v=2" : null;
    }

    // "Playing LeatherClient" for your DCP friends, in place of plain online/idle/dnd. The server hides it when
    // you're invisible and forgets it ~3 minutes after the last heartbeat, so a crash clears itself.
    private static void reportPlaying() {
        try {
            JsonObject body = new JsonObject();
            body.addProperty("activity", "leatherclient");
            request("POST", "/api/presence/activity", body);
        } catch (Exception ignored) {} // older DCP server without this route: just no status
    }

    // On quit: clear it right away instead of waiting for it to expire. Short timeouts so closing the game never hangs.
    private static void clearPlaying() {
        String token = DcpLink.token();
        if (!ready || token == null) return;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(API + "/api/presence/activity").openConnection();
            c.setRequestMethod("DELETE");
            c.setConnectTimeout(1500);
            c.setReadTimeout(1500);
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.getResponseCode();
            c.disconnect();
        } catch (Exception ignored) {}
    }

    private static JsonElement request(String method, String path, JsonObject body) throws Exception {
        String token = DcpLink.token();
        if (token == null) throw new IllegalStateException("Not linked");
        HttpURLConnection c = (HttpURLConnection) new URL(API + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = c.getOutputStream()) { out.write(GSON.toJson(body).getBytes(StandardCharsets.UTF_8)); }
        }
        int code = c.getResponseCode();
        InputStream is = code / 100 == 2 ? c.getInputStream() : c.getErrorStream();
        JsonElement json = is == null ? new JsonObject() : JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        if (code == 401) { DcpLink.tokenRejected(); throw new IllegalStateException("Link expired - link again"); }
        if (code / 100 != 2) {
            String msg = json.isJsonObject() && json.getAsJsonObject().has("error") ? json.getAsJsonObject().get("error").getAsString() : "HTTP " + code;
            throw new IllegalStateException(msg);
        }
        return json;
    }
}
