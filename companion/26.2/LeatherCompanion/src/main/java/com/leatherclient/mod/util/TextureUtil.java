package com.leatherclient.mod.util;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

// Reflection for texture construction/blit signatures now lives in LeatherBridge's RenderCompat.
public class TextureUtil {

    public static DynamicTexture createTexture(NativeImage image) {
        return com.leatherclient.bridge.RenderCompat.createTexture(image);
    }

    public static void drawTexture(GuiGraphicsExtractor context, Identifier id, int x, int y, int u, int v, int width, int height, int texWidth, int texHeight) {
        com.leatherclient.bridge.RenderCompat.drawTexture(context, id, x, y, u, v, width, height, texWidth, texHeight);
    }
}
