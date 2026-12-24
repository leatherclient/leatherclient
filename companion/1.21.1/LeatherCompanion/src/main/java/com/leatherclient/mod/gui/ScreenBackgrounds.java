package com.leatherclient.mod.gui;

import com.leatherclient.bridge.RenderCompat;
import com.leatherclient.mod.util.TextureUtil;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import java.io.File;
import java.io.FileInputStream;
import java.util.HashMap;
import java.util.Map;

// Loads and caches per-screen background images. Files are read once (and reloaded if the file's
// modified time changes), uploaded as a normal GUI texture, then stretched to fill the screen by
// RenderCompat.drawTextureFill before the screen's widgets render.
public final class ScreenBackgrounds {

    private ScreenBackgrounds() {}

    private static final class Entry {
        final Identifier id;
        final int width, height;
        final long modified;
        Entry(Identifier id, int width, int height, long modified) {
            this.id = id; this.width = width; this.height = height; this.modified = modified;
        }
    }

    private static final Map<String, Entry> CACHE = new HashMap<>();
    private static final Map<String, Long> FAILED = new HashMap<>();

    private static Entry load(String path) {
        if (path == null || path.isEmpty()) return null;
        File file = new File(path);
        if (!file.isFile()) return null;
        long modified = file.lastModified();
        Entry cached = CACHE.get(path);
        if (cached != null && cached.modified == modified) return cached;
        Long failedMod = FAILED.get(path);
        if (failedMod != null && failedMod == modified) return null;

        NativeImage image = null;
        boolean handedOff = false;
        try (FileInputStream in = new FileInputStream(file)) {
            image = NativeImage.read(in);
            int w = image.getWidth(), h = image.getHeight();
            NativeImageBackedTexture texture = TextureUtil.createTexture(image);
            if (texture == null || w <= 0 || h <= 0) {
                FAILED.put(path, modified);
                return null;
            }
            String key = Integer.toHexString(path.hashCode()) + "_" + Long.toHexString(modified);
            Identifier id = RenderCompat.textureIdentifier("leathercompanion", "screenbg_" + key);
            RenderCompat.registerTexture(id, texture);
            handedOff = true;
            Entry entry = new Entry(id, w, h, modified);
            CACHE.put(path, entry);
            FAILED.remove(path);
            return entry;
        } catch (Throwable t) {
            FAILED.put(path, modified);
            return null;
        } finally {
            if (image != null && !handedOff) {
                try { image.close(); } catch (Throwable ignored) {}
            }
        }
    }

    public static boolean failed(String path) {
        return path != null && FAILED.containsKey(path);
    }

    public static String displayName(String path) {
        if (path == null || path.isEmpty()) return "";
        String name = new File(path).getName();
        return name.length() > 34 ? name.substring(0, 31) + "..." : name;
    }

    public static void draw(DrawContext context, String path, int screenW, int screenH) {
        Entry entry = load(path);
        if (entry == null) return;
        RenderCompat.drawTextureFill(context, entry.id, screenW, screenH, entry.width, entry.height);
    }
}
