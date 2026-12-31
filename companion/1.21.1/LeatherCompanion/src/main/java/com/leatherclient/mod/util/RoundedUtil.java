package com.leatherclient.mod.util;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.*;

public class RoundedUtil {

    // Shared batch: lets many rounded rects in the same frame share one shader bind / blend
    // toggle / draw call instead of paying that GPU state-change cost per shape.
    private static int batchDepth = 0;
    // Lazily created on the first shape actually queued this batch. Most HUD modules are
    // disabled by default, so plenty of frames queue zero rects - and BufferBuilder.end()
    // throws if called with nothing written - so we simply never open one when unneeded.
    private static BufferBuilder batchBuilder = null;

    // Call once around a whole render pass (a HUD frame, a Screen#render) that may draw many
    // rounded rects. Safe to nest - only the outermost begin/end pair actually opens/flushes.
    public static void beginBatch() {
        batchDepth++;
    }

    public static void endBatch() {
        if (batchDepth == 0) return;
        batchDepth--;
        if (batchDepth == 0 && batchBuilder != null) {
            flush(batchBuilder);
            batchBuilder = null;
        }
    }

    // Draws whatever's queued right now without closing the outer batch. Required before
    // touching DrawContext#enableScissor/disableScissor - the deferred endBatch() draw call
    // happens long after those run, so it applies whatever scissor state is active by then
    // (usually none), silently ignoring the clip every queued shape thought it was getting.
    public static void flushNow() {
        if (batchBuilder != null) {
            flush(batchBuilder);
            batchBuilder = null;
        }
    }

    private static void flush(BufferBuilder builder) {
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShader(GameRenderer::getPositionColorProgram);
        RenderSystem.disableCull(); // Fix backface culling hiding the polygons

        BufferRenderer.drawWithGlobalProgram(builder.end());

        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    // In-game HUD modules draw through DrawContext (NanoVG only exists at the framebuffer hook, and custom vertex
    // geometry isn't portable across the game versions we run on), so rounded corners are built from plain
    // rectangle fills: a middle band, then one row per corner line inset along a circle, with the edge pixel of
    // each row drawn at partial alpha for a soft anti-aliased curve. Fills never overlap, so translucent
    // backgrounds (e.g. 0x88000000) keep a uniform alpha.
    public static void drawRoundedRect(DrawContext context, float xf, float yf, float wf, float hf, float rf, int color) {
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
