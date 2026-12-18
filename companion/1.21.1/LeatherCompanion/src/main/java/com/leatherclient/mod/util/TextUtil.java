package com.leatherclient.mod.util;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.font.TextRenderer;

// Reflection for DrawContext's text-draw signature now lives in LeatherBridge's RenderCompat.
public class TextUtil {

    public static void drawTextWithShadow(DrawContext context, TextRenderer renderer, String text, int x, int y, int color) {
        boolean shadow = !com.leatherclient.mod.config.LeatherConfig.isSuperDuperFastMode();
        drawText(context, renderer, text, x, y, color, shadow);
    }

    public static void drawText(DrawContext context, TextRenderer renderer, String text, int x, int y, int color, boolean shadow) {
        com.leatherclient.bridge.RenderCompat.drawText(context, renderer, text, x, y, color, shadow);
    }

    private static java.lang.reflect.Method drawTextObject;

    // DrawContext.drawText returns int on 1.21.1 and void on 1.21.11, so a direct call only links on one of them.
    public static void drawText(DrawContext context, TextRenderer renderer, net.minecraft.text.Text text, int x, int y, int color, boolean shadow) {
        try {
            if (drawTextObject == null) {
                for (java.lang.reflect.Method m : DrawContext.class.getMethods()) {
                    Class<?>[] p = m.getParameterTypes();
                    if (p.length == 6 && p[0] == TextRenderer.class && p[1] == net.minecraft.text.Text.class && p[2] == int.class && p[5] == boolean.class) drawTextObject = m;
                }
            }
            if (drawTextObject != null) drawTextObject.invoke(context, renderer, text, x, y, color, shadow);
        } catch (Throwable ignored) {}
    }
}
