package com.leatherclient.mod.util;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.*;
import org.joml.Matrix4f;

public class RoundedUtil {

    // We cache the sine/cosine values for perfectly optimized corners
    private static final int CORNER_RESOLUTION = 12; // High quality, low vertex count
    private static final float[] CORNER_X = new float[CORNER_RESOLUTION + 1];
    private static final float[] CORNER_Y = new float[CORNER_RESOLUTION + 1];
    private static final int PERIMETER_POINTS = (CORNER_RESOLUTION + 1) * 4;

    // Reused every call instead of allocating - render thread only, never touched concurrently
    private static final float[] scratchX = new float[PERIMETER_POINTS];
    private static final float[] scratchY = new float[PERIMETER_POINTS];

    static {
        for (int i = 0; i <= CORNER_RESOLUTION; i++) {
            double angle = (Math.PI / 2) * (i / (double) CORNER_RESOLUTION);
            CORNER_X[i] = (float) Math.sin(angle);
            CORNER_Y[i] = (float) Math.cos(angle);
        }
    }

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

    private static void computePerimeter(float x, float y, float width, float height, float radius) {
        int idx = 0;

        float trX = x + width - radius;
        float trY = y + radius;
        for (int i = 0; i <= CORNER_RESOLUTION; i++) {
            scratchX[idx] = trX + CORNER_X[i] * radius;
            scratchY[idx] = trY - CORNER_Y[i] * radius;
            idx++;
        }

        float brX = x + width - radius;
        float brY = y + height - radius;
        for (int i = 0; i <= CORNER_RESOLUTION; i++) {
            scratchX[idx] = brX + CORNER_Y[i] * radius;
            scratchY[idx] = brY + CORNER_X[i] * radius;
            idx++;
        }

        float blX = x + radius;
        float blY = y + height - radius;
        for (int i = 0; i <= CORNER_RESOLUTION; i++) {
            scratchX[idx] = blX - CORNER_X[i] * radius;
            scratchY[idx] = blY + CORNER_Y[i] * radius;
            idx++;
        }

        float tlX = x + radius;
        float tlY = y + radius;
        for (int i = 0; i <= CORNER_RESOLUTION; i++) {
            scratchX[idx] = tlX - CORNER_Y[i] * radius;
            scratchY[idx] = tlY - CORNER_X[i] * radius;
            idx++;
        }
    }

    // Same geometry as the old triangle-fan, just triangulated explicitly so unrelated
    // rounded rects can share one buffer/draw call without one fan "eating" the next.
    private static void emitRoundedRect(BufferBuilder builder, Matrix4f matrix, float x, float y, float width, float height, float radius, int color) {
        int r = (color >> 16) & 255;
        int g = (color >> 8) & 255;
        int b = color & 255;
        int a = (color >> 24) & 255;

        computePerimeter(x, y, width, height, radius);

        float centerX = x + width / 2;
        float centerY = y + height / 2;

        for (int i = 0; i < PERIMETER_POINTS; i++) {
            int j = (i + 1) % PERIMETER_POINTS;
            builder.vertex(matrix, centerX, centerY, 0.0F).color(r, g, b, a);
            builder.vertex(matrix, scratchX[i], scratchY[i], 0.0F).color(r, g, b, a);
            builder.vertex(matrix, scratchX[j], scratchY[j], 0.0F).color(r, g, b, a);
        }
    }
}
