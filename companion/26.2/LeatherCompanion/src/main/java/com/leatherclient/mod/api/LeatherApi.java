package com.leatherclient.mod.api;

import com.leatherclient.mod.network.LeatherNetworkClient;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;

public class LeatherApi {

    public static class UserProfile {
        public final boolean isLeatherUser;
        public final String equippedBackPaper;

        public UserProfile(boolean isLeatherUser, String equippedBackPaper) {
            this.isLeatherUser = isLeatherUser;
            this.equippedBackPaper = equippedBackPaper;
        }
    }

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            String address = com.leatherclient.bridge.ConnectCompat.getServerAddress(client);
            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
            if (net != null) {
                net.setServerId(address);
            }
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
            if (net != null) {
                net.setServerId("");
            }
        });
    }

    /**
     * Instantly looks up a user's profile from the local WebSocket cache.
     * ZERO network delay, ZERO HTTP requests!
     */
    public static UserProfile getProfile(String playerName) {
        if (playerName == null || playerName.isEmpty()) return new UserProfile(false, null);

        Minecraft client = Minecraft.getInstance();
        if (client.getUser() != null && playerName.equalsIgnoreCase(client.getUser().getName())) {
            LeatherNetworkClient net = LeatherNetworkClient.getInstance();
            if (net != null && net.getProfile() != null && net.getProfile().equippedBackPaper != null && !net.getProfile().equippedBackPaper.isEmpty()) {
                return new UserProfile(true, net.getProfile().equippedBackPaper);
            }
            return new UserProfile(true, null); // no Leather cape equipped: leave the vanilla/real cape alone
        }

        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net != null) {
            LeatherNetworkClient.LeatherUserData user = net.getUserData(playerName);
            if (user != null) {
                return new UserProfile(true, user.equippedBackPaper);
            }
            net.maybeRefreshPresence();
        }
        
        return new UserProfile(false, null);
    }

    private static final java.util.Map<String, Boolean> CAPE_STATUS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, Boolean> BADGE_STATUS = new java.util.concurrent.ConcurrentHashMap<>();

    public static boolean isLeatherUser(String playerName) {
        if (playerName == null || playerName.isEmpty()) return false;
        
        Minecraft client = Minecraft.getInstance();
        if (client.getUser() != null && playerName.equalsIgnoreCase(client.getUser().getName())) {
            return true;
        }

        LeatherNetworkClient net = LeatherNetworkClient.getInstance();
        if (net == null) return false;
        if (net.getUserData(playerName) != null) return true;
        // Unknown name: pull a fresh presence list (throttled), so a player who only just joined
        // gets their badge on a later frame instead of staying unbadged for the session.
        net.maybeRefreshPresence();
        return false;
    }

    // Vanilla cape atlas is 64x32 with the body at 10x16. At 16x that body is exactly 160x256,
    // which is what the back-paper creator exports, so new art copies in 1:1 with no resampling.
    private static final int ATLAS_SCALE = 16;
    private static final int FACE_W = 10 * ATLAS_SCALE;
    private static final int FACE_H = 16 * ATLAS_SCALE;
    private static final int EDGE = ATLAS_SCALE;

    private static com.mojang.blaze3d.platform.NativeImage formatCapeTexture(com.mojang.blaze3d.platform.NativeImage original) {
        com.mojang.blaze3d.platform.NativeImage atlas =
            new com.mojang.blaze3d.platform.NativeImage(64 * ATLAS_SCALE, 32 * ATLAS_SCALE, true);

        com.mojang.blaze3d.platform.NativeImage face =
            new com.mojang.blaze3d.platform.NativeImage(FACE_W, FACE_H, true);
        cropCoverInto(original, face);

        blit(atlas, face, EDGE, EDGE);
        blit(atlas, face, 12 * ATLAS_SCALE, EDGE);

        copyStrip(atlas, face, 0, 0, FACE_W, EDGE, EDGE, 0);
        copyStrip(atlas, face, 0, FACE_H - EDGE, FACE_W, EDGE, 11 * ATLAS_SCALE, 0);
        copyStrip(atlas, face, 0, 0, EDGE, FACE_H, 0, EDGE);
        copyStrip(atlas, face, FACE_W - EDGE, 0, EDGE, FACE_H, 11 * ATLAS_SCALE, EDGE);

        face.close();
        original.close();
        return atlas;
    }

    /** Largest centred sub-rect of src matching dest's aspect, scaled to fill dest. No stretching. */
    private static void cropCoverInto(com.mojang.blaze3d.platform.NativeImage src, com.mojang.blaze3d.platform.NativeImage dest) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        int dw = dest.getWidth();
        int dh = dest.getHeight();

        int cropW = sw;
        int cropH = sh;
        if ((long) sw * dh > (long) dw * sh) {
            cropW = Math.max(1, (int) Math.round((double) sh * dw / dh));
        } else {
            cropH = Math.max(1, (int) Math.round((double) sw * dh / dw));
        }

        src.resizeSubRectTo((sw - cropW) / 2, (sh - cropH) / 2, cropW, cropH, dest);
    }

    private static void copyStrip(com.mojang.blaze3d.platform.NativeImage atlas,
                                  com.mojang.blaze3d.platform.NativeImage face,
                                  int srcX, int srcY, int w, int h, int destX, int destY) {
        com.mojang.blaze3d.platform.NativeImage strip =
            new com.mojang.blaze3d.platform.NativeImage(w, h, true);
        face.resizeSubRectTo(srcX, srcY, w, h, strip);
        blit(atlas, strip, destX, destY);
        strip.close();
    }

    // NativeImage#copyRect only copies within a single image (it's used for mirroring a region
    // onto another region of the SAME texture) - it can't move pixels between two different
    // NativeImage instances. That's why formatted was coming back blank: nothing ever actually
    // wrote into it. This does the real cross-image copy, pixel by pixel.
    //
    // Goes through RenderCompat instead of calling getColor/setColor directly - they went from
    // public to private on 1.21.11 (IllegalAccessError), replaced by getColorArgb/setColorArgb.
    private static void blit(com.mojang.blaze3d.platform.NativeImage dest, com.mojang.blaze3d.platform.NativeImage src, int destX, int destY) {
        for (int y = 0; y < src.getHeight(); y++) {
            for (int x = 0; x < src.getWidth(); x++) {
                com.leatherclient.bridge.RenderCompat.setPixelColor(dest, destX + x, destY + y, com.leatherclient.bridge.RenderCompat.getPixelColor(src, x, y));
            }
        }
    }

    public static String assetBase() {
        return System.getProperty("leather.api", "https://api.leatherclient.net");
    }

    /** Identifier paths only accept [a-z0-9_.-/]; anything else throws, and this runs per-frame. */
    private static String sanitize(String raw) {
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = Character.toLowerCase(raw.charAt(i));
            sb.append((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-' ? c : '_');
        }
        return sb.toString();
    }

    // Resolved Identifiers are cached by idStr once a download finishes, so a cache hit returns the
    // same object instead of reconstructing an equal-but-new Identifier every frame it's requested.
    private static final java.util.Map<String, net.minecraft.resources.Identifier> RESOLVED_ID_CACHE = new java.util.concurrent.ConcurrentHashMap<>();

    // Downloads that are currently running, and when a failed one may be tried again. A failure used to be
    // remembered for the whole session, so one dropped request left that cape missing until restart.
    private static final java.util.Set<String> IN_FLIGHT = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static final java.util.Map<String, Long> RETRY_AT = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long RETRY_MS = 15_000;
    private static volatile int generation = 0;

    public static int generation() { return generation; }

    // A resource reload (F3+T, pack change) destroys textures we registered by hand. Forget them all so the
    // next request downloads and registers fresh ones under new ids.
    public static void invalidateTextures() {
        com.leatherclient.mod.network.SkinManager.invalidateAll();
        RESOLVED_ID_CACHE.clear();
        CAPE_STATUS.clear();
        BADGE_STATUS.clear();
        RETRY_AT.clear();
        generation++;
    }

    private static net.minecraft.resources.Identifier downloadTexture(String type, String idStr, java.util.Map<String, Boolean> statusMap, String urlPath) {
        if (idStr == null || idStr.isEmpty()) return null;

        net.minecraft.resources.Identifier cachedId = RESOLVED_ID_CACHE.get(idStr);
        if (cachedId != null) return cachedId;

        if (IN_FLIGHT.contains(idStr)) return null;
        Long retryAt = RETRY_AT.get(idStr);
        if (retryAt != null && System.currentTimeMillis() < retryAt) return null;

        final int gen = generation;
        net.minecraft.resources.Identifier id;
        try {
            id = com.leatherclient.bridge.RenderCompat.textureIdentifier("leathercompanion", "dynamic_" + type + "_" + sanitize(idStr) + (gen > 0 ? "_g" + gen : ""));
        } catch (Exception e) {
            RETRY_AT.put(idStr, System.currentTimeMillis() + RETRY_MS);
            return null;
        }

        IN_FLIGHT.add(idStr);
        statusMap.put(idStr, false);

        java.util.concurrent.CompletableFuture.runAsync(() -> {
            boolean handedOff = false;
            try {
                java.net.URL url = new java.net.URL(assetBase() + "/assets/" + urlPath + "/"
                    + java.net.URLEncoder.encode(idStr, "UTF-8") + ".png");
                java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", "LeatherCompanion/2.4");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(15000);

                int responseCode = conn.getResponseCode();

                if (responseCode == 200) {
                    com.mojang.blaze3d.platform.NativeImage originalImage;
                    try (java.io.InputStream in = conn.getInputStream()) {
                        originalImage = com.mojang.blaze3d.platform.NativeImage.read(in);
                    }

                    final com.mojang.blaze3d.platform.NativeImage finalImage =
                        type.equals("cape") ? formatCapeTexture(originalImage) : originalImage;

                    handedOff = true;
                    com.leatherclient.bridge.RenderCompat.recordRenderCall(() -> {
                        try {
                            if (gen != generation) { finalImage.close(); return; } // reload happened mid-download
                            net.minecraft.client.renderer.texture.DynamicTexture tex =
                                com.leatherclient.mod.util.TextureUtil.createTexture(finalImage);
                            if (tex == null) {
                                System.err.println("[LeatherCompanion] " + type + " \"" + idStr + "\" downloaded fine but RenderCompat.createTexture "
                                    + "couldn't build a GPU texture from it (see LeatherBridge logs above)");
                                finalImage.close();
                                RETRY_AT.put(idStr, System.currentTimeMillis() + RETRY_MS);
                                return;
                            }
                            com.leatherclient.bridge.RenderCompat.registerTexture(id, tex);
                            statusMap.put(idStr, true);
                            RESOLVED_ID_CACHE.put(idStr, id);
                            RETRY_AT.remove(idStr);
                        } finally {
                            IN_FLIGHT.remove(idStr);
                        }
                    });
                } else {
                    System.err.println("[LeatherCompanion] " + type + " download for \"" + idStr + "\" got HTTP "
                        + responseCode + " from " + url + " - retrying in " + (RETRY_MS / 1000) + "s");
                    RETRY_AT.put(idStr, System.currentTimeMillis() + RETRY_MS);
                }
            } catch (Throwable t) {
                System.err.println("[LeatherCompanion] Failed to download " + type + " " + idStr + ": " + t + " - retrying in " + (RETRY_MS / 1000) + "s");
                RETRY_AT.put(idStr, System.currentTimeMillis() + RETRY_MS);
            } finally {
                if (!handedOff) IN_FLIGHT.remove(idStr);
            }
        });

        return null;
    }

    public static net.minecraft.resources.Identifier getCapeTexture(String paperId) {
        return downloadTexture("cape", paperId, CAPE_STATUS, "back-papers");
    }
}
