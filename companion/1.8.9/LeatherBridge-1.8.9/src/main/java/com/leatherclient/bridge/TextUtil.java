package com.leatherclient.bridge;

import net.minecraft.client.font.TextRenderer;

public class TextUtil {
    public static int getWidth(TextRenderer renderer, String text) {
        if (renderer == null || text == null) return 0;
        return renderer.getStringWidth(text);
    }
    public static int getWidth(TextRenderer renderer, Object text) {
        if (renderer == null || text == null) return 0;
        return renderer.getStringWidth(text.toString());
    }
}
