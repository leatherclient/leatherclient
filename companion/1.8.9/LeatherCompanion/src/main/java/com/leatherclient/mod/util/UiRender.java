package com.leatherclient.mod.util;

// Thin wrapper over NanoVgRenderer. The menu renders at the framebuffer hook (after MC's blit), so
// there's no DrawContext here - everything (shapes AND text) goes through NanoVG. Coordinates are
// GUI units (NanoVG is scaled by the GUI scale in begin()). Callers must be inside a begin()/end().
public class UiRender {

    public static final float TEXT = NanoVgRenderer.DEFAULT_TEXT_SIZE;

    // Text
    public static void text(String s, int x, int y, int color) {
        NanoVgRenderer.text(x, y, TEXT, color, s);
    }

    public static void text(String s, int x, int y, int color, float size) {
        NanoVgRenderer.text(x, y, size, color, s);
    }

    public static int width(String s) {
        return Math.round(NanoVgRenderer.textWidth(s, TEXT));
    }

    public static int width(String s, float size) {
        return Math.round(NanoVgRenderer.textWidth(s, size));
    }

    // Shapes
    public static void roundedRect(int x, int y, int w, int h, float radius, int color) {
        NanoVgRenderer.roundedRect(x, y, w, h, radius, color);
    }

    public static void fill(int x, int y, int w, int h, int color) {
        NanoVgRenderer.fill(x, y, w, h, color);
    }

    public static void roundedOutline(int x, int y, int w, int h, float radius, int thickness, int border, int fill) {
        roundedRect(x, y, w, h, radius, border);
        int t = Math.max(1, thickness);
        roundedRect(x + t, y + t, w - 2 * t, h - 2 * t, Math.max(0, radius - t), fill);
    }

    public static void saveScaled(float scale) { NanoVgRenderer.save(scale); }

    public static void restoreScale() { NanoVgRenderer.restore(); }

    // Scissor (nvg's own)
    public static void scissor(int x, int y, int w, int h) {
        NanoVgRenderer.scissor(x, y, w, h);
    }

    public static void clearScissor() {
        NanoVgRenderer.clearScissor();
    }

    // Images
    public static int skin(String name) {
        return NanoVgRenderer.skin(name);
    }

    public static void image(int id, int x, int y, int w, int h, float radius, float alpha) {
        NanoVgRenderer.image(id, x, y, w, h, radius, alpha);
    }

    public static int asyncImage(String key, java.util.concurrent.Callable<byte[]> loader) {
        return NanoVgRenderer.asyncImage(key, loader);
    }

    public static boolean imageFailed(String key) {
        return NanoVgRenderer.imageFailed(key);
    }

    public static int[] imageSize(int id) {
        return NanoVgRenderer.imageSize(id);
    }

    public static int remoteImage(String key, String url) {
        return NanoVgRenderer.remoteImage(key, url);
    }

    public static void image(int id, int x, int y, int w, int h, float radius) {
        NanoVgRenderer.image(id, x, y, w, h, radius);
    }

    public static void textCentered(String s, float cx, float cy, int color, float size) {
        NanoVgRenderer.textCentered(cx, cy, size, color, s);
    }
}
