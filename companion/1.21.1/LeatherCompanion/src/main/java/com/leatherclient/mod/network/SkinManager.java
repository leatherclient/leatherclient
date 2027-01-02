package com.leatherclient.mod.network;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Fetches custom skins from the Leather API (the "Leather skin service") for any skin that a
 * Leather Network user uploaded for their account. Works for cracked/offline accounts (and any
 * online account that also has a Leather custom skin stored).
 */
public final class SkinManager {

    public static final class ResolvedSkin {
        public final Identifier texture;
        public final String model;
        public final long updatedAt;

        ResolvedSkin(Identifier texture, String model, long updatedAt) {
            this.texture = texture;
            this.model = model;
            this.updatedAt = updatedAt;
        }
    }

    private static final Map<String, ResolvedSkin> CACHE = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final Map<String, Long> RETRY_AT = new ConcurrentHashMap<>();
    private static final long RETRY_MS = 20_000L;
    private static final long NOT_FOUND_RETRY_MS = 45_000L;
    private static volatile int generation = 0;

    private SkinManager() {}

    public static String accountTypeFor(String playerName) {
        if (playerName == null || playerName.isEmpty()) return "cracked";
        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net != null) {
            try {
                LeatherNetworkClient.LeatherUserData u = net.getUserData(playerName);
                if (u != null && u.accountType != null && !u.accountType.isEmpty()) return u.accountType;
                LeatherNetworkClient.ProfileData p = net.getProfile();
                if (p != null) {
                    if (p.name != null && p.name.equalsIgnoreCase(playerName) && p.accountType != null && !p.accountType.isEmpty()) {
                        return p.accountType;
                    }
                    if (p.accountType != null && !p.accountType.isEmpty()) return p.accountType;
                }
            } catch (Throwable ignored) {}
        }
        return "cracked";
    }

    private static String normalizeType(String accountType) {
        return "msa".equalsIgnoreCase(accountType) || "microsoft".equalsIgnoreCase(accountType) ? "msa" : "cracked";
    }

    private static String cacheKey(String playerName, String accountType) {
        return normalizeType(accountType) + ":" + playerName.toLowerCase(Locale.ROOT);
    }

    private static String sanitize(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            sb.append((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-' ? c : '_');
        }
        return sb.toString();
    }

    public static ResolvedSkin get(String playerName, String accountType) {
        if (playerName == null || playerName.isEmpty()) return null;
        String type = normalizeType(accountType);
        if ("msa".equals(type)) return null;
        String key = cacheKey(playerName, type);
        ResolvedSkin cached = CACHE.get(key);
        if (cached != null) return cached;
        Long retryAt = RETRY_AT.get(key);
        if (retryAt != null && System.currentTimeMillis() < retryAt) return null;
        if (IN_FLIGHT.add(key)) {
            final int gen = generation;
            final String lookupName = playerName;
            CompletableFuture.runAsync(() -> fetchAsync(key, lookupName, type, gen));
        }
        return null;
    }

    private static void fetchAsync(String key, String playerName, String type, int gen) {
        boolean handedOff = false;
        try {
            JsonObject meta = fetchMetadata(playerName, type, 5000, 8000);
            if (meta == null) {
                RETRY_AT.put(key, System.currentTimeMillis() + NOT_FOUND_RETRY_MS);
                return;
            }
            String model = meta.has("model") ? meta.get("model").getAsString() : "classic";
            long updatedAt = meta.has("updatedAt") ? meta.get("updatedAt").getAsLong() : 0L;
            String b64 = meta.has("imageBase64") ? meta.get("imageBase64").getAsString() : null;
            if (b64 == null || b64.isEmpty()) {
                RETRY_AT.put(key, System.currentTimeMillis() + NOT_FOUND_RETRY_MS);
                return;
            }
            byte[] png = Base64.getDecoder().decode(b64);
            NativeImage image = NativeImage.read(new ByteArrayInputStream(png));
            if (image.getWidth() != 64 || image.getHeight() != 64) {
                image.close();
                RETRY_AT.put(key, System.currentTimeMillis() + RETRY_MS);
                return;
            }
            Identifier id;
            try {
                id = com.leatherclient.bridge.RenderCompat.textureIdentifier(
                    "leathercompanion", "dynamic_skin_" + sanitize(key) + (gen > 0 ? "_g" + gen : ""));
            } catch (Exception e) {
                image.close();
                RETRY_AT.put(key, System.currentTimeMillis() + RETRY_MS);
                return;
            }
            handedOff = true;
            final String finalModel = model;
            com.leatherclient.bridge.RenderCompat.recordRenderCall(() -> {
                try {
                    if (gen != generation) {
                        image.close();
                        return;
                    }
                    NativeImageBackedTexture tex = com.leatherclient.mod.util.TextureUtil.createTexture(image);
                    if (tex == null) {
                        image.close();
                        RETRY_AT.put(key, System.currentTimeMillis() + RETRY_MS);
                        return;
                    }
                    com.leatherclient.bridge.RenderCompat.registerTexture(id, tex);
                    CACHE.put(key, new ResolvedSkin(id, finalModel, updatedAt));
                    RETRY_AT.remove(key);
                } catch (Throwable t) {
                    RETRY_AT.put(key, System.currentTimeMillis() + RETRY_MS);
                } finally {
                    IN_FLIGHT.remove(key);
                }
            });
        } catch (Throwable t) {
            RETRY_AT.put(key, System.currentTimeMillis() + RETRY_MS);
        } finally {
            if (!handedOff) IN_FLIGHT.remove(key);
        }
    }

    private static JsonObject fetchMetadata(String playerName, String type, int connectMs, int readMs) {
        HttpURLConnection conn = null;
        try {
            String base = com.leatherclient.mod.api.LeatherApi.assetBase();
            URL url = new URL(base + "/api/skins/" + URLEncoder.encode(playerName, StandardCharsets.UTF_8)
                + "?account_type=" + type);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "LeatherCompanion/2.4");
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            int code = conn.getResponseCode();
            if (code != 200) return null;
            try (InputStream in = conn.getInputStream()) {
                String body = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                return JsonParser.parseString(body).getAsJsonObject();
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Blocking helper for the title-screen skin preview: returns the custom 64x64 PNG bytes or null. */
    public static byte[] fetchCustomSkinPng(String playerName) {
        if (playerName == null || playerName.isEmpty()) return null;
        String type = normalizeType(accountTypeFor(playerName));
        if ("msa".equals(type)) return null;
        JsonObject meta = fetchMetadata(playerName, type, 2500, 4000);
        if (meta == null || !meta.has("imageBase64")) return null;
        try {
            return Base64.getDecoder().decode(meta.get("imageBase64").getAsString());
        } catch (Throwable t) {
            return null;
        }
    }

    /** Blocking helper for NanoVG menu heads: returns a 64x64 face PNG built from the custom skin, or null. */
    public static byte[] fetchCustomHeadPng(String playerName) {
        return headPngFromSkin(fetchCustomSkinPng(playerName));
    }

    // ---- Official Mojang skin fallback -----------------------------------------------------
    // minotar/other frontends cache skins for a while, so after changing a Microsoft account's
    // skin they kept showing the old one. Ask Mojang's own session server instead.

    private static final Map<String, byte[]> MOJANG_SKIN_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, byte[]> MOJANG_HEAD_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Long> MOJANG_RETRY_AT = new ConcurrentHashMap<>();
    private static final long MOJANG_RETRY_MS = 30_000L;

    private static byte[] httpGetBytes(String url, int connectMs, int readMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "LeatherCompanion/2.4");
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            if (conn.getResponseCode() != 200) return null;
            try (InputStream in = conn.getInputStream()) {
                return in.readAllBytes();
            }
        } catch (Throwable t) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String localMojangUuid(String playerName) {
        try {
            net.minecraft.client.MinecraftClient mc = net.minecraft.client.MinecraftClient.getInstance();
            if (mc == null || mc.getSession() == null) return null;
            if (!playerName.equalsIgnoreCase(mc.getSession().getUsername())) return null;
            java.util.UUID id = com.leatherclient.bridge.ProfileCompat.profileId(mc.getGameProfile());
            if (id != null) return id.toString().replace("-", "");
        } catch (Throwable ignored) {}
        return null;
    }

    private static String lookupMojangUuid(String playerName) {
        try {
            byte[] body = httpGetBytes("https://api.mojang.com/users/profiles/minecraft/"
                + URLEncoder.encode(playerName, StandardCharsets.UTF_8), 2500, 4000);
            if (body == null) return null;
            JsonObject o = JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
            return o.has("id") ? o.get("id").getAsString() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String mojangSkinUrl(String uuid) {
        try {
            byte[] body = httpGetBytes("https://sessionserver.mojang.com/session/minecraft/profile/" + uuid, 3000, 5000);
            if (body == null) return null;
            JsonObject o = JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!o.has("properties") || !o.get("properties").isJsonArray()) return null;
            for (com.google.gson.JsonElement el : o.getAsJsonArray("properties")) {
                if (!el.isJsonObject()) continue;
                JsonObject p = el.getAsJsonObject();
                if (p.has("name") && "textures".equals(p.get("name").getAsString()) && p.has("value")) {
                    byte[] decoded = Base64.getDecoder().decode(p.get("value").getAsString());
                    JsonObject tex = JsonParser.parseString(new String(decoded, StandardCharsets.UTF_8)).getAsJsonObject();
                    String url = tex.getAsJsonObject("textures").getAsJsonObject("SKIN").get("url").getAsString();
                    return url.startsWith("http://") ? "https://" + url.substring(7) : url;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    /** Fresh skin PNG straight from Mojang's session server (official skin, no third-party cache). */
    public static byte[] fetchMojangSkinPng(String playerName) {
        if (playerName == null || playerName.isEmpty()) return null;
        String key = playerName.toLowerCase(Locale.ROOT);
        byte[] cached = MOJANG_SKIN_CACHE.get(key);
        if (cached != null) return cached;
        Long retry = MOJANG_RETRY_AT.get(key);
        if (retry != null && System.currentTimeMillis() < retry) return null;
        try {
            String uuid = localMojangUuid(playerName);
            if (uuid == null || uuid.isEmpty()) uuid = lookupMojangUuid(playerName);
            if (uuid != null && !uuid.isEmpty()) {
                String url = mojangSkinUrl(uuid);
                if (url != null && !url.isEmpty()) {
                    byte[] png = httpGetBytes(url, 3000, 6000);
                    if (png != null && png.length > 0) {
                        MOJANG_SKIN_CACHE.put(key, png);
                        MOJANG_RETRY_AT.remove(key);
                        return png;
                    }
                }
            }
        } catch (Throwable ignored) {}
        MOJANG_RETRY_AT.put(key, System.currentTimeMillis() + MOJANG_RETRY_MS);
        return null;
    }

    public static byte[] fetchMojangHeadPng(String playerName) {
        if (playerName == null || playerName.isEmpty()) return null;
        String key = playerName.toLowerCase(Locale.ROOT);
        byte[] cached = MOJANG_HEAD_CACHE.get(key);
        if (cached != null) return cached;
        byte[] head = headPngFromSkin(fetchMojangSkinPng(playerName));
        if (head != null) MOJANG_HEAD_CACHE.put(key, head);
        return head;
    }

    private static byte[] headPngFromSkin(byte[] skinPng) {
        if (skinPng == null) return null;
        try {
            BufferedImage skin = ImageIO.read(new ByteArrayInputStream(skinPng));
            if (skin == null || skin.getWidth() < 64 || skin.getHeight() < 64) return null;
            BufferedImage face = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 8; y++) {
                for (int x = 0; x < 8; x++) {
                    int base = skin.getRGB(8 + x, 8 + y);
                    int hat = skin.getRGB(40 + x, 8 + y);
                    face.setRGB(x, y, blendOver(hat, base));
                }
            }
            BufferedImage out = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = out.createGraphics();
            g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(face, 0, 0, 64, 64, null);
            g.dispose();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            ImageIO.write(out, "png", bos);
            return bos.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    private static int blendOver(int top, int bottom) {
        int ta = (top >>> 24) & 0xFF;
        if (ta == 0) return bottom;
        if (ta == 255) return top;
        float a = ta / 255f;
        float ba = ((bottom >>> 24) & 0xFF) / 255f;
        float outA = a + ba * (1f - a);
        if (outA <= 0f) return 0;
        int r = Math.round((((top >>> 16) & 0xFF) * a + ((bottom >>> 16) & 0xFF) * ba * (1f - a)) / outA);
        int g = Math.round((((top >>> 8) & 0xFF) * a + ((bottom >>> 8) & 0xFF) * ba * (1f - a)) / outA);
        int b = Math.round(((top & 0xFF) * a + (bottom & 0xFF) * ba * (1f - a)) / outA);
        return (Math.round(outA * 255f) << 24) | (r << 16) | (g << 8) | b;
    }

    public static void invalidate(String playerName, String accountType) {
        if (playerName == null || playerName.isEmpty()) return;
        String lower = playerName.toLowerCase(Locale.ROOT);
        if (accountType != null && !accountType.isEmpty()) {
            String key = cacheKey(playerName, normalizeType(accountType));
            CACHE.remove(key);
            RETRY_AT.remove(key);
        }
        CACHE.keySet().removeIf(k -> k.endsWith(":" + lower));
        RETRY_AT.keySet().removeIf(k -> k.endsWith(":" + lower));
        MOJANG_SKIN_CACHE.remove(lower);
        MOJANG_HEAD_CACHE.remove(lower);
        MOJANG_RETRY_AT.remove(lower);
        try { com.leatherclient.mod.gui.TitlePlayerPreview.invalidateSkin(playerName); } catch (Throwable ignored) {}
        try { com.leatherclient.mod.util.NanoVgRenderer.invalidateSkin(playerName); } catch (Throwable ignored) {}
    }

    public static void invalidateAll() {
        CACHE.clear();
        RETRY_AT.clear();
        IN_FLIGHT.clear();
        generation++;
    }
}
