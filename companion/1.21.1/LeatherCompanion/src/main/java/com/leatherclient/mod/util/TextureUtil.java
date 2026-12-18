package com.leatherclient.mod.util;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

// Reflection for texture construction/blit signatures now lives in LeatherBridge's RenderCompat.
public class TextureUtil {

    public static NativeImageBackedTexture createTexture(NativeImage image) {
        return com.leatherclient.bridge.RenderCompat.createTexture(image);
    }

    public static void drawTexture(DrawContext context, Identifier id, int x, int y, int u, int v, int width, int height, int texWidth, int texHeight) {
        com.leatherclient.bridge.RenderCompat.drawTexture(context, id, x, y, u, v, width, height, texWidth, texHeight);
    }
}
