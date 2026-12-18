package com.leatherclient.mod.util;

import net.minecraft.client.gui.GuiGraphicsExtractor;

// In-game HUD modules draw through the GUI render state (NanoVG only exists at the framebuffer
// hook), so rounded corners are built from plain rectangle fills: a middle band, then one row per
// corner line inset along a circle, with the edge pixel of each row drawn at partial alpha for a
// soft anti-aliased curve. Fills never overlap, so translucent backgrounds (e.g. 0x88000000) keep
// a uniform alpha. 26.x removed the legacy BufferBuilder/RenderSystem immediate-mode path this
// class used to have for batching - the fill-based path is now the only one, and GuiGraphicsExtractor
// batches the quads itself.
public class RoundedUtil {

    // Kept for call sites that wrap a whole render pass; the extractor does its own batching now.
    public static void beginBatch() {
    }

    public static void endBatch() {
    }

    public static void flushNow() {
    }

    public static void drawRoundedRect(GuiGraphicsExtractor context, float xf, float yf, float wf, float hf, float rf, int color) {
        int x = Math.round(xf), y = Math.round(yf), w = Math.round(wf), h = Math.round(hf);
        if (w <= 0 || h <= 0) return;
        int r = Math.min(Math.round(rf), Math.min(w, h) / 2);
        if (r <= 1) {
            com.leatherclient.bridge.RenderCompat.fill(context, x, y, x + w, y + h, color);
            return;
        }
        int alpha = color >>> 24, rgb = color & 0xFFFFFF;
        com.leatherclient.bridge.RenderCompat.fill(context, x, y + r, x + w, y + h - r, color); // middle band
        for (int row = 0; row < r; row++) {
            double dy = r - row - 0.5;                       // vertical distance from the corner circle's centre
            double inset = r - Math.sqrt(r * (double) r - dy * dy);
            int i = (int) Math.floor(inset);
            int edgeAlpha = (int) Math.round(alpha * (1.0 - (inset - i)));
            int edge = (edgeAlpha << 24) | rgb;
            int[] rows = {y + row, y + h - 1 - row};         // top and bottom mirror each other
            for (int ry : rows) {
                if (edgeAlpha > 0) {
                    com.leatherclient.bridge.RenderCompat.fill(context, x + i, ry, x + i + 1, ry + 1, edge);
                    com.leatherclient.bridge.RenderCompat.fill(context, x + w - i - 1, ry, x + w - i, ry + 1, edge);
                }
                if (w - 2 * (i + 1) > 0) com.leatherclient.bridge.RenderCompat.fill(context, x + i + 1, ry, x + w - i - 1, ry + 1, color);
            }
        }
    }
}
