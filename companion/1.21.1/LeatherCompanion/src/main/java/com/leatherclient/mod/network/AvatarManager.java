package com.leatherclient.mod.network;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.InputStream;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public class AvatarManager {

    private static final Map<String, Identifier> AVATAR_CACHE = new HashMap<>();

    public static Identifier getDiscordAvatar(String discordId, String avatarHash) {
        if (discordId == null || avatarHash == null) return null;

        String key = "discord_" + discordId + "_" + avatarHash;
        // Called every frame per visible avatar while a social page is open - once the fetch
        // resolves, this is the steady state, so it should cost exactly one map lookup, not two.
        Identifier cached = AVATAR_CACHE.get(key);
        if (cached != null) return cached;
        if (AVATAR_CACHE.containsKey(key)) return null; // still pending, don't re-fetch

        AVATAR_CACHE.put(key, null);

        CompletableFuture.runAsync(() -> {
            try {
                String urlStr = "https://cdn.discordapp.com/avatars/" + discordId + "/" + avatarHash + ".png?size=32";
                try (InputStream in = new URL(urlStr).openStream()) {
                    NativeImage image = NativeImage.read(in);
                    com.leatherclient.bridge.RenderCompat.recordRenderCall(() -> {
                        NativeImageBackedTexture texture = com.leatherclient.mod.util.TextureUtil.createTexture(image);
                        Identifier id = com.leatherclient.bridge.RenderCompat.textureIdentifier("leather", key);
                        com.leatherclient.bridge.RenderCompat.registerTexture(id, texture);
                        AVATAR_CACHE.put(key, id);
                    });
                }
            } catch (Exception e) {
                System.out.println("Failed to fetch Discord avatar for " + discordId);
            }
        });

        return null;
    }

    public static Identifier getMinecraftAvatar(String username) {
        if (username == null || username.isEmpty()) return null;

        String key = "mc_" + username;
        Identifier cached = AVATAR_CACHE.get(key);
        if (cached != null) return cached;
        if (AVATAR_CACHE.containsKey(key)) return null; // still pending, don't re-fetch

        AVATAR_CACHE.put(key, null);

        CompletableFuture.runAsync(() -> {
            try {
                String urlStr = "https://minotar.net/helm/" + username + "/16.png";
                try (InputStream in = new URL(urlStr).openStream()) {
                    NativeImage image = NativeImage.read(in);
                    com.leatherclient.bridge.RenderCompat.recordRenderCall(() -> {
                        NativeImageBackedTexture texture = com.leatherclient.mod.util.TextureUtil.createTexture(image);
                        Identifier id = com.leatherclient.bridge.RenderCompat.textureIdentifier("leather", key.toLowerCase());
                        com.leatherclient.bridge.RenderCompat.registerTexture(id, texture);
                        AVATAR_CACHE.put(key, id);
                    });
                }
            } catch (Exception e) {
                System.out.println("Failed to fetch Minecraft avatar for " + username);
            }
        });

        return null;
    }
}
